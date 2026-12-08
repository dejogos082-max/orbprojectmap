package com.example.graphics

import android.content.ComponentCallbacks2
import android.graphics.Bitmap
import com.example.cache.DeviceMemoryBudget
import com.example.cache.OrbeCacheManager
import com.example.geo.WorldMapDocument
import com.example.geo.WorldRect
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

data class RegionalTileKey(
    val row: Int,
    val col: Int,
    val qualityTier: Int,
    val datasetFingerprint: String
)

data class LoadedRegionalTile(
    val row: Int,
    val col: Int,
    val worldRect: WorldRect,
    val bitmap: Bitmap
)

/**
 * Hybrid RAM + Disk Regional HD Tile Streamer (8x4 grid = up to 4096x2048 effective detail).
 *
 * - Never loads the entire globe in high resolution into RAM.
 * - Streams only land-intersecting tiles visible on close zoom + predictive pan neighbors.
 * - Prioritizes visible tiles near viewport center, reads validated disk cache first,
 *   and bakes missing tiles off the main thread (max 2 concurrent workers to keep 60-120 FPS).
 * - Enforces an LRU RAM ceiling calibrated by ActivityManager and responds to onTrimMemory.
 */
class RegionalTileManager(
    private val cacheManager: OrbeCacheManager,
    private val scope: CoroutineScope,
    private var memoryBudget: DeviceMemoryBudget
) {

    companion object {
        const val MIN_STREAM_ZOOM_REL = 2.35f
    }

    private val lock = Any()
    private val lruCache = LinkedHashMap<RegionalTileKey, LoadedRegionalTile>(24, 0.75f, true)
    private val inFlight = HashMap<RegionalTileKey, Job>()
    // Single gentle worker avoids starving UI/RenderThread CPU cores while tiles settle
    private val bakeSemaphore = Semaphore(permits = 1)

    @Volatile
    private var cameraMoving: Boolean = false

    private var activeFingerprint: String = ""
    private var activeQualityTier: Int = 1

    private val _tileRevision = MutableStateFlow(0)
    val tileRevision: StateFlow<Int> = _tileRevision.asStateFlow()

    val maxTilesInRam: Int
        get() = memoryBudget.maxRegionalTilesInRam

    val loadedTileCount: Int
        get() = synchronized(lock) { lruCache.size }

    fun updateContext(datasetFingerprint: String, qualityTier: Int, budget: DeviceMemoryBudget = memoryBudget) {
        memoryBudget = budget
        val changed = (activeFingerprint != datasetFingerprint || activeQualityTier != qualityTier)
        activeFingerprint = datasetFingerprint
        activeQualityTier = qualityTier
        if (changed) {
            cancelAllInFlight()
            evictMismatched(datasetFingerprint, qualityTier)
        }
    }

    /**
     * Zero-allocation lookup for WorldMapCanvas draw loop.
     */
    fun getLoadedTile(row: Int, col: Int, qualityTier: Int, datasetFingerprint: String): LoadedRegionalTile? {
        val key = RegionalTileKey(row, col, qualityTier, datasetFingerprint)
        return synchronized(lock) {
            lruCache[key]?.takeIf { !it.bitmap.isRecycled }
        }
    }

    /**
     * Immediately halts pending HD tile baking while the user is actively panning, pinching,
     * or flinging so zero background CPU work competes with frame delivery.
     */
    fun setCameraMoving(moving: Boolean) {
        if (cameraMoving == moving) return
        cameraMoving = moving
        if (moving) {
            cancelAllInFlight()
        }
    }

    /**
     * Schedules on-demand loading/baking for visible regional HD tiles strictly after
     * the camera has settled at close zoom (>= 2.35x). Never blocks the caller.
     */
    fun requestViewportTiles(
        visibleWorld: WorldRect,
        zoomRel: Float,
        panDirX: Float,
        panDirY: Float,
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int,
        datasetFingerprint: String,
        onCacheMutated: (() -> Unit)? = null
    ) {
        // High-res global terrain covers wide/medium zoom; never stream while camera is moving.
        // Low tier avoids tile RAM overhead; Ultra already has full 4K global map so only streams on very deep zoom.
        if (cameraMoving) return
        if (qualityTier <= WorldTextureBaker.TIER_LOW) return
        val requiredZoom = if (qualityTier >= WorldTextureBaker.TIER_ULTRA) {
            if (memoryBudget.isLowRamDevice) return
            3.35f
        } else {
            MIN_STREAM_ZOOM_REL
        }
        if (zoomRel < requiredZoom) return

        val cols = WorldTextureBaker.TILE_GRID_COLS
        val rows = WorldTextureBaker.TILE_GRID_ROWS
        val tileW = doc.width / cols
        val tileH = doc.height / rows

        val minCol = floor(visibleWorld.left / tileW).toInt().coerceIn(0, cols - 1)
        val maxCol = floor(visibleWorld.right / tileW).toInt().coerceIn(0, cols - 1)
        val minRow = floor(visibleWorld.top / tileH).toInt().coerceIn(0, rows - 1)
        val maxRow = floor(visibleWorld.bottom / tileH).toInt().coerceIn(0, rows - 1)

        // Build prioritized candidate list: visible tiles first (closest to center), then 1-ring predictive prefetch
        val centerX = visibleWorld.centerX
        val centerY = visibleWorld.centerY
        val candidates = ArrayList<Pair<Int, Int>>(12)

        for (r in minRow..maxRow) {
            for (c in minCol..maxCol) {
                candidates.add(r to c)
            }
        }

        // Predictive prefetch: 1 tile ahead in pan movement direction
        val panMag = hypot(panDirX, panDirY)
        if (panMag > 0.15f) {
            val stepCol = if (panDirX > 0.25f) 1 else if (panDirX < -0.25f) -1 else 0
            val stepRow = if (panDirY > 0.25f) 1 else if (panDirY < -0.25f) -1 else 0
            val preCol = ((if (stepCol > 0) maxCol else minCol) + stepCol).coerceIn(0, cols - 1)
            val preRow = ((if (stepRow > 0) maxRow else minRow) + stepRow).coerceIn(0, rows - 1)
            if (preRow !in minRow..maxRow || preCol !in minCol..maxCol) {
                candidates.add(preRow to preCol)
            }
        }

        // Sort closest to viewport center first
        candidates.sortBy { (r, c) ->
            val rect = WorldTextureBaker.tileWorldRect(doc, r, c)
            val dx = rect.centerX - centerX
            val dy = rect.centerY - centerY
            dx * dx + dy * dy
        }

        // Bound simultaneous pending requests so rapid flings don't build stale queues
        val maxQueue = min(candidates.size, 8)
        for (i in 0 until maxQueue) {
            val (r, c) = candidates[i]
            if (!WorldTextureBaker.tileIntersectsLand(doc, r, c)) continue

            val key = RegionalTileKey(r, c, qualityTier, datasetFingerprint)
            val alreadyAvailable = synchronized(lock) {
                lruCache.containsKey(key) || inFlight.containsKey(key)
            }
            if (alreadyAvailable) continue

            val job = scope.launch(Dispatchers.Default) {
                try {
                    if (cameraMoving) return@launch
                    val diskKey = cacheManager.regionalTileKey(r, c, qualityTier)
                    var bmp = cacheManager.loadBitmap(diskKey)
                    if (bmp == null) {
                        if (cameraMoving) return@launch
                        bmp = bakeSemaphore.withPermit {
                            if (cameraMoving) return@withPermit null
                            WorldTextureBaker.bakeRegionalTile(doc, base, r, c, qualityTier)
                        } ?: return@launch
                        cacheManager.saveBitmapAtomic(
                            key = diskKey,
                            bitmap = bmp,
                            datasetFingerprint = datasetFingerprint,
                            maxDiskTiles = memoryBudget.maxRegionalTilesOnDisk
                        )
                    }

                    // Discard if user switched dataset or quality tier while baking
                    if (activeFingerprint != datasetFingerprint || activeQualityTier != qualityTier) {
                        return@launch
                    }

                    val entry = LoadedRegionalTile(
                        row = r,
                        col = c,
                        worldRect = WorldTextureBaker.tileWorldRect(doc, r, c),
                        bitmap = bmp
                    )
                    synchronized(lock) {
                        lruCache[key] = entry
                        enforceLruCapLocked(memoryBudget.maxRegionalTilesInRam)
                    }
                    _tileRevision.value = _tileRevision.value + 1
                    onCacheMutated?.invoke()
                } finally {
                    synchronized(lock) {
                        inFlight.remove(key)
                    }
                }
            }
            synchronized(lock) {
                inFlight[key] = job
            }
        }
    }

    /**
     * Responds cleanly to Android ComponentCallbacks2 memory pressure levels without
     * ever touching the core global map textures.
     */
    fun onTrimMemory(level: Int) {
        val targetCap = when {
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL ||
                level >= ComponentCallbacks2.TRIM_MEMORY_COMPLETE -> 0
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW ||
                level >= ComponentCallbacks2.TRIM_MEMORY_MODERATE -> max(2, memoryBudget.maxRegionalTilesInRam / 3)
            level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE ||
                level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> max(4, memoryBudget.maxRegionalTilesInRam / 2)
            else -> memoryBudget.maxRegionalTilesInRam
        }
        val evicted = synchronized(lock) {
            enforceLruCapLocked(targetCap)
        }
        if (evicted > 0) {
            _tileRevision.value = _tileRevision.value + 1
        }
    }

    fun clearRamCache() {
        cancelAllInFlight()
        synchronized(lock) {
            lruCache.clear()
        }
        _tileRevision.value = _tileRevision.value + 1
    }

    private fun cancelAllInFlight() {
        val jobs = synchronized(lock) {
            val copy = inFlight.values.toList()
            inFlight.clear()
            copy
        }
        for (j in jobs) j.cancel()
    }

    private fun evictMismatched(fingerprint: String, qualityTier: Int) {
        synchronized(lock) {
            val it = lruCache.entries.iterator()
            while (it.hasNext()) {
                val entry = it.next()
                if (entry.key.datasetFingerprint != fingerprint || entry.key.qualityTier != qualityTier) {
                    it.remove()
                }
            }
        }
    }

    private fun enforceLruCapLocked(cap: Int): Int {
        var removed = 0
        val it = lruCache.entries.iterator()
        while (lruCache.size > cap && it.hasNext()) {
            it.next()
            it.remove()
            removed++
        }
        return removed
    }
}
