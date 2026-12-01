package scanner.android

import android.graphics.*
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import scanner.model.PageEdits
import scanner.model.ScanFilter
import java.io.File
import java.util.UUID
import kotlin.math.abs

@RunWith(AndroidJUnit4::class)
class DocumentScannerTest {
    private val quad = listOf(android.graphics.Point(95,65),android.graphics.Point(535,105),android.graphics.Point(495,735),android.graphics.Point(55,675))
    private fun page(shadow: Boolean, lowContrast: Boolean = false): Bitmap {
        val bitmap=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        canvas.drawColor(if(lowContrast)Color.rgb(175,175,175) else Color.rgb(65,72,77))
        val shape=Path().apply { moveTo(quad[0].x.toFloat(),quad[0].y.toFloat());quad.drop(1).forEach { lineTo(it.x.toFloat(),it.y.toFloat()) };close() }
        val paint=Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color=if(lowContrast)Color.rgb(205,205,205) else Color.rgb(242,239,229)
            if(shadow) shader=LinearGradient(70f,0f,520f,0f,Color.rgb(105,108,102),Color.rgb(245,243,233),Shader.TileMode.CLAMP)
        }
        canvas.drawPath(shape,paint)
        canvas.save();canvas.clipPath(shape)
        paint.shader=null;paint.color=Color.rgb(30,31,32);paint.textSize=16f
        for(y in 180..600 step 35)canvas.drawText("Invoice 123   Document scanning",125f,y.toFloat(),paint)
        canvas.restore()
        return bitmap
    }
    private fun checkCorners(bitmap: Bitmap) {
        try {
            val found=DocumentScanner.corners(bitmap)
            assertNotNull("Document should be detected",found)
            found!!.forEachIndexed { i,p ->
                assertTrue("Corner $i x: ${p.x}",abs(p.x-quad[i].x/599f)<.035f)
                assertTrue("Corner $i y: ${p.y}",abs(p.y-quad[i].y/799f)<.035f)
            }
        } finally { bitmap.recycle() }
    }
    @Test fun detectsPerspectivePageWithUnevenLightingAndText() = checkCorners(page(shadow=true))
    @Test fun detectsLowContrastPage() = checkCorners(page(shadow=false,lowContrast=true))
    @Test fun rejectsBlankFramesAndRoundObjects() {
        val bitmap=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888)
        try {
            bitmap.eraseColor(Color.WHITE);assertNull(DocumentScanner.corners(bitmap))
            bitmap.eraseColor(Color.DKGRAY)
            Canvas(bitmap).drawCircle(300f,400f,230f,Paint().apply{color=Color.WHITE})
            assertNull(DocumentScanner.corners(bitmap))
        } finally { bitmap.recycle() }
    }
    @Test fun cleansShadowedPaperAndPreservesDarkText() {
        val bitmap=Bitmap.createBitmap(600,800,Bitmap.Config.ARGB_8888)
        val canvas=Canvas(bitmap)
        canvas.drawPaint(Paint().apply { shader=LinearGradient(0f,0f,600f,0f,Color.rgb(115,115,115),Color.rgb(235,235,235),Shader.TileMode.CLAMP) })
        canvas.drawRect(80f,390f,500f,395f,Paint().apply{color=Color.rgb(20,20,20)})
        val before=bitmap.getPixel(100,200)
        val result=DocumentScanner.clean(bitmap)
        try {
            assertTrue(Color.red(result.getPixel(100,200))>230)
            assertTrue(Color.red(result.getPixel(480,200))>230)
            assertTrue(Color.red(result.getPixel(200,392))<80)
            assertEquals(before,bitmap.getPixel(100,200))
        } finally { result.recycle();bitmap.recycle() }
    }
    @Test fun detectedCropProducesStraightenedPrivateScanWithoutChangingOriginal() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity:MainActivity;scenario.onActivity { activity=it }
            val file=File(File(activity.noBackupFilesDir,"library"),"test-${UUID.randomUUID()}.image")
            val input=page(shadow=true)
            try {
                file.outputStream().use { input.compress(Bitmap.CompressFormat.PNG,100,it) }
                val original=file.readBytes()
                runBlocking {
                    val corners=activity.detectDocumentCorners(file.name)
                    assertNotNull(corners)
                    val bytes=activity.readImage(file.name,PageEdits(corners=corners!!,filter=ScanFilter.Auto))
                    val scan=BitmapFactory.decodeByteArray(bytes,0,bytes.size)
                    try {
                        assertTrue(scan.width in 420..470);assertTrue(scan.height in 590..650)
                        assertTrue(Color.red(scan.getPixel(scan.width/2,scan.height/12))>220)
                    } finally { scan.recycle() }
                }
                assertArrayEquals(original,file.readBytes())
            } finally { file.delete();input.recycle() }
        }
    }
}
