package com.mobile.ecosnap.data.remote

import com.mobile.ecosnap.data.model.CollectionPointDetailResponse
import com.mobile.ecosnap.data.model.CollectionPointsResponse
import com.mobile.ecosnap.data.model.WasteCategory
import retrofit2.http.GET
import retrofit2.http.Path
import retrofit2.http.Query

interface EcoSnapApiService {

    @GET("collection-points")
    suspend fun getCollectionPoints(
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
        @Query("radius_km") radiusKm: Double? = null,
        @Query("category") category: String? = null,
        @Query("q") query: String? = null,
        @Query("open_only") openOnly: Boolean? = null
    ): CollectionPointsResponse

    @GET("collection-points/{id}")
    suspend fun getCollectionPointDetail(
        @Path("id") id: Int,
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null
    ): CollectionPointDetailResponse

    @GET("categories")
    suspend fun getCategories(): List<WasteCategory>
}
