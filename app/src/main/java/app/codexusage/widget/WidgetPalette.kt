package app.codexusage.widget

import android.os.Build
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.glance.GlanceTheme
import androidx.glance.color.ColorProvider
import androidx.glance.unit.ColorProvider
import app.codexusage.data.ThemeMode
import app.codexusage.usage.UsageLevel

data class WidgetPalette(
    val surface: ColorProvider,
    val text: ColorProvider,
    val muted: ColorProvider,
    val track: ColorProvider,
    val good: ColorProvider,
    val warning: ColorProvider,
    val critical: ColorProvider,
    val unknown: ColorProvider,
) {
    fun level(level: UsageLevel): ColorProvider = when (level) {
        UsageLevel.GOOD -> good
        UsageLevel.WARNING -> warning
        UsageLevel.CRITICAL -> critical
        UsageLevel.UNKNOWN -> unknown
    }

    companion object {
        private val LightSurface = Color(0xFFF7F9FB)
        private val DarkSurface = Color(0xFF161B22)
        private val LightText = Color(0xFF111827)
        private val DarkText = Color(0xFFF3F4F6)
        private val LightMuted = Color(0xFF545D6B)
        private val DarkMuted = Color(0xFFA3ACB9)
        private val LightTrack = Color(0xFFE1E5EA)
        private val DarkTrack = Color(0xFF2C333D)
        private val GoodLight = Color(0xFF1A8A4A)
        private val GoodDark = Color(0xFF3DD68C)
        private val WarnLight = Color(0xFFB45F06)
        private val WarnDark = Color(0xFFF5A524)
        private val CritLight = Color(0xFFC62828)
        private val CritDark = Color(0xFFFF6B6B)
        private val Unknown = Color(0xFF8A94A3)
        private val UnknownLight = Color(0xFF6B7280)

        private fun pick(mode: ThemeMode, light: Color, dark: Color): ColorProvider = when (mode) {
            ThemeMode.LIGHT -> ColorProvider(light)
            ThemeMode.DARK -> ColorProvider(dark)
            ThemeMode.SYSTEM -> ColorProvider(day = light, night = dark)
        }

        @Composable
        fun resolve(mode: ThemeMode, dynamic: Boolean): WidgetPalette {
            val semantic = WidgetPalette(
                surface = pick(mode, LightSurface, DarkSurface),
                text = pick(mode, LightText, DarkText),
                muted = pick(mode, LightMuted, DarkMuted),
                track = pick(mode, LightTrack, DarkTrack),
                good = pick(mode, GoodLight, GoodDark),
                warning = pick(mode, WarnLight, WarnDark),
                critical = pick(mode, CritLight, CritDark),
                unknown = pick(mode, UnknownLight, Unknown),
            )
            // Wallpaper colors follow the system day/night mode, so they are only combined with the
            // System theme; a forced light or dark theme keeps its own matching surfaces.
            if (!dynamic || mode != ThemeMode.SYSTEM || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return semantic
            // Dynamic (wallpaper) colors for surfaces and text; status colors stay semantic.
            val colors = GlanceTheme.colors
            return semantic.copy(
                surface = colors.widgetBackground,
                text = colors.onSurface,
                muted = colors.onSurfaceVariant,
                track = colors.surfaceVariant,
            )
        }
    }
}
