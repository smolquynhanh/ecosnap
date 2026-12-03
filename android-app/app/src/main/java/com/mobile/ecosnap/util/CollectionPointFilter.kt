package com.mobile.ecosnap.util

import com.mobile.ecosnap.data.model.CollectionPoint
import java.util.Calendar
import kotlin.math.round

object CollectionPointFilter {

    /**
     * Tính lại khoảng cách theo tọa độ tham chiếu hiện tại, lọc theo từ khóa/loại rác/bán kính/giờ mở cửa
     * rồi sắp xếp gần nhất lên đầu.
     */
    fun filterAndSort(
        points: List<CollectionPoint>,
        refLat: Double,
        refLng: Double,
        searchQuery: String,
        selectedCategoryCodes: Set<String>,
        maxRadiusKm: Double?,
        openOnly: Boolean,
        now: Calendar = Calendar.getInstance()
    ): List<CollectionPoint> {
        val normalizedQuery = GeoUtils.normalizeForSearch(searchQuery)

        return points
            .map { point ->
                val rawDistance = GeoUtils.haversineDistanceKm(
                    refLat,
                    refLng,
                    point.latitude,
                    point.longitude
                )
                val roundedDistance = round(rawDistance * 100.0) / 100.0
                val openNow = point.isOpenNow ?: GeoUtils.isOpenNow(point.openHours, now)
                point.copy(distanceKm = roundedDistance, isOpenNow = openNow)
            }
            .filter { point ->
                val matchesQuery = normalizedQuery.isEmpty() || matchesSearch(point, normalizedQuery)
                val matchesCategories = selectedCategoryCodes.isEmpty() ||
                    point.categories.any { it.code in selectedCategoryCodes }
                val matchesRadius = maxRadiusKm == null ||
                    (point.distanceKm != null && point.distanceKm <= maxRadiusKm)
                val matchesOpen = !openOnly || point.isOpenNow == true

                matchesQuery && matchesCategories && matchesRadius && matchesOpen
            }
            .sortedBy { it.distanceKm ?: Double.MAX_VALUE }
    }

    private fun matchesSearch(point: CollectionPoint, normalizedQuery: String): Boolean {
        if (GeoUtils.normalizeForSearch(point.name).contains(normalizedQuery)) return true
        if (!point.address.isNullOrBlank() &&
            GeoUtils.normalizeForSearch(point.address).contains(normalizedQuery)
        ) {
            return true
        }
        return point.categories.any { cat ->
            GeoUtils.normalizeForSearch(cat.name).contains(normalizedQuery) ||
                cat.code.contains(normalizedQuery)
        }
    }
}
