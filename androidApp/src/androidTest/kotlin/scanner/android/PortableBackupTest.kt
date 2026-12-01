package scanner.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import scanner.model.*
import scanner.sync.PortableBackupEngine
import java.io.File
import java.util.UUID

/** Real Android ZIP creation/restore, with a synthetic private photo and no account. */
@RunWith(AndroidJUnit4::class)
class PortableBackupTest {
    @Test fun portableArchiveRestoresOnDeviceWithoutBroadStorageAccess(){
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            lateinit var activity:MainActivity;scenario.onActivity{activity=it}
            val source=File(File(activity.noBackupFilesDir,"library").apply{mkdirs()},"test-${UUID.randomUUID()}.image")
            val bitmap=Bitmap.createBitmap(400,600,Bitmap.Config.ARGB_8888).apply{eraseColor(Color.WHITE)}
            var path:String?=null;var restored:String?=null
            try{
                source.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}
                val platform=activity.drive
                val document=ScanDocument("test-doc","Test",1,listOf(ScanPage("test-page",source.name)))
                runBlocking {
                    val engine=PortableBackupEngine(platform)
                    path=engine.create(Library(listOf(document)),1)
                    assertTrue(platform.archiveSize(path!!) > 0)
                    var result:Library?=null
                    assertEquals(1,engine.restore(path!!,Library(),{result=it}))
                    restored=result!!.documents.single().pages.single().original
                    assertArrayEquals(source.readBytes(),platform.readOriginal(restored!!))
                    assertFalse(File(activity.getExternalFilesDir(null),restored!!).exists())
                }
            }finally{
                bitmap.recycle();source.delete()
                restored?.let{File(source.parentFile,it).delete()}
                path?.let{runBlocking{activity.drive.removeArchive(it)}}
            }
        }
    }
}
