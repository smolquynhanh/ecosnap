package com.mobile.ecosnap.data.repository

import com.mobile.ecosnap.data.local.SampleCollectionData
import com.mobile.ecosnap.data.model.CollectionPoint
import com.mobile.ecosnap.data.model.WasteCategory
import com.mobile.ecosnap.data.remote.ApiClient
import com.mobile.ecosnap.data.remote.EcoSnapApiService
import kotlinx.coroutines.CancellationException

data class CollectionPointsFetchResult(
    val points: List<CollectionPoint>,
    val categories: List<WasteCategory>,
    val isOfflineFallback: Boolean
)

interface CollectionPointRepository {
    suspend fun loadMapData(lat: Double?, lng: Double?): CollectionPointsFetchResult
}

/**
 * Tải dữ liệu điểm thu gom và danh mục rác từ Backend API;
 * tự động fallback sang dữ liệu mẫu ngoại tuyến nếu máy chưa kết nối được server.
 */
class DefaultCollectionPointRepository(
    private val apiService: EcoSnapApiService = ApiClient.apiService
) : CollectionPointRepository {

    override suspend fun loadMapData(lat: Double?, lng: Double?): CollectionPointsFetchResult {
        return try {
            val pointsResp = apiService.getCollectionPoints(lat = lat, lng = lng)
            val categoriesResp = runCatching { apiService.getCategories() }.getOrNull()
            val categories = categoriesResp?.takeIf { it.isNotEmpty() }
                ?: extractCategories(pointsResp.collectionPoints)

            CollectionPointsFetchResult(
                points = pointsResp.collectionPoints,
                categories = categories,
                isOfflineFallback = false
            )
        } catch (ce: CancellationException) {
            throw ce
        } catch (_: Exception) {
            CollectionPointsFetchResult(
                points = SampleCollectionData.points,
                categories = SampleCollectionData.categories,
                isOfflineFallback = true
            )
        }
    }

    private fun extractCategories(points: List<CollectionPoint>): List<WasteCategory> {
        val fromPoints = points.flatMap { it.categories }.distinctBy { it.code }
        return fromPoints.ifEmpty { SampleCollectionData.categories }
    }
}
