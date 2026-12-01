@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class)
package scanner

import androidx.compose.ui.window.ComposeUIViewController
import androidx.compose.runtime.*
import androidx.compose.ui.viewinterop.UIKitView
import platform.UIKit.UIView
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import scanner.model.*
import scanner.sync.*
import kotlinx.coroutines.*
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Small Swift boundary: UIKit owns pickers, protected files, Core Image and system export. */
interface PhotoResult { fun complete(path: String?, error: String?) }
interface CameraFrameResult { fun frame(corners: String?) }
interface OperationResult { fun complete(error: String?) }
/** VisionKit scan outcome: private original names in order, or cancelled, or an error message. */
interface PagesResult {
    fun processingStarted()
    fun complete(paths: List<String>?, cancelled: Boolean, error: String?)
}
interface NativeHost {
    fun detectDocumentCorners(path: String): String?
    fun createDriveArchive(manifest: String, entries: Map<String, String>, result: PhotoResult)
    fun readDriveArchive(path: String, entry: String, maxBytes: Int): ByteArray
    fun newDriveArchive(): String
    fun driveArchiveSize(path: String): Long
    fun driveReadArchiveChunk(path: String, offset: Long, size: Int): ByteArray
    fun driveAppendArchive(path: String, bytes: ByteArray): String?
    fun removeDriveArchive(path: String)
    fun pickDriveArchive(result: PhotoResult)
    fun exportDriveArchive(path: String, share: Boolean, result: OperationResult)
    fun driveConfigured(): Boolean
    fun loadDriveSettings(): String?
    fun saveDriveSettings(value: String): String?
    fun driveToken(interactive: Boolean, email: String?, result: PhotoResult)
    fun disconnectDrive()
    fun driveOriginal(name: String): ByteArray
    fun storeDriveOriginal(bytes: ByteArray, result: PhotoResult)
    fun removeDriveOriginal(name: String)
    fun sha256(bytes: ByteArray): String
    fun loadLibrary(): String?
    fun saveLibrary(value: String): String?
    fun identifier(): String
    fun timestamp(): Long
    fun image(path: String, edits: String): ByteArray
    fun cameraPreview(status: OperationResult): UIView
    fun observeCameraFrames(result: CameraFrameResult?)
    fun stopCamera()
    fun flashModes(): List<String>
    fun choosePhoto(camera: Boolean, flash: String, result: PhotoResult)
    fun chooseImageFile(result: PhotoResult)
    fun documentScannerAvailable(): Boolean
    fun scanDocument(result: PagesResult)
    fun exportDocument(document: String, format: String, quality: String, share: Boolean, result: OperationResult)
}

