package com.mobile.ecosnap.core.data

import com.mobile.ecosnap.core.model.PageResponse
import com.mobile.ecosnap.core.model.UserSummary
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query
import retrofit2.http.Streaming

interface EcoSnapApiService {

    @GET("health")
    suspend fun health(): HealthResponse

    // Auth & Profile
    @POST("auth/register")
    suspend fun register(@Body request: RegisterRequestDto): MessageResponseDto

    @POST("auth/confirm")
    suspend fun confirmEmail(@Body request: ConfirmEmailRequestDto): MessageResponseDto

    @POST("auth/resend-code")
    suspend fun resendCode(@Body request: EmailOtpRequestDto): MessageResponseDto

    @POST("auth/forgot-password")
    suspend fun forgotPassword(@Body request: EmailOtpRequestDto): MessageResponseDto

    @POST("auth/reset-password")
    suspend fun resetPassword(@Body request: ResetPasswordRequestDto): MessageResponseDto

    @POST("auth/login")
    suspend fun login(@Body request: LoginRequestDto): AuthResponseDto

    @POST("auth/logout")
    suspend fun logout(): Response<Unit>

    @GET("auth/me")
    suspend fun getMe(): UserSummary

    @PUT("auth/me")
    suspend fun updateMe(@Body request: UpdateProfileRequestDto): UserSummary

    @Multipart
    @POST("auth/me/avatar")
    suspend fun uploadAvatar(@Part avatar: MultipartBody.Part): UserSummary

    // Catalog, Scan, Stats
    @GET("categories")
    suspend fun getCategories(): List<WasteCategoryDto>

    @GET("items")
    suspend fun searchItems(
        @Query("q") query: String?,
        @Query("category_code") categoryCode: String? = null,
    ): List<WasteItemGuideDto>

    @Multipart
    @POST("scans")
    suspend fun createScan(
        @Part image: MultipartBody.Part,
        @Part("category_code") categoryCode: RequestBody,
        @Part("confidence") confidence: RequestBody,
        @Part("model_version") modelVersion: RequestBody,
        @Part("confirmed") confirmed: RequestBody,
        @Part("predicted_category_code") predictedCategoryCode: RequestBody? = null,
    ): CreateScanResponse

    @DELETE("scans/{id}")
    suspend fun deleteScan(@Path("id") id: Long): Response<Unit>

    @POST("scans/{id}/feedback")
    suspend fun submitFeedback(@Path("id") id: Long, @Body request: CreateFeedbackRequest): ScanFeedbackDto

    @GET("models/latest")
    suspend fun latestModel(): ModelRelease

    @GET("scans/stats")
    suspend fun getScanStats(@Query("range") range: String = "week"): ScanStatsResponse

    @GET("scans")
    suspend fun listScans(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): PageResponse<ScanItemDto>

    // Map & Rewards
    @GET("collection-points")
    suspend fun getCollectionPoints(
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
        @Query("category") category: String? = null,
    ): CollectionPointsResponse

    @POST("collection-points")
    suspend fun suggestCollectionPoint(@Body request: SuggestCollectionPointRequest): SuggestedCollectionPointDto

    @GET("rewards/points/history")
    suspend fun pointHistory(@Query("page") page: Int, @Query("limit") limit: Int = 40): PageResponse<PointTransactionDto>

    @GET("rewards/partners")
    suspend fun nearbyPartners(
        @Query("plant_id") plantId: Long,
        @Query("lat") lat: Double,
        @Query("lng") lng: Double,
    ): List<PartnerLocationDto>

    @GET("rewards/plants")
    suspend fun getRewardPlants(): PlantsListResponse

    @GET("rewards/plants/{id}")
    suspend fun getPlantDetail(@Path("id") id: Long): PlantDetailResponse

    @POST("rewards/redemptions")
    suspend fun createRedemption(@Body request: CreateRedemptionRequest): CreateRedemptionResponse

    @GET("rewards/redemptions")
    suspend fun listMyRedemptions(
        @Query("status") status: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 40,
    ): PageResponse<RedemptionListItemDto>

    @GET("rewards/redemptions/by-code/{code}")
    suspend fun getRedemptionByCode(@Path("code") code: String): RedemptionContractDto

    @POST("rewards/redemptions/{id}/cancel")
    suspend fun cancelRedemption(@Path("id") id: Long): CancelRedemptionResponse

    // Partner Manager & Staff
    @GET("partner/summary")
    suspend fun getPartnerSummary(): PartnerStationSummaryDto

    @GET("partner/stats")
    suspend fun getPartnerStats(): PartnerStatsDto

    @GET("partner/plants/summary")
    suspend fun getPartnerPlantsSummary(): List<PartnerPlantStockSummaryDto>

    @PUT("partner/plants/{id}")
    suspend fun updatePartnerPlant(
        @Path("id") plantId: Long,
        @Body request: UpsertPlantCatalogRequest,
    ): MessageResponseDto

    @GET("partner/plants")
    suspend fun listPartnerPlants(): List<PartnerPlantOptionDto>

    @POST("partner/plants/proposals")
    suspend fun proposePartnerPlant(@Body request: ProposePlantRequest): PlantProposalResponse

