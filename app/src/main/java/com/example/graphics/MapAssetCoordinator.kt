package com.example.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.os.SystemClock
import android.util.Log
import com.example.R
import com.example.cache.DeviceMemoryBudget
import com.example.cache.OrbeCacheManager
import com.example.geo.Country
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicLong
import kotlin.coroutines.coroutineContext
import kotlin.math.min

enum class AssetLoadStage(val stageResId: Int) {
    PURGING_PREVIOUS(R.string.startup_stage_purging),
    MEMORY_BUDGET(R.string.startup_stage_memory),
    GEO_DATASET(R.string.startup_stage_geo),
    BASE_TEXTURES(R.string.startup_stage_textures),
    BATHYMETRY(R.string.startup_stage_bathymetry),
    COAST_SDF(R.string.startup_stage_coast_sdf),
    TERRAIN_TEXTURE(R.string.startup_stage_terrain),
    SAVING_CACHE(R.string.startup_stage_saving),
    INTEGRITY_CHECK(R.string.startup_stage_integrity),
    READY(R.string.startup_stage_ready)
}

data class AssetLoadProgress(
    val stage: AssetLoadStage,
    val completedUnits: Int,
    val totalUnits: Int,
    val detailNote: String
) {
    val fraction: Float
        get() = if (totalUnits <= 0) 0f else (completedUnits.toFloat() / totalUnits.toFloat()).coerceIn(0f, 1f)
}

data class CountryIntegrityReport(
    val totalCountries: Int,
    val validCountries: Int,
    val invalidCountryIds: List<String>,
    val verifiedCapitalsCount: Int,
    val textureWidth: Int,
    val textureHeight: Int,
    val requestedQualityTier: Int,
    val activeQualityTier: Int,
    val fallbackUsed: Boolean,
    val fallbackReasons: List<String>,
    val coastSdfWidth: Int = 0
) {
    val allCountriesValid: Boolean
        get() = totalCountries > 0 && validCountries == totalCountries && invalidCountryIds.isEmpty()
}

data class PreparedMapAssets(
    val generation: Long,
    val baseTextures: BaseMapTextures,
    val bakedTextures: BakedWorldTextures,
    val integrityReport: CountryIntegrityReport,
    val isWarmHit: Boolean,
    val durationMs: Long
)

/**
 * Centralized HD Map Asset Preloader & Lifecycle Coordinator (Stage 7):
 * - Single shared cache for decoded base HD textures (zero duplicate RAM copies)
 * - Reuses bathymetry across quality tier switches on the same dataset
 * - Enforces generation-based safe cancellation when quality changes mid-load
 * - Prepares complete global terrain textures off the main thread before atomic swap
 * - Automatic tier-downgrade + emergency synthetic fallback so no country is ever invisible
 * - Runs full country geometry & texture integrity validation before releasing loading screen
 * - Safely retires superseded terrain bitmaps only when no longer active
 */
