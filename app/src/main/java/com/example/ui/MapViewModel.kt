package com.example.ui

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.util.Log
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.R
import com.example.cache.CacheDiagnostics
import com.example.cache.OrbeCacheManager
import com.example.geo.CatalogRow
import com.example.geo.Country
import com.example.geo.CountryIndex
import com.example.geo.CountryReliefProfile
import com.example.geo.GeoMath
import com.example.geo.ReliefAtlasRepository
import com.example.geo.WorldMapDocument
import com.example.geo.WorldMapRepository
import com.example.geo.WorldRect
import com.example.graphics.BakedWorldTextures
import com.example.graphics.BaseMapTextures
import com.example.graphics.CapitalLandmarkRepository
import com.example.graphics.CountryIntegrityReport
import com.example.graphics.DiplomaticVehicleRepository
import com.example.graphics.MapAssetCoordinator
import com.example.graphics.RegionalTileManager
import com.example.graphics.WorldTextureBaker
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SaveSlotSummary
import com.example.simulation.SimSpeed
import com.example.simulation.SimulationEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs

enum class QualityMode(val tier: Int) {
    LOW(WorldTextureBaker.TIER_LOW),
    MEDIUM(WorldTextureBaker.TIER_MEDIUM),
    HIGH(WorldTextureBaker.TIER_HIGH),
    ULTRA(WorldTextureBaker.TIER_ULTRA);

    companion object {
        fun fromTier(tier: Int): QualityMode = entries.firstOrNull { it.tier == tier } ?: HIGH
    }
}

data class FlyToRequest(
    val id: Long,
    val focusBbox: WorldRect
)

data class ZoomStepRequest(
    val id: Long,
    val factor: Float
)

data class GeoReadout(
    val lon: Float = Float.NaN,
    val lat: Float = Float.NaN,
    val hasReading: Boolean = false
)

data class PerformanceTelemetry(
    val fps: Int = 60,
    val frameMs: Float = 16.6f,
    val refreshHz: Int = 60,
    val activeQualityLevel: Int = WorldTextureBaker.TIER_HIGH
)

/**
 * Honest task-driven startup state.
 * Remains visible until ALL essential map resources (geometry, verified capitals, HD base
 * textures, bathymetry, global terrain for the active quality tier, and country integrity
 * validation) are ready, preventing any country from rendering invisible on launch.
 */
data class StartupState(
    val isReady: Boolean = false,
    val showLoadingOverlay: Boolean = true,
    val progress: Float = 0f,
    @param:StringRes val stageResId: Int = R.string.startup_stage_memory,
    val detailNote: String = "",
    val errorMessage: String? = null,
    val isUltraTransition: Boolean = false
)

/**
 * Low-frequency stable UI state. High-frequency streams (geo coordinates and FPS telemetry)
 * live in dedicated StateFlows so map panning and 4 Hz FPS ticks never recompose the HUD tree.
 */
data class MapUiState(
    val document: WorldMapDocument? = null,
    val index: CountryIndex? = null,
    val baseTextures: BaseMapTextures? = null,
    val bakedTextures: BakedWorldTextures? = null,
    val selectedCountry: Country? = null,
    val onboardingCandidateCountry: Country? = null,
    val onboardingPresidentName: String = "",
    val onboardingAvatarId: Int = 1,
    val isPresidentProfileEditorOpen: Boolean = false,
    val activeHudModule: HudCommandModule? = null,
    val isNotificationCenterOpen: Boolean = false,
    val notificationCenterTab: Int = 0,
    val isSettingsOpen: Boolean = false,
    val settingsTab: SettingsSheetTab = SettingsSheetTab.SAVES,
    val settingsSection: SettingsSection = SettingsSection.HUB,
    val activeSaveSlot: Int = 1,
    val searchQuery: String = "",
    val searchResults: List<CatalogRow> = emptyList(),
    val isLoadingFullMap: Boolean = false,
    val isSwitchingQuality: Boolean = false,
    val qualitySwitchNote: String = "",
    val qualityMode: QualityMode = QualityMode.HIGH,
    val hudScaleMode: HudScaleMode = HudScaleMode.AUTO,
    val flyToRequest: FlyToRequest? = null,
    val resetViewToken: Long = 0L,
    val zoomStepRequest: ZoomStepRequest? = null,
    val openGovernmentTabToken: Long = 0L,
    val startupState: StartupState = StartupState(),
    val cacheDiagnostics: CacheDiagnostics = CacheDiagnostics()
)

class MapViewModel(application: Application) : AndroidViewModel(application) {

    companion object {
        private const val TAG = "MapViewModel"
        private const val GRAPHICS_PREFS = "orbe_graphics_prefs"
        private const val KEY_QUALITY_TIER = "quality_tier_v7"
        private const val KEY_HUD_SCALE_MODE = "hud_scale_mode_v15"
        private const val KEY_ACTIVE_SAVE_SLOT = "active_save_slot_v1"
    }

    private val appContext = application.applicationContext
    private val graphicsPrefs = appContext.getSharedPreferences(GRAPHICS_PREFS, Context.MODE_PRIVATE)
    private val repository = WorldMapRepository(appContext)
    val cacheManager = OrbeCacheManager(appContext)
    val assetCoordinator = MapAssetCoordinator(appContext, cacheManager)
    private var memoryBudget = cacheManager.estimateMemoryBudget()
    val regionalTileManager = RegionalTileManager(cacheManager, viewModelScope, memoryBudget)
    val capitalLandmarkRepository = CapitalLandmarkRepository(appContext)
    val diplomaticVehicleRepository = DiplomaticVehicleRepository(appContext)

    // Stage 1..7 core subsystems (preserved untouched)
    val saveGameRepository = SaveGameRepository(appContext)
    val reliefAtlasRepository = ReliefAtlasRepository()
    val simulationEngine = SimulationEngine(
        onAutosaveRequested = ::scheduleAutosave
    )

    val gameState: StateFlow<GameState> = simulationEngine.gameState
    val dayProgress: StateFlow<Float> = simulationEngine.dayProgress

    private val _autosaveBadge = MutableStateFlow(AutosaveBadgeState.IDLE)
    val autosaveBadge: StateFlow<AutosaveBadgeState> = _autosaveBadge.asStateFlow()

    private val _saveRecoveryNotice = MutableStateFlow<SaveRecoveryNotice?>(null)
    val saveRecoveryNotice: StateFlow<SaveRecoveryNotice?> = _saveRecoveryNotice.asStateFlow()

    private val _saveSlots = MutableStateFlow<List<SaveSlotSummary>>(emptyList())
    val saveSlots: StateFlow<List<SaveSlotSummary>> = _saveSlots.asStateFlow()

