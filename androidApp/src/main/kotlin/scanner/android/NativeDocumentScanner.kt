package scanner.android

import android.app.Activity
import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import androidx.activity.ComponentActivity
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailability
import com.google.android.gms.common.api.OptionalModuleApi
import com.google.android.gms.common.moduleinstall.ModuleInstall
import com.google.android.gms.common.moduleinstall.ModuleInstallRequest
import com.google.mlkit.vision.documentscanner.GmsDocumentScanner
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import scanner.model.NativeScanOutcome
import java.io.File

/**
 * ML Kit Document Scanner: live edge outline, auto capture, crop, deskew and filters, all in the
 * Google Play services UI. The scanner module is delivered by Play services, not bundled in the APK;
 * [prefetch] asks for it ahead of time on an unmetered network so later scans work fully offline.
 *
 * Must be constructed while the activity is being created, because it registers an activity result.
 */
internal class NativeDocumentScanner(
    private val activity: ComponentActivity,
    private val scope: CoroutineScope,
    private val privateRoot: () -> File,
    private val newName: () -> String,
) {
    private var pending: ((Result<NativeScanOutcome>) -> Unit)? = null
    private var processingStarted: (() -> Unit)? = null
    private var processing = false

    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { activityResult ->
        if (pending == null || processing) return@registerForActivityResult
        if (activityResult.resultCode == Activity.RESULT_CANCELED) {
            complete(Result.success(NativeScanOutcome.Cancelled))
            return@registerForActivityResult
        }
        if (activityResult.resultCode != Activity.RESULT_OK) {
            complete(Result.failure(IllegalStateException("The scanner did not finish successfully.")))
            return@registerForActivityResult
        }
        processing = true
        processingStarted?.invoke()
        scope.launch {
            var copied = emptyList<String>()
            try {
                val paths = withContext(Dispatchers.IO) {
                    val scan = activityResult.data?.let { GmsDocumentScanningResult.fromActivityResultIntent(it) }
                    NativePageStore(activity.contentResolver, privateRoot(), newName)
                        .copy(scan?.pages.orEmpty().map { it.imageUri }).also { copied = it }
                }
                complete(Result.success(NativeScanOutcome.Pages(paths)))
            } catch (cancelled: CancellationException) {
                withContext(NonCancellable + Dispatchers.IO) { copied.forEach { File(privateRoot(), it).delete() } }
                complete(Result.success(NativeScanOutcome.Cancelled))
                throw cancelled
            } catch (failure: Exception) { complete(Result.failure(failure)) }
        }
    }

    private val options: GmsDocumentScannerOptions = GmsDocumentScannerOptions.Builder()
        .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
        .setGalleryImportAllowed(false) // Gallery has its own entry on the capture screen.
        .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG) // PDF export stays ours.
        .build()

    private fun client(): GmsDocumentScanner = GmsDocumentScanning.getClient(options)

    fun available(): Boolean =
        GoogleApiAvailability.getInstance().isGooglePlayServicesAvailable(activity) == ConnectionResult.SUCCESS

    fun scan(onProcessing: () -> Unit, result: (Result<NativeScanOutcome>) -> Unit) {
        if (!available()) {
            result(Result.success(NativeScanOutcome.Unavailable("Google Play services is not available.")))
            return
        }
        if (pending != null) { result(Result.failure(IllegalStateException("The document scanner is already open."))); return }
        pending = result
        processingStarted = onProcessing
        runCatching { client().getStartScanIntent(activity)
            .addOnSuccessListener { sender ->
                runCatching { launcher.launch(IntentSenderRequest.Builder(sender).build()) }
                    .onFailure { complete(Result.failure(it)) }
            }
            .addOnFailureListener { failure ->
                // Module not downloaded yet and no network to fetch it lands here.
                Log.w(TAG, "Document scanner could not start", failure)
                complete(Result.success(NativeScanOutcome.Unavailable("Connect to the internet once so Google Play services can finish setting it up.")))
            } }.onFailure { complete(Result.failure(it)) }
    }

    /** Download the scanner module ahead of first use, only on an unmetered connection. */
    fun prefetch() {
        if (!available() || !onUnmeteredNetwork()) return
        val api = client() as? OptionalModuleApi ?: return
        val installer = ModuleInstall.getClient(activity)
        installer.areModulesAvailable(api)
            .addOnSuccessListener { response ->
                if (!response.areModulesAvailable()) {
                    installer.installModules(ModuleInstallRequest.newBuilder().addApi(api).build())
                        .addOnFailureListener { Log.w(TAG, "Scanner module download was not started", it) }
                }
            }
            .addOnFailureListener { Log.w(TAG, "Could not check the scanner module", it) }
    }

    private fun complete(result: Result<NativeScanOutcome>) {
        val callback = pending
        pending = null; processingStarted = null; processing = false
        callback?.invoke(result)
    }

    private fun onUnmeteredNetwork(): Boolean {
        val manager = activity.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return false
        val capabilities = manager.getNetworkCapabilities(manager.activeNetwork) ?: return false
        return capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
            capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    private companion object { const val TAG = "NativeDocumentScanner" }
}
