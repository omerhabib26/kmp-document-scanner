package scanner.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.jetbrains.compose.resources.Font
import scanner.resources.Res
import scanner.resources.instrument_serif
import scanner.resources.instrument_sans

/*
 * Design tokens for the document scanner.
 * Based on the supplied design canvas, with typography refined from user feedback.
 *
 * Two families of colour live here:
 *  - ScannerColors: the app chrome (library, settings, editor panels), which flips with the theme.
 *  - CameraColors:  the capture and corner-adjustment surfaces, which are dark in BOTH themes
 *                   because they sit over a live camera feed.
 */

// ---------------------------------------------------------------------------
// Colour
// ---------------------------------------------------------------------------

@Immutable
data class ScannerColors(
    val ground: Color,        // screen background
    val surface: Color,       // cards, fields, bars
    val sunken: Color,        // preview wells, inline notices
    val raised: Color,        // pressed / selected surface (dark theme mainly)
    val line: Color,          // hairlines and borders
    val ink: Color,           // primary text
    val inkMuted: Color,      // secondary text, captions  (>= 4.5:1 on ground)
    val inkFaint: Color,      // disabled text, tertiary meta
    val accent: Color,        // the one action colour
    val onAccent: Color,      // text/icon on accent
    val accentSoft: Color,    // accent-tinted container
    val onAccentSoft: Color,
    val warning: Color,       // uninstall reminder, irreversible actions
    val warningSurface: Color,
    val error: Color,         // sync failure
    val errorSurface: Color,
    val errorLine: Color,
    val isDark: Boolean,
)

val LightColors = ScannerColors(
    ground = Color(0xFFF4F4F1),
    surface = Color(0xFFFFFFFF),
    sunken = Color(0xFFEDEFE9),
    raised = Color(0xFFE7EAE4),
    line = Color(0xFFE2E5DF),
    ink = Color(0xFF171A18),
    inkMuted = Color(0xFF565D58),
    inkFaint = Color(0xFF8B918C),
    accent = Color(0xFF14584A),
    onAccent = Color(0xFFFFFFFF),
    accentSoft = Color(0xFFE4EFE9),
    onAccentSoft = Color(0xFF0E4136),
    warning = Color(0xFF8A6A2F),
    warningSurface = Color(0xFFFBF5E8),
    error = Color(0xFF8A4A2F),
    errorSurface = Color(0xFFFBF0E6),
    errorLine = Color(0xFFEBD7C2),
    isDark = false,
)

val DarkColors = ScannerColors(
    ground = Color(0xFF101312),
    surface = Color(0xFF1B1F1D),
    sunken = Color(0xFF171B19),
    raised = Color(0xFF262C29),
    line = Color(0xFF2F3633),
    ink = Color(0xFFECEFEA),
    inkMuted = Color(0xFFA6ADA7),
    inkFaint = Color(0xFF7B827C),
    accent = Color(0xFF93D8C0),
    onAccent = Color(0xFF06251D),
    accentSoft = Color(0xFF17302A),
    onAccentSoft = Color(0xFFB6E6D5),
    warning = Color(0xFFE0B872),
    warningSurface = Color(0xFF241F16),
    error = Color(0xFFE0A07C),
    errorSurface = Color(0xFF241813),
    errorLine = Color(0xFF3D2A20),
    isDark = true,
)

/** Capture + corner adjustment. Constant across themes. */
object CameraColors {
    val shell = Color(0xFF0C0F0E)
    val viewport = Color(0xFF1A1F1C)
    val chrome = Color(0x14FFFFFF)        // 8% white — icon button backgrounds
    val chromeBorder = Color(0x38FFFFFF)  // 22% white — outlined buttons
    val onShell = Color(0xFFF2F4F0)
    val onShellMuted = Color(0xFFB7BDB6)
    val guide = Color(0xFF93D8C0)         // detected edges, corner handles
    val guideFill = Color(0x1A93D8C0)
    val shutter = Color(0xFF14584A)
}

/** The scanned page itself stays light on both themes. */
object PageColors {
    val paper = Color(0xFFFFFFFF)
    val paperEdge = Color(0xFFD8DCD4)
    val heading = Color(0xFF23261F)
    val bodyRule = Color(0xFF9AA096)
}

// ---------------------------------------------------------------------------
// Spacing, radii, sizes
// ---------------------------------------------------------------------------

object Spacing {
    val xs: Dp = 4.dp
    val sm: Dp = 8.dp
    val md: Dp = 12.dp
    val lg: Dp = 16.dp
    val gutter: Dp = 20.dp     // phone screen side padding
    val xl: Dp = 24.dp
    val tabletGutter: Dp = 26.dp
    val section: Dp = 32.dp
}

object Radius {
    val thumb: Dp = 10.dp
    val control: Dp = 13.dp
    val field: Dp = 14.dp
    val card: Dp = 16.dp
    val sheet: Dp = 26.dp
    val pill: Dp = 999.dp
}

