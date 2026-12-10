package com.example.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.min

/**
 * User-configurable HUD density & scale preset stored in local preferences.
 * Combines with the real landscape viewport dimensions inside [OrbeHudMetrics].
 */
enum class HudScaleMode(
    val prefKey: String,
    val labelPt: String,
    val shortLabelPt: String,
    val subtitlePt: String,
    val multiplier: Float
) {
    AUTO(
        prefKey = "auto",
        labelPt = "Automático",
        shortLabelPt = "Auto",
        subtitlePt = "Ajusta pela altura real da tela deitada",
        multiplier = 1.0f
    ),
    ULTRA_COMPACT(
        prefKey = "ultra_compact",
        labelPt = "Ultra 82%",
        shortLabelPt = "82%",
        subtitlePt = "Máxima densidade estratégica e máximo mapa",
        multiplier = 0.82f
    ),
    COMPACT(
        prefKey = "compact",
        labelPt = "Compacto 92%",
        shortLabelPt = "92%",
        subtitlePt = "Alta densidade para celulares na horizontal",
        multiplier = 0.92f
    ),
    COMFORTABLE(
        prefKey = "comfortable",
        labelPt = "Amplo 106%",
        shortLabelPt = "106%",
        subtitlePt = "Textos e botões maiores para tablets",
        multiplier = 1.06f
    );

    companion object {
        fun fromPrefKey(raw: String?): HudScaleMode =
            entries.firstOrNull { it.prefKey == raw } ?: AUTO
    }
}

enum class LandscapeDensityTier {
    MICRO,     // Very short landscape phones (< 365dp height)
    COMPACT,   // Standard modern landscape phones (365..430dp height)
    STANDARD,  // Large phones / small tablets (430..560dp height)
    EXPANDED   // Tablets & large landscape displays (>= 560dp height)
}

/**
 * Single source of truth for real-viewport adaptive HUD dimensions in landscape mode.
 * Every spacing, medallion size, side-panel width/height budget, radial arc radius, and
 * typography size derives mathematically from `(availableWidth, availableHeight, scaleMode)`,
 * guaranteeing zero vertical collisions between the top Presidential Header, floating
 * side panels, and bottom medallions on any Android landscape display.
 */
