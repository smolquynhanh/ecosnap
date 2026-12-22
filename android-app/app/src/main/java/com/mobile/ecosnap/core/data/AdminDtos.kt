package com.mobile.ecosnap.core.data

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