    private val _reliefAtlasRevision = MutableStateFlow(0)
    val reliefAtlasRevision: StateFlow<Int> = _reliefAtlasRevision.asStateFlow()

    private val _decisionFeedback = MutableStateFlow<PresidentialDecisionFeedback?>(null)
    val decisionFeedback: StateFlow<PresidentialDecisionFeedback?> = _decisionFeedback.asStateFlow()

    private val initialSavedQuality = loadSavedQualityMode()
    private val initialHudScaleMode = loadSavedHudScaleMode()
    private val initialActiveSlot = loadActiveSaveSlot()

    private val _uiState = MutableStateFlow(
        MapUiState(
            qualityMode = initialSavedQuality,
            hudScaleMode = initialHudScaleMode,
            activeSaveSlot = initialActiveSlot
        )
    )
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _geoFlow = MutableStateFlow(GeoReadout())
    val geoFlow: StateFlow<GeoReadout> = _geoFlow.asStateFlow()

    private val _telemetryFlow = MutableStateFlow(
        PerformanceTelemetry(activeQualityLevel = initialSavedQuality.tier)
    )
    val telemetryFlow: StateFlow<PerformanceTelemetry> = _telemetryFlow.asStateFlow()

    private var requestCounter = 0L
    private var uiFeedbackCounter = 1_000_000L
    private var initJob: Job? = null
    private var bakeJob: Job? = null
    private var autosaveJob: Job? = null
    private var feedbackClearJob: Job? = null
    private var lastInitDurationMs: Long = 0L
    private var lastWarmHit: Boolean = false
    private var simulationBootstrapped: Boolean = false
    @Volatile
    private var autosaveBlockedByCorruptSave: Boolean = false

    init {
        initializeOrbe(forceRebuild = false)
    }

    override fun onCleared() {
        initJob?.cancel()
        bakeJob?.cancel()
        autosaveJob?.cancel()
        feedbackClearJob?.cancel()
        simulationEngine.stopClock()
        regionalTileManager.clearRamCache()
        capitalLandmarkRepository.release()
        diplomaticVehicleRepository.release()
        assetCoordinator.releaseAll()
        super.onCleared()
    }

    private fun loadSavedQualityMode(): QualityMode {
        val savedTier = graphicsPrefs.getInt(KEY_QUALITY_TIER, QualityMode.HIGH.tier)
        return QualityMode.fromTier(savedTier)
    }

    private fun persistQualityMode(mode: QualityMode) {
        graphicsPrefs.edit().putInt(KEY_QUALITY_TIER, mode.tier).apply()
    }

    private fun loadSavedHudScaleMode(): HudScaleMode =
        HudScaleMode.fromPrefKey(graphicsPrefs.getString(KEY_HUD_SCALE_MODE, HudScaleMode.AUTO.prefKey))

    private fun persistHudScaleMode(mode: HudScaleMode) {
        graphicsPrefs.edit().putString(KEY_HUD_SCALE_MODE, mode.prefKey).apply()
    }

    private fun loadActiveSaveSlot(): Int {
        val raw = graphicsPrefs.getInt(KEY_ACTIVE_SAVE_SLOT, 1)
        return SaveGameRepository.normalizeSlot(raw)
    }

    private fun persistActiveSaveSlot(slotIndex: Int) {
        graphicsPrefs.edit()
            .putInt(KEY_ACTIVE_SAVE_SLOT, SaveGameRepository.normalizeSlot(slotIndex))
            .apply()
    }

