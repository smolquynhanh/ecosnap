package com.mobile.ecosnap.ui.map

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.mobile.ecosnap.data.local.SampleCollectionData
import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.data.model.WasteCategory
import com.mobile.ecosnap.data.repository.CollectionPointRepository
import com.mobile.ecosnap.data.repository.DefaultCollectionPointRepository
import com.mobile.ecosnap.util.CollectionPointFilter
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class MapUiState(
    val points: List<CollectionPoint> = emptyList(),
    val categories: List<WasteCategory> = SampleCollectionData.categories,
    val selectedPointId: Int? = null,
    val referenceLat: Double = DEFAULT_LAT,
    val referenceLng: Double = DEFAULT_LNG,
    val referenceLabel: String = "TP. Thủ Đức, TP.HCM",
    val hasUserGpsLocation: Boolean = false,
    val searchQuery: String = "",
    val selectedCategoryCodes: Set<String> = emptySet(),
    val maxRadiusKm: Double? = null,
    val openOnly: Boolean = false,
    val isLoading: Boolean = false,
    val isOfflineFallback: Boolean = false
) {
    val selectedPoint: CollectionPoint?
        get() = points.firstOrNull { it.id == selectedPointId } ?: points.firstOrNull()

    val activeFilterCount: Int
        get() = selectedCategoryCodes.size +
            (if (maxRadiusKm != null) 1 else 0) +
            (if (openOnly) 1 else 0)

    companion object {
        // Mặc định khu vực Thủ Đức (gần Tam Bình / Ngô Chí Quốc) khi thiết bị chưa có GPS.
        const val DEFAULT_LAT = 10.8650
        const val DEFAULT_LNG = 106.7350
    }
}

sealed interface MapUiEvent {
    data class AnimateToPoint(val point: CollectionPoint, val zoom: Double = 15.5) : MapUiEvent
    data class AnimateToLocation(val lat: Double, val lng: Double, val zoom: Double = 14.5) : MapUiEvent
    data class OpenPointDetail(val point: CollectionPoint) : MapUiEvent
}

