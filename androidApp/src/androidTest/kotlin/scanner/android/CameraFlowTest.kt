package scanner.android

import android.Manifest
import android.graphics.BitmapFactory
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.rule.GrantPermissionRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Camera → private original → crop UI, without adding anything to the user's document library. */
@RunWith(AndroidJUnit4::class)
class CameraFlowTest {
    @get:Rule(order = 0) val permission = GrantPermissionRule.grant(Manifest.permission.CAMERA)
    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    @Test fun capturesPrivatelyAndReleasesCameraForRetake() {
        MainActivity.embeddedCameraOnly = true
        val root = File(compose.activity.noBackupFilesDir, "library")
        val originalLibrary=compose.activity.readLibrary()
        val originals = root.listFiles()?.map { it.name }?.toSet().orEmpty()
        try {
            compose.waitUntil(20_000) {
                compose.onAllNodes((hasText("Scan document") or hasText("Scan your first document")) and hasClickAction() and isEnabled()).fetchSemanticsNodes().isNotEmpty()
            }
            compose.onAllNodes((hasText("Scan document") or hasText("Scan your first document")) and hasClickAction()).onFirst().performClick()
            if(compose.onAllNodesWithText("Got it").fetchSemanticsNodes().isNotEmpty()) compose.onNodeWithText("Got it").performClick()
            compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Capture photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            val viewport = compose.onNodeWithTag("camera-viewport").fetchSemanticsNode().boundsInRoot
            compose.onNodeWithContentDescription("Capture photo").performClick()
            compose.waitUntil(30_000) { compose.onAllNodes(hasText("Done (1)") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
            val captured = root.listFiles().orEmpty().filter { it.name !in originals && it.extension == "image" }
            assertEquals(1, captured.size)
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(captured.single().path, bounds)
            assertTrue(bounds.outWidth > 0 && bounds.outHeight > 0)
            val exif = androidx.exifinterface.media.ExifInterface(captured.single())
            val rotated = exif.rotationDegrees % 180 != 0
            val width = if(rotated) bounds.outHeight else bounds.outWidth
            val height = if(rotated) bounds.outWidth else bounds.outHeight
            assertEquals("Captured framing must match the visible viewport", viewport.width / viewport.height, width.toFloat() / height, .025f)
            assertFalse(File(compose.activity.getExternalFilesDir(null), captured.single().name).exists())
            compose.onNodeWithText("Done (1)").performClick()
            compose.onNodeWithText("Scan preview").assertIsDisplayed()
            compose.onNodeWithContentDescription("Add page").performClick()
            if(compose.onAllNodesWithText("Got it").fetchSemanticsNodes().isNotEmpty())compose.onNodeWithText("Got it").performClick()
            compose.waitUntil(20_000) { compose.onAllNodes(hasContentDescription("Capture photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty() }
        } finally {
            compose.activity.writeLibrary(originalLibrary ?: scanner.model.LibraryCodec.encode(scanner.model.Library()))
            // Remove only original files produced by this test. No library metadata is edited.
            root.listFiles()?.filter { it.name !in originals && it.extension == "image" }?.forEach { it.delete() }
        }
    }
}