    fun initializeOrbe(forceRebuild: Boolean = false) {
        initJob?.cancel()
        bakeJob?.cancel()

        initJob = viewModelScope.launch {
            val startMs = SystemClock.elapsedRealtime()
            val generation = assetCoordinator.nextGeneration()
            try {
                memoryBudget = cacheManager.estimateMemoryBudget()
                val targetQuality = _uiState.value.qualityMode
                val targetTier = targetQuality.tier

                // Always keep loading overlay visible until ALL countries + HD textures are verified ready
                updateStartup(
                    showOverlay = true,
                    progress = 0.06f,
                    stageResId = R.string.startup_stage_memory,
                    detailNote = "RAM ${memoryBudget.totalRamMb} MB · Nível ${assetCoordinator.tierLabel(targetTier)}"
                )

                if (forceRebuild) {
                    regionalTileManager.clearRamCache()
                }

                // Step 1: Load geographic dataset (prefer complete Natural Earth before revealing scene)
                updateStartup(
                    showOverlay = true,
                    progress = 0.14f,
                    stageResId = R.string.startup_stage_geo,
                    detailNote = "Carregando fronteiras e catálogo de capitais…"
                )
                var activeDoc = repository.loadInitialDocument()
                if (!activeDoc.isFullNaturalEarth) {
                    val fetchedFull = withTimeoutOrNull(6_500L) {
                        repository.fetchFullNaturalEarthIfNeeded()
                    }
                    if (fetchedFull != null) {
                        activeDoc = fetchedFull
                    }
                }
                val activeIndex = CountryIndex(activeDoc.countries)
                val fingerprint = WorldTextureBaker.computeDatasetFingerprint(activeDoc)

                // Step 2: Coordinated HD asset & texture preload (Low / Medium / High / Ultra) + integrity check
                val prepared = assetCoordinator.prepareMapBundle(
                    doc = activeDoc,
                    requestedQualityTier = targetTier,
                    memoryBudget = memoryBudget,
                    forceRebuild = forceRebuild,
                    generation = generation,
                    onProgress = { progress ->
                        // Map real coordinator units (1..6) smoothly onto 0.22 .. 0.96 of startup progress
                        val mapped = 0.22f + progress.fraction * 0.74f
                        updateStartup(
                            showOverlay = true,
                            progress = mapped.coerceIn(0.22f, 0.96f),
                            stageResId = progress.stage.stageResId,
                            detailNote = progress.detailNote
                        )
                    }
                )

                // Step 3: Decode offline 3D miniature landmark textures (36 icons covering all world capitals)
                updateStartup(
                    showOverlay = true,
                    progress = 0.97f,
                    stageResId = R.string.startup_stage_landmarks,
                    detailNote = "Recortando miniaturas 3D das capitais mundiais…"
                )
                capitalLandmarkRepository.ensureLoaded()
                diplomaticVehicleRepository.ensureLoaded()

                // Step 4: Bootstrap simulation + autosave restoration & relief atlas
                bootstrapSimulationAndAtlas(activeDoc)

                regionalTileManager.updateContext(fingerprint, prepared.bakedTextures.qualityTier, memoryBudget)
                lastWarmHit = prepared.isWarmHit
                lastInitDurationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)

                val diag = buildDiagnostics(prepared.integrityReport)

                // Atomic release: publish complete geo + textures + diagnostics and dismiss loading overlay
                _uiState.update { state ->
                    val restoredSelection = state.selectedCountry?.let { prev ->
                        activeIndex.byId(prev.id).takeIf { it >= 0 }?.let { activeDoc.countries[it] }
                    }
                    state.copy(
                        document = activeDoc,
                        index = activeIndex,
                        baseTextures = prepared.baseTextures,
                        bakedTextures = prepared.bakedTextures,
                        selectedCountry = restoredSelection,
                        isLoadingFullMap = !activeDoc.isFullNaturalEarth,
                        isSwitchingQuality = false,
                        qualitySwitchNote = "",
                        searchResults = filterCatalog(activeDoc.catalog, state.searchQuery),
                        startupState = StartupState(
                            isReady = true,
                            showLoadingOverlay = false,
                            progress = 1f,
                            stageResId = R.string.startup_stage_ready,
                            detailNote = "${prepared.integrityReport.validCountries}/${prepared.integrityReport.totalCountries} países prontos"
                        ),
                        cacheDiagnostics = diag
                    )
                }

                // If offline during initial 6.5s window, retry background Natural Earth upgrade safely & atomically
                if (!activeDoc.isFullNaturalEarth) {
                    val fullDoc = repository.fetchFullNaturalEarthIfNeeded()
                    if (fullDoc != null) {
                        val upgradeGen = assetCoordinator.nextGeneration()
                        val fullTier = _uiState.value.qualityMode.tier
                        val upgraded = assetCoordinator.prepareMapBundle(
                            doc = fullDoc,
                            requestedQualityTier = fullTier,
                            memoryBudget = memoryBudget,
                            forceRebuild = false,
                            generation = upgradeGen
                        )
                        val fullIndex = CountryIndex(fullDoc.countries)
                        val fullFp = WorldTextureBaker.computeDatasetFingerprint(fullDoc)
                        regionalTileManager.updateContext(fullFp, upgraded.bakedTextures.qualityTier, memoryBudget)
                        simulationEngine.syncCountriesWithDocument(fullDoc)
                        rebuildReliefAtlasAsync(fullDoc)
                        val upgradedDiag = buildDiagnostics(upgraded.integrityReport)
                        _uiState.update { state ->
                            val restoredSelection = state.selectedCountry?.let { prev ->
                                fullIndex.byId(prev.id).takeIf { it >= 0 }?.let { fullDoc.countries[it] }
                            }
                            state.copy(
                                document = fullDoc,
                                index = fullIndex,
                                baseTextures = upgraded.baseTextures,
                                bakedTextures = upgraded.bakedTextures,
                                selectedCountry = restoredSelection,
                                isLoadingFullMap = false,
                                searchResults = filterCatalog(fullDoc.catalog, state.searchQuery),
                                cacheDiagnostics = upgradedDiag
                            )
                        }
                    } else {
                        _uiState.update { it.copy(isLoadingFullMap = false) }
                    }
                }
            } catch (err: Throwable) {
                if (err is CancellationException) throw err
                Log.e(TAG, "Map initialization failed", err)
                _uiState.update { state ->
                    state.copy(
                        startupState = state.startupState.copy(
                            showLoadingOverlay = true,
                            errorMessage = err.message ?: "Erro ao preparar recursos do mapa"
                        )
                    )
                }
            }
        }
    }

    /**
     * Coordinated atomic quality-tier switch:
     * - Switching to ULTRA is MANDATORY blocking: shows full loading overlay, detaches & purges
     *   all previous lower-tier graphics + tiles from RAM first, prepares full Ultra HD 4K + heightMap
     *   + Ultra CoastSdf + pre-warms priority capital satellite cache, validates 100% of countries,
     *   and only then reveals the Ultra HD map.
     * - Switching between Low / Medium / High stays fast and non-blocking off the main thread.
     */
    private fun scheduleCoordinatedQualitySwitch(
        doc: WorldMapDocument,
        targetMode: QualityMode
    ) {
        val targetTier = targetMode.tier
        val fingerprint = WorldTextureBaker.computeDatasetFingerprint(doc)
        val current = _uiState.value.bakedTextures
        if (current != null &&
            current.qualityTier == targetTier &&
            current.requestedQualityTier == targetTier &&
            current.datasetFingerprint == fingerprint &&
            !current.terrainRelief.isRecycled &&
            (targetTier < WorldTextureBaker.TIER_ULTRA || current.coastSdf != null)
        ) {
            _uiState.update {
                it.copy(
                    isSwitchingQuality = false,
                    qualitySwitchNote = "",
                    startupState = it.startupState.copy(showLoadingOverlay = false, isUltraTransition = false)
                )
            }
            return
        }

        bakeJob?.cancel()
        val generation = assetCoordinator.nextGeneration()
        val label = assetCoordinator.tierLabel(targetTier)
        val mandatoryUltraBlocking = (targetMode == QualityMode.ULTRA)

        if (mandatoryUltraBlocking) {
            // 1) Immediately show blocking Ultra loading screen & detach old tier textures from Canvas
            regionalTileManager.clearRamCache()
            _uiState.update { state ->
                state.copy(
                    bakedTextures = null,
                    isSwitchingQuality = true,
                    qualitySwitchNote = "Carregando $label…",
                    startupState = state.startupState.copy(
                        showLoadingOverlay = true,
                        isUltraTransition = true,
                        progress = 0.06f,
                        stageResId = R.string.startup_stage_purging,
                        detailNote = "Eliminando gráfico anterior da memória para carregar $label…",
                        errorMessage = null
                    )
                )
            }
        } else {
            _uiState.update { state ->
                state.copy(
                    isSwitchingQuality = true,
                    qualitySwitchNote = "Preparando $label…",
                    startupState = state.startupState.copy(
                        showLoadingOverlay = false,
                        isUltraTransition = false
                    )
                )
            }
        }

        bakeJob = viewModelScope.launch {
            try {
                if (mandatoryUltraBlocking) {
                    // Allow Compose to commit the blocking overlay & drop previous Canvas bitmap references
                    delay(40L)
                }

                val prepared = assetCoordinator.prepareMapBundle(
                    doc = doc,
                    requestedQualityTier = targetTier,
                    memoryBudget = memoryBudget,
                    forceRebuild = false,
                    purgePreviousBeforeLoad = mandatoryUltraBlocking,
                    generation = generation,
                    onProgress = { progress ->
                        if (assetCoordinator.currentGeneration() == generation) {
                            val scaled = if (mandatoryUltraBlocking) {
                                0.08f + progress.fraction * 0.80f
                            } else {
                                progress.fraction
                            }
                            val pct = (scaled * 100f).toInt().coerceIn(0, 100)
                            if (mandatoryUltraBlocking) {
                                updateStartup(
                                    showOverlay = true,
                                    progress = scaled,
                                    stageResId = progress.stage.stageResId,
                                    detailNote = progress.detailNote,
                                    isUltraTransition = true
                                )
                            } else {
                                _uiState.update { state ->
                                    state.copy(
                                        isSwitchingQuality = true,
                                        qualitySwitchNote = "Preparando $label · $pct%"
                                    )
                                }
                            }
                        }
                    }
                )

                // Only commit if this generation is still the latest requested switch
                if (assetCoordinator.currentGeneration() != generation) return@launch

                if (mandatoryUltraBlocking) {
                    updateStartup(
                        showOverlay = true,
                        progress = 0.93f,
                        stageResId = R.string.startup_stage_landmarks,
                        detailNote = "Validando mini estruturas 3D das capitais…",
                        isUltraTransition = true
                    )
                    capitalLandmarkRepository.ensureLoaded()
                    if (assetCoordinator.currentGeneration() != generation) return@launch
                    updateStartup(
                        showOverlay = true,
                        progress = 1.0f,
                        stageResId = R.string.startup_stage_ready,
                        detailNote = "Ultra HD ${prepared.bakedTextures.terrainRelief.width}×${prepared.bakedTextures.terrainRelief.height} pronto",
                        isUltraTransition = true
                    )
                }

                regionalTileManager.updateContext(fingerprint, prepared.bakedTextures.qualityTier, memoryBudget)
                lastWarmHit = prepared.isWarmHit
                lastInitDurationMs = prepared.durationMs
                val diag = buildDiagnostics(prepared.integrityReport)
                _telemetryFlow.update { it.copy(activeQualityLevel = prepared.bakedTextures.qualityTier) }
                _uiState.update { state ->
                    if (state.document === doc && assetCoordinator.currentGeneration() == generation) {
                        state.copy(
                            baseTextures = prepared.baseTextures,
                            bakedTextures = prepared.bakedTextures,
                            cacheDiagnostics = diag,
                            isSwitchingQuality = false,
                            qualitySwitchNote = "",
                            startupState = state.startupState.copy(
                                isReady = true,
                                showLoadingOverlay = false,
                                isUltraTransition = false,
                                progress = 1f,
                                errorMessage = null
                            )
                        )
                    } else {
                        state
                    }
                }
            } catch (err: CancellationException) {
                throw err
            } catch (err: Throwable) {
                Log.e(TAG, "Coordinated quality switch to $label failed", err)
                if (assetCoordinator.currentGeneration() == generation) {
                    _uiState.update { state ->
                        state.copy(
                            isSwitchingQuality = false,
                            qualitySwitchNote = "",
                            startupState = if (mandatoryUltraBlocking) {
                                state.startupState.copy(
                                    showLoadingOverlay = true,
                                    isUltraTransition = true,
                                    errorMessage = err.message ?: "Falha ao carregar gráfico $label"
                                )
                            } else {
                                state.startupState
                            }
                        )
                    }
                }
            }
        }
    }

    private fun buildDiagnostics(report: CountryIntegrityReport?): CacheDiagnostics {
        val base = cacheManager.collectDiagnostics(
            isWarmHit = lastWarmHit,
            ramTilesLoaded = regionalTileManager.loadedTileCount,
            ramTilesMax = regionalTileManager.maxTilesInRam,
            lastInitMs = lastInitDurationMs
        )
        val landmarksCount = capitalLandmarkRepository.loadedCount()
        if (report == null) return base.copy(loadedLandmarks = landmarksCount)
        return base.copy(
            activeTextureResolution = if (report.textureWidth > 0 && report.textureHeight > 0) {
                "${report.textureWidth}×${report.textureHeight}"
            } else {
                ""
            },
            validatedCountries = report.validCountries,
            totalCountries = report.totalCountries,
            fallbackActive = report.fallbackUsed,
            fallbackReason = report.fallbackReasons.firstOrNull(),
            coastSdfWidth = report.coastSdfWidth,
            loadedLandmarks = landmarksCount
        )
    }

    private fun updateStartup(
        showOverlay: Boolean,
        progress: Float,
        @StringRes stageResId: Int,
        detailNote: String,
        isUltraTransition: Boolean = false
    ) {
        _uiState.update { state ->
            state.copy(
                startupState = state.startupState.copy(
                    showLoadingOverlay = showOverlay,
                    progress = progress,
                    stageResId = stageResId,
                    detailNote = detailNote,
                    errorMessage = null,
                    isUltraTransition = isUltraTransition
                )
            )
        }
    }

    fun onRebuildCache() {
        initializeOrbe(forceRebuild = true)
    }

    fun onCameraMovingChanged(moving: Boolean) {
        regionalTileManager.setCameraMoving(moving)
    }

    fun onViewportChanged(visibleWorld: WorldRect, zoomRel: Float, panDirX: Float, panDirY: Float) {
        val state = _uiState.value
        val doc = state.document ?: return
        val base = state.baseTextures ?: return
        val baked = state.bakedTextures ?: return
        regionalTileManager.requestViewportTiles(
            visibleWorld = visibleWorld,
            zoomRel = zoomRel,
            panDirX = panDirX,
            panDirY = panDirY,
            doc = doc,
            base = base,
            qualityTier = baked.qualityTier,
            datasetFingerprint = baked.datasetFingerprint,
            onCacheMutated = null
        )
    }

    fun onDiagnosticsPanelOpened() {
        refreshDiagnosticsAsync()
    }

    fun onTrimMemory(level: Int) {
        regionalTileManager.onTrimMemory(level)
        refreshDiagnosticsAsync()
    }

    private fun refreshDiagnosticsAsync() {
        viewModelScope.launch {
            val diag = withContext(Dispatchers.IO) {
                buildDiagnostics(assetCoordinator.currentIntegrityReport())
            }
            _uiState.update { it.copy(cacheDiagnostics = diag) }
        }
    }

    fun onQualityModeSelected(mode: QualityMode) {
        persistQualityMode(mode)
        _uiState.update { it.copy(qualityMode = mode) }
        _telemetryFlow.update { it.copy(activeQualityLevel = mode.tier) }
        val doc = _uiState.value.document ?: return
        scheduleCoordinatedQualitySwitch(doc, mode)
    }

    fun onHudScaleModeSelected(mode: HudScaleMode) {
        persistHudScaleMode(mode)
        _uiState.update { it.copy(hudScaleMode = mode) }
    }

    fun onTelemetryUpdated(fps: Int, frameMs: Float, refreshHz: Int, activeQualityLevel: Int) {
        val current = _telemetryFlow.value
        if (current.activeQualityLevel == activeQualityLevel &&
            current.fps == fps &&
            current.refreshHz == refreshHz &&
            abs(current.frameMs - frameMs) < 0.1f
        ) {
            return
        }
        _telemetryFlow.value = PerformanceTelemetry(
            fps = fps,
            frameMs = frameMs,
            refreshHz = refreshHz,
            activeQualityLevel = activeQualityLevel
        )
    }

    fun onSearchQueryChanged(query: String) {
        _uiState.update { state ->
            val catalog = state.document?.catalog.orEmpty()
            state.copy(
                searchQuery = query,
                searchResults = filterCatalog(catalog, query)
            )
        }
    }

    fun onSearchResultPicked(countryId: String) {
        val state = _uiState.value
        val doc = state.document ?: return
        val index = state.index ?: return
        val idx = index.byId(countryId)
        if (idx < 0) return
        val country = doc.countries[idx]
        val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, country.labelX, country.labelY)
        requestCounter++
        _geoFlow.value = GeoReadout(lon = lon, lat = lat, hasReading = true)

        if (gameState.value.playerCountryId == null) {
            // Mandatory 2-step nation selection: advance to Step 2 (dossier & confirmation)
            _uiState.update {
                it.copy(
                    onboardingCandidateCountry = country,
                    selectedCountry = null,
                    searchQuery = "",
                    searchResults = emptyList(),
                    flyToRequest = FlyToRequest(requestCounter, country.focusBbox)
                )
            }
            return
        }

        simulationEngine.selectCountry(country.id)
        _uiState.update {
            it.copy(
                selectedCountry = country,
                activeHudModule = null,
                isNotificationCenterOpen = false,
                searchQuery = "",
                searchResults = emptyList(),
                flyToRequest = FlyToRequest(requestCounter, country.focusBbox)
            )
        }
    }

    fun onMapTapped(worldX: Float, worldY: Float) {
        val state = _uiState.value
        val doc = state.document ?: return
        val index = state.index ?: return
        val hitIndex = index.pick(worldX, worldY)
        val picked = if (hitIndex >= 0) doc.countries[hitIndex] else null
        updateGeoReadout(doc, worldX, worldY)

        if (gameState.value.playerCountryId == null) {
            // Mandatory 2-step nation selection mode: tapping any country opens Step 2 dossier
            if (picked != null) {
                requestCounter++
                _uiState.update {
                    it.copy(
                        onboardingCandidateCountry = picked,
                        selectedCountry = null,
                        searchQuery = "",
                        searchResults = emptyList(),
                        flyToRequest = FlyToRequest(requestCounter, picked.focusBbox)
                    )
                }
            } else if (state.onboardingCandidateCountry != null) {
                _uiState.update { it.copy(onboardingCandidateCountry = null) }
            }
            return
        }

        if (state.selectedCountry?.id != picked?.id) {
            simulationEngine.selectCountry(picked?.id)
            _uiState.update {
                it.copy(
                    selectedCountry = picked,
                    activeHudModule = if (picked != null) null else it.activeHudModule,
                    isNotificationCenterOpen = if (picked != null) false else it.isNotificationCenterOpen
                )
            }
        }
    }

    fun onGeoMoved(worldX: Float, worldY: Float) {
        val doc = _uiState.value.document ?: return
        updateGeoReadout(doc, worldX, worldY)
    }

    private fun updateGeoReadout(doc: WorldMapDocument, worldX: Float, worldY: Float) {
        if (worldX < 0f || worldY < 0f || worldX > doc.width || worldY > doc.height) {
            val prev = _geoFlow.value
            if (!prev.hasReading || !prev.lat.isNaN() || !prev.lon.isNaN()) {
                _geoFlow.value = GeoReadout(Float.NaN, Float.NaN, hasReading = true)
            }
            return
        }
        val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, worldX, worldY)
        _geoFlow.value = GeoReadout(lon = lon, lat = lat, hasReading = true)
    }

    fun onClearSelection() {
        simulationEngine.selectCountry(null)
        _uiState.update { it.copy(selectedCountry = null) }
    }

    fun onWorldReset() {
        requestCounter++
        simulationEngine.selectCountry(null)
        _uiState.update {
            it.copy(
                selectedCountry = null,
                onboardingCandidateCountry = null,
                activeHudModule = null,
                searchQuery = "",
                searchResults = emptyList(),
                resetViewToken = requestCounter
            )
        }
    }

    // ---- HUD Command Bar, Settings & Mandatory 2-Step Nation Selection ----

    fun onSelectHudModule(module: HudCommandModule?) {
        if (gameState.value.playerCountryId == null) return
        _uiState.update { state ->
            val next = if (state.activeHudModule == module) null else module
            if (next != null) {
                simulationEngine.selectCountry(null)
            }
            state.copy(
                activeHudModule = next,
                isNotificationCenterOpen = if (next != null) false else state.isNotificationCenterOpen,
                selectedCountry = if (next != null) null else state.selectedCountry,
                isSettingsOpen = false
            )
        }
    }

    fun onToggleNotificationCenter() {
        if (gameState.value.playerCountryId == null) return
        val currentlyOpen = _uiState.value.isNotificationCenterOpen
        if (currentlyOpen) {
            onCloseNotificationCenter()
        } else {
            onOpenNotificationCenter(tab = 0)
        }
    }

    fun onOpenNotificationCenter(tab: Int = 0) {
        if (gameState.value.playerCountryId == null) return
        simulationEngine.selectCountry(null)
        if (tab == 0) {
            simulationEngine.markAllNotificationsRead()
        }
        _uiState.update { state ->
            state.copy(
                isNotificationCenterOpen = true,
                notificationCenterTab = tab.coerceIn(0, 1),
                activeHudModule = null,
                selectedCountry = null,
                isSettingsOpen = false
            )
        }
    }

    fun onSelectNotificationCenterTab(tab: Int) {
        val cleanTab = tab.coerceIn(0, 1)
        if (cleanTab == 0) {
            simulationEngine.markAllNotificationsRead()
        }
        _uiState.update { it.copy(notificationCenterTab = cleanTab) }
    }

    fun onCloseNotificationCenter() {
        _uiState.update { it.copy(isNotificationCenterOpen = false) }
    }

    fun onMarkAllNotificationsRead() {
        simulationEngine.markAllNotificationsRead()
    }

    fun onMarkNotificationRead(notificationId: String) {
        simulationEngine.markNotificationRead(notificationId)
    }

    fun onOpenSettings(section: SettingsSection = SettingsSection.HUB) {
        _uiState.update {
            it.copy(
                isSettingsOpen = true,
                isNotificationCenterOpen = false,
                settingsSection = section,
                settingsTab = if (section == SettingsSection.GRAPHICS || section == SettingsSection.PERFORMANCE) {
                    SettingsSheetTab.GRAPHICS
                } else {
                    SettingsSheetTab.SAVES
                }
            )
        }
        refreshDiagnosticsAsync()
        refreshSaveSlotsAsync()
    }

    fun onOpenSettings(tab: SettingsSheetTab) {
        onOpenSettings(tab.toSection())
    }

    fun onCloseSettings() {
        _uiState.update {
            it.copy(
                isSettingsOpen = false,
                settingsSection = SettingsSection.HUB
            )
        }
    }

    fun onSelectSettingsSection(section: SettingsSection) {
        _uiState.update {
            it.copy(
                settingsSection = section,
                settingsTab = if (section == SettingsSection.GRAPHICS || section == SettingsSection.PERFORMANCE) {
                    SettingsSheetTab.GRAPHICS
                } else {
                    SettingsSheetTab.SAVES
                }
            )
        }
        when (section) {
            SettingsSection.SAVES -> refreshSaveSlotsAsync()
            SettingsSection.GRAPHICS, SettingsSection.PERFORMANCE -> refreshDiagnosticsAsync()
            else -> Unit
        }
    }

    fun onSelectSettingsTab(tab: SettingsSheetTab) {
        onSelectSettingsSection(tab.toSection())
    }

    fun onOnboardingPickCountry(countryId: String) {
        onSearchResultPicked(countryId)
    }

    fun onOnboardingPresidentNameChanged(name: String) {
        _uiState.update { it.copy(onboardingPresidentName = name.take(32)) }
    }

    fun onOnboardingAvatarSelected(avatarId: Int) {
        _uiState.update { it.copy(onboardingAvatarId = avatarId.coerceIn(1, 4)) }
    }

    fun onOnboardingBackToPick() {
        _uiState.update {
            it.copy(
                onboardingCandidateCountry = null,
                searchQuery = "",
                searchResults = emptyList()
            )
        }
    }

    fun onOnboardingConfirmAssume(countryId: String) {
        val state = _uiState.value
        val doc = state.document ?: return
        val index = state.index ?: return
        val idx = index.byId(countryId)
        if (idx < 0) return
        val target = doc.countries[idx]
        val activeSlot = SaveGameRepository.normalizeSlot(state.activeSaveSlot)
        val cleanName = state.onboardingPresidentName.trim().ifBlank { "Presidente" }
        val avatarId = state.onboardingAvatarId.coerceIn(1, 4)
        autosaveBlockedByCorruptSave = false
        simulationEngine.assumeGovernment(
            countryId = countryId,
            presidentName = cleanName,
            presidentAvatarId = avatarId
        )
        requestCounter++
        _uiState.update {
            it.copy(
                onboardingCandidateCountry = null,
                onboardingPresidentName = "",
                selectedCountry = null,
                activeHudModule = null,
                isPresidentProfileEditorOpen = false,
                searchQuery = "",
                searchResults = emptyList(),
                flyToRequest = FlyToRequest(requestCounter, target.focusBbox)
            )
        }
        publishFeedback(
            success = true,
            title = "$cleanName · ${target.name}",
            message = "Posse presidencial concluída · Slot $activeSlot"
        )
        refreshSaveSlotsAsync(doc)
    }

    fun onOpenPresidentProfileEditor() {
        if (gameState.value.playerCountryId == null) return
        _uiState.update {
            it.copy(
                isPresidentProfileEditorOpen = true,
                isSettingsOpen = false
            )
        }
    }

    fun onClosePresidentProfileEditor() {
        _uiState.update { it.copy(isPresidentProfileEditorOpen = false) }
    }

    fun onUpdatePresidentProfile(name: String, avatarId: Int) {
        val cleanName = name.trim().ifBlank { "Presidente" }
        val safeAvatar = avatarId.coerceIn(1, 4)
        simulationEngine.updatePresidentProfile(cleanName, safeAvatar)
        _uiState.update { it.copy(isPresidentProfileEditorOpen = false) }
        publishFeedback(
            success = true,
            title = cleanName,
            message = "Perfil presidencial atualizado."
        )
    }

    fun onCenterOnPlayerCountry() {
        val playerId = gameState.value.playerCountryId ?: return
        val state = _uiState.value
        val doc = state.document ?: return
        val index = state.index ?: return
        val idx = index.byId(playerId)
        if (idx < 0) return
        val target = doc.countries[idx]
        requestCounter++
        _uiState.update {
            it.copy(
                isPresidentProfileEditorOpen = false,
                activeHudModule = null,
                selectedCountry = null,
                flyToRequest = FlyToRequest(requestCounter, target.focusBbox)
            )
        }
    }

    fun onSetPlayMode(paused: Boolean, speed: SimSpeed? = null) {
        if (gameState.value.playerCountryId == null) return
        simulationEngine.setPlayMode(paused = paused, speed = speed)
    }

    fun onSaveToSlot(slotIndex: Int) {
        val normalized = SaveGameRepository.normalizeSlot(slotIndex)
        val currentSim = gameState.value
        if (currentSim.playerCountryId == null) {
            publishFeedback(
                success = false,
                title = "Slot $normalized",
                message = "Escolha um país antes de salvar a campanha."
            )
            return
        }
        persistActiveSaveSlot(normalized)
        _uiState.update { it.copy(activeSaveSlot = normalized) }
        viewModelScope.launch {
            _autosaveBadge.value = AutosaveBadgeState.SAVING
            val result = saveGameRepository.saveToSlot(normalized, currentSim)
            result.onSuccess { ts ->
                autosaveBlockedByCorruptSave = false
                simulationEngine.markSavedTimestamp(ts)
                _autosaveBadge.value = AutosaveBadgeState.SAVED
                refreshSaveSlotsAsync()
                val nationName = currentSim.playerCountry?.displayName ?: "Campanha"
                publishFeedback(
                    success = true,
                    title = "Salvo no Slot $normalized",
                    message = "$nationName · ${currentSim.calendar.formatPtBr()}"
                )
            }.onFailure {
                _autosaveBadge.value = AutosaveBadgeState.ERROR
                publishFeedback(
                    success = false,
                    title = "Erro no Slot $normalized",
                    message = "Não foi possível gravar o arquivo de save."
                )
            }
        }
    }

    fun onLoadFromSlot(slotIndex: Int) {
        val normalized = SaveGameRepository.normalizeSlot(slotIndex)
        val doc = _uiState.value.document ?: return
        val index = _uiState.value.index
        viewModelScope.launch {
            when (val loaded = saveGameRepository.loadFromSlot(normalized, doc)) {
                is SaveLoadResult.Loaded -> {
                    autosaveBlockedByCorruptSave = false
                    persistActiveSaveSlot(normalized)
                    simulationEngine.restoreSavedMatch(loaded.state, doc)
                    _autosaveBadge.value = AutosaveBadgeState.SAVED
                    val playerCountry = loaded.state.playerCountryId?.let { pid ->
                        index?.byId(pid)?.takeIf { it >= 0 }?.let { doc.countries[it] }
                    }
                    requestCounter++
                    _uiState.update {
                        it.copy(
                            activeSaveSlot = normalized,
                            isSettingsOpen = false,
                            settingsSection = SettingsSection.HUB,
                            activeHudModule = null,
                            selectedCountry = null,
                            onboardingCandidateCountry = null,
                            searchQuery = "",
                            searchResults = emptyList(),
                            flyToRequest = playerCountry?.let { c -> FlyToRequest(requestCounter, c.focusBbox) }
                                ?: it.flyToRequest
                        )
                    }
                    refreshSaveSlotsAsync(doc)
                    publishFeedback(
                        success = true,
                        title = "Slot $normalized carregado",
                        message = "${playerCountry?.name ?: "Partida"} · ${loaded.state.calendar.formatPtBr()}"
                    )
                }
                is SaveLoadResult.RecoveredFromBackup -> {
                    autosaveBlockedByCorruptSave = false
                    persistActiveSaveSlot(normalized)
                    simulationEngine.restoreSavedMatch(loaded.state, doc)
                    _autosaveBadge.value = AutosaveBadgeState.SAVED
                    val playerCountry = loaded.state.playerCountryId?.let { pid ->
                        index?.byId(pid)?.takeIf { it >= 0 }?.let { doc.countries[it] }
                    }
                    requestCounter++
                    _uiState.update {
                        it.copy(
                            activeSaveSlot = normalized,
                            isSettingsOpen = false,
                            settingsSection = SettingsSection.HUB,
                            activeHudModule = null,
                            selectedCountry = null,
                            onboardingCandidateCountry = null,
                            flyToRequest = playerCountry?.let { c -> FlyToRequest(requestCounter, c.focusBbox) }
                                ?: it.flyToRequest
                        )
                    }
                    refreshSaveSlotsAsync(doc)
                    publishFeedback(
                        success = true,
                        title = "Slot $normalized recuperado",
                        message = loaded.reason
                    )
                }
                is SaveLoadResult.CorruptedOrIncompatible -> {
                    publishFeedback(
                        success = false,
                        title = "Slot $normalized corrompido",
                        message = loaded.reason
                    )
                }
                SaveLoadResult.NotFound -> {
                    publishFeedback(
                        success = false,
                        title = "Slot $normalized vazio",
                        message = "Nenhuma campanha salva neste slot."
                    )
                }
            }
        }
    }

    fun onStartNewGameInSlot(slotIndex: Int) {
        val normalized = SaveGameRepository.normalizeSlot(slotIndex)
        val doc = _uiState.value.document ?: return
        autosaveBlockedByCorruptSave = false
        persistActiveSaveSlot(normalized)
        simulationEngine.initializeNewMatch(doc)
        _autosaveBadge.value = AutosaveBadgeState.IDLE
        requestCounter++
        _uiState.update {
            it.copy(
                activeSaveSlot = normalized,
                isSettingsOpen = false,
                settingsSection = SettingsSection.HUB,
                activeHudModule = null,
                selectedCountry = null,
                onboardingCandidateCountry = null,
                searchQuery = "",
                searchResults = emptyList(),
                resetViewToken = requestCounter
            )
        }
        refreshSaveSlotsAsync(doc)
        publishFeedback(
            success = true,
            title = "Novo jogo · Slot $normalized",
            message = "Selecione um país no mapa para assumir o governo."
        )
    }

    fun onDeleteSaveSlot(slotIndex: Int) {
        val normalized = SaveGameRepository.normalizeSlot(slotIndex)
        val doc = _uiState.value.document
        viewModelScope.launch {
            saveGameRepository.deleteSlot(normalized)
            val isDeletingActive = normalized == _uiState.value.activeSaveSlot
            if (isDeletingActive && doc != null) {
                autosaveBlockedByCorruptSave = false
                simulationEngine.initializeNewMatch(doc)
                _autosaveBadge.value = AutosaveBadgeState.IDLE
                requestCounter++
                _uiState.update {
                    it.copy(
                        activeHudModule = null,
                        selectedCountry = null,
                        onboardingCandidateCountry = null,
                        searchQuery = "",
                        searchResults = emptyList(),
                        resetViewToken = requestCounter
                    )
                }
            }
            refreshSaveSlotsAsync(doc)
            publishFeedback(
                success = true,
                title = "Slot $normalized apagado",
                message = if (isDeletingActive) "Escolha uma nação ou carregue outro slot." else "Espaço liberado com sucesso."
            )
        }
    }

    private fun refreshSaveSlotsAsync(docOverride: WorldMapDocument? = null) {
        val doc = docOverride ?: _uiState.value.document
        viewModelScope.launch {
            val summaries = saveGameRepository.listSlotSummaries(doc)
            _saveSlots.value = summaries
        }
    }

    private fun publishFeedback(success: Boolean, title: String, message: String) {
        uiFeedbackCounter++
        val feedback = PresidentialDecisionFeedback(
            id = uiFeedbackCounter,
            success = success,
            title = title,
            message = message
        )
        _decisionFeedback.value = feedback
        feedbackClearJob?.cancel()
        feedbackClearJob = viewModelScope.launch {
            delay(3600L)
            if (_decisionFeedback.value?.id == feedback.id) {
                _decisionFeedback.value = null
            }
        }
    }

    // ---- Stage 1..7 Simulation, Economy, Autosave & Relief Atlas Controls ----

    fun getReliefProfile(countryId: String): CountryReliefProfile? =
        reliefAtlasRepository.getProfile(countryId)

    fun onTogglePause() {
        if (gameState.value.playerCountryId == null) return
        simulationEngine.togglePause()
    }

    fun onSetSpeed(speed: SimSpeed) {
        if (gameState.value.playerCountryId == null) return
        simulationEngine.setSpeed(speed)
    }

    fun onAssumeGovernment(countryId: String) {
        val state = _uiState.value
        val doc = state.document
        val index = state.index
        autosaveBlockedByCorruptSave = false
        simulationEngine.assumeGovernment(countryId)
        if (doc != null && index != null) {
            val idx = index.byId(countryId)
            if (idx >= 0) {
                val target = doc.countries[idx]
                requestCounter++
                _uiState.update {
                    it.copy(
                        selectedCountry = null,
                        onboardingCandidateCountry = null,
                        activeHudModule = HudCommandModule.GOVERNO,
                        openGovernmentTabToken = requestCounter,
                        flyToRequest = FlyToRequest(requestCounter, target.focusBbox)
                    )
                }
            }
            refreshSaveSlotsAsync(doc)
        }
    }

    fun onOpenPlayerGovernment() {
        if (gameState.value.playerCountryId == null) return
        onSelectHudModule(HudCommandModule.GOVERNO)
    }

    fun onExecutePresidentialDecision(request: PresidentialDecisionRequest) {
        val feedback = simulationEngine.executePresidentialDecision(request)
        _decisionFeedback.value = feedback
        feedbackClearJob?.cancel()
        feedbackClearJob = viewModelScope.launch {
            delay(3600L)
            if (_decisionFeedback.value?.id == feedback.id) {
                _decisionFeedback.value = null
            }
        }
    }

    fun onDismissDecisionFeedback() {
        feedbackClearJob?.cancel()
        _decisionFeedback.value = null
    }

    fun onSetPlayerTaxRate(newRate: Double) {
        simulationEngine.setPlayerTaxRate(newRate)
    }

    fun onAppBackgrounded() {
        simulationEngine.onAppBackgrounded()
    }

    fun onAppResumed() {
        simulationEngine.onAppResumed()
    }

    fun onDismissSaveNotice() {
        _saveRecoveryNotice.value = null
    }

    fun onStartFreshPreservingCorruptSave() {
        val activeSlot = SaveGameRepository.normalizeSlot(_uiState.value.activeSaveSlot)
        viewModelScope.launch {
            saveGameRepository.quarantineCorruptPrimary(activeSlot)
            autosaveBlockedByCorruptSave = false
            _saveRecoveryNotice.value = null
            _uiState.value.document?.let { doc ->
                simulationEngine.initializeNewMatch(doc)
                refreshSaveSlotsAsync(doc)
            }
        }
    }

    private suspend fun bootstrapSimulationAndAtlas(doc: WorldMapDocument) {
        rebuildReliefAtlasAsync(doc)
        if (simulationBootstrapped) {
            simulationEngine.syncCountriesWithDocument(doc)
            _saveSlots.value = saveGameRepository.listSlotSummaries(doc)
            return
        }
        simulationBootstrapped = true
        val activeSlot = SaveGameRepository.normalizeSlot(_uiState.value.activeSaveSlot)
        when (val result = saveGameRepository.loadFromSlot(activeSlot, doc)) {
            is SaveLoadResult.Loaded -> {
                autosaveBlockedByCorruptSave = false
                simulationEngine.restoreSavedMatch(result.state, doc)
                _autosaveBadge.value = if (result.state.lastSavedAtEpochMs > 0L) {
                    AutosaveBadgeState.SAVED
                } else {
                    AutosaveBadgeState.IDLE
                }
                if (result.migratedFromVersion != null && result.state.playerCountryId != null) {
                    scheduleAutosave(simulationEngine.gameState.value)
                }
            }
            is SaveLoadResult.RecoveredFromBackup -> {
                autosaveBlockedByCorruptSave = false
                simulationEngine.restoreSavedMatch(result.state, doc)
                _saveRecoveryNotice.value = SaveRecoveryNotice(
                    message = result.reason,
                    isFatalToActiveSave = false,
                    canStartFreshPreservingCorrupt = false
                )
                if (result.state.playerCountryId != null) {
                    scheduleAutosave(simulationEngine.gameState.value)
                }
            }
            is SaveLoadResult.CorruptedOrIncompatible -> {
                // Keep user's unreadable/newer save untouched on disk until they explicitly decide
                autosaveBlockedByCorruptSave = true
                simulationEngine.initializeNewMatch(doc)
                _saveRecoveryNotice.value = SaveRecoveryNotice(
                    message = result.reason,
                    isFatalToActiveSave = true,
                    canStartFreshPreservingCorrupt = !result.isVersionTooNew
                )
            }
            SaveLoadResult.NotFound -> {
                autosaveBlockedByCorruptSave = false
                simulationEngine.initializeNewMatch(doc)
            }
        }
        _saveSlots.value = saveGameRepository.listSlotSummaries(doc)
        simulationEngine.startClock(viewModelScope)
    }

    private fun rebuildReliefAtlasAsync(doc: WorldMapDocument) {
        viewModelScope.launch {
            withContext(Dispatchers.Default) {
                reliefAtlasRepository.buildForDocument(doc)
            }
            _reliefAtlasRevision.update { it + 1 }
        }
    }

    private fun scheduleAutosave(state: GameState) {
        if (autosaveBlockedByCorruptSave || state.countries.isEmpty() || state.playerCountryId == null) return
        val targetSlot = SaveGameRepository.normalizeSlot(_uiState.value.activeSaveSlot)
        autosaveJob = viewModelScope.launch {
            _autosaveBadge.value = AutosaveBadgeState.SAVING
            val saved = saveGameRepository.saveToSlot(targetSlot, state)
            saved.onSuccess { ts ->
                simulationEngine.markSavedTimestamp(ts)
                _autosaveBadge.value = AutosaveBadgeState.SAVED
                refreshSaveSlotsAsync()
            }.onFailure {
                _autosaveBadge.value = AutosaveBadgeState.ERROR
            }
        }
    }

    fun onZoomIn() {
        requestCounter++
        _uiState.update {
            it.copy(zoomStepRequest = ZoomStepRequest(requestCounter, 1.28f))
        }
    }

    fun onZoomOut() {
        requestCounter++
        _uiState.update {
            it.copy(zoomStepRequest = ZoomStepRequest(requestCounter, 1f / 1.28f))
        }
    }

    private fun filterCatalog(catalog: List<CatalogRow>, rawQuery: String): List<CatalogRow> {
        val q = GeoMath.fold(rawQuery.trim())
        if (q.isEmpty()) return emptyList()
        val starts = ArrayList<CatalogRow>(6)
        val contains = ArrayList<CatalogRow>(6)
        for (row in catalog) {
            if (row.fold.startsWith(q)) {
                starts.add(row)
            } else if (row.fold.contains(q)) {
                contains.add(row)
            }
        }
        return (starts + contains).take(6)
    }
}
