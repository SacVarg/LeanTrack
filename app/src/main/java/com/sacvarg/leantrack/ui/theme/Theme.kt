package com.sacvarg.leantrack.ui.theme

import android.app.Activity
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import com.sacvarg.leantrack.core.model.ThemeMode

// Brand palette — calm leaf greens with a warm amber accent for energy numbers.
val LeafGreen = Color(0xFF157A55)
val LeafGreenLight = Color(0xFF7FD6AB)
val LeafMint = Color(0xFFD6F5E5)
val DeepForest = Color(0xFF0B3D2C)
val Amber = Color(0xFFB26A00)
val AmberLight = Color(0xFFFFD9A0)
val Coral = Color(0xFFC0392B)
val Berry = Color(0xFF8E3FA8)
val Sky = Color(0xFF2B6CB0)
val WaterBlue = Color(0xFF1F7AC0)

private val LightColors = lightColorScheme(
    primary = LeafGreen,
    onPrimary = Color.White,
    primaryContainer = LeafMint,
    onPrimaryContainer = Color(0xFF052E20),
    secondary = Color(0xFF4C6357),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFCFE8D9),
    onSecondaryContainer = Color(0xFF0A1F15),
    tertiary = Amber,
    onTertiary = Color.White,
    tertiaryContainer = AmberLight,
    onTertiaryContainer = Color(0xFF3B2500),
    background = Color(0xFFF5FAF7),
    onBackground = Color(0xFF14201A),
    surface = Color(0xFFFBFDFB),
    onSurface = Color(0xFF14201A),
    surfaceVariant = Color(0xFFE2ECE5),
    onSurfaceVariant = Color(0xFF3F4C45),
    outline = Color(0xFF6F7D74),
    outlineVariant = Color(0xFFC5D2C9),
    error = Color(0xFFB3261E),
    onError = Color.White,
    surfaceContainerLow = Color(0xFFF1F6F2),
    surfaceContainer = Color(0xFFEBF2ED),
    surfaceContainerHigh = Color(0xFFE5EDE8),
)

private val DarkColors = darkColorScheme(
    primary = LeafGreenLight,
    onPrimary = Color(0xFF00382A),
    primaryContainer = Color(0xFF0B5A3F),
    onPrimaryContainer = Color(0xFFB9F2D4),
    secondary = Color(0xFFB4CCBC),
    onSecondary = Color(0xFF1F3529),
    secondaryContainer = Color(0xFF344C3F),
    onSecondaryContainer = Color(0xFFCFE8D9),
    tertiary = Color(0xFFFFC46B),
    onTertiary = Color(0xFF442A00),
    tertiaryContainer = Color(0xFF624000),
    onTertiaryContainer = Color(0xFFFFD9A0),
    background = Color(0xFF0F1512),
    onBackground = Color(0xFFDDE5DF),
    surface = Color(0xFF121915),
    onSurface = Color(0xFFDDE5DF),
    surfaceVariant = Color(0xFF2A352E),
    onSurfaceVariant = Color(0xFFBCC9C0),
    outline = Color(0xFF87958B),
    outlineVariant = Color(0xFF3F4C44),
    error = Color(0xFFF2B8B5),
    onError = Color(0xFF601410),
    surfaceContainerLow = Color(0xFF161E19),
    surfaceContainer = Color(0xFF1A231E),
    surfaceContainerHigh = Color(0xFF212B25),
)

private val AppTypography = Typography(
    headlineLarge = TextStyle(fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 36.sp),
    headlineMedium = TextStyle(fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 32.sp),
    headlineSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 28.sp),
    titleLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 19.sp, lineHeight = 26.sp),
    titleMedium = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 16.sp, lineHeight = 22.sp),
    titleSmall = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    bodyLarge = TextStyle(fontSize = 16.sp, lineHeight = 24.sp),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp),
    labelLarge = TextStyle(fontWeight = FontWeight.SemiBold, fontSize = 14.sp, lineHeight = 20.sp),
    labelMedium = TextStyle(fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp, letterSpacing = 0.3.sp),
    labelSmall = TextStyle(fontWeight = FontWeight.Medium, fontSize = 11.sp, lineHeight = 15.sp, letterSpacing = 0.4.sp),
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(30.dp),
)

@Composable
fun LeanTrackTheme(themeMode: ThemeMode, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val colors = if (dark) DarkColors else LightColors
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !dark
            WindowCompat.getInsetsController(window, view).isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(
        colorScheme = colors,
        typography = AppTypography,
        shapes = AppShapes,
        content = content,
    )
}

/** Semantic accent colours shared by charts and macro bars. */
object MacroColors {
    val calories = Amber
    val protein = Color(0xFF2F7ED8)
    val carbs = Color(0xFFD98A1F)
    val fat = Color(0xFF8E5BC9)
    val fiber = Color(0xFF2E9E6B)
    val sugar = Color(0xFFD65A7A)
    val saturatedFat = Color(0xFFC0563C)
    val sodium = Color(0xFF438A9B)
    val water = WaterBlue
}
