package com.ecosnap.partner

import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.security.AuthenticatedUser
import jakarta.validation.Valid
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/partner")
class PartnerController(
    private val partnerService: PartnerService,
) {

    @GetMapping("/receipts")
    fun listReceipts(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) requestedPartnerId: Long?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<ReceiptDto> {
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        return partnerService.listStationReceipts(partnerId, page, limit)
    }

    @GetMapping("/receipts/{receiptNo}")
    fun getReceipt(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable receiptNo: String,
    ): ReceiptDto {
        val cleanNo = receiptNo.trim()
        if (cleanNo.isEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "RECEIPT_NO_REQUIRED", "Thiếu mã hóa đơn")
        }
        return partnerService.getReceipt(cleanNo, user)
    }

    @GetMapping("/plants")
    fun listActivePlants(
        @AuthenticationPrincipal user: AuthenticatedUser,
    ): List<PartnerPlantOptionDto> {
        partnerService.resolvePartnerId(user, null)
        return partnerService.listActivePlants()
    }

    @GetMapping("/plants/items")
    fun listPlantItems(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) requestedPartnerId: Long?,
        @RequestParam(required = false) status: String?,
        @RequestParam(name = "plant_id", required = false) plantId: Long?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<PlantInventoryItemDto> {
        if (plantId != null && plantId <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLANT_ID", "plant_id phải là số nguyên dương")
        }
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        return partnerService.listPlantItems(partnerId, status, plantId, q, page, limit)
    }

    @PostMapping("/plants/items")
    fun addPlantItems(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: AddPlantItemsRequest,
    ): ResponseEntity<AddPlantItemsResponse> {
        val partnerId = partnerService.resolveManagerPartnerId(user, request.partnerId)
        val plantId = request.plantId?.takeIf { it > 0 }
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PLANT_ID", "Thiếu hoặc sai plant_id")

        if (request.quantity != null) {
            if (request.barcode != null || request.barcodes != null) {
                throw ApiException(
                    HttpStatus.BAD_REQUEST,
                    "AMBIGUOUS_PLANT_ITEMS",
                    "Chỉ truyền quantity (tự sinh barcode) hoặc barcode/barcodes (mã có sẵn), không truyền cả hai",
                )
            }
            return ResponseEntity.status(HttpStatus.CREATED)
                .body(partnerService.generatePlantItems(partnerId, plantId, request.quantity))
        }

        val barcodes = buildList {
            request.barcodes?.forEach { it.trim().takeIf(String::isNotEmpty)?.let(::add) }
            if (request.barcodes == null) {
                request.barcode?.trim()?.takeIf(String::isNotEmpty)?.let(::add)
            }
        }.distinct()

        if (barcodes.isEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "BARCODE_REQUIRED", "Cần truyền barcode hoặc mảng barcodes")
        }
        if (barcodes.any { it.length > 100 }) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_BARCODE", "Mỗi barcode tối đa 100 ký tự")
        }

        return ResponseEntity.status(HttpStatus.CREATED)
            .body(partnerService.addPlantItems(partnerId, plantId, barcodes))
    }

    @PatchMapping("/plants/items/{id}")
    fun updatePlantItemStatus(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
        @RequestBody request: UpdatePlantItemStatusRequest,
    ): UpdatePlantItemStatusResponse {
        if (id <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID", "ID cây không hợp lệ")
        }
        // Nhân viên chỉ xem kho; chỉ Quản lý mới được đánh dấu chậu hỏng / sẵn có
        val partnerId = partnerService.resolveManagerPartnerId(user, request.partnerId)
        val status = request.status?.trim().orEmpty()
        return partnerService.updatePlantItemStatus(partnerId, id, status)
    }

    @GetMapping("/redemptions")
    fun listRedemptions(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) requestedPartnerId: Long?,
        @RequestParam(required = false) status: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<PartnerRedemptionItemDto> {
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        return partnerService.listStationRedemptions(partnerId, status, q, page, limit)
    }

    @GetMapping("/redemptions/check")
    fun checkQrToken(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) requestedPartnerId: Long?,
        @RequestParam(name = "qr_token", required = false) qrToken: String?,
    ): QrCheckResponse {
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        val cleanToken = qrToken?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "QR_TOKEN_REQUIRED", "Thiếu qr_token")
        return partnerService.checkQrToken(partnerId, cleanToken)
    }

    @PostMapping("/redemptions/verify")
    fun verifyAndIssueReceipt(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: VerifyRedemptionRequest,
    ): VerifyRedemptionResponse {
        val partnerId = partnerService.resolvePartnerId(user, request.partnerId)
        val qrToken = request.qrToken?.trim()?.takeIf { it.isNotEmpty() }
        val barcode = request.barcode?.trim()?.takeIf { it.isNotEmpty() }
        if (qrToken == null || barcode == null) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "MISSING_FIELDS",
                "Cần nhập đủ qr_token của khách và barcode của cây",
            )
        }
        return partnerService.verifyAndIssueReceipt(partnerId, user.id, user.displayName, qrToken, barcode)
    }

    @GetMapping("/staff")
    fun listStaff(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(name = "partner_id", required = false) requestedPartnerId: Long?,
    ): List<PartnerStaffDto> {
        val partnerId = partnerService.resolveManagerPartnerId(user, requestedPartnerId)
        return partnerService.listStaff(partnerId)
    }

    @PostMapping("/staff")
    fun createStaff(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: CreatePartnerStaffRequest,
    ): ResponseEntity<PartnerStaffDto> {
        val partnerId = partnerService.resolveManagerPartnerId(user, request.partnerId)
        return ResponseEntity.status(HttpStatus.CREATED)
            .body(partnerService.createStaff(user, partnerId, request))
    }

    @PatchMapping("/staff/{userId}/status")
    fun updateStaffStatus(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable userId: Long,
        @Valid @RequestBody request: UpdateStaffStatusRequest,
    ): PartnerStaffDto {
        if (userId <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID", "ID nhân viên không hợp lệ")
        }
        val partnerId = partnerService.resolveManagerPartnerId(user, request.partnerId)
        return partnerService.updateStaffStatus(user, partnerId, userId, request.isActive!!)
    }

    @PatchMapping("/profile")
    fun updateProfile(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: UpdatePartnerProfileRequest,
    ): PartnerProfileDto {
        val partnerId = partnerService.resolveManagerPartnerId(user, request.partnerId)
        return partnerService.updatePartnerProfile(partnerId, request)
    }

    // GET /partner/stats nằm ở PortalExtensionController (trả daily/byPlant mà app Android dùng).
}
