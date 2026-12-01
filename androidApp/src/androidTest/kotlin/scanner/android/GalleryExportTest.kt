package scanner.android

import android.graphics.*
import android.provider.MediaStore
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.*
import org.junit.Test
import scanner.model.*
import java.io.File
import java.util.UUID

class GalleryExportTest {
    @Test fun grayscaleExportReachesGalleryAndKeepsPrivateOriginal() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity: MainActivity; scenario.onActivity { activity=it }
            val root=File(activity.noBackupFilesDir,"library").apply { mkdirs() }
            val original=File(root,"test-${UUID.randomUUID()}.image")
            val bitmap=Bitmap.createBitmap(300,400,Bitmap.Config.ARGB_8888)
            Canvas(bitmap).apply { drawColor(Color.rgb(220,210,180)); drawRect(80f,100f,220f,115f,Paint().apply{color=Color.rgb(15,30,110)}) }
            original.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG,100,it) };bitmap.recycle()
            val bytes=original.readBytes();var folder:File?=null;var uris=emptyList<android.net.Uri>()
            try {
                val doc=ScanDocument("test","gallery-test-${UUID.randomUUID()}",0,listOf(ScanPage("p",original.name,PageEdits(filter=ScanFilter.Grayscale))))
                val files=activity.prepareExport(doc,ExportFormat.JPEG,"High");folder=files.first().parentFile
                val rendered=BitmapFactory.decodeFile(files.first().path)
                val paper=rendered.getPixel(40,50); val ink=rendered.getPixel(120,107)
                assertTrue("Paper should be white: $paper",Color.red(paper)>235); assertTrue("Ink should stay dark: $ink",Color.red(ink)<100)
                assertTrue(kotlin.math.abs(Color.red(ink)-Color.blue(ink))<3);rendered.recycle()
                uris=GalleryExport.save(activity,files)
                assertEquals(1,uris.size)
                activity.contentResolver.query(uris.single(),arrayOf(MediaStore.Images.Media.MIME_TYPE,MediaStore.Images.Media.IS_PENDING,MediaStore.Images.Media.RELATIVE_PATH),null,null,null)!!.use {
                    assertTrue(it.moveToFirst());assertEquals("image/jpeg",it.getString(0));assertEquals(0,it.getInt(1));assertEquals("Pictures/Scanner/",it.getString(2))
                }
                activity.contentResolver.openInputStream(uris.single())!!.use { assertNotNull(BitmapFactory.decodeStream(it)) }
                assertArrayEquals(bytes,original.readBytes())
            } finally { uris.forEach { activity.contentResolver.delete(it,null,null) };original.delete();folder?.deleteRecursively() }
        }
    }
}