object Sizes {
    val minTouchTarget: Dp = 44.dp   // never smaller, anywhere
    val iconButton: Dp = 44.dp
    val fieldHeight: Dp = 46.dp
    val textFieldHeight: Dp = 52.dp
    val secondaryButton: Dp = 52.dp
    val primaryButton: Dp = 56.dp
    val shutter: Dp = 78.dp
    val pageThumbWidth: Dp = 62.dp
    val pageThumbHeight: Dp = 80.dp
    val sideNavWidth: Dp = 248.dp
    val previewPaneWidth: Dp = 340.dp
    val editorPanelWidth: Dp = 378.dp
    val adBannerHeight: Dp = 56.dp        // phone; 74.dp on tablet
    val iconStrokeWidth: Dp = 1.7.dp
    val iconInline: Dp = 19.dp
    val iconBar: Dp = 22.dp
}

// ---------------------------------------------------------------------------
// Type
// ---------------------------------------------------------------------------

// Use Instrument Sans for readable, full-width UI headings and body text.
// The supplied serif asset remains available for future document/brand treatments.
val InstrumentSerif: FontFamily
    @Composable get() = FontFamily(Font(Res.font.instrument_serif))
val InstrumentSans: FontFamily
    @Composable get() = FontFamily(Font(Res.font.instrument_sans))

val ScannerTypography: Typography
    @Composable get() = Typography(
    // Screen title — "Documents", document name
    displaySmall = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold,
        fontSize = 32.sp, lineHeight = 40.sp, letterSpacing = 0.sp,
    ),
    // Empty-state and dialog headline
    headlineSmall = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold,
        fontSize = 26.sp, lineHeight = 34.sp, letterSpacing = 0.sp,
    ),
    // Top-bar title
    titleMedium = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 20.sp,
    ),
    // Primary button
    labelLarge = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp, lineHeight = 20.sp,
    ),
    // Card / row titles, settings rows
    bodyLarge = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.Medium,
        fontSize = 15.sp, lineHeight = 20.sp,
    ),
    // Body copy inside notices
    bodyMedium = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.Normal,
        fontSize = 14.sp, lineHeight = 21.sp,
    ),
    // Meta: "3 pages · Today"
    bodySmall = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.Normal,
        fontSize = 13.sp, lineHeight = 18.sp,
    ),
    // Section label, uppercase, 0.06em tracking
    labelSmall = TextStyle(
        fontFamily = InstrumentSans, fontWeight = FontWeight.SemiBold,
        fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.7.sp,
    ),
)

// ---------------------------------------------------------------------------
// Theme
// ---------------------------------------------------------------------------

val LocalScannerColors: ProvidableCompositionLocal<ScannerColors> =
    staticCompositionLocalOf { LightColors }

object ScannerTheme {
    val colors: ScannerColors
        @Composable get() = LocalScannerColors.current
}

enum class AppearanceSetting { System, Light, Dark }

@Composable
fun ScannerTheme(
    appearance: AppearanceSetting = AppearanceSetting.System,
    content: @Composable () -> Unit,
) {
    val dark = when (appearance) {
        AppearanceSetting.System -> isSystemInDarkTheme()
        AppearanceSetting.Light -> false
        AppearanceSetting.Dark -> true
    }
    val colors = if (dark) DarkColors else LightColors

    CompositionLocalProvider(LocalScannerColors provides colors) {
        MaterialTheme(
            colorScheme = if (dark) {
                darkColorScheme(
                    primary = colors.accent,
                    onPrimary = colors.onAccent,
                    primaryContainer = colors.accentSoft,
                    onPrimaryContainer = colors.onAccentSoft,
                    background = colors.ground,
                    onBackground = colors.ink,
                    surface = colors.surface,
                    onSurface = colors.ink,
                    onSurfaceVariant = colors.inkMuted,
                    surfaceVariant = colors.sunken,
                    outline = colors.line,
                    error = colors.error,
                )
            } else {
                lightColorScheme(
                    primary = colors.accent,
                    onPrimary = colors.onAccent,
                    primaryContainer = colors.accentSoft,
                    onPrimaryContainer = colors.onAccentSoft,
                    background = colors.ground,
                    onBackground = colors.ink,
                    surface = colors.surface,
                    onSurface = colors.ink,
                    onSurfaceVariant = colors.inkMuted,
                    surfaceVariant = colors.sunken,
                    outline = colors.line,
                    error = colors.error,
                )
            },
            typography = ScannerTypography,
            shapes = Shapes(
                extraSmall = RoundedCornerShape(Radius.thumb),
                small = RoundedCornerShape(Radius.control),
                medium = RoundedCornerShape(Radius.field),
                large = RoundedCornerShape(Radius.card),
                extraLarge = RoundedCornerShape(Radius.sheet),
            ),
            content = content,
        )
    }
}

// ---------------------------------------------------------------------------
// Adaptive layout
// ---------------------------------------------------------------------------

/*
 * Compact  (< 600.dp)      phone — single pane, bottom-anchored primary action
 * Medium   (600–839.dp)    tablet portrait, large foldable — side nav + wide grid, no preview pane
 * Expanded (>= 840.dp)     tablet landscape, iPad — side nav + content + preview/controls pane
 */
enum class PaneLayout { Compact, Medium, Expanded }

fun paneLayoutFor(widthDp: Dp): PaneLayout = when {
    widthDp < 600.dp -> PaneLayout.Compact
    widthDp < 840.dp -> PaneLayout.Medium
    else -> PaneLayout.Expanded
}

/** Library grid columns per layout. */
fun libraryColumns(layout: PaneLayout): Int = when (layout) {
    PaneLayout.Compact -> 2
    PaneLayout.Medium -> 3
    PaneLayout.Expanded -> 3
}
