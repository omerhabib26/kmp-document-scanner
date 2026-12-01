package scanner.android

import android.accounts.Account
import android.app.Activity
import android.content.ClipData
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellableContinuation
import java.io.ByteArrayOutputStream
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import android.graphics.BitmapFactory
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import scanner.sync.*
import java.io.File
import java.security.MessageDigest
import java.util.UUID
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

internal class AndroidDrive(private val activity: ComponentActivity) : DrivePlatform {
    override val configured get() = BuildConfig.GOOGLE_DRIVE_CONFIGURED
    private val settings by lazy { AtomicFile(File(activity.noBackupFilesDir, "drive-settings.json")) }
    private val root by lazy { File(activity.noBackupFilesDir, "library").apply { mkdirs() } }
    private var complete: ((Result<String>) -> Unit)? = null
    private var exportPending: Pair<String, CancellableContinuation<Unit>>? = null
    private var importPending: CancellableContinuation<String?>? = null
    private val backupDir by lazy {
        File(activity.cacheDir, "backups").apply {
            mkdirs()
            listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.delete() }
        }
    }
    private val saveBackup = activity.registerForActivityResult(ActivityResultContracts.CreateDocument("application/zip")) { uri ->
        val pending = exportPending ?: return@registerForActivityResult
        exportPending = null
        if (uri == null) {
            if (pending.second.isActive) pending.second.resumeWithException(IllegalStateException("Backup save cancelled."))
        } else activity.lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) {
                val source = archiveFile(pending.first)
                activity.contentResolver.openOutputStream(uri)?.use { output -> source.inputStream().use { it.copyTo(output) } }
                    ?: error("Could not write the backup file to this location.")
            } }
            if (pending.second.isActive) result.fold({ pending.second.resume(Unit) }, { pending.second.resumeWithException(it) })
        }
    }
    private val openBackup = activity.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val pending = importPending ?: return@registerForActivityResult
        importPending = null
        if (uri == null) { if (pending.isActive) pending.resume(null); return@registerForActivityResult }
        activity.lifecycleScope.launch {
            val result = runCatching { withContext(Dispatchers.IO) {
                val name = newArchive(); val file = archiveFile(name)
                try {
                    activity.contentResolver.openInputStream(uri)?.use { input ->
                        file.outputStream().use { output ->
                            val buffer = ByteArray(64 * 1024); var total = 0L
                            while (true) {
                                val count = input.read(buffer); if (count < 0) break
                                total += count; require(total <= MAX_BACKUP_BYTES) { "Backup exceeds the 256 MB limit." }
                                output.write(buffer, 0, count)
                            }
                        }
                    } ?: error("Could not open this backup file.")
                    name
                } catch (error: Throwable) { file.delete(); throw error }
            } }
            if (pending.isActive) result.fold({ pending.resume(it) }, { pending.resumeWithException(it) })
            else result.getOrNull()?.let { archiveFile(it).delete() }
        }
    }
    private val resolution = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val callback = complete; complete = null
        callback?.invoke(runCatching {
            check(result.resultCode == Activity.RESULT_OK) { "Google connection cancelled. Scanning remains available offline." }
            val grant = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(result.data)
            requireNotNull(grant.accessToken) { "Google did not authorize Drive access." }
        })
    }
    override fun readSettings(): String? = if (settings.baseFile.exists() || File(settings.baseFile.path + ".bak").exists()) settings.openRead().bufferedReader().use { it.readText() } else null
    override fun writeSettings(value: String) {
        val stream = settings.startWrite()
        try { stream.write(value.toByteArray()); settings.finishWrite(stream) } catch (error: Throwable) { settings.failWrite(stream); throw error }
    }
    override suspend fun accessToken(interactive: Boolean, email: String?): String = withContext(Dispatchers.Main) {
        check(configured) { "Google OAuth is not configured for this build." }
        suspendCancellableCoroutine { continuation ->
            check(complete == null) { "A Google connection is already in progress." }
            val callback: (Result<String>) -> Unit = { result -> if (continuation.isActive) result.fold({ continuation.resume(it) }, { continuation.resumeWithException(it) }) }
            complete = callback
            continuation.invokeOnCancellation { if (complete === callback) complete = null }
            val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(DRIVE_SCOPE))).apply {
                email?.let { setAccount(Account(it, "com.google")) }
            }.build()
            Identity.getAuthorizationClient(activity).authorize(request).addOnSuccessListener { grant ->
                if (complete !== callback) return@addOnSuccessListener
                if (grant.hasResolution()) {
                    if (!interactive) { complete = null; callback(Result.failure(IllegalStateException("Google needs your permission. Tap Sync now or Connect to continue."))) }
                    else runCatching { resolution.launch(IntentSenderRequest.Builder(requireNotNull(grant.pendingIntent).intentSender).build()) }
                        .onFailure { complete = null; callback(Result.failure(it)) }
                } else {
                    complete = null
                    callback(runCatching { requireNotNull(grant.accessToken) { "Google did not authorize Drive access." } })
                }
            }.addOnFailureListener { error -> if (complete === callback) { complete = null; callback(Result.failure(IllegalStateException("Google connection failed. Check the OAuth package/SHA-1 configuration and internet connection. (${error.javaClass.simpleName})"))) } }
        }
    }
    // Local opt-out only. Existing backups and Google's grant remain until removed in account settings.
    override fun disconnect() = Unit
    private fun original(name: String) = File(root, name).also { require(name.isNotBlank() && File(name).name == name && name !in listOf(".","..")) { "Invalid original filename" } }
    override suspend fun readOriginal(name: String): ByteArray = withContext(Dispatchers.IO) {
        val file = original(name); require(file.length() in 1..MAX_ORIGINAL_BYTES.toLong()) { "A photo exceeds the 25 MB backup limit." }; file.readBytes()
    }
    override suspend fun storeOriginal(bytes: ByteArray): String = withContext(Dispatchers.IO) {
        require(bytes.size in 1..MAX_ORIGINAL_BYTES)
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeByteArray(bytes,0,bytes.size,bounds)
        require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Backup contains an unsupported photo." }
        val file = original("${UUID.randomUUID()}.image")
        try { file.writeBytes(bytes); file.name } catch (error: Throwable) { file.delete(); throw error }
    }
    override suspend fun removeOriginal(name: String) { withContext(Dispatchers.IO) { original(name).delete() } }
    override fun sha256(bytes: ByteArray) = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    private fun archiveFile(name: String) = File(backupDir, name).also {
        require(Regex("[a-f0-9-]{36}\\.scannerbackup").matches(name)) { "Invalid backup filename." }
    }
    override suspend fun newArchive() = "${UUID.randomUUID()}.scannerbackup"
    override suspend fun archiveSize(path: String) = withContext(Dispatchers.IO) { archiveFile(path).length() }
    override suspend fun removeArchive(path: String) { withContext(Dispatchers.IO) { archiveFile(path).delete() } }
    override suspend fun readArchiveChunk(path: String, offset: Long, size: Int): ByteArray = withContext(Dispatchers.IO) {
        require(size in 1..256*1024 && offset >= 0)
        java.io.RandomAccessFile(archiveFile(path), "r").use { file -> file.seek(offset); ByteArray(size).let { bytes ->
            val count = file.read(bytes); if (count < 0) ByteArray(0) else bytes.copyOf(count)
        } }
    }
    override suspend fun appendArchive(path: String, bytes: ByteArray) { withContext(Dispatchers.IO) {
        require(bytes.size <= 256*1024)
        FileOutputStream(archiveFile(path), true).use { it.write(bytes) }
    } }
    override suspend fun createArchive(manifest: String, entries: Map<String, String>): String = withContext(Dispatchers.IO) {
        require(manifest.encodeToByteArray().size <= MAX_MANIFEST_BYTES)
        val name = newArchive(); val file = archiveFile(name)
        try {
            ZipOutputStream(file.outputStream().buffered()).use { zip ->
                zip.putNextEntry(ZipEntry("manifest.json")); zip.write(manifest.encodeToByteArray()); zip.closeEntry()
                entries.forEach { (entry, originalName) ->
                    require(Regex("originals/[a-f0-9]{64}").matches(entry))
                    zip.putNextEntry(ZipEntry(entry)); original(originalName).inputStream().use { it.copyTo(zip) }; zip.closeEntry()
                }
            }
            require(file.length() in 1..MAX_BACKUP_BYTES) { "Backup exceeds the 256 MB limit." }
            name
        } catch (error: Throwable) { file.delete(); throw error }
    }
    override suspend fun archiveEntry(path: String, entry: String, maxBytes: Int): ByteArray = withContext(Dispatchers.IO) {
        require(entry == "manifest.json" || Regex("originals/[a-f0-9]{64}").matches(entry))
        require(maxBytes in 1..MAX_ORIGINAL_BYTES)
        ZipFile(archiveFile(path)).use { zip ->
            val matches = zip.entries().asSequence().filter { it.name == entry && !it.isDirectory }.take(2).toList()
            require(matches.size == 1) { "Backup entry is missing or duplicated." }
            zip.getInputStream(matches.single()).use { input ->
                val output = ByteArrayOutputStream(minOf(maxBytes, 64*1024))
                val buffer = ByteArray(64*1024)
                while (true) { val count = input.read(buffer); if (count < 0) break
                    require(output.size() + count <= maxBytes) { "Backup entry exceeds its declared size." }
                    output.write(buffer,0,count)
                }
                output.toByteArray()
            }
        }
    }
    override suspend fun pickBackup(): String? = withContext(Dispatchers.Main) { suspendCancellableCoroutine { continuation ->
        check(importPending == null) { "A file picker is already open." }
        importPending = continuation
        continuation.invokeOnCancellation { if (importPending === continuation) importPending = null }
        openBackup.launch(arrayOf("*/*"))
    } }
    override suspend fun exportBackup(path: String, share: Boolean) = withContext(Dispatchers.Main) {
        val file = archiveFile(path)
        require(file.exists()) { "Backup file is missing." }
        if (share) {
            val uri = FileProvider.getUriForFile(activity, "${activity.packageName}.files", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "application/zip"; putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("Scanner backup",uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            activity.startActivity(Intent.createChooser(intent,"Share backup file"))
        } else suspendCancellableCoroutine { continuation ->
            check(exportPending == null) { "A backup save is already open." }
            exportPending = path to continuation
            continuation.invokeOnCancellation { if (exportPending?.second === continuation) exportPending = null }
            saveBackup.launch("Scanner-backup-${System.currentTimeMillis()}.scannerbackup")
        }
    }
}
