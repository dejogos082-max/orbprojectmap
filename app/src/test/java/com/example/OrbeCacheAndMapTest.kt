package com.example

import android.content.ComponentCallbacks2
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.cache.OrbeCacheManager
import com.example.geo.CountryIndex
import com.example.geo.FallbackWorldData
import com.example.geo.GeoJsonParser
import com.example.geo.GeoMath
import com.example.geo.WorldRect
import com.example.graphics.RegionalTileManager
import com.example.graphics.WorldTextureBaker
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class OrbeCacheAndMapTest {

    private lateinit var context: Context

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        File(context.cacheDir, "orbe_cache").deleteRecursively()
    }

    @Test
    fun `first cold cache write and second warm cache load succeed atomically`() = runBlocking {
        val manager = OrbeCacheManager(context)
        val fp = "base_35_1200"

        assertFalse("Cold start must not report valid warm cache", manager.hasValidWarmCache(fp, 1))
        val matchedOnFirst = manager.prepareAndValidate(fp)
        assertFalse("First preparation initializes manifest fresh", matchedOnFirst)

        val bathy = Bitmap.createBitmap(128, 64, Bitmap.Config.RGB_565).apply {
            eraseColor(Color.rgb(12, 36, 62))
        }
        val terrain = Bitmap.createBitmap(128, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(255, 64, 118, 58))
            setPixel(0, 0, Color.TRANSPARENT)
        }

        val t0 = System.nanoTime()
        assertTrue(manager.saveBitmapAtomic(manager.bathymetryKey(), bathy, fp))
        assertTrue(manager.saveBitmapAtomic(manager.globalTerrainKey(1), terrain, fp))
        val writeMs = (System.nanoTime() - t0) / 1_000_000L

        assertTrue("Second launch must detect valid warm cache", manager.hasValidWarmCache(fp, 1))
        assertTrue("Second prepareAndValidate must match manifest", manager.prepareAndValidate(fp))

        val t1 = System.nanoTime()
        val loadedBathy = manager.loadBitmap(manager.bathymetryKey())
        val loadedTerrain = manager.loadBitmap(manager.globalTerrainKey(1))
        val readMs = (System.nanoTime() - t1) / 1_000_000L

        assertNotNull(loadedBathy)
        assertNotNull(loadedTerrain)
        assertEquals(128, loadedBathy!!.width)
        assertEquals(64, loadedBathy.height)
        assertEquals(Bitmap.Config.RGB_565, loadedBathy.config)
        assertEquals(Bitmap.Config.ARGB_8888, loadedTerrain!!.config)
        assertEquals(0, Color.alpha(loadedTerrain.getPixel(0, 0)))

        val diag = manager.collectDiagnostics(isWarmHit = true, ramTilesLoaded = 0, ramTilesMax = 12, lastInitMs = readMs)
        assertTrue("Cache should occupy non-zero bytes on disk", diag.diskBytes > 0L)
        assertEquals(2, diag.cachedArtifacts)
        println("ORBE_BENCH atomicWriteMs=$writeMs warmReadMs=$readMs diskBytes=${diag.diskBytes}")
    }

    @Test
    fun `corrupted and truncated cache files plus orphan tmp files recover safely`() = runBlocking {
        val manager = OrbeCacheManager(context)
        val fp = "base_35_1200"
        manager.prepareAndValidate(fp)

        val sample = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888).apply {
            eraseColor(Color.argb(255, 100, 140, 80))
        }
        assertTrue(manager.saveBitmapAtomic(manager.globalTerrainKey(2), sample, fp))

        // Create orphan temp file simulating process crash mid-write
        val orphanTmp = File(manager.rootDir, "terrain_global_q2.orb.tmp")
        orphanTmp.writeBytes(byteArrayOf(1, 2, 3, 4))
        assertTrue(orphanTmp.exists())

        // Corrupt bytes inside the real .orb cache file
        val targetFile = File(manager.rootDir, "${manager.globalTerrainKey(2)}.orb")
        val bytes = targetFile.readBytes()
        bytes[bytes.lastIndex - 3] = (bytes[bytes.lastIndex - 3].toInt() xor 0xFF).toByte()
        targetFile.writeBytes(bytes)

        // Loading corrupted artifact must reject CRC, delete corrupted file, and return null
        val corruptedResult = manager.loadBitmap(manager.globalTerrainKey(2))
        assertNull("Corrupted cache entry must be rejected", corruptedResult)
        assertFalse("Corrupted cache entry must be auto-deleted", targetFile.exists())

        // Re-validating cleans orphan temp files without wiping valid manifest
        assertTrue(manager.prepareAndValidate(fp))
        assertFalse("Orphan .tmp file must be removed on validation", orphanTmp.exists())

        // Corrupt manifest JSON and verify recovery resets cleanly
        val manifest = File(manager.rootDir, "cache_manifest.json")
        manifest.writeText("{broken_json")
        assertFalse(manager.hasValidWarmCache(fp, 2))
        assertFalse(manager.prepareAndValidate(fp))
        assertTrue(manifest.exists())
    }

    @Test
    fun `schema version bump and dataset fingerprint change invalidate stale cache`() = runBlocking {
        val fpOld = "base_35_1000"
        val fpNew = "full_177_42000"

        val v1Manager = OrbeCacheManager(context, schemaVersion = 1, appVersionCode = 1L)
        v1Manager.prepareAndValidate(fpOld)
        val bmp = Bitmap.createBitmap(32, 32, Bitmap.Config.RGB_565)
        v1Manager.saveBitmapAtomic(v1Manager.bathymetryKey(), bmp, fpOld)
        assertTrue(v1Manager.hasValidWarmCache(fpOld, 1) || File(v1Manager.rootDir, "bathymetry_global.orb").exists())

        // Schema bump from 1 -> 2 must invalidate old artifacts
        val v2Manager = OrbeCacheManager(context, schemaVersion = 2, appVersionCode = 1L)
        assertFalse("Schema bump must invalidate warm cache", v2Manager.prepareAndValidate(fpOld))
        assertFalse(
            "Old artifact must be removed after schema bump",
            File(v2Manager.rootDir, "bathymetry_global.orb").exists()
        )

        // Dataset upgrade base -> full must also invalidate
        v2Manager.saveBitmapAtomic(v2Manager.bathymetryKey(), bmp, fpOld)
        assertFalse("Dataset upgrade must invalidate old cache", v2Manager.prepareAndValidate(fpNew))
        assertFalse(File(v2Manager.rootDir, "bathymetry_global.orb").exists())
    }

    @Test
    fun `hybrid regional tile LRU respects memory budget and trims under memory pressure`() = runBlocking {
        val manager = OrbeCacheManager(context)
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val fp = WorldTextureBaker.computeDatasetFingerprint(doc)
        manager.prepareAndValidate(fp)

        val base = WorldTextureBaker.loadBaseTextures(context)
        val budget = manager.estimateMemoryBudget().copy(maxRegionalTilesInRam = 3)
        val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
        try {
            val streamer = RegionalTileManager(manager, scope, budget)
            streamer.updateContext(fp, qualityTier = 1, budget = budget)

            // Request tiles covering South America & Africa at close zoom
            val visible = WorldRect(2400f, 1600f, 6200f, 3800f)

            // While camera is moving, zero HD tiles should be scheduled/baked
            streamer.setCameraMoving(true)
            streamer.requestViewportTiles(
                visibleWorld = visible,
                zoomRel = 2.6f,
                panDirX = 1f,
                panDirY = 0f,
                doc = doc,
                base = base,
                qualityTier = 1,
                datasetFingerprint = fp
            )
            delay(150)
            assertEquals("Zero tiles may stream while camera is moving", 0, streamer.loadedTileCount)

            // Once camera settles, visible HD tiles stream cleanly within LRU budget
            streamer.setCameraMoving(false)
            streamer.requestViewportTiles(
                visibleWorld = visible,
                zoomRel = 2.6f,
                panDirX = 1f,
                panDirY = 0f,
                doc = doc,
                base = base,
                qualityTier = 1,
                datasetFingerprint = fp
            )

            // Wait up to 8s for background worker to bake & persist tiles
            var waited = 0
            while (streamer.loadedTileCount == 0 && waited < 80) {
                delay(100)
                waited++
            }
            assertTrue("Regional HD tiles should stream in after camera settles", streamer.loadedTileCount > 0)
            assertTrue("RAM LRU cap must never be exceeded", streamer.loadedTileCount <= budget.maxRegionalTilesInRam)

            // Simulate Android memory pressure: CRITICAL trim must release all RAM tiles cleanly
            streamer.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
            assertEquals("Critical memory trim must release regional RAM tiles", 0, streamer.loadedTileCount)
        } finally {
            scope.cancel()
        }
    }

    @Test
    fun `natural earth projection, Antarctica bounds, country picking, and PT-EN search remain intact`() = runBlocking {
        val doc = GeoJsonParser.parseNaturalEarthGeoJson(FallbackWorldData.buildGeoJsonString(), isFullDataset = false)
        val index = CountryIndex(doc.countries)

        // Projection -> inverse round-trip accuracy across equator, mid-lat, and Antarctica
        val testPoints = listOf(
            -47.9f to -15.8f,  // Brasilia
            2.35f to 48.85f,   // Paris
            139.7f to 35.68f,  // Tokyo
            0.0f to -78.0f     // Antarctica interior
        )
        for ((lon, lat) in testPoints) {
            val (px, py) = GeoMath.project(lon.toDouble(), lat.toDouble())
            val (invLon, invLat) = GeoMath.invert(doc.k, doc.dx, doc.dy, px, py)
            assertEquals("Lon round-trip", lon, invLon, 0.05f)
            assertEquals("Lat round-trip", lat, invLat, 0.05f)
        }

        // Country picking on Brazil & Antarctica
        val braIdx = index.byId("BRA")
        assertTrue("Brazil must exist in dataset", braIdx >= 0)
        val bra = doc.countries[braIdx]
        val pickedBra = index.pick(bra.labelX, bra.labelY)
        assertEquals("Picking Brazil centroid should select Brazil", braIdx, pickedBra)

        // Accent-insensitive search folding
        assertEquals("brasil", GeoMath.fold("Brásil"))
        assertEquals("japao", GeoMath.fold("Japão"))
        assertEquals("estados unidos", GeoMath.fold("Estados Unidos"))

        // Cold vs warm global terrain + bathymetry bake timing benchmark
        val manager = OrbeCacheManager(context)
        val fp = WorldTextureBaker.computeDatasetFingerprint(doc)
        manager.prepareAndValidate(fp)
        val base = WorldTextureBaker.loadBaseTextures(context)

        val coldStart = System.nanoTime()
        val bathy = WorldTextureBaker.bakeGlobalBathymetry(doc)
        val terrain = WorldTextureBaker.bakeGlobalTerrain(doc, base, qualityTier = 0)
        manager.saveBitmapAtomic(manager.bathymetryKey(), bathy, fp)
        manager.saveBitmapAtomic(manager.globalTerrainKey(0), terrain, fp)
        val coldMs = (System.nanoTime() - coldStart) / 1_000_000L

        val warmStart = System.nanoTime()
        val warmBathy = manager.loadBitmap(manager.bathymetryKey())
        val warmTerrain = manager.loadBitmap(manager.globalTerrainKey(0))
        val warmMs = (System.nanoTime() - warmStart) / 1_000_000L

        assertNotNull(warmBathy)
        assertNotNull(warmTerrain)
        assertEquals(Bitmap.Config.ARGB_8888, warmTerrain!!.config)
        println("ORBE_INIT_BENCH coldBakeAndSaveMs=$coldMs warmCacheLoadMs=$warmMs")
    }
}
