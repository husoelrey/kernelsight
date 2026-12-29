package dev.husoelrey.kernelsight.ui.theme

import androidx.compose.ui.graphics.Color

// Fallback Material 3 Expressive emerald palette (used when Dynamic Color is off)
val SeedEmerald = Color(0xFF0E9F6E)

val LightPrimary = Color(0xFF006C4C)
val LightOnPrimary = Color(0xFFFFFFFF)
val LightPrimaryContainer = Color(0xFF89F8C7)
val LightOnPrimaryContainer = Color(0xFF002114)
val LightSecondary = Color(0xFF4D6357)
val LightOnSecondary = Color(0xFFFFFFFF)
val LightSecondaryContainer = Color(0xFFCFE9D9)
val LightOnSecondaryContainer = Color(0xFF0A1F16)
val LightTertiary = Color(0xFF8A5000)
val LightOnTertiary = Color(0xFFFFFFFF)
val LightTertiaryContainer = Color(0xFFFFDCBE)
val LightOnTertiaryContainer = Color(0xFF2C1600)
val LightError = Color(0xFFBA1A1A)
val LightOnError = Color(0xFFFFFFFF)
val LightErrorContainer = Color(0xFFFFDAD6)
val LightOnErrorContainer = Color(0xFF410002)
val LightBackground = Color(0xFFECF2EE)
val LightOnBackground = Color(0xFF171D1A)
val LightSurface = Color(0xFFECF2EE)
val LightOnSurface = Color(0xFF171D1A)
val LightSurfaceVariant = Color(0xFFDCE5DF)
val LightOnSurfaceVariant = Color(0xFF404944)
val LightOutline = Color(0xFF707973)
val LightOutlineVariant = Color(0xFFC0C9C2)
val LightSurfaceContainerLowest = Color(0xFFFFFFFF)
val LightSurfaceContainerLow = Color(0xFFF3F7F4)
val LightSurfaceContainer = Color(0xFFECF2EE)
val LightSurfaceContainerHigh = Color(0xFFDDE7E1)
val LightSurfaceContainerHighest = Color(0xFFCFDCD5)

val DarkPrimary = Color(0xFF6CDBAC)
val DarkOnPrimary = Color(0xFF003826)
val DarkPrimaryContainer = Color(0xFF005138)
val DarkOnPrimaryContainer = Color(0xFF89F8C7)
val DarkSecondary = Color(0xFFB4CCBD)
val DarkOnSecondary = Color(0xFF20352A)
val DarkSecondaryContainer = Color(0xFF364B3F)
val DarkOnSecondaryContainer = Color(0xFFCFE9D9)
val DarkTertiary = Color(0xFFFFB870)
val DarkOnTertiary = Color(0xFF4A2800)
val DarkTertiaryContainer = Color(0xFF693C00)
val DarkOnTertiaryContainer = Color(0xFFFFDCBE)
val DarkError = Color(0xFFFFB4AB)
val DarkOnError = Color(0xFF690005)
val DarkErrorContainer = Color(0xFF93000A)
val DarkOnErrorContainer = Color(0xFFFFDAD6)
val DarkBackground = Color(0xFF0A100E)
val DarkOnBackground = Color(0xFFDDE4DF)
val DarkSurface = Color(0xFF0A100E)
val DarkOnSurface = Color(0xFFDDE4DF)
val DarkSurfaceVariant = Color(0xFF404944)
val DarkOnSurfaceVariant = Color(0xFFBFC9C2)
val DarkOutline = Color(0xFF89938D)
val DarkOutlineVariant = Color(0xFF404944)
val DarkSurfaceContainerLowest = Color(0xFF0A100E)
val DarkSurfaceContainerLow = Color(0xFF131B18)
val DarkSurfaceContainer = Color(0xFF1A2320)
val DarkSurfaceContainerHigh = Color(0xFF25302C)
val DarkSurfaceContainerHighest = Color(0xFF323E3A)

// Semantic status accents tuned for Light and Dark readability
data class StatusPalette(
    val ok: Color,
    val info: Color,
    val warn: Color,
    val danger: Color,
    val purple: Color
)

val LightStatusPalette = StatusPalette(
    ok = Color(0xFF047857),
    info = Color(0xFF0369A1),
    warn = Color(0xFFB45309),
    danger = Color(0xFFBE123C),
    purple = Color(0xFF6D28D9)
)

val DarkStatusPalette = StatusPalette(
    ok = Color(0xFF34D399),
    info = Color(0xFF38BDF8),
    warn = Color(0xFFFBBF24),
    danger = Color(0xFFFB7185),
    purple = Color(0xFFA78BFA)
)
