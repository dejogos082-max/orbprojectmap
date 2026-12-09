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
import com.example.geo.GeoMath
import com.example.geo.WorldRect
import com.example.graphics.AssetLoadProgress
import com.example.graphics.AssetLoadStage
import com.example.graphics.BakedWorldTextures
import com.example.graphics.CapitalLandmarkId
import com.example.graphics.CapitalLandmarkRepository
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
        assertTrue("Cache schema bumped to >= 11", OrbeCacheManager.CURRENT_SCHEMA_VERSION >= 11)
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
    fun `pre-generated 3D capital landmarks slice cleanly enforce Alvorada exclusivity and stay anchored in world space`() = runBlocking {
        // Seed a dummy legacy satellite cache folder to verify automatic cleanup
        val legacySatDir = File(File(context.cacheDir, "orbe_cache"), "capitals")
        legacySatDir.mkdirs()
        File(legacySatDir, "BRA_z12_v2.png").writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(legacySatDir.exists())

        val repo = CapitalLandmarkRepository(context)
        val loadedCount = repo.ensureLoaded()
        assertEquals("All 71 active pre-generated 3D miniature landmark textures must decode", 71, loadedCount)
        assertEquals(71, repo.loadedCount())
        assertTrue(repo.isLoaded.value)
        assertFalse("Legacy capital satellite disk cache must be purged automatically", legacySatDir.exists())

        // 1) Verify every single one of the 71 sliced sprites has transparent corners and an opaque architectural core
        for (id in CapitalLandmarkId.entries) {
            val bmp = repo.getLandmarkBitmap(id)
            assertNotNull("Sprite for $id must be loaded", bmp)
            assertEquals(CapitalLandmarkRepository.SPRITE_SIZE_PX, bmp!!.width)
            assertEquals(CapitalLandmarkRepository.SPRITE_SIZE_PX, bmp.height)
            assertEquals("Top-left corner of $id must be fully transparent", 0, Color.alpha(bmp.getPixel(0, 0)))
            assertEquals("Top-right corner of $id must be fully transparent", 0, Color.alpha(bmp.getPixel(bmp.width - 1, 0)))
            assertEquals("Bottom-left corner of $id must be fully transparent", 0, Color.alpha(bmp.getPixel(0, bmp.height - 1)))
            assertEquals("Bottom-right corner of $id must be fully transparent", 0, Color.alpha(bmp.getPixel(bmp.width - 1, bmp.height - 1)))

            var opaquePixels = 0
            for (y in 0 until bmp.height step 2) {
                for (x in 0 until bmp.width step 2) {
                    if (Color.alpha(bmp.getPixel(x, y)) >= 220) opaquePixels++
                }
            }
            assertTrue("Sprite $id must contain substantial opaque 3D building geometry ($opaquePixels px)", opaquePixels >= 360)
        }

        // 2) Palácio da Alvorada MUST be 100% exclusive to Brasília ("BRA") across all sovereign & fallback codes
        assertEquals(CapitalLandmarkId.PALACIO_ALVORADA, CapitalLandmarkRepository.resolveLandmarkId("BRA", -47.88f, -15.79f))
        assertNull("Dedicated iconic BRA must keep authentic natural palette (no tint filter)", repo.getLandmarkColorFilter("BRA"))

        val southAmericaChecks = listOf(
            "BRA" to (-47.88f to -15.79f),
            "ARG" to (-58.38f to -34.60f),
            "CHL" to (-70.65f to -33.45f),
            "COL" to (-74.07f to 4.71f),
            "URY" to (-56.16f to -34.90f),
            "VEN" to (-66.90f to 10.48f),
            "ECU" to (-78.47f to -0.18f),
            "BOL" to (-68.15f to -16.50f),
            "PRY" to (-57.64f to -25.26f),
            "PER" to (-77.04f to -12.05f),
            "GUY" to (-58.16f to 6.80f),
            "SUR" to (-55.20f to 5.85f)
        )
        val southAmericaIds = southAmericaChecks.map { (iso, coord) ->
            val resolved = CapitalLandmarkRepository.resolveLandmarkId(iso, coord.first, coord.second)
            if (iso != "BRA") {
                assertFalse("Country $iso must NEVER resolve to PALACIO_ALVORADA", resolved == CapitalLandmarkId.PALACIO_ALVORADA)
            }
            resolved
        }
        assertEquals(
            "Every single one of the 12 South American countries must resolve to a distinct 3D structure",
            southAmericaChecks.size,
            southAmericaIds.toSet().size
        )

        // Verify unknown/custom codes anywhere in South America or the globe NEVER resolve to PALACIO_ALVORADA
        val syntheticCodes = listOf("ZZ1", "ZZ2", "ZZ3", "SA1", "SA2", "SA3", "EU1", "AF1", "AS1", "OC1")
        for (code in syntheticCodes) {
            assertFalse(
                "Synthetic code $code must never receive PALACIO_ALVORADA",
                CapitalLandmarkRepository.resolveLandmarkId(code, -55f, -15f) == CapitalLandmarkId.PALACIO_ALVORADA
            )
        }

        // 3) Verify dedicated iconic capitals across all 8 atlases
        assertEquals(CapitalLandmarkId.WHITE_HOUSE, CapitalLandmarkRepository.resolveLandmarkId("USA", -77.04f, 38.90f))
        assertEquals(CapitalLandmarkId.LA_MONEDA, CapitalLandmarkRepository.resolveLandmarkId("CHL", -70.65f, -33.45f))
        assertEquals(CapitalLandmarkId.CAPITOLIO_BOGOTA, CapitalLandmarkRepository.resolveLandmarkId("COL", -74.07f, 4.71f))
        assertEquals(CapitalLandmarkId.PALACIO_LEGISLATIVO_URY, CapitalLandmarkRepository.resolveLandmarkId("URY", -56.16f, -34.90f))
        assertEquals(CapitalLandmarkId.SCHONBRUNN_AUT, CapitalLandmarkRepository.resolveLandmarkId("AUT", 16.37f, 48.21f))
        assertEquals(CapitalLandmarkId.BUNDESHAUS_CHE, CapitalLandmarkRepository.resolveLandmarkId("CHE", 7.45f, 46.95f))
        assertEquals(CapitalLandmarkId.ROYAL_CASTLE_POL, CapitalLandmarkRepository.resolveLandmarkId("POL", 21.01f, 52.23f))
        assertEquals(CapitalLandmarkId.OSLO_OPERA_NOR, CapitalLandmarkRepository.resolveLandmarkId("NOR", 10.75f, 59.91f))
        assertEquals(CapitalLandmarkId.HASSAN_TOWER_MAR, CapitalLandmarkRepository.resolveLandmarkId("MAR", -6.84f, 34.02f))
        assertEquals(CapitalLandmarkId.ABUJA_MOSQUE_NGA, CapitalLandmarkRepository.resolveLandmarkId("NGA", 7.49f, 9.06f))
        assertEquals(CapitalLandmarkId.BEEHIVE_NZL, CapitalLandmarkRepository.resolveLandmarkId("NZL", 174.78f, -41.29f))
        assertEquals(CapitalLandmarkId.MARINA_BAY_SGP, CapitalLandmarkRepository.resolveLandmarkId("SGP", 103.82f, 1.35f))

        fun countBrightWhiteMarblePixels(bmp: Bitmap): Int {
            var count = 0
            for (y in 0 until bmp.height step 2) {
                for (x in 0 until bmp.width step 2) {
                    val c = bmp.getPixel(x, y)
                    if (Color.alpha(c) >= 220 && Color.red(c) > 180 && Color.green(c) > 180 && Color.blue(c) > 175) {
                        count++
                    }
                }
            }
            return count
        }

        val alvoradaBmp = repo.getLandmarkBitmap(CapitalLandmarkId.PALACIO_ALVORADA)!!
        val whiteHouseBmp = repo.getLandmarkBitmap(CapitalLandmarkId.WHITE_HOUSE)!!
        val elCapitolioBmp = repo.getLandmarkBitmap(CapitalLandmarkId.EL_CAPITOLIO_CUB)!!
        assertTrue("Palácio da Alvorada white marble columns/roof must remain solid", countBrightWhiteMarblePixels(alvoradaBmp) >= 120)
        assertTrue("White House neoclassical marble facade must remain solid", countBrightWhiteMarblePixels(whiteHouseBmp) >= 120)
        assertTrue("El Capitolio Havana (Atlas 5) white marble must remain solid after caption stripping", countBrightWhiteMarblePixels(elCapitolioBmp) >= 100)

        // 4) Verify fixed discrete world-space landmark sizing (strictly independent of camera zoom)
        val tinyWorldSize = CapitalLandmarkRepository.computeLandmarkWorldSize(40f)
        val medWorldSize = CapitalLandmarkRepository.computeLandmarkWorldSize(180f)
        val largeWorldSize = CapitalLandmarkRepository.computeLandmarkWorldSize(1100f)
        assertEquals(18f, tinyWorldSize, 0.001f)
        assertTrue("Medium country scales proportionally inside [18..34]", medWorldSize in 24f..26f)
        assertEquals(34f, largeWorldSize, 0.001f)

        // 5) Verify 100% of verified capitals in document resolve cleanly and ONLY BRA gets Alvorada
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        var verifiedCapitalsChecked = 0
        for (c in doc.countries) {
            val cap = c.capitalCoord ?: continue
            val id = CapitalLandmarkRepository.resolveLandmarkId(c.id, cap.lon, cap.lat)
            if (c.id != "BRA") {
                assertFalse("Country ${c.id} in document must NEVER use PALACIO_ALVORADA", id == CapitalLandmarkId.PALACIO_ALVORADA)
            }
            val bmp = repo.getLandmarkBitmap(id)
            assertNotNull("Every verified capital (${c.id} / ${cap.namePt}) must resolve to a 3D landmark bitmap", bmp)
            assertFalse(bmp!!.isRecycled)
            verifiedCapitalsChecked++
        }
        assertTrue("At least 10 verified capitals tested in fallback doc", verifiedCapitalsChecked >= 10)

        repo.release()
        assertEquals(0, repo.loadedCount())
    }

    @Test
    fun `inland border tiles exclude ocean beach coastlines while preserving shared borders between neighboring countries`() {
        // Synthetic 3-country GeoJSON: two sharing a land border (AAA & BBB) + one isolated island (ISL)
        val geoJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "properties": { "ADM0_A3": "AAA", "NAME": "LandA", "ISO_A2": "AA", "CONTINENT": "South America" },
                  "geometry": { "type": "Polygon", "coordinates": [[[-60.0,-10.0],[-50.0,-10.0],[-50.0,-20.0],[-60.0,-20.0],[-60.0,-10.0]]] }
                },
                {
                  "type": "Feature",
                  "properties": { "ADM0_A3": "BBB", "NAME": "LandB", "ISO_A2": "BB", "CONTINENT": "South America" },
                  "geometry": { "type": "Polygon", "coordinates": [[[-50.0,-10.0],[-40.0,-10.0],[-40.0,-20.0],[-50.0,-20.0],[-50.0,-10.0]]] }
                },
                {
                  "type": "Feature",
                  "properties": { "ADM0_A3": "ISL", "NAME": "IslandX", "ISO_A2": "IX", "CONTINENT": "Oceania" },
                  "geometry": { "type": "Polygon", "coordinates": [[[140.0,-25.0],[150.0,-25.0],[150.0,-32.0],[140.0,-32.0],[140.0,-25.0]]] }
                }
              ]
            }
        """.trimIndent()

        val doc = GeoJsonParser.parseNaturalEarthGeoJson(geoJson, isFullDataset = false)
        assertEquals(3, doc.countries.size)
        assertTrue("Shared land border between AAA and BBB must produce at least one BorderTile", doc.borderTiles.isNotEmpty())

        val island = doc.countries.first { it.id == "ISL" }
        val landA = doc.countries.first { it.id == "AAA" }
        val landB = doc.countries.first { it.id == "BBB" }

        // Isolated island must have ZERO coastline border tiles overlapping its bounding box
        assertFalse(
            "Ocean-facing island coastline/beaches must NOT have dark vector border tiles",
            doc.borderTiles.any { it.bbox.intersects(island.bbox) }
        )

        // The shared border between AAA and BBB must be narrow (only the shared vertical seam, NOT their full outer beach bboxes!)
        val sharedTile = doc.borderTiles.first { it.bbox.intersects(landA.bbox) && it.bbox.intersects(landB.bbox) }
        val combinedSpanX = landB.bbox.right - landA.bbox.left
        assertTrue(
            "Inland border tile width (${sharedTile.bbox.width}) must cover only the shared seam, not outer beaches ($combinedSpanX)",
            sharedTile.bbox.width < combinedSpanX * 0.25f
        )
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

    @Test
    fun `crescent archipelago like PHL places label inside land and passes terrain integrity validation`() = runBlocking {
        // C-shaped main island (Luzon-like crescent where bbox center and LABEL_X/Y fall in ocean water)
        // plus a secondary island (Mindanao-like).
        val phlGeoJson = """
            {
              "type": "FeatureCollection",
              "features": [
                {
                  "type": "Feature",
                  "properties": {
                    "ADM0_A3": "PHL",
                    "ISO_A3": "PHL",
                    "ISO_A2": "PH",
                    "NAME_PT": "Filipinas",
                    "NAME_EN": "Philippines",
                    "CONTINENT": "Asia",
                    "POP_EST": 115000000,
                    "LABEL_X": 122.9,
                    "LABEL_Y": 11.7,
                    "LABELRANK": 2
                  },
                  "geometry": {
                    "type": "MultiPolygon",
                    "coordinates": [
                      [[
                        [119.8, 18.6], [122.3, 18.6], [122.3, 16.5],
                        [121.0, 16.5], [121.0, 14.3], [124.0, 14.3],
                        [124.0, 12.6], [119.8, 12.6], [119.8, 18.6]
                      ]],
                      [[
                        [123.5, 9.8], [126.2, 9.8], [126.2, 6.2],
                        [123.5, 6.2], [123.5, 9.8]
                      ]]
                    ]
                  }
                }
              ]
            }
        """.trimIndent()

        val doc = GeoJsonParser.parseNaturalEarthGeoJson(phlGeoJson, isFullDataset = true)
        assertEquals(1, doc.countries.size)
        val phl = doc.countries.first()
        val mainPart = phl.parts.maxByOrNull { it.area }!!

        // Verify the test geometry genuinely had focusBbox center in water (reproducing the PHL bug)
        assertFalse(
            "Test precondition: C-shaped crescent center must lie outside land polygon",
            GeoMath.pointInPart(phl.focusBbox.centerX, phl.focusBbox.centerY, phl.rings, mainPart.ringIndices)
        )
        assertTrue(
            "Label anchor for crescent PHL must snap inside solid land polygon",
            GeoMath.pointInPart(phl.labelX, phl.labelY, phl.rings, mainPart.ringIndices)
        )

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
        val prepared = coordinator.prepareMapBundle(
            doc = doc,
            requestedQualityTier = WorldTextureBaker.TIER_HIGH,
            memoryBudget = budget,
            forceRebuild = true
        )
        assertTrue(
            "PHL archipelago must pass integrity check with zero invalid countries (invalid=${prepared.integrityReport.invalidCountryIds})",
            prepared.integrityReport.allCountriesValid
        )
        assertTrue(prepared.integrityReport.invalidCountryIds.isEmpty())

        // Verify validateCountryIntegrity still flags a genuinely blank/unrendered terrain bitmap
        val blankTerrain = Bitmap.createBitmap(2560, 1333, Bitmap.Config.ARGB_8888)
        val blankReport = coordinator.validateCountryIntegrity(
            doc = doc,
            baked = BakedWorldTextures(
                bathymetry = prepared.bakedTextures.bathymetry,
                terrainRelief = blankTerrain,
                qualityTier = WorldTextureBaker.TIER_HIGH,
                isFullDataset = true,
                datasetFingerprint = "blank"
            )
        )
        assertFalse("Blank transparent terrain must still fail integrity validation", blankReport.allCountriesValid)
        assertEquals(listOf("PHL"), blankReport.invalidCountryIds)
        blankTerrain.recycle()
        coordinator.releaseAll()
    }
}
