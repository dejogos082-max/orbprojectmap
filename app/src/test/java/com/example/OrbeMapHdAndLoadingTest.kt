package com.example

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.example.cache.DeviceMemoryBudget
import com.example.cache.OrbeCacheManager
import com.example.geo.CapitalCoordinatesCatalog
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldRect
import com.example.graphics.AssetLoadProgress
import com.example.graphics.AssetLoadStage
import com.example.graphics.MapAssetCoordinator
import com.example.graphics.WorldTextureBaker
import com.example.ui.MapUiState
import com.example.ui.QualityMode
import com.example.ui.ScreenSpaceLabelEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class OrbeMapHdAndLoadingTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "orbe_cache").deleteRecursively()
    }

    @Test
    fun `four quality tiers define progressive resolutions with High default and Ultra 4K`() {
        assertEquals(QualityMode.HIGH, MapUiState().qualityMode)
        assertEquals(0, QualityMode.LOW.tier)
        assertEquals(1, QualityMode.MEDIUM.tier)
        assertEquals(2, QualityMode.HIGH.tier)
        assertEquals(3, QualityMode.ULTRA.tier)
        assertEquals(QualityMode.HIGH, QualityMode.fromTier(99))
        assertEquals(QualityMode.ULTRA, QualityMode.fromTier(3))

        val (lowW, lowH) = WorldTextureBaker.resolveGlobalTerrainDimensions(WorldTextureBaker.TIER_LOW, 512L)
        val (medW, medH) = WorldTextureBaker.resolveGlobalTerrainDimensions(WorldTextureBaker.TIER_MEDIUM, 512L)
        val (highW, highH) = WorldTextureBaker.resolveGlobalTerrainDimensions(WorldTextureBaker.TIER_HIGH, 512L)
        val (ultraW, ultraH) = WorldTextureBaker.resolveGlobalTerrainDimensions(WorldTextureBaker.TIER_ULTRA, 512L)
        val (ultraConstrainedW, ultraConstrainedH) = WorldTextureBaker.resolveGlobalTerrainDimensions(
            WorldTextureBaker.TIER_ULTRA,
            256L
        )

        assertEquals(1280, lowW)
        assertEquals(667, lowH)
        assertEquals(1920, medW)
        assertEquals(1000, medH)
        assertEquals(2560, highW)
        assertEquals(1333, highH)
        assertEquals(4096, ultraW)
        assertEquals(2133, ultraH)
        assertEquals(3840, ultraConstrainedW)
        assertEquals(2000, ultraConstrainedH)
        assertTrue("Resolution strictly increases from Low -> Medium -> High -> Ultra", lowW < medW && medW < highW && highW < ultraW)
        assertTrue("Cache schema bumped to >= 8", OrbeCacheManager.CURRENT_SCHEMA_VERSION >= 8)
    }

    @Test
    fun `relief calibration is significantly lighter across all tiers while physical elevation stays intact`() {
        for (tier in WorldTextureBaker.TIER_LOW..WorldTextureBaker.TIER_ULTRA) {
            val globalCal = WorldTextureBaker.reliefCalibrationForTier(tier, isRegionalClosePass = false)
            val closeCal = WorldTextureBaker.reliefCalibrationForTier(tier, isRegionalClosePass = true)

            assertTrue("Global slopeScale must stay natural and non-exaggerated (tier=$tier)", globalCal.slopeScale in 1.4f..2.9f)
            assertTrue("Global shadeGain must stay subtle (tier=$tier)", globalCal.shadeGain in 0.35f..0.72f)
            assertTrue("Global minShade avoids harsh dark trenches (tier=$tier)", globalCal.minShade >= 0.75f)
            assertTrue("Global maxShade avoids blown-out white peaks (tier=$tier)", globalCal.maxShade <= 1.24f)
            assertTrue("Capital relief cap stays whisper-low (tier=$tier)", globalCal.capitalReliefCap <= 0.02f)
            assertTrue("Urban fabric blend stays natural (tier=$tier)", globalCal.urbanBlendStrength in 0.20f..0.60f)

            assertTrue("Close LOD pass keeps refined micro detail without excess slope", closeCal.slopeScale <= 3.10f)
            assertTrue("Close LOD pass increases microWeight vs global", closeCal.microWeight >= globalCal.microWeight)
        }

        // Physical elevation model used by Stage 2.5 remains accurate
        val himalayaMeters = WorldTextureBaker.sampleModelElevationMeters(86.9f, 27.98f)
        val coastalAmazonMeters = WorldTextureBaker.sampleModelElevationMeters(-50.0f, -1.5f)
        assertTrue("Himalayas remain high-altitude in elevation model ($himalayaMeters m)", himalayaMeters > 3000f)
        assertTrue("Amazon lowland remains low-altitude ($coastalAmazonMeters m)", coastalAmazonMeters < 600f)
    }

    @Test
    fun `verifiable capitals and urban centers map accurately without random placement`() {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        assertTrue("Document must contain countries", doc.countries.isNotEmpty())
        assertTrue("Verified urban centers must be projected onto document", doc.urbanCenters.isNotEmpty())

        val bra = doc.countries.firstOrNull { it.id == "BRA" }
        assertNotNull("Brazil present in fallback dataset", bra)
        assertNotNull("Brazil must have verified Brasília capital coordinate", bra!!.capitalCoord)
        assertEquals("Brasília", bra.capitalCoord!!.namePt)
        assertEquals(-47.88f, bra.capitalCoord!!.lon, 0.05f)
        assertEquals(-15.79f, bra.capitalCoord!!.lat, 0.05f)

        val jpn = doc.countries.firstOrNull { it.id == "JPN" }
        assertNotNull(jpn)
        assertNotNull("Japan must have verified Tokyo coordinate", jpn!!.capitalCoord)
        assertEquals("Tóquio", jpn.capitalCoord!!.namePt)

        // Territories without permanent sovereign capital or unknown codes must NOT invent random coordinates
        val ata = doc.countries.firstOrNull { it.id == "ATA" }
        if (ata != null) {
            assertNull("Antarctica must not invent a capital coordinate", ata.capitalCoord)
        }
        assertNull("Unknown country ID must never produce a synthetic coordinate", CapitalCoordinatesCatalog.lookupCapital("ZZZ", "Desconhecido"))
        assertTrue("Catalog covers wide global capitals set", CapitalCoordinatesCatalog.knownCapitalCount() >= 150)
    }

    @Test
    fun `coordinated preloader initializes directly in Ultra and switches Low Ultra Low Ultra cleanly`() = runBlocking {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val cacheManager = OrbeCacheManager(context)
        val coordinator = MapAssetCoordinator(context, cacheManager)
        val budget = DeviceMemoryBudget(
            totalRamMb = 6144L,
            availRamMb = 3072L,
            memoryClassMb = 512,
            isLowRamDevice = false,
            maxRegionalTilesInRam = 12,
            maxRegionalTilesOnDisk = 24
        )

        // 1) Direct cold start in ULTRA 4K (no prior Low/Medium/High load!)
        val ultraProgressEvents = mutableListOf<AssetLoadProgress>()
        val ultraPrepared = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_ULTRA,
            memoryBudget = budget,
            onProgress = { ultraProgressEvents.add(it) }
        )

        assertTrue("Progress must emit real multi-stage updates", ultraProgressEvents.size >= 5)
        assertEquals(AssetLoadStage.READY, ultraProgressEvents.last().stage)
        assertEquals(1f, ultraProgressEvents.last().fraction, 0.001f)
        assertTrue(
            "Progress units must be non-decreasing",
            ultraProgressEvents.zipWithNext().all { (a, b) -> b.completedUnits >= a.completedUnits }
        )
        assertEquals(WorldTextureBaker.TIER_ULTRA, ultraPrepared.bakedTextures.qualityTier)
        assertTrue(
            "Direct Ultra launch must allocate true Ultra HD texture (width=${ultraPrepared.bakedTextures.terrainRelief.width})",
            ultraPrepared.bakedTextures.terrainRelief.width >= 3840
        )
        assertTrue(
            "All countries must pass integrity check on direct Ultra launch (invalid=${ultraPrepared.integrityReport.invalidCountryIds})",
            ultraPrepared.integrityReport.allCountriesValid
        )
        assertEquals(doc.countries.size, ultraPrepared.integrityReport.validCountries)

        // 2) Switch Ultra -> Low
        val lowPrepared = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_LOW,
            memoryBudget = budget
        )
        assertEquals(WorldTextureBaker.TIER_LOW, lowPrepared.bakedTextures.qualityTier)
        assertEquals(1280, lowPrepared.bakedTextures.terrainRelief.width)
        assertTrue("All countries remain valid after Ultra -> Low", lowPrepared.integrityReport.allCountriesValid)
        assertSame("Base HD textures must stay single shared instance (no duplicate RAM copies)", ultraPrepared.baseTextures, lowPrepared.baseTextures)
        assertSame("Bathymetry bitmap must be reused across quality tiers", ultraPrepared.bakedTextures.bathymetry, lowPrepared.bakedTextures.bathymetry)

        // 3) Switch Low -> Medium -> High -> Ultra (warm cache hit on Ultra!)
        val medPrepared = coordinator.prepareMapBundle(doc, WorldTextureBaker.TIER_MEDIUM, budget)
        val highPrepared = coordinator.prepareMapBundle(doc, WorldTextureBaker.TIER_HIGH, budget)
        val ultraAgain = coordinator.prepareMapBundle(doc, WorldTextureBaker.TIER_ULTRA, budget)

        assertEquals(1920, medPrepared.bakedTextures.terrainRelief.width)
        assertTrue(highPrepared.bakedTextures.terrainRelief.width in 2048..2560)
        assertTrue(ultraAgain.bakedTextures.terrainRelief.width >= 3840)
        assertTrue("Returning to Ultra should reuse warm persisted cache", ultraAgain.isWarmHit)
        assertTrue("All countries valid on Medium", medPrepared.integrityReport.allCountriesValid)
        assertTrue("All countries valid on High", highPrepared.integrityReport.allCountriesValid)
        assertTrue("All countries valid on Ultra -> Low -> Ultra", ultraAgain.integrityReport.allCountriesValid)

        // 4) Stale generation must cancel safely without mutating active bundle
        val staleGen = coordinator.currentGeneration()
        val newerGen = coordinator.nextGeneration()
        assertTrue(newerGen > staleGen)
        var cancelled = false
        try {
            coordinator.prepareMapBundle(
                doc = doc,
                requestedQualityTier = WorldTextureBaker.TIER_LOW,
                memoryBudget = budget,
                generation = staleGen
            )
        } catch (_: CancellationException) {
            cancelled = true
        }
        assertTrue("Superseded generation must cancel safely", cancelled)
        assertEquals(WorldTextureBaker.TIER_ULTRA, coordinator.currentActiveBaked()?.qualityTier)

        coordinator.releaseAll()
        assertNull("releaseAll clears active baked bundle cleanly", coordinator.currentActiveBaked())
    }

    @Test
    fun `fixed screen space country labels stay constant across zoom and capitals reveal smoothly`() {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val bra = doc.countries.first { it.id == "BRA" }
        val engine = ScreenSpaceLabelEngine()
        val density = 3.0f
        val expectedNormalPx = ScreenSpaceLabelEngine.NORMAL_LABEL_DP * density
        val expectedSelectedPx = ScreenSpaceLabelEngine.SELECTED_LABEL_DP * density

        val screenW = 1080f
        val screenH = 2200f
        val baseFitZoom = screenW / doc.width
        val zoomRelLevels = listOf(1.0f, 1.4f, 2.2f, 3.2f, 4.5f)

        for (zoomRel in zoomRelLevels) {
            val camZoom = baseFitZoom * zoomRel
            val halfWorldW = (screenW * 0.5f) / camZoom
            val halfWorldH = (screenH * 0.5f) / camZoom
            val visible = WorldRect(
                bra.labelX - halfWorldW,
                bra.labelY - halfWorldH,
                bra.labelX + halfWorldW,
                bra.labelY + halfWorldH
            )

            engine.ensureUpToDate(
                doc = doc,
                camX = bra.labelX,
                camY = bra.labelY,
                camZoom = camZoom,
                zoomRel = zoomRel,
                w = screenW,
                h = screenH,
                density = density,
                selectedCountryId = "BRA",
                visibleWorld = visible,
                isCameraMoving = false
            )

            assertTrue("At least selected country label must be placed at zoomRel=$zoomRel", engine.labelCount >= 1)
            val placed = (0 until engine.labelCount).map { engine.placedLabels[it] }
            val selectedLabel = placed.firstOrNull { it.countryId == "BRA" && it.isSelected }
            assertNotNull("Selected country must always be placed in highlight at zoomRel=$zoomRel", selectedLabel)
            assertEquals(
                "Selected label font size MUST stay strictly constant in screen-space px at zoomRel=$zoomRel",
                expectedSelectedPx,
                selectedLabel!!.textSizePx,
                0.001f
            )

            for (label in placed) {
                if (!label.isSelected) {
                    assertEquals(
                        "Non-selected label '${label.countryId}' MUST keep fixed screen-space px at zoomRel=$zoomRel",
                        expectedNormalPx,
                        label.textSizePx,
                        0.001f
                    )
                }
            }

            if (zoomRel < ScreenSpaceLabelEngine.SELECTED_CAPITAL_FADE_START_ZOOM) {
                assertEquals("Capitals must stay hidden at global zoom (zoomRel=$zoomRel)", 0, engine.capitalCount)
            } else if (zoomRel >= 2.8f) {
                assertTrue("Verified capitals must reveal smoothly at close zoom (zoomRel=$zoomRel)", engine.capitalCount >= 1)
                val braCap = (0 until engine.capitalCount)
                    .map { engine.placedCapitals[it] }
                    .firstOrNull { it.countryId == "BRA" }
                assertNotNull("Brasília marker must appear when zoomed into Brazil", braCap)
                assertEquals(1f, braCap!!.alpha, 0.01f)
            }
        }

        // Edge-clamping check: panning Brazil close to left/top edge keeps selected pill within safe HUD margins
        val closeZoom = baseFitZoom * 2.5f
        val offCenterCamX = bra.labelX + (screenW * 0.48f) / closeZoom
        val offCenterCamY = bra.labelY + (screenH * 0.48f) / closeZoom
        val visibleEdge = WorldRect(0f, 0f, doc.width, doc.height)
        engine.ensureUpToDate(
            doc = doc,
            camX = offCenterCamX,
            camY = offCenterCamY,
            camZoom = closeZoom,
            zoomRel = 2.5f,
            w = screenW,
            h = screenH,
            density = density,
            selectedCountryId = "BRA",
            visibleWorld = visibleEdge,
            isCameraMoving = false
        )
        val clamped = (0 until engine.labelCount).map { engine.placedLabels[it] }.first { it.isSelected }
        assertTrue("Selected label left edge must stay inside screen margin", clamped.sx - clamped.boxHalfW >= 0f)
        assertTrue("Selected label top edge must stay below top HUD safe area", clamped.sy - clamped.boxHalfH >= 70f * density)
    }

    @Test
    fun `hd asset and terrain allocation failures recover via safe fallback with zero invisible countries`() = runBlocking {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val cacheManager = OrbeCacheManager(context)
        val coordinator = MapAssetCoordinator(context, cacheManager)
        val budget = DeviceMemoryBudget(
            totalRamMb = 4096L,
            availRamMb = 2048L,
            memoryClassMb = 256,
            isLowRamDevice = false,
            maxRegionalTilesInRam = 8,
            maxRegionalTilesOnDisk = 16
        )

        // Case A: Ultra allocation fails + HD base assets fail -> graceful downgrade to High with synthetic fallback textures
        val downgraded = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_ULTRA,
            memoryBudget = budget,
            forceRebuild = true,
            failBaseAssetsForTest = setOf("img_urban_fabric_hd", "img_terrain_micro_hd"),
            simulateTerrainFailureForTiers = setOf(WorldTextureBaker.TIER_ULTRA)
        )

        assertEquals(WorldTextureBaker.TIER_ULTRA, downgraded.integrityReport.requestedQualityTier)
        assertEquals(WorldTextureBaker.TIER_HIGH, downgraded.integrityReport.activeQualityTier)
        assertTrue("Fallback must be explicitly flagged", downgraded.integrityReport.fallbackUsed)
        assertTrue("Fallback reasons must be recorded", downgraded.integrityReport.fallbackReasons.size >= 2)
        assertTrue("All countries must remain visible after fallback", downgraded.integrityReport.allCountriesValid)
        assertFalse(downgraded.bakedTextures.terrainRelief.isRecycled)

        // Case B: ALL terrain tiers fail -> emergency vector fallback guarantees 100% visible countries
        val emergency = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_ULTRA,
            memoryBudget = budget,
            forceRebuild = true,
            simulateTerrainFailureForTiers = setOf(
                WorldTextureBaker.TIER_LOW,
                WorldTextureBaker.TIER_MEDIUM,
                WorldTextureBaker.TIER_HIGH,
                WorldTextureBaker.TIER_ULTRA
            )
        )

        assertTrue("Emergency vector fallback must flag fallbackUsed", emergency.integrityReport.fallbackUsed)
        assertTrue("Zero invisible countries even under total HD texture failure", emergency.integrityReport.allCountriesValid)
        assertEquals(doc.countries.size, emergency.integrityReport.validCountries)
        coordinator.releaseAll()
    }
}
