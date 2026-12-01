package scanner.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

@Serializable data class Point(val x: Float, val y: Float)
@Serializable data class PageEdits(
    val corners: List<Point> = listOf(Point(0f, 0f), Point(1f, 0f), Point(1f, 1f), Point(0f, 1f)),
    val quarterTurns: Int = 0,
    val filter: ScanFilter = ScanFilter.Original,
    val brightness: Float = 0f,
    val contrast: Float = 1f,
)
@Serializable enum class ScanFilter { Original, Colour, Grayscale, BlackWhite, Auto }
@Serializable data class ScanPage(val id: String, val original: String, val edits: PageEdits = PageEdits())
@Serializable data class ScanDocument(val id: String, val name: String, val createdAt: Long, val pages: List<ScanPage>)
@Serializable data class Preferences(val appearance: String = "System", val quality: String = "Standard", val grid: Boolean = true, val autoCapture: Boolean = true, val scanTipsSeen: Int = 0)
@Serializable data class Library(val documents: List<ScanDocument> = emptyList(), val preferences: Preferences = Preferences())

object LibraryCodec {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
    fun encode(library: Library): String = json.encodeToString(library)
    fun decode(text: String): Library = json.decodeFromString<Library>(text).also { library ->
        require(library.documents.map { it.id }.distinct().size == library.documents.size) { "Duplicate document identifiers" }
        library.documents.forEach { doc ->
            require(doc.pages.isNotEmpty()) { "A document must contain at least one page" }
            require(doc.pages.map { it.id }.distinct().size == doc.pages.size)
            doc.pages.forEach { require(validCorners(it.edits.corners)) }
        }
    }
}

fun validCorners(points: List<Point>): Boolean {
    if (points.size != 4 || points.any { !it.x.isFinite() || !it.y.isFinite() || it.x !in 0f..1f || it.y !in 0f..1f }) return false
    // Strictly convex, consistently clockwise in image coordinates; rejects crossed and tiny crops.
    val cross = points.indices.map { i ->
        val a = points[i]; val b = points[(i + 1) % 4]; val c = points[(i + 2) % 4]
        (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
    }
    return cross.all { it > .002f }
}

fun ScanDocument.movePage(from: Int, to: Int): ScanDocument {
    if (from !in pages.indices || to !in pages.indices) return this
    return copy(pages = pages.toMutableList().apply { add(to, removeAt(from)) })
}

enum class FlashMode { Off, On, Auto }

enum class ExportFormat { PDF, JPEG }

/** Corners used when automatic detection finds nothing: a small inset still crops the desk edge if the user just confirms. */
val fallbackCorners: List<Point> = listOf(Point(.05f, .05f), Point(.95f, .05f), Point(.95f, .95f), Point(.05f, .95f))

/** Outcome of the operating system's document scanner (ML Kit on Android, VisionKit on iOS). */
sealed interface NativeScanOutcome {
    /** Private original file names, already cropped, straightened and cleaned by the OS, in scan order. */
    data class Pages(val paths: List<String>) : NativeScanOutcome
    data object Cancelled : NativeScanOutcome
    /** The scanner cannot run right now (no Play services, module not yet downloaded while offline, unsupported device). */
    data class Unavailable(val message: String) : NativeScanOutcome
}

/** Platform-owned private files, native pickers and optional user-authorized Drive access. */
interface ScannerPlatform {
    val drive: scanner.sync.DrivePlatform? get() = null
    fun readLibrary(): String?
    fun writeLibrary(value: String)
    fun newId(): String
    fun now(): Long
    suspend fun readImage(path: String, edits: PageEdits): ByteArray
    suspend fun detectDocumentCorners(path: String): List<Point>? =
        scanner.suggestCorners(scanner.decodeImage(readImage(path, PageEdits())))
    fun observeCameraFrames(observer: ((List<Point>?) -> Unit)?) {}
    fun availableFlashModes(): List<FlashMode> = listOf(FlashMode.Off)
    fun takePhoto(flash: FlashMode, result: (Result<String?>) -> Unit)
    fun pickPhoto(result: (Result<String?>) -> Unit)
    fun pickImageFile(result: (Result<String?>) -> Unit) = pickPhoto(result)
    /** User-facing setup information for the platform's native scanner. */
    val nativeScannerNotice: String? get() = null
    /** Whether the OS document scanner can be offered. The embedded camera remains the fallback. */
    fun nativeScannerAvailable(): Boolean = false
    /** Open the OS document scanner. Failures after a successful scan are reported as Result.failure. */
    fun scanDocument(onProcessing: () -> Unit = {}, result: (Result<NativeScanOutcome>) -> Unit) {
        result(Result.success(NativeScanOutcome.Unavailable("Document scanning is not available here.")))
    }
    fun export(document: ScanDocument, format: ExportFormat, quality: String, share: Boolean, result: (Result<Unit>) -> Unit)
}
