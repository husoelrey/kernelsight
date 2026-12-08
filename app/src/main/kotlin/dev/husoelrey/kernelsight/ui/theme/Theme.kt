package dev.husoelrey.kernelsight.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable

private val KernelDarkColorScheme = darkColorScheme(
    primary = AccentEmerald,
    onPrimary = BgDark,
    secondary = AccentCyan,
    onSecondary = BgDark,
    tertiary = AccentAmber,
    background = BgDark,
    onBackground = TextPrimary,
    surface = SurfaceDark,
    onSurface = TextPrimary,
    surfaceVariant = SurfaceElevated,
    onSurfaceVariant = TextSecondary,
    outline = BorderSubtle,
    error = AccentRose
)

@Composable
fun KernelSightTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = KernelDarkColorScheme,
        typography = Typography,
        content = content
    )
}
