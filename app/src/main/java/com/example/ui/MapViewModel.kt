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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class FlyToRequest(
    val id: Long,
    val focusBbox: WorldRect
)

data class ZoomStepRequest(
    val id: Long,
    val factor: Float
)

data class MapUiState(
    val document: WorldMapDocument? = null,
    val index: CountryIndex? = null,
    val selectedCountry: Country? = null,
    val searchQuery: String = "",
    val searchResults: List<CatalogRow> = emptyList(),
    val geoLon: Float = Float.NaN,
    val geoLat: Float = Float.NaN,
    val hasGeoReading: Boolean = false,
    val isLoadingFullMap: Boolean = false,
    val flyToRequest: FlyToRequest? = null,
    val resetViewToken: Long = 0L,
    val zoomStepRequest: ZoomStepRequest? = null
)

class MapViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = WorldMapRepository(application.applicationContext)
    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private var requestCounter = 0L

    init {
        loadMapData()
    }

    private fun loadMapData() {
        viewModelScope.launch {
            val initialDoc = repository.loadInitialDocument()
            val initialIndex = CountryIndex(initialDoc.countries)
            _uiState.update { state ->
                state.copy(
                    document = initialDoc,
                    index = initialIndex,
                    isLoadingFullMap = !initialDoc.isFullNaturalEarth,
                    searchResults = filterCatalog(initialDoc.catalog, state.searchQuery)
                )
            }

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
                } else {
                    _uiState.update { it.copy(isLoadingFullMap = false) }
                }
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
        _uiState.update {
            it.copy(
                selectedCountry = country,
                searchQuery = "",
                searchResults = emptyList(),
                geoLon = lon,
                geoLat = lat,
                hasGeoReading = true,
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
        updateGeoAndSelection(doc, worldX, worldY, picked)
    }

    fun onGeoMoved(worldX: Float, worldY: Float) {
        val doc = _uiState.value.document ?: return
        if (worldX < 0f || worldY < 0f || worldX > doc.width || worldY > doc.height) {
            _uiState.update {
                it.copy(geoLon = Float.NaN, geoLat = Float.NaN, hasGeoReading = true)
            }
            return
        }
        val (lon, lat) = GeoMath.invert(doc.k, doc.dx, doc.dy, worldX, worldY)
        _uiState.update {
            it.copy(geoLon = lon, geoLat = lat, hasGeoReading = true)
        }
    }

    private fun updateGeoAndSelection(
        doc: WorldMapDocument,
        worldX: Float,
        worldY: Float,
        picked: Country?
    ) {
        val inBounds = worldX in 0f..doc.width && worldY in 0f..doc.height
        val (lon, lat) = if (inBounds) {
            GeoMath.invert(doc.k, doc.dx, doc.dy, worldX, worldY)
        } else {
            Float.NaN to Float.NaN
        }
        _uiState.update {
            it.copy(
                selectedCountry = picked,
                geoLon = lon,
                geoLat = lat,
                hasGeoReading = true
            )
        }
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
