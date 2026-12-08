package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import android.util.LruCache
import com.example.geo.ProjectedUrbanCenter
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.joinAll
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.ln
import kotlin.math.sin
import kotlin.math.tan

data class WebMercatorTileCoord(
    val zoom: Int,
    val x: Int,
    val y: Int
)

/**
 * Streams and permanently caches real top-down satellite imagery (Esri World Imagery, Web Mercator z=12)
 * for every verified national capital worldwide using its exact WGS84 coordinates.
 *
 * - Stored strictly in app-private cacheDir (`orbe_cache/capitals/`) -> zero storage permissions needed.
 * - Organic radial/sprawl feather mask blends each real satellite city seamlessly onto terrain (zero square seams).
 * - Bounded RAM LRU + disk LRU keep memory and storage compact.
 * - Offline-safe: when network is unavailable, returns null gracefully so the bundled biome-matched HD urban
 *   fabric remains seamlessly visible with zero blank squares or error stalls.
 */
class CapitalSatelliteRepository(
    context: Context,
    private val scope: CoroutineScope,
    isLowRamDevice: Boolean = false,
    private val tileFetcher: (suspend (zoom: Int, x: Int, y: Int) -> ByteArray?)? = null
) {

    companion object {
        private const val TAG = "CapitalSatelliteRepo"
        const val SATELLITE_ZOOM = 12
        const val MASKED_PATCH_SIZE = 256
        const val CACHE_VERSION_SUFFIX = "v2"
        private const val MAX_DISK_FILES = 180
        private const val CONNECT_TIMEOUT_MS = 3500
        private const val READ_TIMEOUT_MS = 4500
        private const val RETRY_BACKOFF_MS = 45_000L

        /**
         * Exact WGS84 (lon, lat) -> Web Mercator slippy-map tile coordinates.
         */
        fun latLonToMercatorTile(lonDeg: Float, latDeg: Float, zoom: Int = SATELLITE_ZOOM): WebMercatorTileCoord {
            val n = 1 shl zoom
            val clampedLat = latDeg.coerceIn(-85.0511f, 85.0511f).toDouble()
            val latRad = clampedLat * PI / 180.0
            val x = floor(((lonDeg.toDouble() + 180.0) / 360.0) * n).toInt().coerceIn(0, n - 1)
            val y = floor((1.0 - ln(tan(latRad) + 1.0 / cos(latRad)) / PI) * 0.5 * n)
                .toInt()
                .coerceIn(0, n - 1)
            return WebMercatorTileCoord(zoom = zoom, x = x, y = y)
        }

        /**
         * Public Esri World Imagery satellite tile URL (z / y / x ordering, no API key required).
         */
        fun buildEsriWorldImageryUrl(coord: WebMercatorTileCoord): String =
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/${coord.zoom}/${coord.y}/${coord.x}"

        /**
         * Harmonizes a real top-down satellite tile into the exact local biome palette at the capital's
         * coordinates while preserving each city's unique street grid, urban density, parks, and rivers,
         * then applies a wide organic sprawl feather mask so the city melts seamlessly into the terrain
         * (zero pasted-photo cutout edges).
         */
        fun applyOrganicSatelliteMask(
            src: Bitmap,
            seedHash: Int,
            biomeRgb: Int = android.graphics.Color.rgb(76, 98, 66),
            latDeg: Float = 0f
        ): Bitmap {
            val size = MASKED_PATCH_SIZE
            val scaled = if (src.width == size && src.height == size) {
                src
            } else {
                Bitmap.createScaledBitmap(src, size, size, true)
            }
            val px = IntArray(size * size)
            scaled.getPixels(px, 0, size, 0, 0, size, size)
            if (scaled !== src) scaled.recycle()

            // Pass 1: Measure tile average luminance so exposure stays uniform across sunny & cloudy tiles
            var lumaSum = 0.0
            var sampleCount = 0
            var idxStep = 0
            while (idxStep < px.size) {
                val c = px[idxStep]
                val sr = (c shr 16) and 0xFF
                val sg = (c shr 8) and 0xFF
                val sb = c and 0xFF
                lumaSum += (sr * 0.299 + sg * 0.587 + sb * 0.114) / 255.0
                sampleCount++
                idxStep += 4
            }
            val meanLuma = if (sampleCount > 0) (lumaSum / sampleCount).toFloat().coerceIn(0.18f, 0.82f) else 0.45f

            val bR = ((biomeRgb shr 16) and 0xFF).toFloat()
            val bG = ((biomeRgb shr 8) and 0xFF).toFloat()
            val bB = (biomeRgb and 0xFF).toFloat()
            val absLat = kotlin.math.abs(latDeg)
            val isAridBiome = bR > bG + 11f && bR > 138f
            val isColdBiome = absLat > 55f || (bR > 170f && bG > 175f && bB > 180f)
            val isLushBiome = bG > bR + 8f && bG > 68f

            // Biome-anchored urban mineral tones (built-up blocks & sunlit roads)
            val urbanBaseR: Float
            val urbanBaseG: Float
            val urbanBaseB: Float
            when {
                isAridBiome -> {
                    urbanBaseR = bR * 0.86f + 34f
                    urbanBaseG = bG * 0.84f + 29f
                    urbanBaseB = bB * 0.82f + 24f
                }
                isColdBiome -> {
                    urbanBaseR = bR * 0.62f + 54f
                    urbanBaseG = bG * 0.64f + 56f
                    urbanBaseB = bB * 0.68f + 58f
                }
                isLushBiome -> {
                    // Warm muted terracotta/stone fabric emerging gently from dense tropical/lush green
                    urbanBaseR = bR * 0.45f + 102f
                    urbanBaseG = bG * 0.52f + 78f
                    urbanBaseB = bB * 0.48f + 74f
                }
                else -> {
                    // Temperate warm limestone & muted slate metropolitan palette
                    urbanBaseR = bR * 0.52f + 78f
                    urbanBaseG = bG * 0.54f + 72f
                    urbanBaseB = bB * 0.54f + 64f
                }
            }

            val half = size * 0.5f
            val invHalf = 1f / half
            val phaseA = (seedHash and 0xFF) * 0.0245f
            val phaseB = ((seedHash ushr 8) and 0xFF) * 0.0312f
            val phaseC = ((seedHash ushr 16) and 0xFF) * 0.0197f

            for (y in 0 until size) {
                val dy = (y + 0.5f - half) * invHalf
                val rowOff = y * size
                for (x in 0 until size) {
                    val dx = (x + 0.5f - half) * invHalf
                    val r = hypot(dx, dy)
                    if (r >= 0.985f) {
                        px[rowOff + x] = 0
                        continue
                    }

                    val c = px[rowOff + x]
                    val sr = ((c shr 16) and 0xFF).toFloat()
                    val sg = ((c shr 8) and 0xFF).toFloat()
                    val sb = (c and 0xFF).toFloat()
                    val luma = (sr * 0.299f + sg * 0.587f + sb * 0.114f) / 255f
                    val relDetail = ((luma - meanLuma) * 1.48f).coerceIn(-0.48f, 0.55f)

                    // Detect urban rivers/canals vs green parks vs dense built-up streets/blocks
                    val maxCh = kotlin.math.max(sr, kotlin.math.max(sg, sb))
                    val minCh = kotlin.math.min(sr, kotlin.math.min(sg, sb))
                    val chroma = (maxCh - minCh) / 255f
                    val greenExcess = ((sg - kotlin.math.max(sr, sb)) / 255f).coerceIn(0f, 1f)
                    val isWater = luma < 0.27f && sb >= sr - 6f && greenExcess < 0.05f
                    val urbanDensity = ((luma - 0.16f) * 1.45f - greenExcess * 2.4f - chroma * 0.35f)
                        .coerceIn(0f, 1f)

                    // Wide multi-lobe organic sprawl silhouette (zero geometric ring or square boundary)
                    val angle = kotlin.math.atan2(dy.toDouble(), dx.toDouble()).toFloat()
                    val lobe = 0.095f * sin(angle * 3f + phaseA) +
                        0.062f * cos(angle * 5f - phaseB) +
                        0.036f * sin(angle * 7f + phaseC) +
                        0.022f * cos(angle * 9f - phaseA * 1.3f)
                    val microWarp = 0.028f * sin(dx * 11f + phaseB) * cos(dy * 11f - phaseC)
                    val effR = (r + lobe + microWarp).coerceAtLeast(0f)

                    val baseFade = when {
                        effR <= 0.22f -> 1f
                        effR >= 0.96f -> 0f
                        else -> {
                            val t = ((effR - 0.22f) / (0.96f - 0.22f)).coerceIn(0f, 1f)
                            // Smooth quintic falloff for invisible horizonless transition
                            1f - t * t * t * (t * (t * 6f - 15f) + 10f)
                        }
                    }

                    // Structure-aware edge dissolution: built-up avenues reach slightly farther than green outskirts
                    val outerWeight = ((effR - 0.36f) / 0.58f).coerceIn(0f, 1f)
                    val structureKeep = if (isWater) {
                        0.82f
                    } else {
                        (0.46f + urbanDensity * 0.54f - greenExcess * 0.55f).coerceIn(0.14f, 1f)
                    }
                    val alphaFrac = (baseFade * (1f - outerWeight + outerWeight * structureKeep) * 0.90f)
                        .coerceIn(0f, 0.90f)

                    val a = (alphaFrac * 255f + 0.5f).toInt().coerceIn(0, 255)
                    if (a == 0) {
                        px[rowOff + x] = 0
                        continue
                    }

                    // Biome-harmonized color remapping preserving unique city streets, contrast & rivers
                    val targetR: Float
                    val targetG: Float
                    val targetB: Float
                    if (isWater) {
                        // Cohesive deep cartographic river/canal tone matching map ocean/river palette
                        targetR = 32f + relDetail * 24f
                        targetG = 58f + relDetail * 28f
                        targetB = 72f + relDetail * 32f
                    } else {
                        val parkBlend = (greenExcess * 3.8f + (1f - urbanDensity) * 0.42f).coerceIn(0f, 0.92f)
                        val detailBoost = relDetail * 72f
                        val harmR = urbanBaseR * (1f - parkBlend) + bR * parkBlend + detailBoost * 0.96f
                        val harmG = urbanBaseG * (1f - parkBlend) + bG * parkBlend + detailBoost * 0.94f
                        val harmB = urbanBaseB * (1f - parkBlend) + bB * parkBlend + detailBoost * 0.88f

                        // Blend subtle (~18%) original satellite warmth into the core, fading to 100% biome at outskirts
                        val origKeep = 0.18f * (1f - outerWeight * 0.85f)
                        targetR = harmR * (1f - origKeep) + sr * origKeep
                        targetG = harmG * (1f - origKeep) + sg * origKeep
                        targetB = harmB * (1f - origKeep) + sb * origKeep
                    }

                    val outR = targetR.toInt().coerceIn(0, 255)
                    val outG = targetG.toInt().coerceIn(0, 255)
                    val outB = targetB.toInt().coerceIn(0, 255)
                    px[rowOff + x] = (a shl 24) or (outR shl 16) or (outG shl 8) or outB
                }
            }

            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            out.setPixels(px, 0, size, 0, 0, size, size)
            out.setHasMipMap(true)
            return out
        }
    }

    private val diskDir: File = File(File(context.cacheDir, "orbe_cache"), "capitals")
    private val maxRamEntries = if (isLowRamDevice) 16 else 36
    private val ramCache = object : LruCache<String, Bitmap>(maxRamEntries) {}
    private val inFlight = ConcurrentHashMap.newKeySet<String>()
    private val failedUntilMs = ConcurrentHashMap<String, Long>()
    private val networkPermits = Semaphore(permits = 3)
    private val revCounter = AtomicInteger(0)

    private val _satelliteRevision = MutableStateFlow(0)
    val satelliteRevision: StateFlow<Int> = _satelliteRevision.asStateFlow()

    /**
     * Zero-I/O synchronous lookup used directly by WorldMapCanvas on every draw frame.
     */
    fun getLoadedCapitalSatellite(countryId: String): Bitmap? {
        val bmp = synchronized(ramCache) { ramCache.get(countryId) }
        return if (bmp != null && !bmp.isRecycled) bmp else null
    }

    fun cachedDiskCapitalCount(): Int {
        if (!diskDir.exists()) return 0
        return diskDir.listFiles { f -> f.isFile && f.name.endsWith(".png") }?.size ?: 0
    }

    /**
     * Requests real satellite imagery for verified capitals visible inside [visibleWorld],
     * prioritizing the currently selected country's capital first.
     */
    fun requestCapitalsInViewport(
        visibleWorld: WorldRect,
        doc: WorldMapDocument,
        selectedCountryId: String?,
        maxRequestsPerPass: Int = 6
    ) {
        val candidates = ArrayList<ProjectedUrbanCenter>(maxRequestsPerPass + 2)
        if (selectedCountryId != null) {
            val selCap = doc.countries.firstOrNull { it.id == selectedCountryId }?.capitalCoord
            if (selCap != null && getLoadedCapitalSatellite(selCap.countryId) == null) {
                candidates.add(selCap)
            }
        }
        val countries = doc.countries
        for (i in countries.indices) {
            if (candidates.size >= maxRequestsPerPass) break
            val cap = countries[i].capitalCoord ?: continue
            if (cap.countryId == selectedCountryId) continue
            if (!visibleWorld.contains(cap.worldX, cap.worldY)) continue
            if (getLoadedCapitalSatellite(cap.countryId) != null) continue
            candidates.add(cap)
        }

        for (i in candidates.indices) {
            enqueueCapitalLoad(candidates[i])
        }
    }

    /**
     * Pre-warms real satellite textures for priority capitals (selected country + iconic global hubs)
     * during Ultra HD loading, bounded strictly by [timeoutMs] so offline devices never stall.
     */
    suspend fun prewarmPriorityCapitals(
        doc: WorldMapDocument,
        selectedCountryId: String?,
        timeoutMs: Long = 2800L
    ): Int {
        val priorityIds = LinkedHashSet<String>()
        if (selectedCountryId != null) priorityIds.add(selectedCountryId)
        priorityIds.addAll(listOf("BRA", "USA", "FRA", "GBR", "JPN", "DEU", "ITA", "ARG"))

        val targets = doc.countries
            .mapNotNull { it.capitalCoord }
            .filter { it.countryId in priorityIds }
            .take(6)

        if (targets.isEmpty()) return cachedDiskCapitalCount()

        withTimeoutOrNull(timeoutMs) {
            val jobs = targets.map { cap ->
                scope.launch(Dispatchers.IO) {
                    loadOrFetchCapital(cap)
                }
            }
            jobs.joinAll()
        }
        return cachedDiskCapitalCount()
    }

    /**
     * Clears RAM cache (preserving permanent offline disk cache) during memory trims or tier purges.
     */
    fun clearRamCache() {
        synchronized(ramCache) {
            ramCache.evictAll()
        }
    }

    private fun enqueueCapitalLoad(cap: ProjectedUrbanCenter) {
        val now = SystemClock.elapsedRealtime()
        val retryAfter = failedUntilMs[cap.countryId]
        if (retryAfter != null && now < retryAfter) return
        if (!inFlight.add(cap.countryId)) return

        scope.launch(Dispatchers.IO) {
            try {
                loadOrFetchCapital(cap)
            } finally {
                inFlight.remove(cap.countryId)
            }
        }
    }

    /**
     * Loads a capital's real satellite patch from RAM -> private disk cache -> Esri World Imagery network tile.
     * Persists successfully fetched tiles atomically to disk for permanent offline availability.
     */
    suspend fun loadOrFetchCapital(cap: ProjectedUrbanCenter): Bitmap? = withContext(Dispatchers.IO) {
        getLoadedCapitalSatellite(cap.countryId)?.let { return@withContext it }

        if (!diskDir.exists()) {
            diskDir.mkdirs()
        }
        val cacheFile = File(diskDir, "${cap.countryId}_z${SATELLITE_ZOOM}_$CACHE_VERSION_SUFFIX.png")
        // Clean up legacy unblended v1 cutout file if present
        val legacyFile = File(diskDir, "${cap.countryId}_z$SATELLITE_ZOOM.png")
        if (legacyFile.exists()) {
            runCatching { legacyFile.delete() }
        }

        // 1) Fast permanent local offline disk cache hit
        if (cacheFile.exists() && cacheFile.length() > 128L) {
            val fromDisk = runCatching {
                BitmapFactory.decodeFile(cacheFile.absolutePath)?.apply { setHasMipMap(true) }
            }.getOrNull()
            if (fromDisk != null && !fromDisk.isRecycled && fromDisk.width > 0 && fromDisk.height > 0) {
                cacheFile.setLastModified(System.currentTimeMillis())
                putInRam(cap.countryId, fromDisk)
                return@withContext fromDisk
            } else {
                runCatching { cacheFile.delete() }
            }
        }

        // 2) Fetch real satellite tile by exact verified WGS84 coordinates
        val coord = latLonToMercatorTile(cap.lon, cap.lat, SATELLITE_ZOOM)
        val rawBytes = networkPermits.withPermit {
            runCatching {
                if (tileFetcher != null) {
                    tileFetcher.invoke(coord.zoom, coord.x, coord.y)
                } else {
                    downloadTileBytes(coord)
                }
            }.onFailure { err ->
                Log.w(TAG, "Satellite fetch failed for ${cap.countryId} (${cap.namePt}): ${err.message}")
            }.getOrNull()
        }

        if (rawBytes == null || rawBytes.size < 128) {
            failedUntilMs[cap.countryId] = SystemClock.elapsedRealtime() + RETRY_BACKOFF_MS
            return@withContext null
        }

        val decoded = runCatching {
            BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
        }.getOrNull()
        if (decoded == null || decoded.width < 32 || decoded.height < 32) {
            failedUntilMs[cap.countryId] = SystemClock.elapsedRealtime() + RETRY_BACKOFF_MS
            return@withContext null
        }

        val localBiomeRgb = WorldTextureBaker.sampleCapitalBiomeRgb(cap.lon, cap.lat)
        val masked = try {
            applyOrganicSatelliteMask(
                src = decoded,
                seedHash = cap.countryId.hashCode(),
                biomeRgb = localBiomeRgb,
                latDeg = cap.lat
            )
        } finally {
            if (!decoded.isRecycled) decoded.recycle()
        }

        // 3) Persist atomically to private disk cache for instant offline reuse
        saveBitmapAtomically(cacheFile, masked)
        trimDiskCacheIfNeeded()
        failedUntilMs.remove(cap.countryId)
        putInRam(cap.countryId, masked)
        masked
    }

    private fun putInRam(countryId: String, bmp: Bitmap) {
        synchronized(ramCache) {
            ramCache.put(countryId, bmp)
        }
        _satelliteRevision.value = revCounter.incrementAndGet()
    }

    private fun downloadTileBytes(coord: WebMercatorTileCoord): ByteArray? {
        val url = URL(buildEsriWorldImageryUrl(coord))
        val conn = (url.openConnection() as HttpURLConnection).apply {
            connectTimeout = CONNECT_TIMEOUT_MS
            readTimeout = READ_TIMEOUT_MS
            requestMethod = "GET"
            setRequestProperty("User-Agent", "ORBE-Android-Map/1.3")
            doInput = true
        }
        return try {
            val code = conn.responseCode
            if (code != HttpURLConnection.HTTP_OK) return null
            conn.inputStream.use { input ->
                val out = ByteArrayOutputStream(24 * 1024)
                val buf = ByteArray(8192)
                var read = input.read(buf)
                while (read >= 0) {
                    out.write(buf, 0, read)
                    read = input.read(buf)
                }
                out.toByteArray()
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun saveBitmapAtomically(target: File, bmp: Bitmap) {
        runCatching {
            val tmp = File(target.parentFile, "${target.name}.tmp")
            FileOutputStream(tmp).use { fos ->
                bmp.compress(Bitmap.CompressFormat.PNG, 92, fos)
                fos.flush()
            }
            if (target.exists()) target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }.onFailure { err ->
            Log.w(TAG, "Failed saving capital satellite cache ${target.name}: ${err.message}")
        }
    }

    private fun trimDiskCacheIfNeeded() {
        runCatching {
            val files = diskDir.listFiles { f -> f.isFile && f.name.endsWith(".png") } ?: return
            if (files.size <= MAX_DISK_FILES) return
            files.sortBy { it.lastModified() }
            val excess = files.size - MAX_DISK_FILES
            for (i in 0 until excess) {
                files[i].delete()
            }
        }
    }
}
