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

// ==================== AUTH & PROFILE DTOs ====================

data class HealthResponse(val status: String?)

data class MessageResponseDto(
    val message: String,
    val email: String? = null,
    val requiresConfirmation: Boolean? = null,
    val ok: Boolean? = null,
)

data class RegisterRequestDto(
    val email: String,
    val password: String,
    val fullName: String,
    val username: String? = null,
)

data class ConfirmEmailRequestDto(
    val email: String,
    val code: String,
)

data class EmailOtpRequestDto(
    val email: String,
    val purpose: String? = "confirm",
)

data class ResetPasswordRequestDto(
    val email: String,
    val code: String,
    val newPassword: String,
)

data class LoginRequestDto(
    val email: String? = null,
    val username: String? = null,
    val password: String,
)

data class AuthResponseDto(
    val token: String,
    val user: UserSummary,
)

data class UpdateProfileRequestDto(
    val fullName: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val currentPassword: String? = null,
    val newPassword: String? = null,
)

// ==================== ACTIVE LEARNING (Admin duyệt phản hồi AI) ====================

data class CategoryLabelRefDto(val code: String, val name: String)

data class ScanFeedbackDto(
    val id: Long,
    val scanId: Long,
    val userId: Long,
    val imageUrl: String?,
    val confidence: Double,
    val modelVersion: String?,
    val predictedCategory: CategoryLabelRefDto,
    val suggestedCategory: CategoryLabelRefDto,
    val verifiedCategory: CategoryLabelRefDto?,
    val note: String?,
    val reviewStatus: String,
    val trainedModelVersion: String?,
    val reviewedAt: String?,
    val createdAt: String,
)

data class ReviewFeedbackRequest(val status: String, val verifiedCategoryCode: String? = null)

data class MarkTrainedRequest(val feedbackIds: List<Long>, val modelVersion: String)

data class MarkTrainedResponse(val updatedCount: Int, val modelVersion: String, val skippedCount: Int = 0)

// ==================== CATALOG, SCAN, STATS & LEADERBOARD DTOs ====================

data class WasteCategoryDto(
    val id: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val disposalGuide: String?,
    val iconUrl: String?,
    val rewardPoints: Int = 10,
    val colorHex: String = "#2E7D32",
)

data class WasteItemGuideDto(
    val id: Long,
    val name: String,
    val keywords: String?,
    val note: String?,
    val category: WasteCategoryDto,
)

data class ScanCategoryRef(
    val code: String,
    val name: String,
    val colorHex: String = "#2E7D32",
)

data class ScanItemDto(
    val id: Long,
    val category: ScanCategoryRef,
    val confidence: Double,
    val modelVersion: String?,
    val imageUrl: String?,
    val pointsEarned: Int,
    val createdAt: String,
)

data class CreateScanResponse(
    val scan: ScanItemDto,
    val totalPoints: Int,
    val lifetimePoints: Int,
    val dailyLimitReached: Boolean,
    val pointsToday: Int = 0,
    val dailyPointsCap: Int = 100,
    val pointsForfeited: Int = 0,
)

data class CategoryScanStatDto(
    val categoryId: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val rewardPoints: Int = 10,
    val colorHex: String = "#2E7D32",
    val disposalGuide: String?,
    val confirmedCount: Long,
    val pointsEarned: Long,
)

data class DailyChartStatDto(
    val date: String,
    val points: Int,
    val scans: Int,
)

data class ClassChartStatDto(
    val classCode: String,
    val className: String,
    val color: String,
    val scans: Int,
    val points: Int,
)

data class ScanStatsResponse(
    val range: String = "week",
    val totalPoints: Int = 0,
    val totalScans: Int = 0,
    val totalConfirmedScans: Long = 0,
    val todayPoints: Int = 0,
    val dailyPointsCap: Int = 100,
    val categories: List<CategoryScanStatDto> = emptyList(),
    val daily: List<DailyChartStatDto> = emptyList(),
    val byClass: List<ClassChartStatDto> = emptyList(),
)

data class LeaderEntryDto(
    val rank: Int,
    val userId: Long,
    val name: String,
    val score: Int,
    val isMe: Boolean,
)

data class LeaderboardResponse(
    val period: String,
    val entries: List<LeaderEntryDto>,
    val me: LeaderEntryDto?,
)

// ==================== MAP & REWARDS DTOs ====================

data class CollectionPointDto(
    val id: Long,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val openHours: String?,
    val isOpenNow: Boolean?,
    val description: String?,
    val phone: String?,
    val distanceKm: Double?,
    val categories: List<WasteCategoryDto>,
)

