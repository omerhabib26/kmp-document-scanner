package scanner.android

import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.*
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import scanner.sync.*
import scanner.ui.theme.ScannerTheme

class DriveConsentTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    @Test fun connectingAloneNeverUploadsAndUploadRequiresConfirmation(){
        var state by mutableStateOf(DriveState(configured=true))
        var connected=0;var uploaded=0;var exported=0
        compose.activity.runOnUiThread { compose.activity.setContent { ScannerTheme { Column {
            DriveSettingsPanel(state,true,connect={connected++;state=state.copy(settings=DriveSettings(email="test@example.com",accountId="test"))},
                exportLocal={exported++},upload={uploaded++},findBackups={},download={},restore={},disconnect={})
        } } } }
        compose.onNodeWithText("Create backup file").assertIsEnabled()
        compose.onNodeWithText("Connect Google account").performClick()
        assertEquals(1,connected);assertEquals(0,uploaded)
        compose.onNodeWithText("Back up current documents to Drive").performClick()
        assertEquals(0,uploaded)
        compose.onNodeWithText("Cancel").performClick()
        assertEquals(0,uploaded)
        compose.onNodeWithText("Back up current documents to Drive").performClick()
        compose.onNodeWithText("Continue").performClick()
        assertEquals(1,uploaded)
        compose.onNodeWithText("Create backup file").performClick()
        assertEquals(1,exported)
    }
    @Test fun missingGoogleConfigurationStillAllowsLocalBackup(){
        compose.activity.runOnUiThread { compose.activity.setContent { ScannerTheme { Column {
            DriveSettingsPanel(DriveState(configured=false),true,connect={},exportLocal={},upload={},findBackups={},download={},restore={},disconnect={})
        } } } }
        compose.onNodeWithText("Connect Google account").assertIsNotEnabled()
        compose.onNodeWithText("Create backup file").assertIsEnabled()
        compose.onNodeWithText("Restore from device storage").assertIsEnabled()
    }
}