class MapAssetCoordinator(
    private val context: Context,
    private val cacheManager: OrbeCacheManager
) {

    companion object {
        private const val TAG = "MapAssetCoordinator"
    }

    private val baseLock = Mutex()
    private val commitLock = Any()
    private val generationCounter = AtomicLong(0L)

    @Volatile
    private var sharedBaseTextures: BaseMapTextures? = null

    @Volatile
    private var activeBaked: BakedWorldTextures? = null

    @Volatile
    private var activeReport: CountryIntegrityReport? = null

    // Tracks retired terrain bitmaps waiting one swap cycle before safe GC/release
    private val pendingRetirement = ArrayList<Bitmap>(4)

    fun nextGeneration(): Long = generationCounter.incrementAndGet()

    fun currentGeneration(): Long = generationCounter.get()

    fun currentActiveBaked(): BakedWorldTextures? = activeBaked

    fun currentIntegrityReport(): CountryIntegrityReport? = activeReport

    /**
     * Loads and caches shared base HD textures once (with mipmaps and safe synthetic fallback).
     */
    suspend fun getOrLoadBaseTextures(
        failAssetNamesForTest: Set<String> = emptySet()
    ): BaseMapTextures = baseLock.withLock {
        val existing = sharedBaseTextures
        if (existing != null && failAssetNamesForTest.isEmpty() && isBaseTexturesValid(existing)) {
            return@withLock existing
        }
        Log.i(TAG, "Decoding shared HD base map textures (urban fabric + terrain micro + ocean + ice)")
        val loaded = WorldTextureBaker.loadBaseTextures(context, failAssetNamesForTest)
        if (loaded.fallbackReasons.isNotEmpty()) {
            Log.w(TAG, "Base textures loaded with ${loaded.fallbackReasons.size} fallback(s): ${loaded.fallbackReasons.joinToString("; ")}")
        }
        if (failAssetNamesForTest.isEmpty()) {
            sharedBaseTextures = loaded
        }
        loaded
    }

    /**
     * Immediately detaches and recycles all active & pending tier-specific bitmaps (terrain, heightMap,
     * coastSdf) so switching obligatorily into Ultra HD 4K starts with clean heap memory (zero OOM
     * caused by holding old tier + 4K bitmaps simultaneously). Caller MUST first detach `bakedTextures`
     * from UI state so Canvas is not drawing these bitmaps.
     */
    fun purgeActiveTierBitmaps(keepBathymetry: Boolean = true) {
        synchronized(commitLock) {
            val prev = activeBaked
            activeBaked = null
            activeReport = null
            for (i in pendingRetirement.indices) {
                val bmp = pendingRetirement[i]
                if (!bmp.isRecycled) runCatching { bmp.recycle() }
            }
            pendingRetirement.clear()
            if (prev != null) {
                if (!prev.terrainRelief.isRecycled) runCatching { prev.terrainRelief.recycle() }
                prev.heightMap?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
                prev.coastSdf?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
                if (!keepBathymetry && !prev.bathymetry.isRecycled) {
                    runCatching { prev.bathymetry.recycle() }
                }
            }
        }
        Log.i(TAG, "Purged previous tier terrain/height/SDF bitmaps before Ultra HD load")
    }

    /**
     * Coordinated, dependency-ordered preparation of all essential map resources for [doc]
     * at [requestedQualityTier] (0=Low, 1=Medium, 2=High, 3=Ultra).
     *
     * Progress advances strictly upon real resource completion (7 dependency units).
     * When [purgePreviousBeforeLoad] is true (mandatory on Ultra switch), previous lower-tier
     * graphics are eliminated FIRST so Ultra 4K + heightMap + CoastSdf allocate cleanly.
     */
    suspend fun prepareMapBundle(
        doc: WorldMapDocument,
        requestedQualityTier: Int,
        memoryBudget: DeviceMemoryBudget,
        forceRebuild: Boolean = false,
        purgePreviousBeforeLoad: Boolean = false,
        generation: Long = nextGeneration(),
        failBaseAssetsForTest: Set<String> = emptySet(),
        simulateTerrainFailureForTiers: Set<Int> = emptySet(),
        onProgress: ((AssetLoadProgress) -> Unit)? = null
    ): PreparedMapAssets = withContext(Dispatchers.Default) {
        val startMs = SystemClock.elapsedRealtime()
        val targetTier = requestedQualityTier.coerceIn(WorldTextureBaker.TIER_LOW, WorldTextureBaker.TIER_ULTRA)
        val fingerprint = WorldTextureBaker.computeDatasetFingerprint(doc)
        val totalUnits = 7

        fun ensureLatestGeneration() {
            coroutineContext.ensureActive()
            if (generationCounter.get() != generation) {
                Log.i(TAG, "Cancelling superseded asset load gen=$generation (latest=${generationCounter.get()})")
                throw CancellationException("Superseded by newer asset generation")
            }
        }

        // Unit 1: Mandatory purge (when switching to Ultra) + Cache & budget validation
        ensureLatestGeneration()
        if (purgePreviousBeforeLoad) {
            onProgress?.invoke(
                AssetLoadProgress(
                    stage = AssetLoadStage.PURGING_PREVIOUS,
                    completedUnits = 1,
                    totalUnits = totalUnits,
                    detailNote = "Eliminando gráfico anterior para carregar ${tierLabel(targetTier)}…"
                )
            )
            purgeActiveTierBitmaps(keepBathymetry = false)
        } else {
            onProgress?.invoke(
                AssetLoadProgress(
                    stage = AssetLoadStage.MEMORY_BUDGET,
                    completedUnits = 1,
                    totalUnits = totalUnits,
                    detailNote = "RAM ${memoryBudget.totalRamMb} MB · Nível ${tierLabel(targetTier)}"
                )
            )
        }

        val needsShaderHeight = WorldTextureBaker.shaderReliefEnabled(targetTier)
        val warmAvailable = !forceRebuild &&
            failBaseAssetsForTest.isEmpty() &&
            simulateTerrainFailureForTiers.isEmpty() &&
            cacheManager.hasValidWarmCache(
                datasetFingerprint = fingerprint,
                qualityTier = targetTier,
                requireHeightMap = needsShaderHeight,
                requireCoastSdf = true
            )

        if (forceRebuild) {
            cacheManager.clearAllDerivedCache(fingerprint)
        } else {
            cacheManager.prepareAndValidate(fingerprint)
        }

        // Unit 2: Shared HD base textures
        ensureLatestGeneration()
        val base = getOrLoadBaseTextures(failBaseAssetsForTest)
        onProgress?.invoke(
            AssetLoadProgress(
                stage = AssetLoadStage.BASE_TEXTURES,
                completedUnits = 2,
                totalUnits = totalUnits,
                detailNote = "Texturas HD com mipmaps carregadas (${doc.urbanCenters.size} polos urbanos)"
            )
        )

        // Reuse exact active bundle if already ready for same (fingerprint, tier) and not forceRebuild
        val existingActive = activeBaked
        if (!forceRebuild &&
            failBaseAssetsForTest.isEmpty() &&
            simulateTerrainFailureForTiers.isEmpty() &&
            existingActive != null &&
            existingActive.datasetFingerprint == fingerprint &&
            existingActive.qualityTier == targetTier &&
            !existingActive.bathymetry.isRecycled &&
            !existingActive.terrainRelief.isRecycled
        ) {
            val report = validateCountryIntegrity(doc, existingActive, base.fallbackReasons)
            onProgress?.invoke(
                AssetLoadProgress(
                    stage = AssetLoadStage.READY,
                    completedUnits = totalUnits,
                    totalUnits = totalUnits,
                    detailNote = "${report.validCountries}/${report.totalCountries} países prontos · ${existingActive.terrainRelief.width}×${existingActive.terrainRelief.height}"
                )
            )
            return@withContext PreparedMapAssets(
                generation = generation,
                baseTextures = base,
                bakedTextures = existingActive,
                integrityReport = report,
                isWarmHit = true,
                durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            )
        }

        // Unit 3: Bathymetry (reuse in-memory if same dataset -> disk cache -> fresh bake)
        ensureLatestGeneration()
        val bathyKey = cacheManager.bathymetryKey()
        var bathyReused = false
        var bathyWasBaked = false
        var bathy: Bitmap? = if (!forceRebuild &&
            existingActive != null &&
            existingActive.datasetFingerprint == fingerprint &&
            !existingActive.bathymetry.isRecycled
        ) {
            bathyReused = true
            existingActive.bathymetry
        } else {
            cacheManager.loadBitmap(bathyKey)
        }
        if (bathy == null) {
            bathy = runCatching { WorldTextureBaker.bakeGlobalBathymetry(doc) }.getOrElse { err ->
                Log.e(TAG, "Bathymetry bake failed; synthesizing ocean fallback", err)
                Bitmap.createBitmap(256, 128, Bitmap.Config.RGB_565).apply {
                    eraseColor(Color.rgb(10, 33, 54))
                    setHasMipMap(true)
                }
            }
            bathyWasBaked = true
        }
        onProgress?.invoke(
            AssetLoadProgress(
                stage = AssetLoadStage.BATHYMETRY,
                completedUnits = 3,
                totalUnits = totalUnits,
                detailNote = if (bathyReused) "Batimetria reutilizada em RAM" else "Batimetria costeira pronta"
            )
        )

        // Unit 4: High-resolution CoastSdf (beaches, shallow turquoise water & surf foam)
        ensureLatestGeneration()
        val sdfKey = cacheManager.coastSdfKey(targetTier)
        var sdfWasBaked = false
        var coastSdf: Bitmap? = if (!forceRebuild &&
            existingActive != null &&
            existingActive.datasetFingerprint == fingerprint &&
            existingActive.qualityTier == targetTier &&
            existingActive.coastSdf != null &&
            !existingActive.coastSdf.isRecycled
        ) {
            existingActive.coastSdf
        } else if (!forceRebuild) {
            cacheManager.loadBitmap(sdfKey)
        } else {
            null
        }
        if (coastSdf == null) {
            coastSdf = runCatching { CoastSdf.bake(doc, targetTier) }.getOrElse { err ->
                if (err is CancellationException) throw err
                Log.w(TAG, "CoastSdf bake failed at tier $targetTier; retrying compact SDF", err)
                runCatching { CoastSdf.bake(doc, WorldTextureBaker.TIER_LOW) }.getOrNull()
            }
            if (coastSdf != null) sdfWasBaked = true
        }
        onProgress?.invoke(
            AssetLoadProgress(
                stage = AssetLoadStage.COAST_SDF,
                completedUnits = 4,
                totalUnits = totalUnits,
                detailNote = if (coastSdf != null) {
                    "Praias e costa SDF (${coastSdf.width}×${coastSdf.height}) prontos"
                } else {
                    "Costa base pronta"
                }
            )
        )

        // Unit 5: Global terrain texture (+ 16-bit heightMap on Ultra) with Ultra OOM retry & safe fallback
        ensureLatestGeneration()
        val fallbackReasons = ArrayList<String>(base.fallbackReasons)
        var resolvedTier = targetTier
        var terrain: Bitmap? = null
        var heightMap: Bitmap? = null
        var terrainWasBaked = false
        var terrainFallbackUsed = false

        var attemptTier = targetTier
        while (attemptTier >= WorldTextureBaker.TIER_LOW && terrain == null) {
            ensureLatestGeneration()
            val tierKey = cacheManager.globalTerrainKey(attemptTier)
            val heightKey = cacheManager.globalHeightKey(attemptTier)
            val shaderRelief = WorldTextureBaker.shaderReliefEnabled(attemptTier)
            try {
                if (attemptTier in simulateTerrainFailureForTiers) {
                    throw OutOfMemoryError("Simulated HD allocation failure at tier $attemptTier")
                }
                val fromDiskColor = if (!forceRebuild) cacheManager.loadBitmap(tierKey) else null
                val fromDiskHeight = if (!forceRebuild && shaderRelief && fromDiskColor != null) {
                    cacheManager.loadBitmap(heightKey)
                } else {
                    null
                }
                val diskHitValid = fromDiskColor != null && !fromDiskColor.isRecycled &&
                    fromDiskColor.width > 0 && fromDiskColor.height > 0 &&
                    (!shaderRelief || (fromDiskHeight != null && !fromDiskHeight.isRecycled))

                if (diskHitValid) {
                    terrain = fromDiskColor
                    heightMap = fromDiskHeight
                    resolvedTier = attemptTier
                } else {
                    fromDiskColor?.takeIf { !it.isRecycled }?.let { runCatching { it.recycle() } }
                    val layers = try {
                        WorldTextureBaker.bakeGlobalTerrainLayers(doc, base, attemptTier)
                    } catch (oom: OutOfMemoryError) {
                        // On Ultra, retry 3840x2000 STILL in Ultra HD before ever downgrading to High!
                        if (attemptTier == WorldTextureBaker.TIER_ULTRA) {
                            Log.w(TAG, "Ultra 4096x2133 OOM; retrying Ultra 3840x2000 cleanly")
                            WorldTextureBaker.bakeGlobalTerrainLayers(
                                doc = doc,
                                base = base,
                                qualityTier = attemptTier,
                                overrideDimensions = 3840 to 2000
                            )
                        } else {
                            throw oom
                        }
                    }
                    val bakedBmp = layers.color
                    if (bakedBmp.isRecycled || bakedBmp.width <= 0 || bakedBmp.height <= 0) {
                        throw IllegalStateException("Baked terrain bitmap invalid for tier $attemptTier")
                    }
                    terrain = bakedBmp
                    heightMap = layers.height
                    terrainWasBaked = true
                    resolvedTier = attemptTier
                }
                if (attemptTier < targetTier) {
                    terrainFallbackUsed = true
                    val reason = "Fallback HD aplicado: ${tierLabel(targetTier)} -> ${tierLabel(attemptTier)}"
                    Log.w(TAG, reason)
                    fallbackReasons.add(reason)
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                val reason = "Falha na textura ${tierLabel(attemptTier)}: ${err.message ?: err.javaClass.simpleName}"
                Log.e(TAG, reason, err)
                fallbackReasons.add(reason)
                attemptTier--
            }
        }

        // Last-resort guaranteed non-invisible flat vector terrain fallback if all tiers failed
        if (terrain == null) {
            terrainFallbackUsed = true
            resolvedTier = WorldTextureBaker.TIER_LOW
            val reason = "Fallback emergencial vetorial ativado para garantir visibilidade de todos os países"
            Log.e(TAG, reason)
            fallbackReasons.add(reason)
            terrain = bakeEmergencyVectorFallback(doc)
        }

        val finalTerrain = terrain
        onProgress?.invoke(
            AssetLoadProgress(
                stage = AssetLoadStage.TERRAIN_TEXTURE,
                completedUnits = 5,
                totalUnits = totalUnits,
                detailNote = "Terreno ${tierLabel(resolvedTier)} (${finalTerrain.width}×${finalTerrain.height}) pronto"
            )
        )

        // Unit 6: Atomic disk cache persistence (persists terrain + Ultra heightMap + CoastSdf in schema v9!)
        ensureLatestGeneration()
        if ((bathyWasBaked || terrainWasBaked || sdfWasBaked) && simulateTerrainFailureForTiers.isEmpty()) {
            onProgress?.invoke(
                AssetLoadProgress(
                    stage = AssetLoadStage.SAVING_CACHE,
                    completedUnits = 6,
                    totalUnits = totalUnits,
                    detailNote = "Gravando cache HD validado CRC32…"
                )
            )
            if (bathyWasBaked) {
                cacheManager.saveBitmapAtomic(bathyKey, bathy, fingerprint)
            }
            if (sdfWasBaked && coastSdf != null && !coastSdf.isRecycled) {
                cacheManager.saveBitmapAtomic(cacheManager.coastSdfKey(resolvedTier), coastSdf, fingerprint)
            }
            if (terrainWasBaked) {
                cacheManager.saveBitmapAtomic(cacheManager.globalTerrainKey(resolvedTier), finalTerrain, fingerprint)
                val hm = heightMap
                if (hm != null && !hm.isRecycled) {
                    cacheManager.saveBitmapAtomic(cacheManager.globalHeightKey(resolvedTier), hm, fingerprint)
                }
            }
        } else {
            onProgress?.invoke(
                AssetLoadProgress(
                    stage = AssetLoadStage.SAVING_CACHE,
                    completedUnits = 6,
                    totalUnits = totalUnits,
                    detailNote = "Cache persistente HD validado"
                )
            )
        }

        val bakedBundle = BakedWorldTextures(
            bathymetry = bathy,
            terrainRelief = finalTerrain,
            qualityTier = resolvedTier,
            isFullDataset = doc.isFullNaturalEarth,
            datasetFingerprint = fingerprint,
            requestedQualityTier = targetTier,
            isFallback = terrainFallbackUsed || base.fallbackReasons.isNotEmpty(),
            fallbackReason = fallbackReasons.firstOrNull(),
            heightMap = heightMap,
            coastSdf = coastSdf
        )

        // Unit 7: Country integrity validation before releasing loading screen / atomic commit
        ensureLatestGeneration()
        val report = validateCountryIntegrity(doc, bakedBundle, fallbackReasons)
        if (!report.allCountriesValid) {
            Log.e(
                TAG,
                "Integrity warning: ${report.invalidCountryIds.size} invalid countries: ${report.invalidCountryIds.take(10)}"
            )
        } else {
            Log.i(
                TAG,
                "Integrity OK: ${report.validCountries}/${report.totalCountries} countries verified, " +
                    "${report.verifiedCapitalsCount} capitals mapped, texture=${report.textureWidth}x${report.textureHeight} " +
                    "(requested=${tierLabel(targetTier)}, active=${tierLabel(resolvedTier)}, fallback=${report.fallbackUsed})"
            )
        }

        // Atomic commit ONLY if this generation is still the newest request!
        val committed = synchronized(commitLock) {
            if (generationCounter.get() != generation) {
                false
            } else {
                val previous = activeBaked
                activeBaked = bakedBundle
                activeReport = report
                retireSupersededBitmapsLocked(previous, bakedBundle)
                true
            }
        }

        if (!committed) {
            // Safely discard unreferenced bitmap produced by cancelled generation
            if (finalTerrain !== activeBaked?.terrainRelief && !finalTerrain.isRecycled) {
                finalTerrain.recycle()
            }
            throw CancellationException("Superseded before atomic commit")
        }

        val elapsed = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
        onProgress?.invoke(
            AssetLoadProgress(
                stage = AssetLoadStage.READY,
                completedUnits = totalUnits,
                totalUnits = totalUnits,
                detailNote = "${report.validCountries}/${report.totalCountries} países · ${finalTerrain.width}×${finalTerrain.height} (${elapsed} ms)"
            )
        )

        PreparedMapAssets(
            generation = generation,
            baseTextures = base,
            bakedTextures = bakedBundle,
            integrityReport = report,
            isWarmHit = warmAvailable && !bathyWasBaked && !terrainWasBaked && !sdfWasBaked,
            durationMs = elapsed
        )
    }

    /**
     * Walks EVERY loadable country in [doc] and verifies:
     * - valid non-empty geometry rings & parts
     * - finite non-degenerate bounding box
     * - valid fill & stroke paths
     * - active non-recycled global bathymetry & terrain texture covering the country
     *   (sampling alpha on the terrain bitmap for normal-sized countries so none render invisible)
     */
    fun validateCountryIntegrity(
        doc: WorldMapDocument,
        baked: BakedWorldTextures,
        extraFallbackReasons: List<String> = emptyList()
    ): CountryIntegrityReport {
        val terrain = baked.terrainRelief
        val bathy = baked.bathymetry
        val texturesHealthy = !terrain.isRecycled && terrain.width > 0 && terrain.height > 0 &&
            !bathy.isRecycled && bathy.width > 0 && bathy.height > 0

        val invalid = ArrayList<String>()
        var validCount = 0
        var capitalsCount = 0

        val scaleX = if (texturesHealthy && doc.width > 0f) terrain.width / doc.width else 0f
        val scaleY = if (texturesHealthy && doc.height > 0f) terrain.height / doc.height else 0f

        for (i in doc.countries.indices) {
            val c = doc.countries[i]
            if (c.capitalCoord != null) capitalsCount++

            val geomValid = isCountryGeometryValid(c)
            if (!geomValid || !texturesHealthy) {
                invalid.add(c.id)
                continue
            }

            // Confirm the country's projected interior has opaque terrain pixels when large enough
            // to occupy >= 3x3 pixels in the baked texture (tiny island micro-states remain valid via geometry)
            val spanPxX = c.focusBbox.width * scaleX
            val spanPxY = c.focusBbox.height * scaleY
            var pixelCoverageOk = true
            if (spanPxX >= 3f && spanPxY >= 3f) {
                val px = (c.labelX * scaleX).toInt().coerceIn(0, terrain.width - 1)
                val py = (c.labelY * scaleY).toInt().coerceIn(0, terrain.height - 1)
                val centerAlpha = (terrain.getPixel(px, py) ushr 24) and 0xFF
                if (centerAlpha == 0) {
                    // Check neighborhood around label, focusBbox center, verified capital, and polygon interior points
                    pixelCoverageOk = hasNonZeroAlphaNearby(terrain, px, py) ||
                        hasNonZeroAlphaNearby(
                            terrain,
                            (c.focusBbox.centerX * scaleX).toInt().coerceIn(0, terrain.width - 1),
                            (c.focusBbox.centerY * scaleY).toInt().coerceIn(0, terrain.height - 1)
                        ) ||
                        hasCountryInteriorAlpha(terrain, c, scaleX, scaleY)
                }
            }

            if (pixelCoverageOk) {
                validCount++
            } else {
                invalid.add(c.id)
            }
        }

        val allReasons = LinkedHashSet<String>()
        allReasons.addAll(extraFallbackReasons)
        baked.fallbackReason?.let { allReasons.add(it) }

        return CountryIntegrityReport(
            totalCountries = doc.countries.size,
            validCountries = validCount,
            invalidCountryIds = invalid,
            verifiedCapitalsCount = capitalsCount,
            textureWidth = if (texturesHealthy) terrain.width else 0,
            textureHeight = if (texturesHealthy) terrain.height else 0,
            requestedQualityTier = baked.requestedQualityTier,
            activeQualityTier = baked.qualityTier,
            fallbackUsed = baked.isFallback || allReasons.isNotEmpty(),
            fallbackReasons = allReasons.toList(),
            coastSdfWidth = baked.coastSdf?.takeIf { !it.isRecycled }?.width ?: 0
        )
    }

    /**
     * Releases all cached references cleanly (e.g. when ViewModel is cleared).
     */
    fun releaseAll() {
        generationCounter.incrementAndGet()
        synchronized(commitLock) {
            pendingRetirement.clear()
            activeBaked = null
            activeReport = null
        }
        sharedBaseTextures = null
    }

    private fun retireSupersededBitmapsLocked(previous: BakedWorldTextures?, next: BakedWorldTextures) {
        // Keep only the latest superseded bitmap detached so Skia never reads a recycled bitmap mid-frame;
        // once a second swap occurs, older retired bitmaps are guaranteed no longer referenced.
        while (pendingRetirement.size >= 2) {
            val oldest = pendingRetirement.removeAt(0)
            if (oldest !== next.terrainRelief &&
                oldest !== next.bathymetry &&
                oldest !== next.heightMap &&
                oldest !== next.coastSdf &&
                !oldest.isRecycled
            ) {
                runCatching { oldest.recycle() }
            }
        }
        if (previous != null) {
            if (previous.terrainRelief !== next.terrainRelief && !previous.terrainRelief.isRecycled) {
                pendingRetirement.add(previous.terrainRelief)
            }
            if (previous.bathymetry !== next.bathymetry && !previous.bathymetry.isRecycled) {
                pendingRetirement.add(previous.bathymetry)
            }
            previous.heightMap?.let { prevHm ->
                if (prevHm !== next.heightMap && !prevHm.isRecycled) pendingRetirement.add(prevHm)
            }
            previous.coastSdf?.let { prevSdf ->
                if (prevSdf !== next.coastSdf && !prevSdf.isRecycled) pendingRetirement.add(prevSdf)
            }
        }
    }

    private fun isCountryGeometryValid(c: Country): Boolean {
        if (c.rings.isEmpty() || c.parts.isEmpty()) return false
        if (!c.bbox.left.isFinite() || !c.bbox.right.isFinite() ||
            !c.bbox.top.isFinite() || !c.bbox.bottom.isFinite()
        ) return false
        if (c.bbox.width <= 0f || c.bbox.height <= 0f) return false
        if (c.fillPath.isEmpty || c.strokePath.isEmpty) return false
        return true
    }

    private fun hasCountryInteriorAlpha(
        terrain: Bitmap,
        c: Country,
        scaleX: Float,
        scaleY: Float
    ): Boolean {
        c.capitalCoord?.let { cap ->
            val capX = (cap.worldX * scaleX).toInt().coerceIn(0, terrain.width - 1)
            val capY = (cap.worldY * scaleY).toInt().coerceIn(0, terrain.height - 1)
            if (hasNonZeroAlphaNearby(terrain, capX, capY)) return true
        }
        val candidateParts = if (c.parts.size <= 1) {
            c.parts
        } else {
            c.parts.sortedByDescending { it.area }.take(4)
        }
        for (part in candidateParts) {
            val interior = GeoMath.findInteriorPoint(c.rings, part) ?: continue
            val ix = (interior.first * scaleX).toInt().coerceIn(0, terrain.width - 1)
            val iy = (interior.second * scaleY).toInt().coerceIn(0, terrain.height - 1)
            if (hasNonZeroAlphaNearby(terrain, ix, iy)) return true
        }
        return false
    }

    private fun hasNonZeroAlphaNearby(bmp: Bitmap, cx: Int, cy: Int): Boolean {
        val x0 = (cx - 2).coerceAtLeast(0)
        val x1 = min(bmp.width - 1, cx + 2)
        val y0 = (cy - 2).coerceAtLeast(0)
        val y1 = min(bmp.height - 1, cy + 2)
        for (y in y0..y1) {
            for (x in x0..x1) {
                if (((bmp.getPixel(x, y) ushr 24) and 0xFF) > 0) return true
            }
        }
        return false
    }

    private fun isBaseTexturesValid(base: BaseMapTextures): Boolean =
        !base.oceanSurface.isRecycled &&
            !base.terrainDetail.isRecycled &&
            !base.polarIce.isRecycled &&
            !base.cloudWisps.isRecycled &&
            !base.urbanFabric.isRecycled &&
            !base.terrainMicro.isRecycled &&
            !base.rainforestCanopy.isRecycled &&
            !base.borealForest.isRecycled

    private fun bakeEmergencyVectorFallback(doc: WorldMapDocument): Bitmap {
        val w = 1024
        val h = 533
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        canvas.scale(w / doc.width, h / doc.height)
        val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
        val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 2.5f
            color = 0x5815262A
        }
        for (c in doc.countries) {
            fillPaint.color = android.graphics.Color.argb(
                255,
                (c.baseColor.red * 255f).toInt().coerceIn(0, 255),
                (c.baseColor.green * 255f).toInt().coerceIn(0, 255),
                (c.baseColor.blue * 255f).toInt().coerceIn(0, 255)
            )
            canvas.drawPath(c.fillPath, fillPaint)
        }
        for (bt in doc.borderTiles) {
            canvas.drawPath(bt.borderPath, strokePaint)
        }
        bmp.setHasMipMap(true)
        return bmp
    }

    fun tierLabel(tier: Int): String = when (tier.coerceIn(WorldTextureBaker.TIER_LOW, WorldTextureBaker.TIER_ULTRA)) {
        WorldTextureBaker.TIER_ULTRA -> "Ultra 4K"
        WorldTextureBaker.TIER_HIGH -> "High"
        WorldTextureBaker.TIER_MEDIUM -> "Medium"
        else -> "Low"
    }
}
