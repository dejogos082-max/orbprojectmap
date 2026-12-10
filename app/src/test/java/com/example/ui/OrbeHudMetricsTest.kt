package com.example.ui

import androidx.compose.ui.unit.dp
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Verifies v1.15 landscape-first real-viewport adaptive HUD metrics across phone and tablet screens.
 */
class OrbeHudMetricsTest {

    @Test
    fun landscapeViewportsGuaranteeZeroVerticalOverlapAndUnobstructedMap() {
        val viewports = listOf(
            640.dp to 340.dp,  // Short compact landscape phone
            840.dp to 390.dp,  // Modern flagship landscape phone
            915.dp to 412.dp,  // Large landscape phone
            1280.dp to 800.dp  // Landscape tablet
        )

        for ((width, height) in viewports) {
            for (mode in HudScaleMode.entries) {
                val m = OrbeHudMetrics.compute(width, height, mode)

                // Top header + side panel + bottom medallions + outer vertical padding must never exceed viewport height
                val totalVerticalBudget = (m.outerPadV * 2) +
                    m.panelTopClearance +
                    m.sidePanelMaxHeight +
                    m.panelBottomClearance
                assertTrue(
                    "Vertical overflow for $width x $height ($mode): $totalVerticalBudget > $height",
                    totalVerticalBudget <= height + 1.dp
                )

                // Side drawer leaves at least 50% of landscape map width visible
                val mapVisibleRatio = 1f - (m.sidePanelWidth.value / width.value)
                assertTrue(
                    "Side panel too wide for $width x $height ($mode): visible=$mapVisibleRatio",
                    mapVisibleRatio >= 0.50f
                )

                // Radial menu radius never reaches the top header
                assertTrue(
                    "Radial menu too tall for $width x $height ($mode)",
                    m.radialRadius.value < (height.value - m.headerHeight.value)
                )

                // Inner scrollable list budget is always positive and bounded within sidePanelMaxHeight
                assertTrue(m.drawerInnerListMaxHeight >= 88.dp)
                assertTrue(m.drawerInnerListMaxHeight < m.sidePanelMaxHeight)
                assertTrue(m.countryBodyMaxHeight >= 100.dp)
                assertTrue(m.countryBodyMaxHeight < m.sidePanelMaxHeight)
            }
        }
    }

    @Test
    fun hudScaleModesOrderMonotonicallyAndRoundTripPrefKeys() {
        val ultra = OrbeHudMetrics.compute(840.dp, 390.dp, HudScaleMode.ULTRA_COMPACT)
        val compact = OrbeHudMetrics.compute(840.dp, 390.dp, HudScaleMode.COMPACT)
        val auto = OrbeHudMetrics.compute(840.dp, 390.dp, HudScaleMode.AUTO)
        val comfortable = OrbeHudMetrics.compute(840.dp, 390.dp, HudScaleMode.COMFORTABLE)

        assertTrue(ultra.scaleFactor < compact.scaleFactor)
        assertTrue(compact.scaleFactor < auto.scaleFactor)
        assertTrue(auto.scaleFactor < comfortable.scaleFactor)

        HudScaleMode.entries.forEach { preset ->
            assertEquals(preset, HudScaleMode.fromPrefKey(preset.prefKey))
        }
        assertEquals(HudScaleMode.AUTO, HudScaleMode.fromPrefKey(null))
        assertEquals(HudScaleMode.AUTO, HudScaleMode.fromPrefKey("unknown"))
    }
}
