package scanner.android

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import java.io.File
import java.util.UUID

/** Only explicit JPEG export writes public images. Roll back this batch if any write fails. */
internal object GalleryExport {
    fun save(context: Context, files: List<File>): List<Uri> {
        require(files.isNotEmpty())
        val resolver = context.contentResolver
        val written = mutableListOf<Uri>()
        val legacyFiles = mutableListOf<File>()
        try {
            files.forEach { file ->
                val values = ContentValues().apply {
                    put(MediaStore.Images.Media.DISPLAY_NAME,file.name)
                    put(MediaStore.Images.Media.MIME_TYPE,"image/jpeg")
                    if(Build.VERSION.SDK_INT >= 29) {
                        put(MediaStore.Images.Media.RELATIVE_PATH,"Pictures/Scanner")
                        put(MediaStore.Images.Media.IS_PENDING,1)
                    } else {
                        @Suppress("DEPRECATION") val folder = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES),"Scanner").apply { mkdirs() }
                        val target=File(folder,"${file.nameWithoutExtension}_${UUID.randomUUID()}.jpg")
                        legacyFiles.add(target)
                        @Suppress("DEPRECATION") put(MediaStore.Images.Media.DATA,target.absolutePath)
                    }
                }
                val uri=resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI,values) ?: error("Could not create a Gallery image.")
                written.add(uri)
                resolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) } } ?: error("Could not save the image.")
            }
            if(Build.VERSION.SDK_INT >= 29) written.forEach { resolver.update(it,ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING,0) },null,null) }
            return written
        } catch(failure: Throwable) {
            written.forEach { runCatching { resolver.delete(it,null,null) } }
            legacyFiles.forEach { it.delete() }
            throw failure
        }
    }
}
