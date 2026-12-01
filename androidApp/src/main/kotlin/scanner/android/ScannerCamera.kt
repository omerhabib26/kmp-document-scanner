package scanner.android

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Matrix
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.UseCaseGroup
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnLayout
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import java.io.File
import scanner.model.FlashMode

/** The capture screen owns the camera binding; navigating away releases only its use cases. */
internal class ScannerCamera(private val activity: ComponentActivity) {
    private var imageCapture: ImageCapture? = null
    private var previewView: PreviewView? = null
    @Volatile var frameObserver: ((List<scanner.model.Point>?) -> Unit)? = null
    private var takingPhoto = false
    var flashModes: List<FlashMode> = listOf(FlashMode.Off)
        private set

    @Composable
    fun Preview(modifier: Modifier, onStatus: (String?) -> Unit) {
        val status by rememberUpdatedState(onStatus)
        var allowed by remember { mutableStateOf(hasPermission()) }
        val request = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            allowed = granted
            if (!granted) status("Camera access is off. Enable it in device Settings, or choose a gallery photo below.")
        }
        LaunchedEffect(Unit) { if (!allowed) request.launch(Manifest.permission.CAMERA) }
        DisposableEffect(Unit) {
            val observer = LifecycleEventObserver { _, event ->
                if (event == Lifecycle.Event.ON_RESUME) allowed = hasPermission()
            }
            activity.lifecycle.addObserver(observer)
            onDispose { activity.lifecycle.removeObserver(observer) }
        }
        if (allowed) {
            val view = remember { PreviewView(activity).apply {
                implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                scaleType = PreviewView.ScaleType.FILL_CENTER
            } }
            AndroidView(factory = { view }, modifier = modifier)
            DisposableEffect(view) {
                var disposed = false
                var provider: ProcessCameraProvider? = null
                val preview = Preview.Builder().build()
                val capture = ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MAXIMIZE_QUALITY).build()
                val executor = java.util.concurrent.Executors.newSingleThreadExecutor()
                val analysis = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build()
                var lastAnalysis = 0L
                analysis.setAnalyzer(executor) { frame ->
                    try {
                        val observer = frameObserver
                        val now = android.os.SystemClock.elapsedRealtime()
                        if(observer != null && now-lastAnalysis >= 300) {
                            lastAnalysis = now
                            val crop = frame.cropRect
                            val step = maxOf(1, maxOf(crop.width(),crop.height()) / 640)
                            val width = maxOf(1,crop.width()/step); val height = maxOf(1,crop.height()/step)
                            val plane = frame.planes[0]; val buffer = plane.buffer
                            val pixels = IntArray(width*height) { index ->
                                val y = crop.top + (index/width)*step; val x = crop.left + (index%width)*step
                                val level = buffer.get(y*plane.rowStride+x*plane.pixelStride).toInt() and 255
                                Color.rgb(level,level,level)
                            }
                            val bitmap = Bitmap.createBitmap(pixels,width,height,Bitmap.Config.ARGB_8888)
                            val rotation = Matrix().apply { postRotate(frame.imageInfo.rotationDegrees.toFloat()) }
                            val rotated = Bitmap.createBitmap(bitmap,0,0,width,height,rotation,true)
                            val corners = try { DocumentScanner.corners(rotated) } finally { if(rotated!==bitmap)rotated.recycle();bitmap.recycle() }
                            ContextCompat.getMainExecutor(activity).execute { if(frameObserver === observer) observer(corners) }
                        }
                    } catch (_: Exception) {
                        val observer=frameObserver
                        ContextCompat.getMainExecutor(activity).execute { if(frameObserver === observer) observer?.invoke(null) }
                    } finally { frame.close() }
                }
                status("Starting camera…")
                val future = ProcessCameraProvider.getInstance(activity)
                future.addListener({
                    if (!disposed) runCatching {
                        val cameraProvider = future.get(); provider = cameraProvider
                        val selector = when {
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) -> CameraSelector.DEFAULT_BACK_CAMERA
                            cameraProvider.hasCamera(CameraSelector.DEFAULT_FRONT_CAMERA) -> CameraSelector.DEFAULT_FRONT_CAMERA
                            else -> error("No camera is available. Choose a gallery photo below.")
                        }
                        preview.setSurfaceProvider(view.surfaceProvider)
                        view.doOnLayout {
                            if (disposed) return@doOnLayout
                            runCatching {
                                val viewport = view.viewPort ?: error("Camera view is not ready.")
                                val group = UseCaseGroup.Builder().setViewPort(viewport)
                                    .addUseCase(preview).addUseCase(capture).addUseCase(analysis).build()
                                val camera = cameraProvider.bindToLifecycle(activity, selector, group)
                        flashModes = if (camera.cameraInfo.hasFlashUnit()) FlashMode.entries else listOf(FlashMode.Off)
                        imageCapture = capture; previewView = view
                        status(null)
                            }.onFailure { status(it.message ?: "Camera unavailable.") }
                        }
                    }.onFailure { status(it.message ?: "Camera unavailable. Choose a gallery photo below.") }
                }, ContextCompat.getMainExecutor(activity))
                onDispose {
                    disposed = true
                    if (imageCapture === capture) { imageCapture = null; previewView = null; flashModes = listOf(FlashMode.Off) }
                    analysis.clearAnalyzer(); provider?.unbind(preview, capture, analysis); executor.shutdown()
                }
            }
        }
    }
    private fun hasPermission() = ContextCompat.checkSelfPermission(activity, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
    fun capture(file: File, flash: FlashMode, result: (Result<String?>) -> Unit) {
        val capture = imageCapture
        if (capture == null || takingPhoto) { result(Result.failure(IllegalStateException("Wait for the camera to become ready."))); return }
        takingPhoto = true
        capture.flashMode = when (flash.takeIf { it in flashModes } ?: FlashMode.Off) {
            FlashMode.Off -> ImageCapture.FLASH_MODE_OFF
            FlashMode.On -> ImageCapture.FLASH_MODE_ON
            FlashMode.Auto -> ImageCapture.FLASH_MODE_AUTO
        }
        capture.targetRotation = previewView?.display?.rotation ?: android.view.Surface.ROTATION_0
        try {
            capture.takePicture(ImageCapture.OutputFileOptions.Builder(file).build(), ContextCompat.getMainExecutor(activity), object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(output: ImageCapture.OutputFileResults) { takingPhoto = false; result(Result.success(file.name)) }
                override fun onError(error: ImageCaptureException) { takingPhoto = false; file.delete(); result(Result.failure(error)) }
            })
        } catch (error: Exception) { takingPhoto = false; file.delete(); result(Result.failure(error)) }
    }
}