class MapViewModel(
    private val repository: CollectionPointRepository = DefaultCollectionPointRepository()
) : ViewModel() {

    private var rawPoints: List<CollectionPoint> = emptyList()
    private var initialized = false

    private val _uiState = MutableStateFlow(MapUiState())
    val uiState: StateFlow<MapUiState> = _uiState.asStateFlow()

    private val _events = MutableSharedFlow<MapUiEvent>(extraBufferCapacity = 8)
    val events: SharedFlow<MapUiEvent> = _events.asSharedFlow()

    fun initialize(initialCategoryCode: String?) {
        if (initialized) return
        initialized = true

        val initialCategories = initialCategoryCode
            ?.trim()
            ?.takeIf { it.isNotEmpty() }
            ?.let { setOf(it) }
            ?: emptySet()

        if (initialCategories.isNotEmpty()) {
            _uiState.update { it.copy(selectedCategoryCodes = initialCategories) }
        }
        refresh()
    }

    fun refresh() {
        val current = _uiState.value
        _uiState.update { it.copy(isLoading = true) }

        viewModelScope.launch {
            val result = repository.loadMapData(current.referenceLat, current.referenceLng)
            rawPoints = result.points
            _uiState.update { state ->
                val filtered = applyFilters(rawPoints, state)
                val nextSelectedId = resolveSelection(filtered, state.selectedPointId)
                state.copy(
                    points = filtered,
                    categories = result.categories,
                    selectedPointId = nextSelectedId,
                    isLoading = false,
                    isOfflineFallback = result.isOfflineFallback
                )
            }
            _uiState.value.selectedPoint?.let { selected ->
                _events.tryEmit(MapUiEvent.AnimateToPoint(selected, zoom = 14.3))
            }
        }
    }

    fun updateReferenceLocation(
        lat: Double,
        lng: Double,
        label: String,
        isUserGps: Boolean,
        animateMap: Boolean = true,
        clearSearchQuery: Boolean = false
    ) {
        _uiState.update { state ->
            val updatedQuery = if (clearSearchQuery) "" else state.searchQuery
            val updatedState = state.copy(
                referenceLat = lat,
                referenceLng = lng,
                referenceLabel = label,
                hasUserGpsLocation = isUserGps || state.hasUserGpsLocation,
                searchQuery = updatedQuery
            )
            val filtered = applyFilters(rawPoints, updatedState)
            val nextSelectedId = filtered.firstOrNull()?.id
            updatedState.copy(
                points = filtered,
                selectedPointId = nextSelectedId
            )
        }
        if (animateMap) {
            _events.tryEmit(MapUiEvent.AnimateToLocation(lat, lng, zoom = 14.5))
        }
    }

    fun onSearchQueryChanged(query: String) {
        if (query == _uiState.value.searchQuery) return
        _uiState.update { state ->
            val updated = state.copy(searchQuery = query)
            val filtered = applyFilters(rawPoints, updated)
            updated.copy(
                points = filtered,
                selectedPointId = resolveSelection(filtered, state.selectedPointId)
            )
        }
    }

    fun applyFilterOptions(
        categoryCodes: Set<String>,
        maxRadiusKm: Double?,
        openOnly: Boolean
    ) {
        _uiState.update { state ->
            val updated = state.copy(
                selectedCategoryCodes = categoryCodes,
                maxRadiusKm = maxRadiusKm,
                openOnly = openOnly
            )
            val filtered = applyFilters(rawPoints, updated)
            updated.copy(
                points = filtered,
                selectedPointId = resolveSelection(filtered, state.selectedPointId)
            )
        }
        _uiState.value.selectedPoint?.let {
            _events.tryEmit(MapUiEvent.AnimateToPoint(it, zoom = 14.8))
        }
    }

    fun removeCategoryFilter(code: String) {
        val next = _uiState.value.selectedCategoryCodes - code
        applyFilterOptions(next, _uiState.value.maxRadiusKm, _uiState.value.openOnly)
    }

    fun clearRadiusFilter() {
        applyFilterOptions(_uiState.value.selectedCategoryCodes, null, _uiState.value.openOnly)
    }

    fun clearOpenOnlyFilter() {
        applyFilterOptions(_uiState.value.selectedCategoryCodes, _uiState.value.maxRadiusKm, false)
    }

    fun resetAllFilters() {
        _uiState.update { state ->
            val updated = state.copy(
                searchQuery = "",
                selectedCategoryCodes = emptySet(),
                maxRadiusKm = null,
                openOnly = false
            )
            val filtered = applyFilters(rawPoints, updated)
            updated.copy(
                points = filtered,
                selectedPointId = resolveSelection(filtered, state.selectedPointId)
            )
        }
    }

    fun onPointClicked(point: CollectionPoint, openDetailIfAlreadySelected: Boolean = true) {
        val alreadySelected = _uiState.value.selectedPointId == point.id
        if (!alreadySelected) {
            _uiState.update { it.copy(selectedPointId = point.id) }
            _events.tryEmit(MapUiEvent.AnimateToPoint(point))
        } else if (openDetailIfAlreadySelected) {
            _events.tryEmit(MapUiEvent.OpenPointDetail(point))
        } else {
            _events.tryEmit(MapUiEvent.AnimateToPoint(point))
        }
    }

    fun openSelectedDetail() {
        _uiState.value.selectedPoint?.let {
            _events.tryEmit(MapUiEvent.OpenPointDetail(it))
        }
    }

    private fun applyFilters(points: List<CollectionPoint>, state: MapUiState): List<CollectionPoint> {
        return CollectionPointFilter.filterAndSort(
            points = points,
            refLat = state.referenceLat,
            refLng = state.referenceLng,
            searchQuery = state.searchQuery,
            selectedCategoryCodes = state.selectedCategoryCodes,
            maxRadiusKm = state.maxRadiusKm,
            openOnly = state.openOnly
        )
    }

    private fun resolveSelection(filtered: List<CollectionPoint>, currentId: Int?): Int? {
        if (filtered.isEmpty()) return null
        return if (currentId != null && filtered.any { it.id == currentId }) {
            currentId
        } else {
            filtered.first().id
        }
    }
}

class MapViewModelFactory(
    private val repository: CollectionPointRepository = DefaultCollectionPointRepository()
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T {
        if (modelClass.isAssignableFrom(MapViewModel::class.java)) {
            return MapViewModel(repository) as T
        }
        throw IllegalArgumentException("Unknown ViewModel class: ${modelClass.name}")
    }
}
