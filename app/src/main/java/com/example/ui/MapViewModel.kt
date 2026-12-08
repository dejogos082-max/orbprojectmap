package com.example.ui

import android.app.Application
import android.os.SystemClock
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
import com.example.graphics.RegionalTileManager
import com.example.graphics.WorldTextureBaker
import com.example.simulation.AutosaveBadgeState
import com.example.simulation.GameState
import com.example.simulation.DiplomacyActionRequest
import com.example.simulation.PresidentialDecisionFeedback
import com.example.simulation.PresidentialDecisionRequest
import com.example.simulation.SaveGameRepository
import com.example.simulation.SaveLoadResult
import com.example.simulation.SaveRecoveryNotice
import com.example.simulation.SimSpeed
import com.example.simulation.SimulationEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

enum class QualityMode(val fixedLevel: Int?) {
    AUTO(null),
    ULTRA(2),
    HIGH(1),
    PERFORMANCE(0)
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
    val activeQualityLevel: Int = 1
)

/**
 * Honest task-driven startup state.
 * - On valid warm cache: showLoadingOverlay stays false for near-instant map entry.
 * - On cold first launch or cache rebuild: displays exact progress per real completed stage.
 */
data class StartupState(
    val isReady: Boolean = false,
    val showLoadingOverlay: Boolean = false,
    val progress: Float = 0f,
    @StringRes val stageResId: Int = R.string.startup_stage_memory,
    val detailNote: String = "",
    val errorMessage: String? = null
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
    val searchQuery: String = "",
    val searchResults: List<CatalogRow> = emptyList(),
    val isLoadingFullMap: Boolean = false,
    val isBakingUltraMap: Boolean = false,
    val qualityMode: QualityMode = QualityMode.AUTO,
    val flyToRequest: FlyToRequest? = null,
    val resetViewToken: Long = 0L,
    val zoomStepRequest: ZoomStepRequest? = null,
    val openGovernmentTabToken: Long = 0L,
    val startupState: StartupState = StartupState(),
    val cacheDiagnostics: CacheDiagnostics = CacheDiagnostics()
)

