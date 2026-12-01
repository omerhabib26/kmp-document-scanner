package scanner.model

import kotlin.math.min
import kotlin.time.ExperimentalTime
import kotlin.time.Instant

/** Timestamp-based names are stable across devices; UTC avoids timezone-dependent filenames. */
@OptIn(ExperimentalTime::class)
fun scanDocumentName(epochMillis: Long): String {
    val utc = Instant.fromEpochMilliseconds(epochMillis).toString()
    return "scan_${utc.take(10)}_${utc.substring(11,19).replace(":", "") }"
}

fun uniqueName(requested: String, existing: Set<String>): String {
    if (requested !in existing) return requested
    val dot = requested.lastIndexOf('.').takeIf { it > 0 } ?: requested.length
    val stem = requested.take(dot); val extension = requested.drop(dot)
    var suffix = 1
    while ("$stem ($suffix)$extension" in existing) suffix++
    return "$stem ($suffix)$extension"
}

fun safeExportName(name: String): String = name.map { char ->
    if (char.isLetterOrDigit() || char in " ._-()") char else '_'
}.joinToString("").take(100).trim(' ', '.').ifBlank { "scan" }

data class ImportedScan(val library: Library, val document: ScanDocument, val firstNewPage: Int)

/** Construct one metadata update after every returned native page has been copied successfully. */
fun Library.addScannedPages(paths: List<String>, documentId: String?, now: Long, newId: () -> String): ImportedScan {
    require(paths.isNotEmpty()) { "The scanner returned no pages." }
    require(paths.all { it.isNotBlank() } && paths.distinct().size == paths.size) { "The scanner returned invalid pages." }
    val existing = documentId?.let { id -> documents.find { it.id == id } ?: error("The document is no longer available.") }
    val pages = paths.map { ScanPage(newId(), it, PageEdits()) }
    val document = existing?.copy(pages = existing.pages + pages)
        ?: ScanDocument(newId(), uniqueName(scanDocumentName(now), documents.map { it.name }.toSet()), now, pages)
    return ImportedScan(copy(documents = listOf(document) + documents.filterNot { it.id == document.id }), document, existing?.pages?.size ?: 0)
}

data class PagePlacement(val pageWidth: Float, val pageHeight: Float, val left: Float, val top: Float, val width: Float, val height: Float)

/** Fit without stretching or cutting content; rotate the sheet for landscape pages. */
fun fitOnA4(imageWidth: Float, imageHeight: Float, portraitWidth: Float = 595.28f, portraitHeight: Float = 841.89f): PagePlacement {
    require(imageWidth.isFinite() && imageHeight.isFinite() && imageWidth > 0 && imageHeight > 0)
    val landscape = imageWidth > imageHeight
    val pageWidth = if (landscape) portraitHeight else portraitWidth
    val pageHeight = if (landscape) portraitWidth else portraitHeight
    val scale = min(pageWidth / imageWidth, pageHeight / imageHeight)
    val width = imageWidth * scale; val height = imageHeight * scale
    return PagePlacement(pageWidth, pageHeight, (pageWidth-width)/2, (pageHeight-height)/2, width, height)
}
