package com.example.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

// Refined Midnight Sapphire, Soft Champagne Gold & Luminous Cyan strategy HUD palette for ORBE
object OrbeColors {
    val OceanClear = Color(0xFF050F1E)
    val PanelSurface = Color(0xE3081326)       // Deep midnight sapphire frosted glass
    val PanelSurfaceSubtle = Color(0xBF0A172D)
    val PanelSurfaceSolid = Color(0xFF0A162B)
    val PanelBorder = Color(0x7A38BDF8)        // Luminous midnight-cyan hairline border
    val InputSurface = Color(0xD9061020)
    val TextPrimary = Color(0xFFF3F8FF)
    val TextSecondary = Color(0xFF93AFC8)
    val TextMeta = Color(0xFFC8E0F4)
    val AccentGold = Color(0xFFECC474)         // Soft Champagne Gold
    val AccentCyan = Color(0xFF38BDF8)         // Luminous Sky Cyan
    val AccentCyanBright = Color(0xFF5CE1E6)   // Crisp Electric Cyan Highlight
    val AccentEmerald = Color(0xFF34D399)      // Emerald Harmony
    val ButtonSurface = Color(0xE00F223D)

    // Dedicated midnight-glass HUD vibrancy tokens
    val IosGlassSurface = Color(0xE8081427)
    val IosGlassHairline = Color(0x475CE1E6)
    val IosWidgetTile = Color(0xD60E203A)
    val IosWidgetTileActive = Color(0x3338BDF8)
    val IosCoral = Color(0xFFF46A7A)
}

val SpaceGroteskFont = FontFamily(
    Font(R.font.space_grotesk, FontWeight.Normal),
    Font(R.font.space_grotesk, FontWeight.Medium),
    Font(R.font.space_grotesk, FontWeight.Bold)
)

val PlusJakartaSansFont = FontFamily(
    Font(R.font.plus_jakarta_sans, FontWeight.Normal),
    Font(R.font.plus_jakarta_sans, FontWeight.Medium),
    Font(R.font.plus_jakarta_sans, FontWeight.SemiBold)
)

val JetBrainsMonoFont = FontFamily(
    Font(R.font.jetbrains_mono, FontWeight.Normal),
    Font(R.font.jetbrains_mono, FontWeight.Medium)
)

private val OrbeDarkColorScheme = darkColorScheme(
    primary = OrbeColors.AccentGold,
    onPrimary = Color(0xFF1A1407),
    secondary = OrbeColors.AccentCyan,
    onSecondary = Color(0xFF041422),
    tertiary = OrbeColors.AccentEmerald,
    onTertiary = Color(0xFF061A12),
    background = OrbeColors.OceanClear,
    onBackground = OrbeColors.TextPrimary,
    surface = OrbeColors.PanelSurfaceSolid,
    onSurface = OrbeColors.TextPrimary,
    surfaceVariant = OrbeColors.ButtonSurface,
    onSurfaceVariant = OrbeColors.TextSecondary,
    outline = OrbeColors.PanelBorder
)

val OrbeTypography = Typography(
    headlineMedium = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = 0.4.sp
    ),
    titleLarge = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Bold,
        fontSize = 20.sp,
        lineHeight = 24.sp,
        letterSpacing = 1.2.sp
    ),
    titleMedium = TextStyle(
        fontFamily = SpaceGroteskFont,
        fontWeight = FontWeight.Medium,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    bodyMedium = TextStyle(
        fontFamily = PlusJakartaSansFont,
        fontWeight = FontWeight.Normal,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontFamily = PlusJakartaSansFont,
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 18.sp
    ),
    labelSmall = TextStyle(
        fontFamily = JetBrainsMonoFont,
        fontWeight = FontWeight.Normal,
        fontSize = 12.sp,
        lineHeight = 16.sp
    )
)

@Composable
fun OrbeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OrbeDarkColorScheme,
        typography = OrbeTypography,
        content = content
    )
}
