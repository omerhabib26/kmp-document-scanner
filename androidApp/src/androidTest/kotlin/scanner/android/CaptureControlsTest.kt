package scanner.android

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import scanner.ScannerApp
import scanner.model.*
import java.io.ByteArrayOutputStream

/** Deterministic UI checks: fake capture source, real crop UI, no permissions or library writes. */
@RunWith(AndroidJUnit4::class)
class CaptureControlsTest {
    @get:Rule val compose = createAndroidComposeRule<MainActivity>()

    private fun openScanner(platform: FixturePlatform) {
        compose.activity.runOnUiThread {
            compose.activity.setContent {
                ScannerApp(platform) { _, status -> LaunchedEffect(Unit) { status(null) } }
            }
        }
        compose.waitUntil(15_000) { compose.onAllNodes((hasText("Scan your first document") or hasText("Scan document")) and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        val scanLabel = if (compose.onAllNodesWithText("Scan your first document").fetchSemanticsNodes().isNotEmpty()) "Scan your first document" else "Scan document"
        compose.onNodeWithText(scanLabel).performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasContentDescription("Capture photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
    }

    @Test fun cyclesSupportedFlashAndPassesSelectionToCapture() {
        val platform = FixturePlatform(FlashMode.entries)
        openScanner(platform)
        compose.onNodeWithContentDescription("Flash Off").performClick()
        compose.onNodeWithContentDescription("Flash On").performClick()
        compose.onNodeWithContentDescription("Flash Auto").assertIsEnabled()
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Done (1)") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Done (1)").assertIsDisplayed()
        assertEquals(FlashMode.Auto, platform.requestedFlash)
    }

    @Test fun unavailableFlashStaysOffAndMagnifierFollowsDragUntilRelease() {
        val platform = FixturePlatform(listOf(FlashMode.Off))
        openScanner(platform)
        compose.onNodeWithContentDescription("Flash unavailable").assertIsNotEnabled()
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Done (1)") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("Done (1)").performClick()
        compose.onNodeWithText("Edit picture").performClick()
        compose.waitUntil(10_000) { compose.onAllNodes(hasText("Save changes") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        assertEquals(FlashMode.Off, platform.requestedFlash)
        compose.onNodeWithText("Reset crop").performClick()
        val original = compose.onNodeWithContentDescription("Corner 1").fetchSemanticsNode().boundsInRoot
        compose.onNodeWithContentDescription("Corner 1").performTouchInput {
            down(center); moveBy(Offset(100f,100f)); advanceEventTime(100)
        }
        compose.onNodeWithContentDescription("Magnified corner 1").assertIsDisplayed()
        compose.onNodeWithContentDescription("Corner 1").performTouchInput { up() }
        compose.onNodeWithContentDescription("Magnified corner 1").assertDoesNotExist()
        assertTrue(compose.onNodeWithContentDescription("Corner 1").fetchSemanticsNode().boundsInRoot.left > original.left)
        compose.onNodeWithContentDescription("Move corner 1 right").performClick()
        compose.onNodeWithText("Reset crop").performClick()
        assertEquals(original.left,compose.onNodeWithContentDescription("Corner 1").fetchSemanticsNode().boundsInRoot.left,1f)
        compose.onNodeWithText("Save changes").assertIsEnabled()
    }

    @Test fun galleryPhotoAlsoOpensAutomaticallyProcessedPreview() {
        openScanner(FixturePlatform(listOf(FlashMode.Off)))
        compose.onNodeWithContentDescription("Choose photo from gallery").performClick()
        compose.waitUntil(10_000){compose.onAllNodesWithText("Scan preview").fetchSemanticsNodes().isNotEmpty()}
        compose.onNodeWithText("Edit picture").assertIsDisplayed()
        compose.onNodeWithText("Brightness").assertDoesNotExist()
    }
    @Test fun uncertainBorderPreservesFrameUntilUserEditsCrop() {
        val platform=FixturePlatform(listOf(FlashMode.Off),detected=false);openScanner(platform)
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.waitUntil(10_000){compose.onAllNodes(hasText("Done (1)") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        assertEquals(PageEdits().corners,LibraryCodec.decode(platform.saved!!).documents.single().pages.single().edits.corners)
        compose.onNodeWithText("Done (1)").performClick();compose.onNodeWithText("Edit picture").performClick()
        compose.onNodeWithContentDescription("Corner 1").assertIsDisplayed()
    }

    private class FixturePlatform(private val modes: List<FlashMode>, private val detected: Boolean = true) : ScannerPlatform {
        var saved:String?=null
        var requestedFlash: FlashMode? = null
        private val image: ByteArray = Bitmap.createBitmap(400,600,Bitmap.Config.ARGB_8888).let { bitmap ->
            Canvas(bitmap).apply { drawColor(Color.DKGRAY); drawRect(50f,50f,350f,550f,Paint().apply { color=Color.WHITE }) }
            ByteArrayOutputStream().use { stream -> bitmap.compress(Bitmap.CompressFormat.PNG,100,stream); bitmap.recycle(); stream.toByteArray() }
        }
        override fun readLibrary(): String? = LibraryCodec.encode(Library(preferences=Preferences(scanTipsSeen=3,autoCapture=false)))
        override fun writeLibrary(value: String) { saved=value }
        override fun newId() = "fixture"
        override fun now() = 0L
        override suspend fun readImage(path: String, edits: PageEdits) = image
        override suspend fun detectDocumentCorners(path: String) = if (detected) super<ScannerPlatform>.detectDocumentCorners(path) else null
        override fun availableFlashModes() = modes
        override fun takePhoto(flash: FlashMode, result: (Result<String?>) -> Unit) { requestedFlash=flash; result(Result.success("fixture.image")) }
        override fun pickPhoto(result: (Result<String?>) -> Unit) = result(Result.success("fixture.image"))
        override fun export(document: ScanDocument, format: ExportFormat, quality: String, share: Boolean, result: (Result<Unit>) -> Unit) = error("Not used")
    }
}
