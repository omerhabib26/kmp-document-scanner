package scanner.android

import android.graphics.Bitmap
import android.graphics.Color
import android.net.Uri
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import java.io.File
import java.util.UUID

class NativePageStoreTest {
    @Test fun copiesInOrderAndRollsBackEveryNewPageOnFailure() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val source=File(context.cacheDir,"source-${UUID.randomUUID()}").apply{mkdirs()}
        val root=File(context.noBackupFilesDir,"batch-${UUID.randomUUID()}").apply{mkdirs()}
        try {
            val inputs=listOf(Color.RED,Color.BLUE).mapIndexed { index,color ->
                File(source,"$index.png").also { file ->
                    val bitmap=Bitmap.createBitmap(20,30,Bitmap.Config.ARGB_8888).apply{eraseColor(color)}
                    try{file.outputStream().use{bitmap.compress(Bitmap.CompressFormat.PNG,100,it)}}finally{bitmap.recycle()}
                }
            }
            var id=0
            val store=NativePageStore(context.contentResolver,root){"page-${id++}.image"}
            val paths=store.copy(inputs.map(Uri::fromFile))
            assertEquals(listOf("page-0.image","page-1.image"),paths)
            paths.forEachIndexed{index,path->assertArrayEquals(inputs[index].readBytes(),File(root,path).readBytes())}
            val existing=root.list()!!.toSet()
            val broken=File(source,"broken.jpg").apply{writeText("invalid image")}
            assertTrue(runCatching{store.copy(listOf(Uri.fromFile(inputs[0]),Uri.fromFile(broken)))}.isFailure)
            assertEquals(existing,root.list()!!.toSet())
            assertTrue(runCatching{store.copy(emptyList())}.isFailure)
        } finally { source.deleteRecursively();root.deleteRecursively() }
    }
}
