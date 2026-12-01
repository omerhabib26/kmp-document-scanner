package scanner.android

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import scanner.model.PageEdits
import scanner.model.Point
import scanner.model.ScanFilter
import java.io.File
import java.util.UUID

/** Exercises Android bitmap processing on an actual emulator, without remote services or user photos. */
@RunWith(AndroidJUnit4::class)
class ImagePipelineTest {
    @Test fun cropRotateAndGrayscalePreservePrivateOriginal() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            val file = File(File(activity.noBackupFilesDir, "library").apply { mkdirs() }, "test-${UUID.randomUUID()}.image")
            val input = Bitmap.createBitmap(400, 300, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.rgb(200, 60, 20)) }
            try {
                file.outputStream().use { input.compress(Bitmap.CompressFormat.PNG, 100, it) }
                val originalBytes = file.readBytes()
                val edits = PageEdits(
                    corners = listOf(Point(.05f,.1f),Point(.45f,.1f),Point(.45f,.9f),Point(.05f,.9f)),
                    quarterTurns = 1,
                    filter = ScanFilter.Grayscale,
                )
                val bytes = runBlocking { activity.readImage(file.name, edits) }
                val result = BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                assertNotNull(result)
                assertEquals(240, result.width)
                assertEquals(160, result.height)
                val pixel = result.getPixel(result.width/2,result.height/2)
                assertTrue(kotlin.math.abs(Color.red(pixel)-Color.green(pixel))<=3)
                assertTrue(kotlin.math.abs(Color.green(pixel)-Color.blue(pixel))<=3)
                assertArrayEquals(originalBytes, file.readBytes())
                assertFalse(File(activity.getExternalFilesDir(null), file.name).exists())
                result.recycle()
            } finally { input.recycle(); file.delete() }
        }
    }
    @Test fun rejectsImagePathsOutsidePrivateLibrary() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity
            scenario.onActivity { activity = it }
            val error = runCatching { runBlocking { activity.readImage("../outside.jpg", PageEdits()) } }.exceptionOrNull()
            assertTrue(error is IllegalArgumentException)
        }
    }
}
