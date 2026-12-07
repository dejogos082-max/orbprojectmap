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

// Exact ORBE palette preserved from project.godot & scripts/map_hud.gd
object OrbeColors {
    val OceanClear = Color(0xFF071E2C)       // Color(0.027, 0.118, 0.173)
    val PanelSurface = Color(0xF00E2430)     // Color(0.055, 0.141, 0.188, 0.94)
    val PanelSurfaceSolid = Color(0xFF0E2430)
    val PanelBorder = Color(0xFF2C4D5C)      // Color(0.173, 0.302, 0.361)
    val InputSurface = Color(0xFF091922)
    val TextPrimary = Color(0xFFE8F0EA)      // Color(0.91, 0.941, 0.918)
    val TextSecondary = Color(0xFF9AAFA6)    // Color(0.604, 0.686, 0.651)
    val TextMeta = Color(0xFFC7DBD1)         // Color(0.78, 0.86, 0.82)
    val AccentGold = Color(0xFFE0B15A)       // Color(0.878, 0.694, 0.353)
    val AccentEmerald = Color(0xFF8FAF62)    // From icon.svg
    val ButtonSurface = Color(0xFF143140)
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
    secondary = OrbeColors.AccentEmerald,
    onSecondary = Color(0xFF0C1A08),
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
