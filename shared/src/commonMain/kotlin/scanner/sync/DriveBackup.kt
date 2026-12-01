package scanner.sync

import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import scanner.model.*

const val DRIVE_SCOPE = "https://www.googleapis.com/auth/drive.file"
const val MAX_ORIGINAL_BYTES = 25 * 1024 * 1024
const val MAX_MANIFEST_BYTES = 2 * 1024 * 1024
const val MAX_BACKUP_BYTES = 256L * 1024 * 1024

@Serializable data class DriveSettings(val email: String = "", val accountId: String = "")
@Serializable data class DriveIdentity(val email: String, val permissionId: String)
@Serializable data class BackupAsset(val entry: String, val sha256: String, val bytes: Int)
@Serializable data class BackupManifest(val version: Int = 1, val createdAt: Long, val documents: List<ScanDocument>, val assets: Map<String, BackupAsset>)
@Serializable data class RemoteBackup(val id: String, val name: String, val modifiedTime: String = "")

/** Native private files, ZIP archives, system file pickers and SDK-owned OAuth credentials. */
interface DrivePlatform {
    val configured: Boolean
    fun readSettings(): String?
    fun writeSettings(value: String)
    suspend fun accessToken(interactive: Boolean, email: String?): String
    fun disconnect()
    suspend fun readOriginal(name: String): ByteArray
    suspend fun storeOriginal(bytes: ByteArray): String
    suspend fun removeOriginal(name: String)
    fun sha256(bytes: ByteArray): String
    suspend fun createArchive(manifest: String, entries: Map<String, String>): String
    suspend fun archiveEntry(path: String, entry: String, maxBytes: Int): ByteArray
    suspend fun pickBackup(): String?
    suspend fun exportBackup(path: String, share: Boolean)
    suspend fun newArchive(): String
    suspend fun archiveSize(path: String): Long
    suspend fun readArchiveChunk(path: String, offset: Long, size: Int): ByteArray
    suspend fun appendArchive(path: String, bytes: ByteArray)
    suspend fun removeArchive(path: String)
}

private val codec = Json { ignoreUnknownKeys = true; encodeDefaults = true }
fun encodeSettings(value: DriveSettings) = codec.encodeToString(value)
fun decodeSettings(text: String) = codec.decodeFromString<DriveSettings>(text)

/** A portable ZIP: manifest.json + content-addressed originals. Never contains account tokens. */
class PortableBackupEngine(private val files: DrivePlatform) {
    suspend fun create(library: Library, now: Long, progress: (String) -> Unit = {}): String {
        require(library.documents.isNotEmpty()) { "Scan a document before creating a backup." }
        LibraryCodec.decode(LibraryCodec.encode(library))
        val originals = library.documents.flatMap { it.pages }.map { it.original }.distinct()
        val assets = linkedMapOf<String, BackupAsset>()
        val entries = linkedMapOf<String, String>()
        var total = 0L
        originals.forEachIndexed { index, name ->
            progress("Preparing page ${index + 1} of ${originals.size}…")
            val bytes = files.readOriginal(name)
            require(bytes.isNotEmpty() && bytes.size <= MAX_ORIGINAL_BYTES) { "A source photo exceeds the 25 MB backup limit. Your local scan is unchanged." }
            val hash = files.sha256(bytes)
            val entry = "originals/$hash"
            if (entry !in entries) { total += bytes.size; entries[entry] = name }
            require(total <= MAX_BACKUP_BYTES - MAX_MANIFEST_BYTES) { "This library exceeds the 256 MB backup limit." }
            assets[name] = BackupAsset(entry, hash, bytes.size)
        }
        val manifest = codec.encodeToString(BackupManifest(createdAt = now, documents = library.documents, assets = assets))
        require(manifest.encodeToByteArray().size <= MAX_MANIFEST_BYTES) { "This library is too large for the current backup format." }
        progress("Creating backup file…")
        return files.createArchive(manifest, entries)
    }
    suspend fun inspect(path: String): BackupManifest {
        require(files.archiveSize(path) in 1..MAX_BACKUP_BYTES) { "Backup files must be smaller than 256 MB." }
        val manifest = codec.decodeFromString<BackupManifest>(files.archiveEntry(path,"manifest.json",MAX_MANIFEST_BYTES).decodeToString())
        require(manifest.version == 1) { "This backup requires a newer Scanner version." }
        LibraryCodec.decode(LibraryCodec.encode(Library(documents = manifest.documents)))
        require(manifest.assets.values.sumOf { it.bytes.toLong() } <= MAX_BACKUP_BYTES) { "Backup exceeds the extraction limit." }
        manifest.documents.flatMap { it.pages }.forEach { page ->
            val asset = requireNotNull(manifest.assets[page.original]) { "Backup is missing an original photo." }
            require(asset.bytes in 1..MAX_ORIGINAL_BYTES && Regex("[a-f0-9]{64}").matches(asset.sha256) && asset.entry == "originals/${asset.sha256}") { "Invalid backup asset." }
        }
        return manifest
    }
    /** Stage all originals, then commit once. Existing document IDs keep their local edits. */
    suspend fun restore(path: String, local: Library, commit: suspend (Library) -> Unit, progress: (String) -> Unit = {}): Int {
        val manifest = inspect(path)
        val localIds = local.documents.map { it.id }.toSet()
        val missing = manifest.documents.filter { it.id !in localIds }
        if (missing.isEmpty()) return 0
        val names = missing.flatMap { it.pages }.map { it.original }.distinct()
        val staged = linkedMapOf<String, String>()
        var committed = false
        try {
            names.forEachIndexed { index, name ->
                progress("Restoring page ${index + 1} of ${names.size}…")
                val asset = manifest.assets.getValue(name)
                val data = files.archiveEntry(path,asset.entry,asset.bytes)
                require(data.size == asset.bytes && files.sha256(data) == asset.sha256) { "A backup photo failed its integrity check. Nothing was restored." }
                withContext(NonCancellable) { staged[name] = files.storeOriginal(data) }
            }
            val restored = missing.map { doc -> doc.copy(pages = doc.pages.map { it.copy(original = staged.getValue(it.original)) }) }
            withContext(NonCancellable) { commit(local.copy(documents = local.documents + restored)); committed = true }
            return restored.size
        } finally {
            if (!committed) withContext(NonCancellable) { staged.values.forEach { runCatching { files.removeOriginal(it) } } }
        }
    }
}
