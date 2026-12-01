package scanner

import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import androidx.compose.ui.unit.dp
import scanner.model.*
import java.io.File
import java.util.UUID
import java.awt.FileDialog
import java.awt.Frame
import java.awt.EventQueue
import java.nio.file.Files
import java.nio.file.StandardCopyOption

/** Local UI review harness. Mobile native processing is exercised by the Android/iOS hosts. */
fun main() = application {
    val platform = androidx.compose.runtime.remember { DesktopPreviewPlatform() }
    Window(onCloseRequest = ::exitApplication, title = "Scanner · UI development preview", state = rememberWindowState(width = 420.dp, height = 880.dp)) { ScannerApp(platform) }
}
private class DesktopPreviewPlatform : ScannerPlatform {
    private val root = File("build/preview-library").apply { mkdirs() }
    override fun readLibrary() = File(root,"library.json").takeIf { it.exists() }?.readText()
    override fun writeLibrary(value:String) {
        val temp=File(root,"library.json.tmp");temp.writeText(value)
        Files.move(temp.toPath(),File(root,"library.json").toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE)
    }
    override fun newId()=UUID.randomUUID().toString()
    override fun now()=System.currentTimeMillis()
    override suspend fun readImage(path:String,edits:PageEdits):ByteArray { require(File(path).name==path);return File(root,path).readBytes() }
    override fun takePhoto(flash:FlashMode,result:(Result<String?>)->Unit) { result(Result.failure(IllegalStateException("Camera capture runs on Android/iOS. Use the gallery button to review the desktop UI."))) }
    override fun pickPhoto(result:(Result<String?>)->Unit) {
        EventQueue.invokeLater {
            val dialog=FileDialog(null as Frame?,"Select an image",FileDialog.LOAD);dialog.isVisible=true
            val name=dialog.file
            if(name==null)result(Result.success(null)) else result(runCatching { val target=File(root,"${newId()}.image");File(dialog.directory,name).copyTo(target);target.name })
            dialog.dispose()
        }
    }
    override fun export(document:ScanDocument,format:ExportFormat,quality:String,share:Boolean,result:(Result<Unit>)->Unit) { result(Result.failure(IllegalStateException("Use an Android or iOS build to test native export. This desktop target is a UI review harness."))) }
}