@Immutable
data class OrbeHudMetrics(
    val availableWidth: Dp,
    val availableHeight: Dp,
    val scaleMode: HudScaleMode,
    val tier: LandscapeDensityTier,
    val scaleFactor: Float,
    // Outer screen margin
    val outerPadH: Dp,
    val outerPadV: Dp,
    // Top Presidential Header Bar & Settings button
    val headerHeight: Dp,
    val headerAvatarSize: Dp,
    val settingsVisualSize: Dp,
    val settingsTouchSize: Dp,
    val headerEndClearance: Dp,
    // Bottom Medallions & Bottom-Left Radial Quick Toolbar
    val medallionVisualSize: Dp,
    val medallionTouchSize: Dp,
    val medallionGap: Dp,
    val quickAnchorVisualSize: Dp,
    val radialRadius: Dp,
    val radialNodeVisualSize: Dp,
    val radialContainerSize: Dp,
    // Right-docked Floating Command Drawer & Country Quick Swipe Panel
    val sidePanelWidth: Dp,
    val countryPanelWidth: Dp,
    val panelTopClearance: Dp,
    val panelBottomClearance: Dp,
    val sidePanelMaxHeight: Dp,
    val drawerInnerListMaxHeight: Dp,
    val drawerTallListMaxHeight: Dp,
    val countryBodyMaxHeight: Dp,
    // Internal High-Density Card & Control Sizing
    val drawerCornerRadius: Dp,
    val cardCornerRadius: Dp,
    val drawerPadH: Dp,
    val drawerPadV: Dp,
    val cardPadH: Dp,
    val cardPadV: Dp,
    val sectionGap: Dp,
    val itemGap: Dp,
    val actionButtonMinHeight: Dp,
    val segmentedHeight: Dp,
    val iconSizeSmall: Dp,
    val iconSizeMedium: Dp,
    // Scaled Typography (sp)
    val drawerTitleSp: TextUnit,
    val cardTitleSp: TextUnit,
    val bodySp: TextUnit,
    val subtitleSp: TextUnit,
    val microSp: TextUnit,
    val kpiValueSp: TextUnit,
    val kpiLabelSp: TextUnit
) {
    val isUltraDense: Boolean
        get() = tier == LandscapeDensityTier.MICRO || scaleFactor < 0.86f

    companion object {
        fun compute(
            availableWidth: Dp,
            availableHeight: Dp,
            scaleMode: HudScaleMode
        ): OrbeHudMetrics {
            val w = availableWidth.value.coerceAtLeast(360f)
            val h = availableHeight.value.coerceAtLeast(280f)

            // Landscape-first auto scale: primarily bounded by real vertical height!
            val heightRatio = (h / 435f).coerceIn(0.72f, 1.15f)
            val widthRatio = (w / 860f).coerceIn(0.74f, 1.16f)
            val autoScale = min(heightRatio, widthRatio)
            val s = (autoScale * scaleMode.multiplier).coerceIn(0.68f, 1.20f)

            val tier = when {
                h < 365f -> LandscapeDensityTier.MICRO
                h < 435f -> LandscapeDensityTier.COMPACT
                h < 560f -> LandscapeDensityTier.STANDARD
                else -> LandscapeDensityTier.EXPANDED
            }

            fun sc(base: Float, minVal: Float, maxVal: Float): Dp =
                (base * s).coerceIn(minVal, maxVal).dp

            fun scSp(base: Float, minVal: Float, maxVal: Float): TextUnit =
                (base * (0.35f + 0.65f * s)).coerceIn(minVal, maxVal).sp

            val outerPadH = sc(7f, 4f, 10f)
            val outerPadV = sc(5f, 3f, 8f)

            val headerHeight = sc(35f, 30f, 44f)
            val headerAvatarSize = sc(24f, 20f, 30f)
            val settingsVisualSize = sc(33f, 29f, 40f)
            val settingsTouchSize = sc(38f, 34f, 44f)
            val headerEndClearance = settingsTouchSize + 6.dp

            val medallionVisualSize = sc(35f, 30f, 42f)
            val medallionTouchSize = sc(40f, 36f, 48f)
            val medallionGap = sc(7f, 4f, 11f)
            val quickAnchorVisualSize = sc(36f, 31f, 42f)

            // Radial arc mathematically bounded by available vertical height so it never hits the top header
            val maxSafeRadial = ((h - headerHeight.value - medallionTouchSize.value - 34f) * 0.62f).coerceIn(72f, 120f)
            val radialRadius = (sc(96f, 74f, 116f).value.coerceAtMost(maxSafeRadial)).dp
            val radialNodeVisualSize = sc(34f, 29f, 40f)
            val radialContainerSize = radialRadius + radialNodeVisualSize + 28.dp

            // Right-docked side panel width: preserves 55%-65% of the landscape map unobstructed!
            val targetSideW = (w * if (w >= 900f) 0.36f else 0.43f) * (0.90f + 0.10f * scaleMode.multiplier)
            val sidePanelWidth = targetSideW.coerceIn(264f, 392f).dp
            val targetCountryW = (w * if (w >= 900f) 0.34f else 0.40f) * (0.90f + 0.10f * scaleMode.multiplier)
            val countryPanelWidth = targetCountryW.coerceIn(252f, 364f).dp

            // Strict vertical budget between top header and bottom medallions -> ZERO collisions!
            val panelTopClearance = headerHeight + 5.dp
            val panelBottomClearance = medallionTouchSize + 4.dp
            val usableCenterH = (h - outerPadV.value * 2f - panelTopClearance.value - panelBottomClearance.value)
                .coerceAtLeast(156f)
            val sidePanelMaxHeight = usableCenterH.dp

            // Inner scrollable list budgets inside right-docked command drawers
            val drawerInnerListMaxHeight = (usableCenterH - sc(98f, 82f, 116f).value).coerceAtLeast(88f).dp
            val drawerTallListMaxHeight = (usableCenterH - sc(64f, 54f, 78f).value).coerceAtLeast(108f).dp
            val countryBodyMaxHeight = (usableCenterH - sc(74f, 60f, 88f).value).coerceAtLeast(102f).dp

            return OrbeHudMetrics(
                availableWidth = availableWidth,
                availableHeight = availableHeight,
                scaleMode = scaleMode,
                tier = tier,
                scaleFactor = s,
                outerPadH = outerPadH,
                outerPadV = outerPadV,
                headerHeight = headerHeight,
                headerAvatarSize = headerAvatarSize,
                settingsVisualSize = settingsVisualSize,
                settingsTouchSize = settingsTouchSize,
                headerEndClearance = headerEndClearance,
                medallionVisualSize = medallionVisualSize,
                medallionTouchSize = medallionTouchSize,
                medallionGap = medallionGap,
                quickAnchorVisualSize = quickAnchorVisualSize,
                radialRadius = radialRadius,
                radialNodeVisualSize = radialNodeVisualSize,
                radialContainerSize = radialContainerSize,
                sidePanelWidth = sidePanelWidth,
                countryPanelWidth = countryPanelWidth,
                panelTopClearance = panelTopClearance,
                panelBottomClearance = panelBottomClearance,
                sidePanelMaxHeight = sidePanelMaxHeight,
                drawerInnerListMaxHeight = drawerInnerListMaxHeight,
                drawerTallListMaxHeight = drawerTallListMaxHeight,
                countryBodyMaxHeight = countryBodyMaxHeight,
                drawerCornerRadius = sc(16f, 13f, 20f),
                cardCornerRadius = sc(10f, 8f, 13f),
                drawerPadH = sc(8f, 6f, 11f),
                drawerPadV = sc(6f, 5f, 9f),
                cardPadH = sc(7f, 5.5f, 9.5f),
                cardPadV = sc(5f, 3.5f, 7f),
                sectionGap = sc(5f, 3.5f, 7f),
                itemGap = sc(4f, 3f, 6f),
                actionButtonMinHeight = sc(29f, 26f, 35f),
                segmentedHeight = sc(26f, 23f, 31f),
                iconSizeSmall = sc(13f, 11f, 16f),
                iconSizeMedium = sc(16f, 14f, 20f),
                drawerTitleSp = scSp(12.4f, 10.8f, 14.5f),
                cardTitleSp = scSp(10.6f, 9.4f, 12.2f),
                bodySp = scSp(9.8f, 8.8f, 11.4f),
                subtitleSp = scSp(8.6f, 7.8f, 10.0f),
                microSp = scSp(7.8f, 7.0f, 9.0f),
                kpiValueSp = scSp(11.0f, 9.6f, 12.8f),
                kpiLabelSp = scSp(8.2f, 7.4f, 9.4f)
            )
        }
    }
}

val LocalHudMetrics = compositionLocalOf {
    OrbeHudMetrics.compute(
        availableWidth = 840.dp,
        availableHeight = 390.dp,
        scaleMode = HudScaleMode.AUTO
    )
}

@Composable
fun rememberOrbeHudMetrics(
    availableWidth: Dp,
    availableHeight: Dp,
    scaleMode: HudScaleMode
): OrbeHudMetrics = remember(availableWidth, availableHeight, scaleMode) {
    OrbeHudMetrics.compute(availableWidth, availableHeight, scaleMode)
}
