package scanner.sync

import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import scanner.model.*

/** All backup/network operations are user-triggered. No automatic upload or background sync. */
class DriveController(private val platform: ScannerPlatform) {
    private val native get() = requireNotNull(platform.drive) { "Backup files are available in the Android and iOS apps." }
    private val http = lazy { driveHttpClient() }
    private val gate = Mutex()
    private val mutable = MutableStateFlow(DriveState())
    val state = mutable.asStateFlow()
    init {
        runCatching { platform.drive?.readSettings()?.let(::decodeSettings) ?: DriveSettings() }
            .onSuccess { mutable.value = DriveState(settings=it, configured=platform.drive?.configured==true, localAvailable=platform.drive!=null) }
            .onFailure { mutable.value = DriveState(message="Account settings could not be read. Reconnect before using Drive.", configured=platform.drive?.configured==true, localAvailable=platform.drive!=null) }
    }
    private fun message(text:String) { mutable.value=mutable.value.copy(message=text) }
    private fun persist(settings:DriveSettings) { native.writeSettings(encodeSettings(settings));mutable.value=mutable.value.copy(settings=settings) }
    private suspend fun operation(block:suspend ()->Unit) {
        if(!gate.tryLock()) return
        mutable.value=mutable.value.copy(busy=true)
        try { block() } catch(cancelled:CancellationException){throw cancelled}
        catch(error:Exception){message(error.message ?: "Backup could not complete. Your local scans are unchanged.")}
        finally{mutable.value=mutable.value.copy(busy=false);gate.unlock()}
    }
    private suspend fun store():GoogleDriveStore {
        check(native.configured){"Google account connection isn't configured for this build yet."}
        val settings=state.value.settings
        val remote=GoogleDriveStore(http.value,native.accessToken(true,settings.email.ifBlank{null}))
        val identity=remote.identity()
        if(settings.accountId.isNotBlank()) check(settings.accountId==identity.permissionId){"A different account was selected. Disconnect first to switch accounts."}
        else persist(DriveSettings(identity.email,identity.permissionId))
        return remote
    }
    suspend fun connect()=operation {message("Connecting to Google…");store();message("Connected. Backups are uploaded only when you choose Upload.")}
    fun disconnect(){
        if(state.value.busy)return
        runCatching{persist(DriveSettings());native.disconnect();mutable.value=mutable.value.copy(backups=emptyList());message("Disconnected. Local documents and Drive files are retained.")}
            .onFailure{message("Could not disconnect. Please retry.")}
    }
    suspend fun exportLocal(library:Library,share:Boolean)=operation {
        val path=withContext(Dispatchers.Default){PortableBackupEngine(native).create(library,platform.now(),::message)}
        // Share receivers may still be reading after the chooser returns. Native cache expiry cleans these files.
        native.exportBackup(path,share)
        message(if(share)"Backup share sheet opened." else "Backup file saved. You can transfer it to another device.")
    }
    suspend fun upload(library:Library,existingFile:Boolean)=operation {
        val remote=store()
        val path=if(existingFile) native.pickBackup() else withContext(Dispatchers.Default){PortableBackupEngine(native).create(library,platform.now(),::message)}
        if(path==null){message("No backup file selected.");return@operation}
        try{
            withContext(Dispatchers.Default){PortableBackupEngine(native).inspect(path)}
            message("Uploading backup to Google Drive…")
            remote.uploadBackup("Scanner-backup-${platform.now()}.scannerbackup",path,native)
            message("Backup uploaded. It is visible in My Drive.")
        }finally{withContext(NonCancellable){native.removeArchive(path)}}
    }
    suspend fun listBackups()=operation {
        message("Finding backups…");val backups=store().listBackups();mutable.value=mutable.value.copy(backups=backups)
        message(if(backups.isEmpty())"No Scanner backups found in this account." else "Download a file or restore its missing documents.")
    }
    suspend fun download(id:String)=operation {
        message("Downloading backup…");val path=store().downloadBackup(id,native)
        withContext(Dispatchers.Default){PortableBackupEngine(native).inspect(path)}
        native.exportBackup(path,false);message("Backup downloaded to your chosen location.")
    }
    suspend fun restore(id:String?,local:Library,commit:suspend (Library)->Unit)=operation {
        val path=if(id==null)native.pickBackup() else {message("Downloading backup…");store().downloadBackup(id,native)}
        if(path==null){message("No backup file selected.");return@operation}
        try{
            val count=withContext(Dispatchers.Default){PortableBackupEngine(native).restore(path,local,commit,::message)}
            message(if(count==0)"These documents already exist here. Local edits were kept." else "Restored $count documents. Existing local documents were kept.")
        }finally{withContext(NonCancellable){native.removeArchive(path)}}
    }
    fun close(){if(http.isInitialized())http.value.close()}
}

data class DriveState(val settings:DriveSettings=DriveSettings(),val configured:Boolean=false,val localAvailable:Boolean=true,val busy:Boolean=false,val message:String="Create a backup file to save, share or restore on another device.",val backups:List<RemoteBackup> = emptyList())
