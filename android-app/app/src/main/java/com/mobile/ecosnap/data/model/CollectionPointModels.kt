package com.mobile.ecosnap.data.model

import com.google.gson.annotations.SerializedName
import java.io.Serializable

/**
 * Nhóm loại rác mà một điểm thu gom tiếp nhận (khớp với bảng `waste_categories`).
 */
data class WasteCategory(
    val id: Int,
    val code: String,
    val name: String,
    @SerializedName("official_group")
    val officialGroup: String,
    @SerializedName("is_hazardous")
    val isHazardous: Boolean = false,
    @SerializedName("disposal_guide")
    val disposalGuide: String? = null
) : Serializable

/**
 * Thông tin điểm thu gom rác tái chế / rác nguy hại trên bản đồ.
 */
data class CollectionPoint(
    val id: Int,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    @SerializedName("open_hours")
    val openHours: String? = null,
    @SerializedName("is_open_now")
    val isOpenNow: Boolean? = null,
    val description: String? = null,
    val phone: String? = null,
    @SerializedName("image_url")
    val imageUrl: String? = null,
    @SerializedName("distance_km")
    val distanceKm: Double? = null,
    val categories: List<WasteCategory> = emptyList()
) : Serializable {
    val acceptsHazardousWaste: Boolean
        get() = categories.any { it.isHazardous }
}

data class CollectionPointsResponse(
    @SerializedName("collection_points")
    val collectionPoints: List<CollectionPoint>
)

data class CollectionPointDetailResponse(
    @SerializedName("collection_point")
    val collectionPoint: CollectionPoint
)

data class CategoriesResponse(
    val categories: List<WasteCategory>
)
