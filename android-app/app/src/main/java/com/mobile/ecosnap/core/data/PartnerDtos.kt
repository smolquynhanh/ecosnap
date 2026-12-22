package com.mobile.ecosnap.core.data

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
