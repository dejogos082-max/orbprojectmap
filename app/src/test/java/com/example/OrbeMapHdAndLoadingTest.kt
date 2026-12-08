package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.cache.DeviceMemoryBudget
import com.example.cache.OrbeCacheManager
import com.example.geo.CapitalCoordinatesCatalog
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.WorldRect
import com.example.graphics.AssetLoadProgress
import com.example.graphics.AssetLoadStage
import com.example.graphics.CapitalSatelliteRepository
import com.example.graphics.MapAssetCoordinator
import com.example.graphics.WorldTextureBaker
import com.example.ui.MapUiState
import com.example.ui.QualityMode
import com.example.ui.ScreenSpaceLabelEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import java.io.ByteArrayOutputStream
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
        assertTrue("Cache schema bumped to >= 10", OrbeCacheManager.CURRENT_SCHEMA_VERSION >= 10)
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

    @Test
    fun `switching to Ultra with mandatory purge recycles old tier bitmaps and caches Ultra 4K heightMap and CoastSdf`() = runBlocking {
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

        // Start on High tier first
        val highPrepared = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_HIGH,
            memoryBudget = budget
        )
        val oldHighTerrain = highPrepared.bakedTextures.terrainRelief
        assertFalse("High terrain bitmap should be active prior to Ultra purge", oldHighTerrain.isRecycled)

        // Switch obligatorily into Ultra with purgePreviousBeforeLoad = true
        val progressEvents = mutableListOf<AssetLoadProgress>()
        val ultraPrepared = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_ULTRA,
            memoryBudget = budget,
            purgePreviousBeforeLoad = true,
            onProgress = { progressEvents.add(it) }
        )

        assertTrue(
            "Mandatory purge must emit PURGING_PREVIOUS stage",
            progressEvents.any { it.stage == AssetLoadStage.PURGING_PREVIOUS }
        )
        assertTrue(
            "Ultra build must emit COAST_SDF stage",
            progressEvents.any { it.stage == AssetLoadStage.COAST_SDF }
        )
        assertEquals(AssetLoadStage.READY, progressEvents.last().stage)
        assertTrue("Previous High terrain bitmap must be recycled by mandatory purge", oldHighTerrain.isRecycled)
        assertEquals(WorldTextureBaker.TIER_ULTRA, ultraPrepared.bakedTextures.qualityTier)
        assertTrue(
            "Ultra terrain must be 4K-class (>= 3840px wide), was ${ultraPrepared.bakedTextures.terrainRelief.width}",
            ultraPrepared.bakedTextures.terrainRelief.width >= 3840
        )
        assertNotNull("Ultra on API 34 must produce 16-bit shader heightMap", ultraPrepared.bakedTextures.heightMap)
        assertNotNull("Ultra must produce coordinated CoastSdf", ultraPrepared.bakedTextures.coastSdf)
        assertEquals(3072, ultraPrepared.bakedTextures.coastSdf!!.width)
        assertEquals(3072, ultraPrepared.integrityReport.coastSdfWidth)
        assertTrue("All countries must pass integrity validation in Ultra", ultraPrepared.integrityReport.allCountriesValid)

        // Warm cache check: re-entering Ultra after High must hit persisted schema v9 cache (terrain + heightMap + coastSdf)
        coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_HIGH,
            memoryBudget = budget
        )
        val ultraWarm = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_ULTRA,
            memoryBudget = budget,
            purgePreviousBeforeLoad = true
        )
        assertTrue("Second Ultra switch must hit warm persisted v9 cache", ultraWarm.isWarmHit)
        assertNotNull("Warm Ultra hit must restore heightMap from disk", ultraWarm.bakedTextures.heightMap)
        assertNotNull("Warm Ultra hit must restore CoastSdf from disk", ultraWarm.bakedTextures.coastSdf)
        assertEquals(3072, ultraWarm.bakedTextures.coastSdf!!.width)

        coordinator.releaseAll()
    }

    @Test
    fun `biome coastal beach shading renders warm sand in tropics and cool ice frost at poles`() {
        val jungleGreen = Color.rgb(48, 92, 54)
        val desertTan = Color.rgb(188, 160, 120)
        val polarSlate = Color.rgb(156, 174, 186)

        // Tropical low shoreline -> warm golden-coral beach (R > G > B and much brighter than forest)
        val tropicalBeach = WorldTextureBaker.applyCoastalBeachColor(
            baseRgb = jungleGreen,
            lat = -12.0f,
            elev = 0.04f,
            shoreWorld = 0.25f,
            maxBeachW = 2.6f,
            grain = 0.55f,
            isPolarCap = false
        )
        val tr = Color.red(tropicalBeach)
        val tg = Color.green(tropicalBeach)
        val tb = Color.blue(tropicalBeach)
        assertTrue("Tropical beach must brighten strongly into warm sand ($tr,$tg,$tb)", tr > 155 && tr > tg && tg > tb)

        // Arid desert coast -> luminous pale sand
        val aridBeach = WorldTextureBaker.applyCoastalBeachColor(
            baseRgb = desertTan,
            lat = 23.0f,
            elev = 0.03f,
            shoreWorld = 0.2f,
            maxBeachW = 2.6f,
            grain = 0.5f,
            isPolarCap = false
        )
        assertTrue("Arid coast must shift toward pale dune sand", Color.red(aridBeach) > 210 && Color.green(aridBeach) > 190)

        // Polar ice cap -> crisp cool ice-white (B >= G >= R, zero warm yellow sand!)
        val polarEdge = WorldTextureBaker.applyCoastalBeachColor(
            baseRgb = polarSlate,
            lat = -74.0f,
            elev = 0.08f,
            shoreWorld = 0.2f,
            maxBeachW = 2.6f,
            grain = 0.5f,
            isPolarCap = true
        )
        val pr = Color.red(polarEdge)
        val pg = Color.green(polarEdge)
        val pb = Color.blue(polarEdge)
        assertTrue("Polar coast must remain cool glacial ice ($pr,$pg,$pb), never yellow sand", pb >= pg && pg >= pr && pb > 195)

        // Steep coastal mountain -> slate/granite cliff instead of bright beach sand
        val cliffCoast = WorldTextureBaker.applyCoastalBeachColor(
            baseRgb = jungleGreen,
            lat = -22.0f,
            elev = 0.42f,
            shoreWorld = 0.2f,
            maxBeachW = 2.6f,
            grain = 0.5f,
            isPolarCap = false
        )
        assertTrue("Steep coastal mountain must render darker rocky cliff rather than bright sand", Color.red(cliffCoast) < 130)

        // Far inland pixel -> strictly unmodified
        val inland = WorldTextureBaker.applyCoastalBeachColor(
            baseRgb = jungleGreen,
            lat = -12.0f,
            elev = 0.04f,
            shoreWorld = 4.0f,
            maxBeachW = 2.6f,
            grain = 0.5f,
            isPolarCap = false
        )
        assertEquals("Pixels inland beyond beach width must remain unchanged", jungleGreen, inland)
    }

    @Test
    fun `capital satellite repository maps WGS84 to Mercator tiles masks organically caches offline and degrades safely`() = runBlocking {
        // 1) Deterministic Web Mercator slippy-map tile coordinate check (z = 12, n = 4096)
        val brasiliaTile = CapitalSatelliteRepository.latLonToMercatorTile(lonDeg = -47.8825f, latDeg = -15.7942f, zoom = 12)
        assertEquals(12, brasiliaTile.zoom)
        assertEquals(1503, brasiliaTile.x)
        assertEquals(2230, brasiliaTile.y)
        assertEquals(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/12/2230/1503",
            CapitalSatelliteRepository.buildEsriWorldImageryUrl(brasiliaTile)
        )

        val tokyoTile = CapitalSatelliteRepository.latLonToMercatorTile(lonDeg = 139.6917f, latDeg = 35.6895f, zoom = 12)
        assertEquals(3637, tokyoTile.x)
        assertEquals(1612, tokyoTile.y)

        // 2) Organic biome-harmonized satellite mask: 256x256, opaque core, transparent outer corners, biome color match
        val rawSat = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        rawSat.eraseColor(Color.rgb(168, 154, 132))
        val amazonGreenBiome = WorldTextureBaker.sampleCapitalBiomeRgb(-60.0f, -3.1f)
        val arabianDesertBiome = WorldTextureBaker.sampleCapitalBiomeRgb(46.67f, 24.71f)
        val maskedLush = CapitalSatelliteRepository.applyOrganicSatelliteMask(
            src = rawSat,
            seedHash = "BRA".hashCode(),
            biomeRgb = amazonGreenBiome,
            latDeg = -15.79f
        )
        val maskedArid = CapitalSatelliteRepository.applyOrganicSatelliteMask(
            src = rawSat,
            seedHash = "SAU".hashCode(),
            biomeRgb = arabianDesertBiome,
            latDeg = 24.71f
        )
        assertEquals(256, CapitalSatelliteRepository.MASKED_PATCH_SIZE)
        assertEquals(CapitalSatelliteRepository.MASKED_PATCH_SIZE, maskedLush.width)
        assertEquals(CapitalSatelliteRepository.MASKED_PATCH_SIZE, maskedLush.height)
        val centerPxLush = maskedLush.getPixel(maskedLush.width / 2, maskedLush.height / 2)
        val centerPxArid = maskedArid.getPixel(maskedArid.width / 2, maskedArid.height / 2)
        val centerAlpha = Color.alpha(centerPxLush)
        val cornerAlpha = Color.alpha(maskedLush.getPixel(0, 0))
        val cornerBRAlpha = Color.alpha(maskedLush.getPixel(maskedLush.width - 1, maskedLush.height - 1))
        val outerRingAlpha = Color.alpha(maskedLush.getPixel(maskedLush.width / 2, 16))
        assertTrue("Satellite city core must be richly visible ($centerAlpha)", centerAlpha >= 215)
        assertTrue("Outer sprawl ring must dissolve softly below core ($outerRingAlpha < $centerAlpha)", outerRingAlpha < centerAlpha / 2)
        assertEquals("Top-left corner must be fully transparent (no square seam)", 0, cornerAlpha)
        assertEquals("Bottom-right corner must be fully transparent (no square seam)", 0, cornerBRAlpha)
        assertTrue(
            "Arid capital harmonization must be noticeably warmer/sandier than lush tropical capital",
            Color.red(centerPxArid) > Color.red(centerPxLush) + 25
        )
        maskedLush.recycle()
        maskedArid.recycle()

        // Encode synthetic PNG payload for injected fetcher
        val pngBytes = ByteArrayOutputStream().use { baos ->
            rawSat.compress(Bitmap.CompressFormat.PNG, 100, baos)
            baos.toByteArray()
        }
        rawSat.recycle()

        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val braCap = doc.countries.first { it.id == "BRA" }.capitalCoord!!
        val jpnCap = doc.countries.first { it.id == "JPN" }.capitalCoord!!

        val repoScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        try {
            var fetchCalls = 0
            val onlineRepo = CapitalSatelliteRepository(
                context = context,
                scope = repoScope,
                tileFetcher = { _, _, _ ->
                    fetchCalls++
                    pngBytes
                }
            )

            // Cold fetch -> masks, stores in RAM + private offline disk cache
            val fetched = onlineRepo.loadOrFetchCapital(braCap)
            assertNotNull("Online capital satellite fetch must succeed", fetched)
            assertEquals(1, fetchCalls)
            assertEquals(1, onlineRepo.cachedDiskCapitalCount())
            assertNotNull("Sync draw lookup must immediately return RAM-cached bitmap", onlineRepo.getLoadedCapitalSatellite("BRA"))

            // Evict RAM + instantiate strictly offline repo (fetcher returns null) -> must reload seamlessly from disk!
            onlineRepo.clearRamCache()
            assertNull(onlineRepo.getLoadedCapitalSatellite("BRA"))

            val offlineRepo = CapitalSatelliteRepository(
                context = context,
                scope = repoScope,
                tileFetcher = { _, _, _ -> null }
            )
            val fromDisk = offlineRepo.loadOrFetchCapital(braCap)
            assertNotNull("Cached capital satellite must reload offline from disk", fromDisk)
            assertEquals(0, Color.alpha(fromDisk!!.getPixel(0, 0)))

            // Uncached capital while offline -> returns null cleanly without throwing so local HD urban fabric stays visible
            val offlineUncached = offlineRepo.loadOrFetchCapital(jpnCap)
            assertNull("Uncached capital while offline must return null gracefully", offlineUncached)
        } finally {
            repoScope.cancel()
        }
    }

    @Test
    fun `amazon and global forest biomes apply unique canopy textures natural relief and meandering river corridors`() = runBlocking {
        // 1) Bundled unique HD forest textures decode cleanly without fallback
        val base = WorldTextureBaker.loadBaseTextures(context)
        assertFalse(base.rainforestCanopy.isRecycled)
        assertFalse(base.borealForest.isRecycled)
        assertEquals(512, base.rainforestCanopyW)
        assertEquals(512, base.borealForestW)
        assertTrue("No fallback expected for bundled forest textures: ${base.fallbackReasons}", base.fallbackReasons.isEmpty())

        // 2) Geographic forest classification across Amazon, Congo, Siberia Taiga, Europe Temperate, and Sahara Desert
        val amazon = WorldTextureBaker.evaluateForestBiome(lon = -62.0f, lat = -3.5f, elev = 0.06f, ix = -62f, iy = -3.5f)
        val congo = WorldTextureBaker.evaluateForestBiome(lon = 21.0f, lat = -0.5f, elev = 0.08f, ix = 21f, iy = -0.5f)
        val siberiaTaiga = WorldTextureBaker.evaluateForestBiome(lon = 100.0f, lat = 61.0f, elev = 0.12f, ix = 100f, iy = 61f)
        val europeForest = WorldTextureBaker.evaluateForestBiome(lon = 10.0f, lat = 49.0f, elev = 0.10f, ix = 10f, iy = 49f)
        val sahara = WorldTextureBaker.evaluateForestBiome(lon = 12.0f, lat = 23.0f, elev = 0.10f, ix = 12f, iy = 23f)
        val highAndesPeak = WorldTextureBaker.evaluateForestBiome(lon = -70.0f, lat = -16.0f, elev = 0.72f, ix = -70f, iy = -16f)

        assertTrue("Amazon core must carry strong tropical rainforest weight (${amazon.tropicalWeight})", amazon.tropicalWeight > 0.70f)
        assertTrue("Congo core must carry strong tropical rainforest weight (${congo.tropicalWeight})", congo.tropicalWeight > 0.70f)
        assertTrue("Siberia must classify primarily as boreal taiga (${siberiaTaiga.borealWeight})", siberiaTaiga.borealWeight > 0.55f)
        assertTrue("Central Europe must carry temperate forest weight (${europeForest.temperateWeight})", europeForest.temperateWeight > 0.40f)
        assertEquals("Sahara desert must have zero forest canopy weight", 0f, sahara.tropicalWeight + sahara.borealWeight + sahara.temperateWeight, 0.02f)
        assertEquals("High alpine peaks must suppress forest canopy completely", 0f, highAndesPeak.tropicalWeight + highAndesPeak.borealWeight, 0.01f)

        // 3) Natural canopy crown relief lifts lowland rainforest gently without turning it into mountains,
        // while Amazon river channel carves below adjacent canopy banks
        val baseLowlandElev = 0.08f
        val lushCrownTex = Color.rgb(66, 138, 62)
        val amazonCanopyOnly = amazon.copy(riverFactor = 0f)
        val amazonRiverChannel = amazon.copy(riverFactor = 0.90f, isAmazonBasin = true)

        val canopyElev = WorldTextureBaker.applyForestCanopyElevation(
            baseElev = baseLowlandElev,
            canopyTexRgb = lushCrownTex,
            forestInfo = amazonCanopyOnly,
            crownCluster = 0.75f,
            isRegionalClosePass = false
        )
        val riverElev = WorldTextureBaker.applyForestCanopyElevation(
            baseElev = baseLowlandElev,
            canopyTexRgb = lushCrownTex,
            forestInfo = amazonRiverChannel,
            crownCluster = 0.50f,
            isRegionalClosePass = false
        )
        assertTrue("Rainforest canopy must add gentle positive crown relief ($canopyElev)", canopyElev in 0.11f..0.19f)
        assertTrue("Amazon river channel must carve cleanly below surrounding canopy ($riverElev < $canopyElev)", riverElev < baseLowlandElev)

        // 4) Visual modulation enriches Amazon foliage emerald depth and paints deep teal-alluvial river channel
        val flatBase = Color.rgb(62, 86, 60)
        val lushRgb = WorldTextureBaker.applyForestCanopyVisuals(flatBase, lushCrownTex, amazonCanopyOnly, crownCluster = 0.7f)
        val riverRgb = WorldTextureBaker.applyForestCanopyVisuals(flatBase, lushCrownTex, amazonRiverChannel, crownCluster = 0.5f)
        assertTrue("Amazon rainforest canopy must stay rich green (G > R and G > B)", Color.green(lushRgb) > Color.red(lushRgb) + 20)
        assertTrue("Amazon river channel must shift toward deeper blue-teal vs canopy", Color.blue(riverRgb) > Color.blue(lushRgb) + 10)
    }
}