data class CollectionPointsResponse(
    val collectionPoints: List<CollectionPointDto>,
)

data class SuggestCollectionPointRequest(
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val opensAt: String? = "07:00",
    val closesAt: String? = "19:00",
    val openDays: String? = "1,2,3,4,5,6,7",
    val description: String? = null,
    val phone: String? = null,
    val categoryCodes: List<String> = emptyList(),
)

data class SuggestedCollectionPointDto(
    val id: Long,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val openHours: String?,
    val description: String?,
    val phone: String?,
    val status: String,
)

data class PlantCatalogItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val description: String?,
    val careGuide: String?,
    val imageUrl: String?,
    val pointsRequired: Int,
    val availableStock: Long,
    val canRedeem: Boolean,
)

data class PlantsListResponse(
    val userTotalPoints: Int,
    val qrValidDays: Int,
    val plants: List<PlantCatalogItemDto>,
)

data class PartnerLocationDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val latitude: Double,
    val longitude: Double,
    val openDays: String?,
    val distanceKm: Double?,
    val availableStock: Long,
)

data class PlantDetailResponse(
    val id: Long,
    val code: String,
    val name: String,
    val characteristics: String,
    val benefits: String,
    val care: String,
    val imageUrl: String?,
    val pointsRequired: Int,
    val availableStock: Long,
    val userTotalPoints: Int,
    val partners: List<PartnerLocationDto>,
)

data class CreateRedemptionRequest(
    val plantId: Long,
    val partnerId: Long? = null,
)

data class RedemptionPlantSummary(
    val id: Long,
    val code: String,
    val name: String,
    val imageUrl: String?,
)

data class RedemptionPartnerSummary(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
)

data class RedemptionSummaryDto(
    val id: Long,
    val qrToken: String,
    val status: String,
    val pointsSpent: Int,
    val expiresAt: String,
    val createdAt: String,
    val plant: RedemptionPlantSummary,
    val partner: RedemptionPartnerSummary?,
)

data class CreateRedemptionResponse(
    val redemption: RedemptionSummaryDto,
    val totalPoints: Int,
)

data class RedemptionListItemDto(
    val id: Long,
    val qrToken: String,
    val pointsSpent: Int,
    val status: String,
    val expiresAt: String,
    val redeemedAt: String?,
    val createdAt: String,
    val plantId: Long,
    val plantCode: String,
    val plantName: String,
    val plantImageUrl: String?,
    val partnerId: Long?,
    val partnerName: String?,
    val partnerAddress: String?,
    val receiptNo: String?,
    val plantBarcode: String?,
    val issuedAt: String?,
)

data class RedemptionContractDto(
    val id: Long,
    val code: String,
    val userId: Long,
    val customerName: String,
    val customerEmail: String,
    val plantId: Long,
    val plantName: String,
    val plantImageUrl: String?,
    val partnerId: Long?,
    val shopName: String?,
    val shopAddress: String?,
    val pointsSpent: Int,
    val status: String,
    val createdAt: String,
    val expiresAt: String,
    val redeemedAt: String?,
    val receiptNo: String?,
    val plantBarcode: String?,
    val issuedByName: String?,
    val plantStockLeft: Long? = null,
)

data class CancelRedemptionResponse(
    val id: Long,
    val status: String,
    val refundedPoints: Int,
    val totalPoints: Int,
)

// ==================== PARTNER MANAGER & STAFF DTOs ====================

data class PartnerStationSummaryDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val staffRole: String,
    val redeemedToday: Long,
    val totalRedeemed: Long,
    val availablePlants: Long,
    val lowStock: Long,
    val pendingRedemptions: Long,
)

data class PartnerStatsDto(
    val redeemedToday: Long = 0,
    val redeemedWeek: Long = 0,
    val redeemedMonth: Long = 0,
    val totalRedeemed: Long = 0,
    val uniqueCustomers: Long = 0,
    val pendingRedemptions: Long = 0,
    val availablePlants: Long = 0,
    val damagedPlants: Long = 0,
    val daily: List<PartnerDailyStatDto> = emptyList(),
    val byPlant: List<PartnerPlantStatDto> = emptyList(),
)

data class PartnerDailyStatDto(val date: String, val redeemed: Int)

data class PartnerPlantStatDto(
    val plantId: Long,
    val name: String,
    val redeemed: Long,
    val available: Long,
    val damaged: Long,
    val pending: Long,
)

