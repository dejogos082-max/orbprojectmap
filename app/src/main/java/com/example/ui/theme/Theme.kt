package com.example.ui.theme

import androidx.compose.foundation.IndicationNodeFactory
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.InteractionSource
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.node.DelegatableNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.example.R

// Dark iOS Liquid Glass + Midnight Sapphire, Champagne Gold & Luminous Cyan palette for ORBE
object OrbeColors {
    val OceanClear = Color(0xFF050F1E)
    val PanelSurface = Color(0xDE071324)       // Dark iOS Liquid Glass translucent midnight
    val PanelSurfaceSubtle = Color(0xB80A172B)
    val PanelSurfaceSolid = Color(0xFF0A162B)
    val PanelBorder = Color(0x66A8E4FF)        // Crisp specular hairline glass rim
    val InputSurface = Color(0xCC06101F)
    val TextPrimary = Color(0xFFF5F9FF)
    val TextSecondary = Color(0xFF9BB4CC)
    val TextMeta = Color(0xFFCFE4F7)
    val AccentGold = Color(0xFFECC474)         // Soft Champagne Gold
    val AccentCyan = Color(0xFF38BDF8)         // Luminous Sky Cyan
    val AccentCyanBright = Color(0xFF64E6EE)   // Crisp Liquid Cyan Highlight
    val AccentEmerald = Color(0xFF34D399)      // iOS Mint Emerald
    val ButtonSurface = Color(0xD90E213A)

    // Dedicated dark iOS Liquid Glass vibrancy tokens
    val IosGlassSurface = Color(0xDE071325)
    val IosGlassHairline = Color(0x52B8ECFF)
    val IosWidgetTile = Color(0xCC0E2038)
    val IosWidgetTileActive = Color(0x3838BDF8)
    val IosCoral = Color(0xFFFF5E73)
}

/**
 * Zero-ripple indication so Android Material ink splashes never appear across ORBE's iOS-native HUD.
 */
private object NoRippleIndication : IndicationNodeFactory {
    override fun create(interactionSource: InteractionSource): DelegatableNode = object : Modifier.Node(), DrawModifierNode {
        override fun ContentDrawScope.draw() {
            drawContent()
        }
    }

    override fun hashCode(): Int = 0
    override fun equals(other: Any?): Boolean = other === this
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OrbeTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = OrbeDarkColorScheme,
        typography = OrbeTypography
    ) {
        CompositionLocalProvider(
            LocalIndication provides NoRippleIndication,
            LocalRippleConfiguration provides null,
            content = content
        )
    }
}
