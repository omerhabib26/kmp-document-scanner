package scanner
import androidx.compose.runtime.Composable
import androidx.activity.compose.BackHandler
@Composable actual fun HandleSystemBack(enabled: Boolean, back: () -> Unit) = BackHandler(enabled, back)
