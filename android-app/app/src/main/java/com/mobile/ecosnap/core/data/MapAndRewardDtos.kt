package com.mobile.ecosnap.core.data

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