data class PartnerPlantStockSummaryDto(
    val id: Long,
    val code: String,
    val name: String,
    val imageUrl: String?,
    val pointsCost: Int,
    val stock: Long,
    val available: Long,
    val damagedCount: Long,
    val redeemedCount: Long,
    val characteristics: String,
    val benefits: String,
    val care: String,
    val active: Boolean,
    /** "pending" = cây do tiệm đề xuất, đang chờ Admin duyệt; null/"approved" = cây trong danh mục */
    val approvalStatus: String? = null,
) {
    val isPending get() = approvalStatus == "pending"
}

data class PartnerPlantOptionDto(
    val id: Long,
    val code: String,
    val name: String,
    val pointsRequired: Int,
)

data class PlantInventoryItemDto(
    val id: Long,
    val barcode: String,
    val status: String,
    val redeemedAt: String?,
    val createdAt: String,
    val plantId: Long,
    val plantCode: String,
    val plantName: String,
    val pointsRequired: Int,
)

/** Truyền [barcodes] (mã có sẵn) HOẶC [quantity] (server tự sinh mã) – không truyền cả hai. */
data class AddPlantItemsRequest(
    val plantId: Long,
    val barcodes: List<String>? = null,
    val quantity: Int? = null,
)

data class AddedPlantItemDto(
    val id: Long,
    val barcode: String,
    val status: String,
)

data class AddPlantItemsResponse(
    val plantName: String,
    val partnerName: String,
    val items: List<AddedPlantItemDto>,
)

data class UpdatePlantItemStatusRequest(val status: String)
data class UpdatePlantItemStatusResponse(val id: Long, val status: String)

data class QrCheckResponse(
    val isValid: Boolean,
    val status: String,
    val reason: String?,
    val redemptionId: Long,
    val qrToken: String,
    val customerName: String,
    val pointsSpent: Int,
    val expiresAt: String,
    val plant: RedemptionPlantSummary,
)

data class VerifyRedemptionRequest(
    val qrToken: String,
    val barcode: String,
)

data class ReceiptDto(
    val id: Long,
    val receiptNo: String,
    val redemptionId: Long,
    val customerName: String,
    val partnerName: String,
    val partnerAddress: String,
    val plantName: String,
    val plantBarcode: String,
    val pointsSpent: Int,
    val issuedAt: String,
    val issuedByName: String,
)

data class VerifyRedemptionResponse(
    val message: String,
    val redemptionStatus: String,
    val receipt: ReceiptDto,
)

data class PartnerRedemptionItemDto(
    val id: Long,
    val qrToken: String,
    val customerUsername: String,
    val customerName: String,
    val plantId: Long,
    val plantName: String,
    val pointsSpent: Int,
    val status: String,
    val createdAt: String,
    val expiresAt: String,
    val redeemedAt: String?,
    val receiptNo: String?,
    val plantBarcode: String?,
)

data class PartnerStaffDto(
    val userId: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val staffCode: String?,
    val staffRole: String,
    val isActive: Boolean,
    val createdAt: String,
)

data class CreatePartnerStaffRequest(
    val username: String,
    val email: String,
    val password: String,
    val fullName: String? = null,
    val staffCode: String? = null,
    val staffRole: String = "staff",
)

data class ToggleActiveRequest(val isActive: Boolean)

// ==================== ADMIN DTOs ====================

data class AdminDashboardStatsDto(
    val totalUsers: Long,
    val newUsersWeek: Long,
    val scansToday: Long,
    val scansWeek: Long,
    val pointsAwarded: Long,
    val redemptionsTotal: Long,
    val redemptionsRedeemed: Long,
    val pendingPoints: Long,
    val approvedPoints: Long,
    val pendingFeedbacks: Long,
    val byClass: List<ClassChartStatDto>,
    val daily: List<DailyChartStatDto>,
    val model: ModelQualityDto? = null,
)

data class ModelQualityDto(
    val activeVersion: String? = null,
    val windowDays: Int = 30,
    val scans: Long = 0,
    val corrected: Long = 0,
    val agreementRate: Double? = null,
    val byClass: List<ClassAccuracyDto> = emptyList(),
    val versions: List<ModelVersionQualityDto> = emptyList(),
    val feedbackPending: Long = 0,
    val feedbackApprovedUntrained: Long = 0,
)

data class ClassAccuracyDto(
    val classCode: String,
    val className: String,
    val color: String,
    val scans: Long,
    val corrected: Long,
    val agreementRate: Double?,
)

