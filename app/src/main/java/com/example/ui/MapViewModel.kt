package com.example.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.geo.CatalogRow
import com.example.geo.Country
import com.example.geo.CountryIndex
import com.example.geo.GeoMath
import com.example.geo.WorldMapDocument
import com.example.geo.WorldMapRepository
import com.example.geo.WorldRect
import com.example.graphics.BakedWorldTextures
import com.example.graphics.BaseMapTextures
import com.example.graphics.WorldTextureBaker
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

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
    val qualityMode: QualityMode = QualityMode.AUTO,
    val flyToRequest: FlyToRequest? = null,
    val resetViewToken: Long = 0L,
    val zoomStepRequest: ZoomStepRequest? = null
)

class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val appContext = application.applicationContext
    private val repository = WorldMapRepository(appContext)

    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _geoFlow = MutableStateFlow(GeoReadout())
    val geoFlow: StateFlow<GeoReadout> = _geoFlow.asStateFlow()

    private val _telemetryFlow = MutableStateFlow(PerformanceTelemetry())
    val telemetryFlow: StateFlow<PerformanceTelemetry> = _telemetryFlow.asStateFlow()

    private var requestCounter = 0L
    private var bakeJob: Job? = null

    init {
        loadMapDataAndTextures()
    }

    private fun loadMapDataAndTextures() {
        viewModelScope.launch {
            val baseTexturesDeferred = async { WorldTextureBaker.loadBaseTextures(appContext) }
            val initialDoc = repository.loadInitialDocument()
            val initialIndex = CountryIndex(initialDoc.countries)
            val baseTextures = baseTexturesDeferred.await()

            _uiState.update { state ->
                state.copy(
                    document = initialDoc,
                    index = initialIndex,
                    baseTextures = baseTextures,
                    isLoadingFullMap = !initialDoc.isFullNaturalEarth,
                    searchResults = filterCatalog(initialDoc.catalog, state.searchQuery)
                )
            }

            // Start baking real bathymetry & terrain relief immediately in background
            val initialTier = _uiState.value.qualityMode.fixedLevel ?: 1
            scheduleTextureBake(initialDoc, baseTextures, initialTier)

            if (!initialDoc.isFullNaturalEarth) {
                val fullDoc = repository.fetchFullNaturalEarthIfNeeded()
                if (fullDoc != null) {
                    val fullIndex = CountryIndex(fullDoc.countries)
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
                    val targetTier = _uiState.value.qualityMode.fixedLevel
                        ?: _telemetryFlow.value.activeQualityLevel
                    scheduleTextureBake(fullDoc, baseTextures, targetTier)
                } else {
                    _uiState.update { it.copy(isLoadingFullMap = false) }
                }
            }
        }
    }

    private fun scheduleTextureBake(
        doc: WorldMapDocument,
        base: BaseMapTextures,
        qualityTier: Int
    ) {
        val current = _uiState.value.bakedTextures
        if (current != null &&
            current.qualityTier == qualityTier &&
            current.isFullDataset == doc.isFullNaturalEarth
        ) {
            return
        }
        bakeJob?.cancel()
        bakeJob = viewModelScope.launch {
            val baked = WorldTextureBaker.bakeWorldTextures(doc, base, qualityTier)
            _uiState.update { state ->
                if (state.document === doc) {
                    state.copy(bakedTextures = baked)
                } else {
                    state
                }
            }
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
            kotlin.math.abs(current.frameMs - frameMs) < 0.1f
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
        _uiState.update { it.copy(selectedCountry = null) }
    }

    fun onWorldReset() {
        requestCounter++
        _uiState.update {
            it.copy(
                selectedCountry = null,
                searchQuery = "",
                searchResults = emptyList(),
                resetViewToken = requestCounter
            )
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