private class IOSPlatform(private val host: NativeHost) : ScannerPlatform {
    override suspend fun detectDocumentCorners(path: String): List<Point>? = withContext(Dispatchers.Default) {
        host.detectDocumentCorners(path)?.let { Json.decodeFromString<List<Point>>(it) }?.takeIf(::validCorners)
    }
    override val drive = object : DrivePlatform {
        override val configured get() = host.driveConfigured()
        override fun readSettings() = host.loadDriveSettings()
        override fun writeSettings(value: String) { host.saveDriveSettings(value)?.let { error(it) } }
        override suspend fun accessToken(interactive: Boolean, email: String?): String = withContext(Dispatchers.Main) {
            suspendCancellableCoroutine { continuation ->
                host.driveToken(interactive, email, object : PhotoResult {
                    override fun complete(path: String?, error: String?) {
                        if (continuation.isActive) {
                            if (error != null || path == null) continuation.resumeWithException(IllegalStateException(error ?: "Google did not return authorization."))
                            else continuation.resume(path)
                        }
                    }
                })
            }
        }
        override fun disconnect() = host.disconnectDrive()
        override suspend fun readOriginal(name: String) = withContext(Dispatchers.Default) { host.driveOriginal(name) }
        override suspend fun storeOriginal(bytes: ByteArray): String = suspendCancellableCoroutine { continuation ->
            host.storeDriveOriginal(bytes, object : PhotoResult {
                override fun complete(path: String?, error: String?) {
                    if (continuation.isActive) {
                        if (error != null || path == null) continuation.resumeWithException(IllegalStateException(error ?: "Could not restore the photo."))
                        else continuation.resume(path)
                    } else if (path != null) host.removeDriveOriginal(path)
                }
            })
        }
        override suspend fun removeOriginal(name: String) = withContext(Dispatchers.Default) { host.removeDriveOriginal(name) }
        override suspend fun createArchive(manifest: String, entries: Map<String, String>) = suspendCancellableCoroutine<String> { continuation ->
            host.createDriveArchive(manifest, entries, object : PhotoResult {
                override fun complete(path: String?, error: String?) {
                    if (continuation.isActive) {
                        if (path != null && error == null) continuation.resume(path)
                        else continuation.resumeWithException(IllegalStateException(error ?: "Could not create backup file."))
                    } else if (path != null) host.removeDriveArchive(path)
                }
            })
        }
        override suspend fun archiveEntry(path: String, entry: String, maxBytes: Int) = withContext(Dispatchers.Default) { host.readDriveArchive(path,entry,maxBytes) }
        override suspend fun newArchive() = host.newDriveArchive()
        override suspend fun archiveSize(path: String) = host.driveArchiveSize(path)
        override suspend fun readArchiveChunk(path: String, offset: Long, size: Int) = withContext(Dispatchers.Default) { host.driveReadArchiveChunk(path,offset,size) }
        override suspend fun appendArchive(path: String, bytes: ByteArray) = withContext(Dispatchers.Default) {
            host.driveAppendArchive(path,bytes)?.let { error(it) }
            Unit
        }
        override suspend fun removeArchive(path: String) = withContext(Dispatchers.Default) { host.removeDriveArchive(path) }
        override suspend fun pickBackup(): String? = withContext(Dispatchers.Main) { suspendCancellableCoroutine { continuation ->
            host.pickDriveArchive(object : PhotoResult {
                override fun complete(path: String?, error: String?) {
                    if (continuation.isActive) {
                        if (error == null) continuation.resume(path)
                        else continuation.resumeWithException(IllegalStateException(error))
                    } else if (path != null) host.removeDriveArchive(path)
                }
            })
        } }
        override suspend fun exportBackup(path: String, share: Boolean) = withContext(Dispatchers.Main) { suspendCancellableCoroutine<Unit> { continuation ->
            host.exportDriveArchive(path,share,object : OperationResult {
                override fun complete(error: String?) {
                    if (continuation.isActive) {
                        if (error == null) continuation.resume(Unit)
                        else continuation.resumeWithException(IllegalStateException(error))
                    }
                }
            })
        } }
        override fun sha256(bytes: ByteArray) = host.sha256(bytes)
    }
    override fun readLibrary() = host.loadLibrary()
    override fun writeLibrary(value: String) { host.saveLibrary(value)?.let { error(it) } }
    override fun newId() = host.identifier()
    override fun now() = host.timestamp()
    override suspend fun readImage(path: String, edits: PageEdits) = host.image(path, Json.encodeToString(edits))
    override fun availableFlashModes() = host.flashModes().mapNotNull { name -> FlashMode.entries.find { it.name == name } }.ifEmpty { listOf(FlashMode.Off) }
    override fun observeCameraFrames(observer: ((List<Point>?) -> Unit)?) {
        host.observeCameraFrames(observer?.let { callback -> object : CameraFrameResult {
            override fun frame(corners: String?) { callback(corners?.let { runCatching { Json.decodeFromString<List<Point>>(it) }.getOrNull() }) }
        } })
    }
    override fun takePhoto(flash: FlashMode, result: (Result<String?>) -> Unit) = pick(true, result, flash)
    override fun pickPhoto(result: (Result<String?>) -> Unit) = pick(false, result)
    override fun pickImageFile(result: (Result<String?>) -> Unit) {
        host.chooseImageFile(object : PhotoResult {
            override fun complete(path: String?, error: String?) {
                result(if (error == null) Result.success(path) else Result.failure(IllegalStateException(error)))
            }
        })
    }
    private fun pick(camera: Boolean, callback: (Result<String?>) -> Unit, flash: FlashMode = FlashMode.Off) {
        host.choosePhoto(camera, flash.name, object : PhotoResult {
            override fun complete(path: String?, error: String?) { callback(if (error == null) Result.success(path) else Result.failure(IllegalStateException(error))) }
        })
    }
    override fun nativeScannerAvailable() = host.documentScannerAvailable()
    override fun scanDocument(onProcessing: () -> Unit, result: (Result<NativeScanOutcome>) -> Unit) {
        host.scanDocument(object : PagesResult {
            override fun processingStarted() = onProcessing()
            override fun complete(paths: List<String>?, cancelled: Boolean, error: String?) {
                result(when {
                    cancelled -> Result.success(NativeScanOutcome.Cancelled)
                    error != null -> Result.failure(IllegalStateException(error))
                    paths.isNullOrEmpty() -> Result.success(NativeScanOutcome.Unavailable("Document scanning is not supported on this device."))
                    else -> Result.success(NativeScanOutcome.Pages(paths))
                })
            }
        })
    }
    override fun export(document: ScanDocument, format: ExportFormat, quality: String, share: Boolean, callback: (Result<Unit>) -> Unit) {
        host.exportDocument(Json.encodeToString(document), format.name, quality, share, object : OperationResult {
            override fun complete(error: String?) { callback(if (error == null) Result.success(Unit) else Result.failure(IllegalStateException(error))) }
        })
    }
}

fun MainViewController(host: NativeHost) = ComposeUIViewController {
    ScannerApp(remember(host) { IOSPlatform(host) }) { modifier, onStatus ->
        val status by rememberUpdatedState(onStatus)
        UIKitView(
            factory = { host.cameraPreview(object : OperationResult {
                override fun complete(error: String?) { status(error) }
            }) },
            modifier = modifier,
            onRelease = { host.stopCamera() },
        )
    }
}
