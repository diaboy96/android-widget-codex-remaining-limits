package app.codexusage.ui.theme

import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import app.codexusage.data.ThemeMode
import app.codexusage.usage.UsageLevel

private val LightScheme = lightColorScheme(
    primary = Color(0xFF0F766E),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFCCFBF1),
    onPrimaryContainer = Color(0xFF042F2C),
    secondary = Color(0xFF475569),
    background = Color(0xFFF7F9FB),
    surface = Color(0xFFF7F9FB),
    surfaceVariant = Color(0xFFE2E8F0),
    surfaceContainer = Color(0xFFEEF2F6),
    surfaceContainerHigh = Color(0xFFE6EBF1),
)

private val DarkScheme = darkColorScheme(
    primary = Color(0xFF5EEAD4),
    onPrimary = Color(0xFF042F2C),
    primaryContainer = Color(0xFF134E4A),
    onPrimaryContainer = Color(0xFFCCFBF1),
    secondary = Color(0xFFA3ACB9),
    background = Color(0xFF0F1720),
    surface = Color(0xFF0F1720),
    surfaceVariant = Color(0xFF2C333D),
    surfaceContainer = Color(0xFF161B22),
    surfaceContainerHigh = Color(0xFF1C222B),
)

/** Semantic usage colors; tuned for contrast on light and dark surfaces. */
@Immutable
data class LevelColors(val good: Color, val warning: Color, val critical: Color, val unknown: Color) {
    fun of(level: UsageLevel): Color = when (level) {
        UsageLevel.GOOD -> good
        UsageLevel.WARNING -> warning
        UsageLevel.CRITICAL -> critical
        UsageLevel.UNKNOWN -> unknown
    }
}

private val LightLevels = LevelColors(Color(0xFF1A8A4A), Color(0xFFB45F06), Color(0xFFC62828), Color(0xFF6B7280))
private val DarkLevels = LevelColors(Color(0xFF3DD68C), Color(0xFFF5A524), Color(0xFFFF6B6B), Color(0xFF8A94A3))

val LocalLevelColors = staticCompositionLocalOf { LightLevels }

@Composable
fun CodexUsageTheme(mode: ThemeMode, dynamicColor: Boolean, content: @Composable () -> Unit) {
    val dark = when (mode) {
        ThemeMode.SYSTEM -> isSystemInDarkTheme()
        ThemeMode.LIGHT -> false
        ThemeMode.DARK -> true
    }
    val context = LocalContext.current
    val scheme: ColorScheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        dark -> DarkScheme
        else -> LightScheme
    }
    androidx.compose.runtime.CompositionLocalProvider(LocalLevelColors provides if (dark) DarkLevels else LightLevels) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}
