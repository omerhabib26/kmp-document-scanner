package scanner.sync

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp

@Composable
fun DriveSettingsPanel(state:DriveState,available:Boolean,connect:()->Unit,exportLocal:(Boolean)->Unit,upload:(Boolean)->Unit,findBackups:()->Unit,download:(String)->Unit,restore:(String?)->Unit,disconnect:()->Unit) {
    var uploadChoice by remember { mutableStateOf<Boolean?>(null) }
    var restoreChoice by remember { mutableStateOf<RemoteBackup?>(null) }
    val connected=state.settings.accountId.isNotBlank()
    val localReady=available && !state.busy && state.localAvailable
    val driveReady=localReady && state.configured
    Text("Backup & restore",style=MaterialTheme.typography.headlineSmall)
    Text("One portable backup file contains your original scans, names and edits. Save it, share it, or restore it on another device.",style=MaterialTheme.typography.bodyMedium)
    Button(onClick={exportLocal(false)},enabled=localReady,modifier=Modifier.fillMaxWidth()){Text("Create backup file")}
    OutlinedButton(onClick={exportLocal(true)},enabled=localReady,modifier=Modifier.fillMaxWidth()){Text("Share backup file")}
    OutlinedButton(onClick={restore(null)},enabled=localReady,modifier=Modifier.fillMaxWidth()){Text("Restore from device storage")}
    Text("Backup files contain your documents and are not password-protected. Save or share them only to a destination you trust.",style=MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("Google Drive",style=MaterialTheme.typography.titleMedium)
    Text(if(connected)state.settings.email else "No account connected",style=MaterialTheme.typography.bodyLarge)
    Text("Uploads are manual. Connecting an account never starts a backup.",style=MaterialTheme.typography.bodySmall)
    if(!state.configured)Text("Google account connection isn't configured for this development build yet.",style=MaterialTheme.typography.bodySmall)
    if(!connected) OutlinedButton(onClick=connect,enabled=driveReady,modifier=Modifier.fillMaxWidth()){Text("Connect Google account")}
    else {
        Button(onClick={uploadChoice=false},enabled=driveReady,modifier=Modifier.fillMaxWidth()){Text("Back up current documents to Drive")}
        OutlinedButton(onClick={uploadChoice=true},enabled=driveReady,modifier=Modifier.fillMaxWidth()){Text("Upload a backup file")}
        OutlinedButton(onClick=findBackups,enabled=driveReady,modifier=Modifier.fillMaxWidth()){Text("Find Drive backups")}
        state.backups.forEach { item ->
            Column {
                Text(item.name,maxLines=2,style=MaterialTheme.typography.bodyMedium)
                Text(item.modifiedTime.replace('T',' ').take(16)+" UTC",style=MaterialTheme.typography.bodySmall)
                Row {
                    TextButton(onClick={download(item.id)},enabled=driveReady){Text("Download")}
                    TextButton(onClick={restoreChoice=item},enabled=driveReady){Text("Restore")}
                }
            }
        }
        TextButton(onClick=disconnect,enabled=driveReady){Text("Disconnect account")}
    }
    if(state.busy)LinearProgressIndicator(Modifier.fillMaxWidth())
    Text(state.message,style=MaterialTheme.typography.bodySmall,modifier=Modifier.semantics{liveRegion=LiveRegionMode.Polite})
    Text("Drive backups appear in My Drive and use your storage quota. Disconnecting keeps those files. Restore adds missing documents and preserves existing local edits. Files copied into Drive outside Scanner can be restored using the device file picker.",style=MaterialTheme.typography.bodySmall)
    uploadChoice?.let { existing -> AlertDialog(onDismissRequest={uploadChoice=null},title={Text("Upload backup to Google Drive?")},text={Text("${if(existing)"The selected backup" else "Your documents, original photos and edits"} will be copied to ${state.settings.email}. The backup file will be visible in My Drive.")},confirmButton={TextButton(onClick={uploadChoice=null;upload(existing)}){Text("Continue")}},dismissButton={TextButton(onClick={uploadChoice=null}){Text("Cancel")}}) }
    restoreChoice?.let { item -> AlertDialog(onDismissRequest={restoreChoice=null},title={Text("Restore missing documents?")},text={Text("Existing documents will keep their local edits. Missing documents will be downloaded into private app storage.")},confirmButton={TextButton(onClick={restoreChoice=null;restore(item.id)}){Text("Restore backup")}},dismissButton={TextButton(onClick={restoreChoice=null}){Text("Cancel")}}) }
}