    @GET("partner/plants/items")
    suspend fun listPartnerInventory(
        @Query("status") status: String? = null,
        @Query("plant_id") plantId: Long? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 60,
    ): PageResponse<PlantInventoryItemDto>

    @POST("partner/plants/items")
    suspend fun addPartnerPlantItems(@Body request: AddPlantItemsRequest): AddPlantItemsResponse

    @PATCH("partner/plants/items/{id}")
    suspend fun updatePartnerItemStatus(
        @Path("id") itemId: Long,
        @Body request: UpdatePlantItemStatusRequest,
    ): UpdatePlantItemStatusResponse

    @GET("partner/redemptions")
    suspend fun listPartnerRedemptions(
        @Query("status") status: String? = null,
        @Query("q") q: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): PageResponse<PartnerRedemptionItemDto>

    @GET("admin/feedbacks")
    suspend fun listAdminFeedbacks(
        @Query("status") status: String? = null,
        @Query("only_untrained") onlyUntrained: Boolean = false,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): PageResponse<ScanFeedbackDto>

    @PATCH("admin/feedbacks/{id}/review")
    suspend fun reviewAdminFeedback(@Path("id") id: Long, @Body request: ReviewFeedbackRequest): ScanFeedbackDto

    @Streaming
    @GET("admin/dataset/export")
    suspend fun exportFeedbackDataset(
        @Query("only_untrained") onlyUntrained: Boolean = true,
        @Query("limit") limit: Int = 2000,
    ): ResponseBody

    @POST("admin/dataset/mark-trained")
    suspend fun markFeedbackTrained(@Body request: MarkTrainedRequest): MarkTrainedResponse

    @GET("partner/redemptions/check")
    suspend fun checkPartnerQr(@Query("qr_token") qrToken: String): QrCheckResponse

    @POST("partner/redemptions/verify")
    suspend fun verifyPartnerRedemption(@Body request: VerifyRedemptionRequest): VerifyRedemptionResponse

    @GET("partner/staff")
    suspend fun listPartnerStaff(): List<PartnerStaffDto>

    @POST("partner/staff")
    suspend fun createPartnerStaff(@Body request: CreatePartnerStaffRequest): PartnerStaffDto

    @PATCH("partner/staff/{userId}/status")
    suspend fun updatePartnerStaffStatus(
        @Path("userId") userId: Long,
        @Body request: ToggleActiveRequest,
    ): PartnerStaffDto

    // Admin
    @GET("admin/stats")
    suspend fun getAdminStats(): AdminDashboardStatsDto

    @GET("admin/users")
    suspend fun listAdminUsers(
        @Query("role") role: String? = null,
        @Query("q") q: String? = null,
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 100,
    ): PageResponse<AdminUserItemDto>

    @PUT("admin/users/{id}")
    suspend fun adminUpdateUser(
        @Path("id") userId: Long,
        @Body request: AdminUserFullUpdateRequest,
    ): MessageResponseDto

    @GET("admin/partners")
    suspend fun listAdminPartners(): List<AdminPartnerItemDto>

    @POST("admin/partners")
    suspend fun createAdminPartner(@Body request: CreatePartnerRequest): AdminPartnerItemDto

    @PUT("admin/partners/{id}")
    suspend fun updateAdminPartner(
        @Path("id") partnerId: Long,
        @Body request: UpdatePartnerInfoRequest,
    ): MessageResponseDto

    @DELETE("admin/partners/{id}")
    suspend fun deleteAdminPartner(@Path("id") partnerId: Long): MessageResponseDto

    @GET("admin/partners/{id}/inventory")
    suspend fun getAdminPartnerInventory(@Path("id") partnerId: Long): List<PartnerPlantStockDto>

    @GET("admin/plants")
    suspend fun listAdminPlants(): List<AdminPlantItemDto>

    @POST("admin/plants")
    suspend fun createAdminPlant(@Body request: CreatePlantRequest): AdminPlantItemDto

    @PUT("admin/plants/{id}")
    suspend fun updateAdminPlant(
        @Path("id") plantId: Long,
        @Body request: UpsertPlantCatalogRequest,
    ): MessageResponseDto

    @DELETE("admin/plants/{id}")
    suspend fun deleteAdminPlant(@Path("id") plantId: Long): MessageResponseDto

    @POST("admin/plants/{id}/approve")
    suspend fun approveAdminPlant(@Path("id") plantId: Long): MessageResponseDto

    @POST("admin/plants/{id}/reject")
    suspend fun rejectAdminPlant(
        @Path("id") plantId: Long,
        @Body request: ReviewPlantRequest,
    ): MessageResponseDto

    @GET("admin/collection-points")
    suspend fun listAdminCollectionPoints(
        @Query("status") status: String? = "pending",
    ): List<AdminCollectionPointDto>

    @PATCH("admin/collection-points/{id}/review")
    suspend fun reviewAdminCollectionPoint(
        @Path("id") id: Long,
        @Body request: ReviewDecisionRequest,
    ): SuggestedCollectionPointDto

    @DELETE("admin/collection-points/{id}")
    suspend fun deleteAdminCollectionPoint(@Path("id") id: Long): MessageResponseDto

    @GET("admin/email-log")
    suspend fun getAdminEmailLog(): List<EmailLogItemDto>
}
