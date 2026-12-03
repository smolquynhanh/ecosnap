package com.mobile.ecosnap

import com.mobile.ecosnap.data.local.SampleCollectionData
import com.mobile.ecosnap.data.repository.CollectionPointRepository
import com.mobile.ecosnap.data.repository.CollectionPointsFetchResult
import com.mobile.ecosnap.ui.map.MapUiEvent
import com.mobile.ecosnap.ui.map.MapViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class MapViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private class FakeRepository(
        private val offline: Boolean = false
    ) : CollectionPointRepository {
        override suspend fun loadMapData(lat: Double?, lng: Double?): CollectionPointsFetchResult {
            return CollectionPointsFetchResult(
                points = SampleCollectionData.points,
                categories = SampleCollectionData.categories,
                isOfflineFallback = offline
            )
        }
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun initialize_sortsNearestPointFirstAndSelectsIt() = runTest {
        val vm = MapViewModel(FakeRepository(offline = true))
        vm.initialize(initialCategoryCode = null)
        advanceUntilIdle()

        val state = vm.uiState.value
        assertFalse(state.isLoading)
        assertTrue(state.isOfflineFallback)
        assertEquals(SampleCollectionData.points.size, state.points.size)
        assertEquals(state.points.first().id, state.selectedPointId)

        val distances = state.points.mapNotNull { it.distanceKm }
        assertEquals(distances.sorted(), distances)
    }

    @Test
    fun initialize_withInitialCategory_filtersMatchingPoints() = runTest {
        val vm = MapViewModel(FakeRepository())
        vm.initialize(initialCategoryCode = "organic")
        advanceUntilIdle()

        val state = vm.uiState.value
        assertEquals(setOf("organic"), state.selectedCategoryCodes)
        assertTrue(state.points.isNotEmpty())
        assertTrue(state.points.all { p -> p.categories.any { it.code == "organic" } })
    }

    @Test
    fun searchQuery_filtersAccentInsensitivelyAndResetsCleanly() = runTest {
        val vm = MapViewModel(FakeRepository())
        vm.initialize(null)
        advanceUntilIdle()

        vm.onSearchQueryChanged("tam binh")
        assertTrue(vm.uiState.value.points.any { it.id == 1 })

        vm.resetAllFilters()
        assertEquals("", vm.uiState.value.searchQuery)
        assertEquals(SampleCollectionData.points.size, vm.uiState.value.points.size)
    }

    @Test
    fun clickingSelectedPointSecondTime_emitsOpenDetailEvent() = runTest {
        val vm = MapViewModel(FakeRepository())
        vm.initialize(null)
        advanceUntilIdle()

        val events = mutableListOf<MapUiEvent>()
        val collectJob = launch {
            vm.events.collect { events.add(it) }
        }
        advanceUntilIdle()

        val secondPoint = vm.uiState.value.points[1]
        vm.onPointClicked(secondPoint, openDetailIfAlreadySelected = true)
        advanceUntilIdle()
        assertEquals(secondPoint.id, vm.uiState.value.selectedPointId)
        assertTrue(events.last() is MapUiEvent.AnimateToPoint)

        vm.onPointClicked(secondPoint, openDetailIfAlreadySelected = true)
        advanceUntilIdle()
        assertTrue(events.last() is MapUiEvent.OpenPointDetail)

        collectJob.cancel()
    }

    @Test
    fun updateReferenceLocation_recalculatesDistancesAndResorts() = runTest {
        val vm = MapViewModel(FakeRepository())
        vm.initialize(null)
        advanceUntilIdle()

        // Di chuyển vị trí tham chiếu sang Quận 1 (gần Công viên Tao Đàn id=8)
        vm.updateReferenceLocation(
            lat = 10.7746,
            lng = 106.6925,
            label = "Quận 1",
            isUserGps = true
        )

        val nearest = vm.uiState.value.points.first()
        assertEquals(8, nearest.id)
    }
}
