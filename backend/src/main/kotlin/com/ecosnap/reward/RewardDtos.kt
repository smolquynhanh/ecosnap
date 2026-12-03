package com.ecosnap.reward

import java.time.LocalDateTime
import java.time.LocalTime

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
    val opensAt: LocalTime?,
    val closesAt: LocalTime?,
    val openDays: String?,
    val distanceKm: Double?,
    val availableStock: Long,
)

data class CreateRedemptionRequest(
    val plantId: Long?,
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
    val expiresAt: LocalDateTime,
    val createdAt: LocalDateTime,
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
    val expiresAt: LocalDateTime,
    val redeemedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val plantId: Long,
    val plantCode: String,
    val plantName: String,
    val plantImageUrl: String?,
    val partnerId: Long?,
    val partnerName: String?,
    val partnerAddress: String?,
    val receiptNo: String?,
    val plantBarcode: String?,
    val issuedAt: LocalDateTime?,
)

data class RedemptionDetailDto(
    val id: Long,
    val qrToken: String,
    val pointsSpent: Int,
    val status: String,
    val expiresAt: LocalDateTime,
    val redeemedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val plantId: Long,
    val plantCode: String,
    val plantName: String,
    val plantImageUrl: String?,
    val careGuide: String?,
    val partnerId: Long?,
    val partnerName: String?,
    val partnerAddress: String?,
    val partnerPhone: String?,
    val receiptNo: String?,
    val plantBarcode: String?,
    val customerName: String?,
    val issuedAt: LocalDateTime?,
)

data class CancelRedemptionResponse(
    val id: Long,
    val status: String,
    val refundedPoints: Int,
    val totalPoints: Int,
)

data class PointTransactionDto(
    val id: Long,
    val delta: Int,
    val balanceAfter: Int,
    val reason: String,
    val refTable: String?,
    val refId: Long?,
    val note: String?,
    val createdAt: LocalDateTime,
)
