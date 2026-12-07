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

// Refined translucent deep-navy strategy atlas palette for ORBE
object OrbeColors {
    val OceanClear = Color(0xFF071A2B)
    val PanelSurface = Color(0xCC091826)     // Translucent navy glass (~80% alpha)
    val PanelSurfaceSubtle = Color(0xA6081623)
    val PanelSurfaceSolid = Color(0xFF0B1C2B)
    val PanelBorder = Color(0x992B4D64)
    val InputSurface = Color(0xB806121C)
    val TextPrimary = Color(0xFFEAF1EC)
    val TextSecondary = Color(0xFF9AB0BA)
    val TextMeta = Color(0xFFC9DCE3)
    val AccentGold = Color(0xFFE5BA66)
    val AccentEmerald = Color(0xFF7CB66D)
    val ButtonSurface = Color(0xCC122C3F)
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