class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = WorldMapRepository(appContext)
    val cacheManager = OrbeCacheManager(appContext)
    private var memoryBudget = cacheManager.estimateMemoryBudget()
    val regionalTileManager = RegionalTileManager(cacheManager, viewModelScope, memoryBudget)

    // Stage 1, 2 & 2.5 core subsystems (decoupled from graphic texture cache)
    val saveGameRepository = SaveGameRepository(appContext)
    val reliefAtlasRepository = ReliefAtlasRepository()
    val simulationEngine = SimulationEngine(
        onAutosaveRequested = ::scheduleAutosave
    )

    val gameState: StateFlow<GameState> = simulationEngine.gameState

    private val _autosaveBadge = MutableStateFlow(AutosaveBadgeState.IDLE)
    val autosaveBadge: StateFlow<AutosaveBadgeState> = _autosaveBadge.asStateFlow()

    private val _saveRecoveryNotice = MutableStateFlow<SaveRecoveryNotice?>(null)
    val saveRecoveryNotice: StateFlow<SaveRecoveryNotice?> = _saveRecoveryNotice.asStateFlow()

    private val _reliefAtlasRevision = MutableStateFlow(0)
    val reliefAtlasRevision: StateFlow<Int> = _reliefAtlasRevision.asStateFlow()

    private val _decisionFeedback = MutableStateFlow<PresidentialDecisionFeedback?>(null)
    val decisionFeedback: StateFlow<PresidentialDecisionFeedback?> = _decisionFeedback.asStateFlow()

    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _geoFlow = MutableStateFlow(GeoReadout())
    val geoFlow: StateFlow<GeoReadout> = _geoFlow.asStateFlow()

    private val _telemetryFlow = MutableStateFlow(PerformanceTelemetry())
    val telemetryFlow: StateFlow<PerformanceTelemetry> = _telemetryFlow.asStateFlow()

    private var requestCounter = 0L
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
        simulationEngine.stopClock()
        super.onCleared()
    }

    fun initializeOrbe(forceRebuild: Boolean = false) {
        initJob?.cancel()
        bakeJob?.cancel()

        initJob = viewModelScope.launch {
            val startMs = SystemClock.elapsedRealtime()
            try {
                memoryBudget = cacheManager.estimateMemoryBudget()
                val initialTier = _uiState.value.qualityMode.fixedLevel ?: 1

                // Load initial geo document (cached Natural Earth or built-in offline base)
                val baseTexturesDeferred = async {
                    _uiState.value.baseTextures ?: WorldTextureBaker.loadBaseTextures(appContext)
                }
                val initialDoc = repository.loadInitialDocument()
                val fingerprint = WorldTextureBaker.computeDatasetFingerprint(initialDoc)

                // Warm-cache fast path: skip full loading overlay if valid cache exists
                val warmAvailable = !forceRebuild && cacheManager.hasValidWarmCache(fingerprint, initialTier)
                lastWarmHit = warmAvailable

                if (!warmAvailable) {
                    updateStartup(
                        showOverlay = true,
                        progress = 0.14f,
                        stageResId = R.string.startup_stage_memory,
                        detailNote = "RAM ${memoryBudget.totalRamMb} MB · LRU ${memoryBudget.maxRegionalTilesInRam} tiles HD"
                    )
                }

                if (forceRebuild) {
                    regionalTileManager.clearRamCache()
                    cacheManager.clearAllDerivedCache(fingerprint)
                } else {
                    cacheManager.prepareAndValidate(fingerprint)
                }

                val initialIndex = CountryIndex(initialDoc.countries)
                if (!warmAvailable) {
                    updateStartup(
                        showOverlay = true,
                        progress = 0.34f,
                        stageResId = R.string.startup_stage_geo,
                        detailNote = "${initialDoc.countries.size} territórios validados"
                    )
                }

                val baseTextures = baseTexturesDeferred.await()
                if (!warmAvailable) {
                    updateStartup(
                        showOverlay = true,
                        progress = 0.50f,
                        stageResId = R.string.startup_stage_textures,
                        detailNote = "Texturas mipmapped e shaders prontos"
                    )
                }

                // Publish geo + base textures immediately
                _uiState.update { state ->
                    state.copy(
                        document = initialDoc,
                        index = initialIndex,
                        baseTextures = baseTextures,
                        isLoadingFullMap = !initialDoc.isFullNaturalEarth,
                        searchResults = filterCatalog(initialDoc.catalog, state.searchQuery)
                    )
                }

                // Bootstrap Stage 1+2 simulation + autosave restoration & Stage 2.5 relief atlas
                bootstrapSimulationAndAtlas(initialDoc)

                // Load cached bathymetry & global relief OR bake + save atomically
                val baked = loadOrBakeGlobalTextures(
                    doc = initialDoc,
                    base = baseTextures,
                    qualityTier = initialTier,
                    fingerprint = fingerprint,
                    reportStartupProgress = !warmAvailable
                )

                regionalTileManager.updateContext(fingerprint, initialTier, memoryBudget)
                lastInitDurationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)

                if (!warmAvailable) {
                    updateStartup(
                        showOverlay = true,
                        progress = 1.0f,
                        stageResId = R.string.startup_stage_ready,
                        detailNote = "Pronto em ${lastInitDurationMs} ms"
                    )
                }

                val diag = cacheManager.collectDiagnostics(
                    isWarmHit = lastWarmHit,
                    ramTilesLoaded = regionalTileManager.loadedTileCount,
                    ramTilesMax = regionalTileManager.maxTilesInRam,
                    lastInitMs = lastInitDurationMs
                )
                _uiState.update { state ->
                    state.copy(
                        bakedTextures = baked,
                        startupState = StartupState(
                            isReady = true,
                            showLoadingOverlay = false,
                            progress = 1f,
                            stageResId = R.string.startup_stage_ready
                        ),
                        cacheDiagnostics = diag
                    )
                }

                // Background Natural Earth 1:110m upgrade if currently on offline base dataset
                if (!initialDoc.isFullNaturalEarth) {
                    val fullDoc = repository.fetchFullNaturalEarthIfNeeded()
                    if (fullDoc != null) {
                        val fullIndex = CountryIndex(fullDoc.countries)
                        val fullFp = WorldTextureBaker.computeDatasetFingerprint(fullDoc)
                        _uiState.update { state ->
                            val restoredSelection = state.selectedCountry?.let { prev ->
                                fullIndex.byId(prev.id).takeIf { it >= 0 }?.let { fullDoc.countries[it] }
                            }
                            state.copy(
                                document = fullDoc,
                                index = fullIndex,
                                selectedCountry = restoredSelection,
                                isLoadingFullMap = false,
                                searchResults = filterCatalog(fullDoc.catalog, state.searchQuery)
                            )
                        }
                        simulationEngine.syncCountriesWithDocument(fullDoc)
                        rebuildReliefAtlasAsync(fullDoc)
                        cacheManager.prepareAndValidate(fullFp)
                        val targetTier = _uiState.value.qualityMode.fixedLevel
                            ?: _telemetryFlow.value.activeQualityLevel
                        scheduleTextureBake(fullDoc, baseTextures, targetTier)
                    } else {
                        _uiState.update { it.copy(isLoadingFullMap = false) }
                    }
                }
            } catch (err: Throwable) {
                if (err is kotlinx.coroutines.CancellationException) throw err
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

    private suspend fun loadOrBakeGlobalTextures(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int,
        fingerprint: String,
        reportStartupProgress: Boolean
    ): BakedWorldTextures {
        val bathyKey = cacheManager.bathymetryKey()
        val terrainKey = cacheManager.globalTerrainKey(qualityTier)

        if (reportStartupProgress) {
            updateStartup(
                showOverlay = true,
                progress = 0.62f,
                stageResId = R.string.startup_stage_bathymetry,
                detailNote = "Calculando plataformas costeiras reais"
            )
        }
        var bathy = cacheManager.loadBitmap(bathyKey)
        val bathyWasBaked = (bathy == null)
        if (bathy == null) {
            bathy = WorldTextureBaker.bakeGlobalBathymetry(doc)
        }

        if (reportStartupProgress) {
            updateStartup(
                showOverlay = true,
                progress = 0.78f,
                stageResId = R.string.startup_stage_terrain,
                detailNote = "Relevo topográfico, biomas e Antártida"
            )
        }
        var terrain = cacheManager.loadBitmap(terrainKey)
        val terrainWasBaked = (terrain == null)
        if (terrain == null) {
            terrain = WorldTextureBaker.bakeGlobalTerrain(doc, base, qualityTier)
        }

        if (bathyWasBaked || terrainWasBaked) {
            lastWarmHit = false
            if (reportStartupProgress) {
                updateStartup(
                    showOverlay = true,
                    progress = 0.92f,
                    stageResId = R.string.startup_stage_saving,
                    detailNote = "Escrita atômica e validação CRC32"
                )
            }
            if (bathyWasBaked) {
                cacheManager.saveBitmapAtomic(bathyKey, bathy, fingerprint)
            }
            if (terrainWasBaked) {
                cacheManager.saveBitmapAtomic(terrainKey, terrain, fingerprint)
            }
        }

        return BakedWorldTextures(
            bathymetry = bathy,
            terrainRelief = terrain,
            qualityTier = qualityTier,
            isFullDataset = doc.isFullNaturalEarth,
            datasetFingerprint = fingerprint
        )
    }

    private fun scheduleTextureBake(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ) {
        val fingerprint = WorldTextureBaker.computeDatasetFingerprint(doc)
        val current = _uiState.value.bakedTextures
        if (current != null &&
            current.qualityTier == qualityTier &&
            current.datasetFingerprint == fingerprint
        ) {
            return
        }
        bakeJob?.cancel()
        val isUltraTarget = qualityTier >= 2
        if (isUltraTarget) {
            _uiState.update { it.copy(isBakingUltraMap = true) }
        }
        bakeJob = viewModelScope.launch {
            try {
                val baked = loadOrBakeGlobalTextures(
                    doc = doc,
                    base = base,
                    qualityTier = qualityTier,
                    fingerprint = fingerprint,
                    reportStartupProgress = false
                )
                if (isUltraTarget) {
                    // Full-world Ultra HD 4K replaces regional tiles cleanly and frees tile RAM
                    regionalTileManager.clearRamCache()
                }
                regionalTileManager.updateContext(fingerprint, qualityTier, memoryBudget)
                val diag = cacheManager.collectDiagnostics(
                    isWarmHit = lastWarmHit,
                    ramTilesLoaded = regionalTileManager.loadedTileCount,
                    ramTilesMax = regionalTileManager.maxTilesInRam,
                    lastInitMs = lastInitDurationMs
                )
                _uiState.update { state ->
                    if (state.document === doc) {
                        state.copy(
                            bakedTextures = baked,
                            cacheDiagnostics = diag,
                            isBakingUltraMap = false
                        )
                    } else {
                        state.copy(isBakingUltraMap = false)
                    }
                }
            } catch (err: Throwable) {
                _uiState.update { it.copy(isBakingUltraMap = false) }
                throw err
            }
        }
    }

    private fun updateStartup(
        showOverlay: Boolean,
        progress: Float,
        @StringRes stageResId: Int,
        detailNote: String
    ) {
        _uiState.update { state ->
            state.copy(
                startupState = state.startupState.copy(
                    showLoadingOverlay = showOverlay,
                    progress = progress,
                    stageResId = stageResId,
                    detailNote = detailNote,
                    errorMessage = null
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
        // In Ultra mode with full-world 4K texture ready, the entire planet is already Ultra HD at once
        if (baked.qualityTier >= 2 && baked.terrainRelief.width >= 3840) {
            return
        }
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
                cacheManager.collectDiagnostics(
                    isWarmHit = lastWarmHit,
                    ramTilesLoaded = regionalTileManager.loadedTileCount,
                    ramTilesMax = regionalTileManager.maxTilesInRam,
                    lastInitMs = lastInitDurationMs
                )
            }
            _uiState.update { it.copy(cacheDiagnostics = diag) }
        }
    }

    fun onQualityModeSelected(mode: QualityMode) {
        _uiState.update { it.copy(qualityMode = mode) }
        val state = _uiState.value
        val doc = state.document ?: return
        val base = state.baseTextures ?: return
        val desiredTier = mode.fixedLevel ?: _telemetryFlow.value.activeQualityLevel
        scheduleTextureBake(doc, base, desiredTier)
    }

    fun onTelemetryUpdated(fps: Int, frameMs: Float, refreshHz: Int, activeQualityLevel: Int) {
        val current = _telemetryFlow.value
        val qualityChanged = current.activeQualityLevel != activeQualityLevel
        if (!qualityChanged &&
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
        if (qualityChanged && _uiState.value.qualityMode == QualityMode.AUTO) {
            val state = _uiState.value
            val doc = state.document
            val base = state.baseTextures
            if (doc != null && base != null) {
                scheduleTextureBake(doc, base, activeQualityLevel)
            }
        }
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
        simulationEngine.selectCountry(country.id)
        _uiState.update {
            it.copy(
                selectedCountry = country,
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
        if (state.selectedCountry?.id != picked?.id) {
            simulationEngine.selectCountry(picked?.id)
            _uiState.update { it.copy(selectedCountry = picked) }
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
                searchQuery = "",
                searchResults = emptyList(),
                resetViewToken = requestCounter
            )
        }
    }

    // ---- Stage 1, 2 & 2.5 Simulation, Economy, Autosave & Relief Atlas Controls ----

    fun getReliefProfile(countryId: String): CountryReliefProfile? =
        reliefAtlasRepository.getProfile(countryId)

    fun onTogglePause() {
        simulationEngine.togglePause()
    }

    fun onSetSpeed(speed: SimSpeed) {
        simulationEngine.setSpeed(speed)
    }

    fun onAssumeGovernment(countryId: String) {
        simulationEngine.assumeGovernment(countryId)
        val state = _uiState.value
        val doc = state.document
        val index = state.index
        if (doc != null && index != null) {
            val idx = index.byId(countryId)
            if (idx >= 0) {
                val target = doc.countries[idx]
                requestCounter++
                _uiState.update {
                    it.copy(
                        selectedCountry = target,
                        openGovernmentTabToken = requestCounter
                    )
                }
            }
        }
    }

    fun onOpenPlayerGovernment() {
        val playerId = gameState.value.playerCountryId ?: return
        val state = _uiState.value
        val doc = state.document ?: return
        val index = state.index ?: return
        val idx = index.byId(playerId)
        if (idx < 0) return
        val playerCountry = doc.countries[idx]
        simulationEngine.selectCountry(playerCountry.id)
        requestCounter++
        _uiState.update {
            it.copy(
                selectedCountry = playerCountry,
                openGovernmentTabToken = requestCounter
            )
        }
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

    fun onDiplomacyAction(request: DiplomacyActionRequest) {
        simulationEngine.executeDiplomacyAction(request)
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
        viewModelScope.launch {
            saveGameRepository.quarantineCorruptPrimary()
            autosaveBlockedByCorruptSave = false
            _saveRecoveryNotice.value = null
            _uiState.value.document?.let { doc ->
                simulationEngine.initializeNewMatch(doc)
                scheduleAutosave(simulationEngine.gameState.value)
            }
        }
    }

    private suspend fun bootstrapSimulationAndAtlas(doc: WorldMapDocument) {
        rebuildReliefAtlasAsync(doc)
        if (simulationBootstrapped) {
            simulationEngine.syncCountriesWithDocument(doc)
            return
        }
        simulationBootstrapped = true
        when (val result = saveGameRepository.loadLatest(doc)) {
            is SaveLoadResult.Loaded -> {
                autosaveBlockedByCorruptSave = false
                simulationEngine.restoreSavedMatch(result.state, doc)
                _autosaveBadge.value = if (result.state.lastSavedAtEpochMs > 0L) {
                    AutosaveBadgeState.SAVED
                } else {
                    AutosaveBadgeState.IDLE
                }
                if (result.migratedFromVersion != null) {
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
                scheduleAutosave(simulationEngine.gameState.value)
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
        if (autosaveBlockedByCorruptSave || state.countries.isEmpty()) return
        autosaveJob = viewModelScope.launch {
            _autosaveBadge.value = AutosaveBadgeState.SAVING
            val saved = saveGameRepository.saveAtomically(state)
            saved.onSuccess { ts ->
                simulationEngine.markSavedTimestamp(ts)
                _autosaveBadge.value = AutosaveBadgeState.SAVED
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
