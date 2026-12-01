package scanner.android

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.test.core.app.ActivityScenario
import org.junit.Assert.*
import org.junit.Test
import scanner.model.*
import java.io.File
import java.util.UUID

class ExportLayoutTest {
    @Test fun exportsA4PortraitAndLandscapeWithoutStretchingAndUsesReadableNames() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity:MainActivity;scenario.onActivity { activity=it }
            val root=File(activity.noBackupFilesDir,"library").apply{mkdirs()}
            val sources=mutableListOf<File>();val folders=mutableListOf<File>()
            try {
                listOf(Triple(400,800,Color.RED),Triple(800,400,Color.BLUE)).forEach { (w,h,color) ->
                    val file=File(root,"test-${UUID.randomUUID()}.image");sources+=file
                    val bitmap=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888).apply{eraseColor(color)}
                    try{file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{bitmap.recycle()}
                }
                val doc=ScanDocument("doc","scan_2026-09-24_120000",0,sources.mapIndexed{i,f->ScanPage("$i",f.name)})
                val original=sources.map{it.readBytes()}
                val pdf=activity.prepareExport(doc,ExportFormat.PDF,"Standard").single();folders+=pdf.parentFile!!
                assertEquals("scan_2026-09-24_120000.pdf",pdf.name)
                PdfRenderer(ParcelFileDescriptor.open(pdf,ParcelFileDescriptor.MODE_READ_ONLY)).use { renderer ->
                    assertEquals(2,renderer.pageCount)
                    for(index in 0..1)renderer.openPage(index).use { page ->
                        assertEquals(if(index==0)595 else 842,page.width)
                        assertEquals(if(index==0)842 else 595,page.height)
                        val bitmap=Bitmap.createBitmap(page.width,page.height,Bitmap.Config.ARGB_8888)
                        try {
                            page.render(bitmap,null,null,PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                            val center=bitmap.getPixel(page.width/2,page.height/2)
                            assertTrue(if(index==0)Color.red(center)>230 else Color.blue(center)>230)
                            val margin=if(index==0)bitmap.getPixel(5,page.height/2) else bitmap.getPixel(page.width/2,5)
                            assertTrue(Color.red(margin)>245 && Color.green(margin)>245 && Color.blue(margin)>245)
                        }finally{bitmap.recycle()}
                    }
                }
                val jpegs=activity.prepareExport(doc,ExportFormat.JPEG,"Small");folders+=jpegs.first().parentFile!!
                assertEquals(listOf("scan_2026-09-24_120000_p1.jpg","scan_2026-09-24_120000_p2.jpg"),jpegs.map{it.name})
                sources.forEachIndexed{i,file->assertArrayEquals(original[i],file.readBytes())}
            } finally { sources.forEach{it.delete()};folders.forEach{it.deleteRecursively()} }
        }
    }
}
