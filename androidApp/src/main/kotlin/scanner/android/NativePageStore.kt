package scanner.android

import android.content.ContentResolver
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.AtomicFile
import java.io.File

/** No metadata is exposed until the entire ordered batch has been copied and validated. */
internal class NativePageStore(private val resolver: ContentResolver, private val root: File, private val newName: () -> String) {
    fun copy(sources: List<Uri>): List<String> {
        require(sources.isNotEmpty()) { "The scanner returned no pages." }
        val written = mutableListOf<AtomicFile>()
        try {
            return sources.map { source ->
                val name = newName()
                require(File(name).name == name && name.isNotBlank())
                val target = AtomicFile(File(root, name))
                check(!target.baseFile.exists()) { "A scanned page already exists." }
                written += target
                val stream = target.startWrite()
                try {
                    resolver.openInputStream(source)?.use { it.copyTo(stream) } ?: error("Could not read a scanned page.")
                    target.finishWrite(stream)
                } catch (failure: Throwable) { target.failWrite(stream); throw failure }
                val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                BitmapFactory.decodeFile(target.baseFile.path, bounds)
                require(bounds.outWidth > 0 && bounds.outHeight > 0) { "The scanner returned an unreadable page." }
                name
            }
        } catch (failure: Throwable) {
            written.forEach { it.delete() }
            throw failure
        }
    }
}
