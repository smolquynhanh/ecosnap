package com.ecosnap.partner

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.LocalDateTime
import java.time.LocalTime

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
    val redeemedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val plantId: Long,
    val plantCode: String,
    val plantName: String,
    val pointsRequired: Int,
)

data class AddPlantItemsRequest(
    val partnerId: Long? = null,
    val plantId: Long?,
    val barcode: String? = null,
    val barcodes: List<String>? = null,
)

data class AddedPlantItemDto(
    val id: Long,
    val barcode: String,
    val plantId: Long,
    val partnerId: Long,
    val status: String,
)

data class AddPlantItemsResponse(
    val plantName: String,
    val partnerName: String,
    val items: List<AddedPlantItemDto>,
)

data class UpdatePlantItemStatusRequest(
    val partnerId: Long? = null,
    val status: String?,
)

data class UpdatePlantItemStatusResponse(
    val id: Long,
    val status: String,
)

data class QrCheckPlantSummary(
    val id: Long,
    val code: String,
    val name: String,
    val imageUrl: String?,
)

data class QrCheckResponse(
    val isValid: Boolean,
    val status: String,
    val reason: String?,
    val redemptionId: Long,
    val qrToken: String,
    val customerName: String,
    val pointsSpent: Int,
    val expiresAt: LocalDateTime,
    val redeemedAt: LocalDateTime?,
    val plant: QrCheckPlantSummary,
)

data class VerifyRedemptionRequest(
    val partnerId: Long? = null,
    val qrToken: String?,
    val barcode: String?,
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
    val issuedAt: LocalDateTime,
    val issuedByName: String,
)

data class VerifyRedemptionResponse(
    val message: String,
    val redemptionStatus: String,
    val receipt: ReceiptDto,
)

data class PartnerStaffDto(
    val userId: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val staffCode: String?,
    val staffRole: String,
    val isActive: Boolean,
    val createdAt: LocalDateTime,
)

data class CreatePartnerStaffRequest(
    val partnerId: Long? = null,

    @field:NotBlank(message = "Tên đăng nhập không được để trống")
    @field:Pattern(
        regexp = "^[a-zA-Z0-9_]{3,50}$",
        message = "Tên đăng nhập gồm 3–50 ký tự: chữ, số hoặc dấu _",
    )
    val username: String,

    @field:NotBlank(message = "Email không được để trống")
    @field:Email(message = "Email không hợp lệ")
    @field:Size(max = 100, message = "Email tối đa 100 ký tự")
    val email: String,

    @field:NotBlank(message = "Mật khẩu không được để trống")
    @field:Size(min = 6, max = 100, message = "Mật khẩu phải từ 6 đến 100 ký tự")
    val password: String,

    @field:Size(max = 100, message = "Họ tên tối đa 100 ký tự")
    val fullName: String? = null,

    @field:Size(max = 30, message = "Mã nhân viên tối đa 30 ký tự")
    val staffCode: String? = null,

    val staffRole: String? = null,
)

data class UpdateStaffStatusRequest(
    val partnerId: Long? = null,

    @field:NotNull(message = "Thiếu trạng thái is_active")
    val isActive: Boolean? = null,
)

data class UpdatePartnerProfileRequest(
    val partnerId: Long? = null,

    @field:Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    val phone: String? = null,

    val opensAt: String? = null,
    val closesAt: String? = null,

    @field:Pattern(
        regexp = "^[1-7](,[1-7])*$",
        message = "open_days phải gồm các số 1..7 cách nhau bằng dấu phẩy (VD: 1,2,3,4,5)",
    )
    val openDays: String? = null,
)

data class PartnerProfileDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val opensAt: LocalTime?,
    val closesAt: LocalTime?,
    val openDays: String?,
    val isActive: Boolean,
)

data class PartnerStatsDto(
    val partnerId: Long,
    val partnerName: String,
    val availablePlants: Long,
    val redeemedPlants: Long,
    val damagedPlants: Long,
    val pendingRedemptions: Long,
    val completedRedemptions: Long,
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
    val expiresAt: LocalDateTime,
    val redeemedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
    val receiptNo: String?,
    val plantBarcode: String?,
)