data class ModelVersionQualityDto(
    val version: String,
    val isActive: Boolean,
    val scans: Long,
    val corrected: Long,
    val agreementRate: Double?,
)

data class AdminUserItemDto(
    val id: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val role: String,
    val isActive: Boolean,
    val totalPoints: Int?,
    val partnerId: Long?,
    val partnerName: String?,
    val staffRole: String?,
    val createdAt: String,
)

data class AdminUserFullUpdateRequest(
    val role: String? = null,
    val isLocked: Boolean? = null,
    val points: Int? = null,
    val partnerId: Long? = null,
    val staffRole: String? = null,
)

data class AdminPartnerItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val latitude: Double,
    val longitude: Double,
    val isActive: Boolean,
    val staffCount: Long,
    val availablePlants: Long,
)

data class CreatePartnerRequest(
    val code: String,
    val name: String,
    val address: String,
    val phone: String? = null,
    val latitude: Double = 10.7769,
    val longitude: Double = 106.7009,
    val managerUsername: String? = null,
    val managerEmail: String? = null,
    val managerPassword: String? = null,
    val managerFullName: String? = null,
)

data class UpdatePartnerInfoRequest(
    val name: String? = null,
    val address: String? = null,
    val phone: String? = null,
    val isActive: Boolean? = null,
    val managerUsername: String? = null,
    val managerEmail: String? = null,
    val managerPassword: String? = null,
    val managerFullName: String? = null,
)

data class AdminPlantItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val description: String?,
    val careGuide: String?,
    val imageUrl: String?,
    val pointsRequired: Int,
    val isActive: Boolean,
    val totalAvailableStock: Long,
    val redeemerCount: Long = 0,
    val redeemedCount: Long = 0,
    /** "pending" = Quản lý tiệm đề xuất, chờ Admin duyệt */
    val approvalStatus: String? = null,
    val proposedByPartnerName: String? = null,
) {
    val isPending get() = approvalStatus == "pending"
}

data class PartnerPlantStockDto(
    val plantId: Long,
    val plantName: String,
    val available: Long,
    val redeemed: Long,
    val damaged: Long,
)

data class CreatePlantRequest(
    val code: String,
    val name: String,
    val description: String?,
    val careGuide: String?,
    val pointsRequired: Int,
)

/** Quản lý tiệm đề xuất loại cây mới (chờ Admin duyệt). */
data class ProposePlantRequest(
    val name: String,
    val pointsCost: Int,
    val characteristics: String? = null,
    val benefits: String? = null,
    val care: String? = null,
    val imageUrl: String? = null,
)

data class PlantProposalResponse(
    val ok: Boolean? = null,
    val message: String,
    val plantId: Long,
    val approvalStatus: String,
)

data class ReviewPlantRequest(val note: String? = null)

data class UpsertPlantCatalogRequest(
    val code: String? = null,
    val name: String? = null,
    val pointsCost: Int? = null,
    val characteristics: String? = null,
    val benefits: String? = null,
    val care: String? = null,
    val imageUrl: String? = null,
    val active: Boolean? = null,
)

data class AdminCollectionPointDto(
    val id: Long,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val openHours: String?,
    val description: String?,
    val phone: String?,
    val status: String,
    val suggestedByUsername: String?,
    val categories: List<WasteCategoryDto>,
)

data class ReviewDecisionRequest(
    val status: String,
    val verifiedCategoryCode: String? = null,
)

data class EmailLogItemDto(
    val id: Long,
    val email: String,
    val purpose: String,
    val code: String,
    val subject: String,
    val body: String,
    val createdAt: String,
    val expiresAt: String,
    val used: Boolean,
)

// ==================== RETROFIT INTERFACE ====================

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

    // Catalog, Scan, Stats, Leaderboard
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

    @GET("scans/stats")
    suspend fun getScanStats(@Query("range") range: String = "week"): ScanStatsResponse

    @GET("scans")
    suspend fun listScans(
        @Query("page") page: Int = 1,
        @Query("limit") limit: Int = 50,
    ): PageResponse<ScanItemDto>

    @GET("leaderboard")
    suspend fun getLeaderboard(@Query("period") period: String = "month"): LeaderboardResponse

    // Map & Rewards
    @GET("collection-points")
    suspend fun getCollectionPoints(
        @Query("lat") lat: Double? = null,
        @Query("lng") lng: Double? = null,
        @Query("category") category: String? = null,
    ): CollectionPointsResponse

    @POST("collection-points")
    suspend fun suggestCollectionPoint(@Body request: SuggestCollectionPointRequest): SuggestedCollectionPointDto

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
