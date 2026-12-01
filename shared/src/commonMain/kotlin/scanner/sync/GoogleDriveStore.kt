package scanner.sync

import io.ktor.client.HttpClient
import io.ktor.client.plugins.HttpTimeout
import io.ktor.client.request.*
import io.ktor.client.statement.*
import io.ktor.http.*
import io.ktor.utils.io.*
import io.ktor.http.content.OutgoingContent
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.io.readByteArray
import kotlinx.coroutines.delay
import kotlinx.serialization.json.*

fun driveHttpClient() = HttpClient {
    followRedirects = false
    install(HttpTimeout) { requestTimeoutMillis = 120_000; connectTimeoutMillis = 20_000; socketTimeoutMillis = 60_000 }
}

/** Tokens only go to fixed Google HTTPS endpoints. Redirects are never followed. */
class GoogleDriveStore(private val client: HttpClient, private val token: String) {
    private val base = "https://www.googleapis.com/drive/v3"
    private val json = Json { ignoreUnknownKeys = true }
    private fun fileId(id: String): String = id.also { require(Regex("[A-Za-z0-9_-]{1,200}").matches(it)) { "Invalid Drive file identifier" } }
    private suspend fun read(response: HttpResponse, limit: Int): ByteArray {
        val data = response.bodyAsChannel().readRemaining(limit.toLong() + 1).readByteArray()
        require(data.size <= limit) { "Drive response exceeded the allowed size." }
        return data
    }
    private fun check(response: HttpResponse) {
        when (response.status.value) {
            in 200..299 -> Unit
            401 -> error("Google authorization expired. Tap Sync now to reconnect.")
            403 -> error("Google Drive denied access or the storage quota is full. Check your account and retry.")
            404 -> error("This backup is no longer available in Google Drive.")
            429 -> error("Google Drive is busy. Try again shortly.")
            else -> error("Google Drive could not complete the request (${response.status.value}). Your local scans are unchanged.")
        }
    }
    private suspend fun get(url: String, limit: Int): ByteArray {
        repeat(3) { attempt ->
            val response = client.get(url) { bearerAuth(token) }
            if ((response.status.value == 429 || response.status.value in 500..599) && attempt < 2) {
                response.bodyAsChannel().cancel(null); delay(1000L shl attempt)
            } else { check(response); return read(response, limit) }
        }
        error("Drive is unavailable. Try again later.")
    }
    suspend fun identity(): DriveIdentity {
        val user = json.parseToJsonElement(get("$base/about?fields=user(emailAddress,permissionId)", 32_000).decodeToString()).jsonObject.getValue("user").jsonObject
        return DriveIdentity(user.getValue("emailAddress").jsonPrimitive.content, user.getValue("permissionId").jsonPrimitive.content)
    }
    private suspend fun list(kind: String, hash: String? = null): List<JsonObject> {
        var page: String? = null
        val result = mutableListOf<JsonObject>()
        do {
            val url = URLBuilder("$base/files").apply {
                parameters.append("spaces", "drive")
                parameters.append("q", "trashed = false and appProperties has { key='scannerKind' and value='$kind' }" + (hash?.let { " and appProperties has { key='sha256' and value='$it' }" } ?: ""))
                parameters.append("fields", "nextPageToken,files(id,name,modifiedTime)")
                parameters.append("pageSize", "100")
                parameters.append("orderBy", "modifiedTime desc")
                page?.let { parameters.append("pageToken", it) }
            }.buildString()
            val body = json.parseToJsonElement(get(url, MAX_MANIFEST_BYTES).decodeToString()).jsonObject
            result += body["files"]?.jsonArray.orEmpty().map { it.jsonObject }
            page = body["nextPageToken"]?.jsonPrimitive?.contentOrNull
            // Settings shows recent snapshots. Asset lookup needs only one matching immutable object.
            if (hash != null || result.size >= 100) break
        } while (page != null)
        return result
    }
    suspend fun listBackups() = list("portable-backup").map {
        RemoteBackup(it.getValue("id").jsonPrimitive.content, it.getValue("name").jsonPrimitive.content, it["modifiedTime"]?.jsonPrimitive?.content ?: "")
    }
    suspend fun downloadBackup(id: String, files: DrivePlatform): String {
        val response = client.get("$base/files/${fileId(id)}?alt=media") { bearerAuth(token) }
        check(response)
        val path = files.newArchive()
        try {
            val channel = response.bodyAsChannel()
            val buffer = ByteArray(256 * 1024)
            var total = 0L
            while (true) {
                val count = channel.readAvailable(buffer, 0, buffer.size)
                if (count < 0) break
                if (count == 0) continue
                total += count
                require(total <= MAX_BACKUP_BYTES) { "This backup exceeds the 256 MB limit." }
                files.appendArchive(path, buffer.copyOf(count))
            }
            require(total > 0) { "Drive returned an empty backup." }
            return path
        } catch (error: Throwable) {
            withContext(NonCancellable) { files.removeArchive(path) }
            throw error
        } finally { response.bodyAsChannel().cancel(null) }
    }
    suspend fun uploadBackup(name: String, path: String, files: DrivePlatform): String {
        val length = files.archiveSize(path)
        require(length in 1..MAX_BACKUP_BYTES) { "Backup exceeds the 256 MB limit." }
        val metadata = buildJsonObject {
            put("name", name); put("mimeType", "application/zip")
            putJsonObject("appProperties") { put("scannerKind", "portable-backup") }
        }
        val session = client.post("https://www.googleapis.com/upload/drive/v3/files?uploadType=resumable&fields=id") {
            bearerAuth(token); contentType(ContentType.Application.Json)
            header("X-Upload-Content-Type", "application/zip"); header("X-Upload-Content-Length", length)
            setBody(metadata.toString())
        }
        check(session)
        val location = requireNotNull(session.headers[HttpHeaders.Location]) { "Drive did not create an upload session." }
        val url = Url(location)
        require(url.protocol == URLProtocol.HTTPS && url.host in setOf("www.googleapis.com", "content.googleapis.com") && url.encodedPath.startsWith("/upload/drive/")) { "Unexpected upload destination." }
        session.bodyAsChannel().cancel(null)
        val response = client.put(location) {
            bearerAuth(token)
            setBody(object : OutgoingContent.WriteChannelContent() {
                override val contentType = ContentType.Application.Zip
                override val contentLength = length
                override suspend fun writeTo(channel: ByteWriteChannel) {
                    var offset = 0L
                    while (offset < length) {
                        val bytes = files.readArchiveChunk(path, offset, minOf(256L*1024, length-offset).toInt())
                        check(bytes.isNotEmpty()) { "Backup file changed during upload." }
                        channel.writeFully(bytes); offset += bytes.size
                    }
                }
            })
        }
        check(response)
        return json.parseToJsonElement(read(response, 32_000).decodeToString()).jsonObject.getValue("id").jsonPrimitive.content
    }
}
