package scanner.android

import android.content.ClipData
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.os.Bundle
import android.util.AtomicFile
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.exifinterface.media.ExifInterface
import kotlinx.coroutines.*
import scanner.ScannerApp
import scanner.model.*
import scanner.model.Point
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import kotlin.math.*

class MainActivity : ComponentActivity(), ScannerPlatform {
    private val driveAccess = AndroidDrive(this)
    override val drive: scanner.sync.DrivePlatform get() = driveAccess
    private val jobs = MainScope()
    private var photoResult: ((Result<String?>) -> Unit)? = null
    private var exportResult: ((Result<Unit>) -> Unit)? = null
    private val embeddedCamera by lazy { ScannerCamera(this) }
    private var pendingFiles = emptyList<File>()
    private val privateRoot by lazy { File(noBackupFilesDir, "library").apply { mkdirs() } }
    private val index by lazy { AtomicFile(File(privateRoot, "library.json")) }
    private val gallery = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri == null) completePhoto(Result.success(null)) else importImage(uri)
    }
    private val imageFiles = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null) completePhoto(Result.success(null)) else importImage(uri)
    }
    private val savePdf = registerForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri ->
        val file = pendingFiles.firstOrNull()
        if (uri == null || file == null) completeExport(Result.failure(IllegalStateException("Export cancelled. Your original is still saved privately.")))
        else jobs.launch { completeExport(runCatching { withContext(Dispatchers.IO) { contentResolver.openOutputStream(uri)?.use { output -> file.inputStream().use { it.copyTo(output) }; Unit } ?: error("Unable to write to this location") } }) }
    }
    private val galleryPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if(granted) saveToGallery() else completeExport(Result.failure(IllegalStateException("Gallery access was denied. You can still share the images or save a PDF to Files.")))
    }
    private fun saveToGallery() {
        jobs.launch { completeExport(runCatching { withContext(Dispatchers.IO) { GalleryExport.save(this@MainActivity,pendingFiles); Unit } }) }
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // Transient exports are not part of the library and never go in public storage automatically.
        File(cacheDir, "exports").listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 86_400_000 }?.forEach { it.deleteRecursively() }
        setContent { ScannerApp(this) { modifier, status -> embeddedCamera.Preview(modifier, status) } }
    }
    companion object {
        /** Instrumented tests of the embedded camera set this so Play services' scanner does not open. */
        @Volatile var embeddedCameraOnly = false
    }
    override fun onDestroy() { jobs.cancel(); super.onDestroy() }
    override fun readLibrary(): String? = if (index.baseFile.exists() || File(index.baseFile.path + ".bak").exists()) index.openRead().bufferedReader().use { it.readText() } else null
    override fun writeLibrary(value: String) {
        val stream = index.startWrite()
        try { stream.write(value.toByteArray()); index.finishWrite(stream) } catch (error: Throwable) { index.failWrite(stream); throw error }
    }
    override fun newId(): String = UUID.randomUUID().toString()
    override fun now(): Long = System.currentTimeMillis()
    override fun observeCameraFrames(observer: ((List<Point>?) -> Unit)?) { embeddedCamera.frameObserver = observer }
    override fun availableFlashModes() = embeddedCamera.flashModes
    override fun takePhoto(flash: FlashMode, result: (Result<String?>) -> Unit) {
        embeddedCamera.capture(File(privateRoot, "${newId()}.image"), flash, result)
    }

    override fun pickPhoto(result: (Result<String?>) -> Unit) {
        photoResult = result
        runCatching { gallery.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }.onFailure { completePhoto(Result.failure(it)) }
    }
    override fun pickImageFile(result: (Result<String?>) -> Unit) {
        photoResult = result
        runCatching { imageFiles.launch(arrayOf("image/*")) }.onFailure { completePhoto(Result.failure(it)) }
    }
    private fun completePhoto(result: Result<String?>) { photoResult?.invoke(result); photoResult = null }
    private fun completeExport(result: Result<Unit>) { exportResult?.invoke(result); exportResult = null; pendingFiles = emptyList() }
    private fun importImage(uri: Uri) {
        jobs.launch {
            val result = runCatching { withContext(Dispatchers.IO) {
                val file = File(privateRoot, "${newId()}.image")
                try {
                    contentResolver.openInputStream(uri)?.use { input -> file.outputStream().use { output -> input.copyTo(output) } } ?: error("Could not read the selected image")
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, bounds)
                    require(bounds.outWidth > 0 && bounds.outHeight > 0) { "Unsupported image format" }
                    file.name
                } catch (error: Throwable) { file.delete(); throw error }
            } }
            completePhoto(result)
        }
    }
    private fun original(path: String, maxSide: Int): Bitmap {
        require(File(path).name == path) { "Invalid image path" }
        val file = File(privateRoot, path)
        val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }; BitmapFactory.decodeFile(file.path, options)
        var sample=1;while(max(options.outWidth,options.outHeight)/sample > maxSide*2)sample*=2
        val bitmap = requireNotNull(BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize=sample })) { "Could not decode image" }
        val matrix = Matrix()
        val exif = ExifInterface(file)
        when(exif.getAttributeInt(ExifInterface.TAG_ORIENTATION,ExifInterface.ORIENTATION_NORMAL)) {
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f,1f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.setScale(1f,-1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> { matrix.setRotate(90f);matrix.postScale(-1f,1f) }
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
            ExifInterface.ORIENTATION_TRANSVERSE -> { matrix.setRotate(-90f);matrix.postScale(-1f,1f) }
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(270f)
        }
        val oriented=if(matrix.isIdentity)bitmap else Bitmap.createBitmap(bitmap,0,0,bitmap.width,bitmap.height,matrix,true).also { if(it!==bitmap)bitmap.recycle() }
        val scale=min(1f,maxSide.toFloat()/max(oriented.width,oriented.height))
        return if(scale==1f)oriented else Bitmap.createScaledBitmap(oriented,max(1,(oriented.width*scale).toInt()),max(1,(oriented.height*scale).toInt()),true).also{if(it!==oriented)oriented.recycle()}
    }
    private fun render(path: String, edits: PageEdits, maxSide: Int): Bitmap {
        require(validCorners(edits.corners)) { "Invalid page corners" }
        val source=original(path,maxSide)
        val p=edits.corners.map{Point(it.x*source.width,it.y*source.height)}
        fun distance(a:Point,b:Point)=hypot(a.x-b.x,a.y-b.y)
        val w=max(1,max(distance(p[0],p[1]),distance(p[3],p[2])).roundToInt())
        val h=max(1,max(distance(p[0],p[3]),distance(p[1],p[2])).roundToInt())
        val matrix=Matrix();check(matrix.setPolyToPoly(p.flatMap{listOf(it.x,it.y)}.toFloatArray(),0,floatArrayOf(0f,0f,w.toFloat(),0f,w.toFloat(),h.toFloat(),0f,h.toFloat()),0,4))
        var output=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        Canvas(output).apply { drawColor(Color.WHITE); drawBitmap(source,matrix,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)) }
        source.recycle()
        if (edits.filter == ScanFilter.Auto || edits.filter == ScanFilter.Grayscale) output = DocumentScanner.clean(output).also { output.recycle() }
        val saturation=ColorMatrix().apply{setSaturation(when(edits.filter){ScanFilter.Grayscale,ScanFilter.BlackWhite->0f;ScanFilter.Colour->1.15f;else->1f})}
        val contrast=edits.contrast*(if(edits.filter==ScanFilter.BlackWhite)3.5f else if(edits.filter==ScanFilter.Grayscale)1.15f else if(edits.filter==ScanFilter.Colour)1.1f else 1f)
        val offset=(1f-contrast)*128f+edits.brightness*255f
        val adjustments=ColorMatrix(floatArrayOf(contrast,0f,0f,0f,offset,0f,contrast,0f,0f,offset,0f,0f,contrast,0f,offset,0f,0f,0f,1f,0f)).apply{postConcat(saturation)}
        val adjusted=Bitmap.createBitmap(w,h,Bitmap.Config.ARGB_8888)
        Canvas(adjusted).drawBitmap(output,0f,0f,Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG).apply{colorFilter=ColorMatrixColorFilter(adjustments)})
        output.recycle(); output=adjusted
        if(edits.quarterTurns%4==0)return output
        return Bitmap.createBitmap(output,0,0,w,h,Matrix().apply{setRotate(edits.quarterTurns*90f)},true).also{if(it!==output)output.recycle()}
    }
    override suspend fun detectDocumentCorners(path: String): List<Point>? = withContext(Dispatchers.Default) {
        val bitmap = original(path, 1000)
        try { DocumentScanner.corners(bitmap) } finally { bitmap.recycle() }
    }
    override suspend fun readImage(path:String,edits:PageEdits):ByteArray=withContext(Dispatchers.IO){
        val bitmap=render(path,edits,1200)
        try{ByteArrayOutputStream().use{bitmap.compress(Bitmap.CompressFormat.JPEG,85,it);it.toByteArray()}}finally{bitmap.recycle()}
    }
    /** Build private temporary exports before opening a destination or share sheet. */
    internal fun prepareExport(document: ScanDocument, format: ExportFormat, quality: String): List<File> {
        require(document.pages.isNotEmpty()) { "There are no pages to export." }
        val directory = File(File(cacheDir, "exports"), newId()).apply { check(mkdirs()) }
        val name = safeExportName(document.name)
        val resolution = when (quality) { "Small" -> 1200; "High" -> 3200; else -> 2000 }
        val jpegQuality = when (quality) { "Small" -> 65; "High" -> 95; else -> 85 }
        try {
            if (format == ExportFormat.PDF) {
                val file = File(directory, "$name.pdf")
                val pdf = PdfDocument()
                try {
                    document.pages.forEachIndexed { index, page ->
                        val bitmap = render(page.original, page.edits, resolution)
                        try {
                            val fit = fitOnA4(bitmap.width.toFloat(), bitmap.height.toFloat(), 595f, 842f)
                            val sheet = pdf.startPage(PdfDocument.PageInfo.Builder(fit.pageWidth.toInt(), fit.pageHeight.toInt(), index+1).create())
                            sheet.canvas.drawColor(Color.WHITE)
                            sheet.canvas.drawBitmap(bitmap, null, RectF(fit.left,fit.top,fit.left+fit.width,fit.top+fit.height), Paint(Paint.FILTER_BITMAP_FLAG))
                            pdf.finishPage(sheet)
                        } finally { bitmap.recycle() }
                    }
                    file.outputStream().use { pdf.writeTo(it) }
                } finally { pdf.close() }
                return listOf(file)
            }
            return document.pages.mapIndexed { index, page ->
                val file = File(directory, "${name}_p${index+1}.jpg")
                val bitmap = render(page.original,page.edits,resolution)
                try { file.outputStream().use { check(bitmap.compress(Bitmap.CompressFormat.JPEG,jpegQuality,it)) } }
                finally { bitmap.recycle() }
                file
            }
        } catch (failure: Throwable) { directory.deleteRecursively(); throw failure }
    }
    override fun export(document:ScanDocument,format:ExportFormat,quality:String,share:Boolean,result:(Result<Unit>)->Unit) {
        if (exportResult != null) { result(Result.failure(IllegalStateException("An export is already open."))); return }
        exportResult=result
        jobs.launch {
            runCatching { withContext(Dispatchers.IO) { prepareExport(document,format,quality) } }.onSuccess { files ->
                pendingFiles=files
                runCatching {
                    if(share){
                        val uris=ArrayList(files.map{FileProvider.getUriForFile(this@MainActivity,"$packageName.files",it)})
                        val intent=Intent(if(uris.size==1)Intent.ACTION_SEND else Intent.ACTION_SEND_MULTIPLE).apply{
                            type=if(format==ExportFormat.PDF)"application/pdf" else "image/jpeg"
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if(uris.size==1)putExtra(Intent.EXTRA_STREAM,uris.first()) else putParcelableArrayListExtra(Intent.EXTRA_STREAM,uris)
                            clipData=ClipData.newRawUri("Scanned document",uris.first()).apply{uris.drop(1).forEach{addItem(ClipData.Item(it))}}
                        }
                        startActivity(Intent.createChooser(intent,"Share document"));completeExport(Result.success(Unit))
                    }else if(format==ExportFormat.PDF)savePdf.launch(files.first().name) else {
                        if(android.os.Build.VERSION.SDK_INT < 29 && androidx.core.content.ContextCompat.checkSelfPermission(this@MainActivity,android.Manifest.permission.WRITE_EXTERNAL_STORAGE) != android.content.pm.PackageManager.PERMISSION_GRANTED)
                            galleryPermission.launch(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        else saveToGallery()
                    }
                }.onFailure{completeExport(Result.failure(it))}
            }.onFailure{completeExport(Result.failure(it))}
        }
    }
}
