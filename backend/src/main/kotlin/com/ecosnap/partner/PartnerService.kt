package com.ecosnap.partner

import com.ecosnap.auth.AuthRepository
import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.config.AppProperties
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.reward.ReservationRebalanceService
import com.ecosnap.security.AuthenticatedUser
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom
import java.util.Random
import java.time.LocalTime
import java.time.format.DateTimeParseException

@Service
class PartnerService(
    private val partnerRepository: PartnerRepository,
    private val authRepository: AuthRepository,
    private val passwordEncoder: PasswordEncoder,
    private val properties: AppProperties,
    private val emailService: RedemptionEmailService? = null,
    private val reservationRebalanceService: ReservationRebalanceService? = null,
) {
    private val barcodeRandom: Random = SecureRandom()

    companion object {
        const val MAX_GENERATED_ITEMS = 100
        private const val MAX_GENERATE_ATTEMPTS = 5
        private const val RANDOM_PART_LENGTH = 8

        /** Bỏ 0/O, 1/I/L để staff gõ tay không nhầm khi máy quét hỏng. */
        private const val BARCODE_ALPHABET = "ABCDEFGHJKMNPQRSTUVWXYZ23456789"

        /**
         * `ES-<tối đa 5 ký tự mã loại cây>-<8 ký tự ngẫu nhiên>`, ví dụ `ES-SENDA-K7P2QX9M`.
         * Phần ngẫu nhiên (31^8 ≈ 8.5e11 khả năng) không đoán được mã của chậu khác.
         */
        fun generatePlantBarcode(plantCode: String, random: Random): String {
            val tag = plantCode.uppercase().filter { it in 'A'..'Z' || it in '0'..'9' }.take(5).ifEmpty { "PLANT" }
            val suffix = String(CharArray(RANDOM_PART_LENGTH) { BARCODE_ALPHABET[random.nextInt(BARCODE_ALPHABET.length)] })
            return "ES-$tag-$suffix"
        }
    }

    fun resolvePartnerId(requester: AuthenticatedUser, requestedPartnerId: Long?): Long =
        when (requester.role) {
            "partner" -> requester.partnerId
                ?: throw ApiException(HttpStatus.FORBIDDEN, "PARTNER_NOT_ASSIGNED", "Tài khoản chưa được gắn với địa điểm đối tác nào")
            "admin" -> requestedPartnerId ?: requester.partnerId
                ?: throw ApiException(HttpStatus.BAD_REQUEST, "PARTNER_ID_REQUIRED", "Admin cần truyền partner_id")
            else -> throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không có quyền truy cập chức năng đối tác")
        }

    fun resolveManagerPartnerId(requester: AuthenticatedUser, requestedPartnerId: Long?): Long {
        val partnerId = resolvePartnerId(requester, requestedPartnerId)
        if (requester.role == "partner" && requester.staffRole != "manager") {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "PARTNER_MANAGER_REQUIRED",
                "Chỉ quản lý trạm (manager) mới có quyền thực hiện thao tác này",
            )
        }
        return partnerId
    }

    @Transactional(readOnly = true)
    fun listActivePlants(): List<PartnerPlantOptionDto> =
        partnerRepository.listActivePlants()

    @Transactional(readOnly = true)
    fun listPlantItems(
        partnerId: Long,
        status: String?,
        plantId: Long?,
        q: String?,
        page: Int,
        limit: Int,
    ): PageResponse<PlantInventoryItemDto> {
        val cleanStatus = status?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null && cleanStatus !in setOf("available", "redeemed", "damaged")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status phải là available, redeemed hoặc damaged")
        }

        val cleanQuery = q?.trim()?.takeIf { it.isNotEmpty() }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = partnerRepository.countPlantItems(partnerId, cleanStatus, plantId, cleanQuery)
        val rows = partnerRepository.listPlantItems(partnerId, cleanStatus, plantId, cleanQuery, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    @Transactional
    fun addPlantItems(partnerId: Long, plantId: Long, barcodes: List<String>): AddPlantItemsResponse {
        val plant = partnerRepository.findActivePlant(plantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Loại cây không tồn tại")
        val partner = partnerRepository.findActivePartner(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại")

        val inserted = barcodes.map { barcode ->
            val id = try {
                partnerRepository.insertPlantItem(plantId, partnerId, barcode)
            } catch (_: DuplicateKeyException) {
                throw ApiException(HttpStatus.CONFLICT, "BARCODE_EXISTS", "Barcode \"$barcode\" đã tồn tại trong hệ thống")
            }
            AddedPlantItemDto(
                id = id,
                barcode = barcode,
                plantId = plantId,
                partnerId = partnerId,
                status = "available",
            )
        }

        return AddPlantItemsResponse(
            plantName = plant.name,
            partnerName = partner.name,
            items = inserted,
        )
    }

    /** Nhập [quantity] chậu mới, barcode do server sinh (dành cho chậu chưa có nhãn sẵn). */
    @Transactional
    fun generatePlantItems(partnerId: Long, plantId: Long, quantity: Int): AddPlantItemsResponse {
        if (quantity !in 1..MAX_GENERATED_ITEMS) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_QUANTITY",
                "Số lượng chậu phải từ 1 đến $MAX_GENERATED_ITEMS",
            )
        }
        val plant = partnerRepository.findActivePlant(plantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Loại cây không tồn tại")
        val partner = partnerRepository.findActivePartner(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại")

        val inserted = List(quantity) {
            var created: AddedPlantItemDto? = null
            for (attempt in 1..MAX_GENERATE_ATTEMPTS) {
                val barcode = generatePlantBarcode(plant.code, barcodeRandom)
                val id = partnerRepository.insertPlantItemIfAbsent(plantId, partnerId, barcode) ?: continue
                created = AddedPlantItemDto(id, barcode, plantId, partnerId, status = "available")
                break
            }
            created ?: throw ApiException(
                HttpStatus.SERVICE_UNAVAILABLE,
                "BARCODE_GENERATION_FAILED",
                "Không sinh được barcode không trùng, vui lòng thử lại",
            )
        }

        return AddPlantItemsResponse(plantName = plant.name, partnerName = partner.name, items = inserted)
    }

    @Transactional
    fun updatePlantItemStatus(partnerId: Long, itemId: Long, status: String): UpdatePlantItemStatusResponse {
        if (status !in setOf("available", "damaged")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status chỉ nhận available hoặc damaged")
        }
        val item = partnerRepository.findItemStatus(itemId, partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "ITEM_NOT_FOUND", "Không tìm thấy cây trong kho của bạn")
        if (item.status == "redeemed") {
            throw ApiException(HttpStatus.BAD_REQUEST, "ITEM_ALREADY_REDEEMED", "Cây đã được trao cho khách, không thể đổi trạng thái")
        }

        partnerRepository.updateItemStatus(itemId, status)
        if (status == "damaged") {
            // Cây hỏng có thể khiến phiếu đã giữ chỗ tại trạm không còn cây để nhận
            reservationRebalanceService?.rebalanceAfterCommit()
        }
        return UpdatePlantItemStatusResponse(id = itemId, status = status)
    }

    private fun normalizeQrToken(raw: String): String {
        val trimmed = raw.trim()
        return if (trimmed.startsWith("ECOSNAP:", ignoreCase = true)) {
            trimmed.substring("ECOSNAP:".length).trim().uppercase()
        } else {
            trimmed.uppercase()
        }
    }

    @Transactional(readOnly = true)
    fun checkQrToken(partnerId: Long, qrToken: String): QrCheckResponse {
        val normalizedToken = normalizeQrToken(qrToken)
        val rd = partnerRepository.findRedemptionByQrForCheck(normalizedToken)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "QR_NOT_FOUND", "Mã QR check-in không tồn tại")

        val effectiveStatus = if (rd.status == "pending" && rd.isExpired) "expired" else rd.status
        val wrongPartner = rd.partnerId != null && rd.partnerId != partnerId
        val noUnreservedStock = effectiveStatus == "pending" && rd.partnerId == null &&
            partnerRepository.countUnreservedStock(partnerId, rd.plantId) <= 0L
        val isValid = effectiveStatus == "pending" && !wrongPartner && !noUnreservedStock
        val reason = when {
            effectiveStatus == "redeemed" -> "Mã QR đã được sử dụng và hết hiệu lực"
            effectiveStatus == "expired" -> "Mã QR đã quá hạn ${properties.reward.qrValidDays} ngày và mất hiệu lực"
            effectiveStatus == "cancelled" -> "Phiếu đổi thưởng đã bị hủy"
            wrongPartner -> "Phiếu này chỉ áp dụng tại \"${rd.preferredPartnerName}\""
            noUnreservedStock -> "Toàn bộ \"${rd.plantName}\" tại trạm đã được giữ cho khách đặt trước, khách vui lòng tới trạm khác còn cây"
            else -> null
        }

        return QrCheckResponse(
            isValid = isValid,
            status = effectiveStatus,
            reason = reason,
            redemptionId = rd.id,
            qrToken = rd.qrToken,
            customerName = rd.customerName,
            pointsSpent = rd.pointsSpent,
            expiresAt = rd.expiresAt,
            redeemedAt = rd.redeemedAt,
            plant = QrCheckPlantSummary(rd.plantId, rd.plantCode, rd.plantName, rd.plantImageUrl),
        )
    }

    @Transactional
    fun verifyAndIssueReceipt(
        partnerId: Long,
        staffUserId: Long,
        staffName: String,
        qrToken: String,
        barcode: String,
    ): VerifyRedemptionResponse {
        // Khóa phiếu (FOR UPDATE OF r) và loại cây (FOR UPDATE) TRƯỚC khi kiểm tra trạng thái & tồn kho.
        // Ở mức cô lập READ COMMITTED của PostgreSQL, mỗi câu đọc sau khi giữ khóa sẽ thấy dữ liệu đã commit
        // mới nhất và tuần tự hóa các yêu cầu giao cây / đổi cây đồng thời cho cùng loại cây.
        val normalizedToken = normalizeQrToken(qrToken)
        val rd = partnerRepository.lockRedemptionByQr(normalizedToken)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "QR_NOT_FOUND", "Mã QR check-in không tồn tại")
        partnerRepository.lockPlant(rd.plantId)

        if (!partnerRepository.isPartnerStaff(staffUserId, partnerId)) {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "PARTNER_STAFF_REQUIRED",
                "Chỉ nhân viên bên thứ 3 thuộc cơ sở này mới có quyền xác nhận giao cây",
            )
        }

        when {
            rd.status == "redeemed" ->
                throw ApiException(HttpStatus.CONFLICT, "QR_ALREADY_USED", "Mã QR check-in đã được sử dụng và hết hiệu lực")
            rd.status == "cancelled" ->
                throw ApiException(HttpStatus.BAD_REQUEST, "QR_CANCELLED", "Phiếu đổi thưởng này đã bị hủy")
            rd.status == "expired" || (rd.status == "pending" && rd.isExpired) ->
                throw ApiException(
                    HttpStatus.BAD_REQUEST,
                    "QR_EXPIRED",
                    "Mã QR check-in đã hết hiệu lực (quá ${properties.reward.qrValidDays} ngày)",
                )
            rd.partnerId != null && rd.partnerId != partnerId ->
                throw ApiException(HttpStatus.FORBIDDEN, "WRONG_PARTNER", "Phiếu đổi thưởng này thuộc địa điểm đối tác khác")
        }

        val partner = partnerRepository.findPartnerById(partnerId)
        if (partner == null || !partner.isActive) {
            throw ApiException(HttpStatus.FORBIDDEN, "PARTNER_INACTIVE", "Địa điểm đối tác hiện không hoạt động")
        }

        val item = partnerRepository.lockPlantItemByBarcode(barcode)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "BARCODE_NOT_FOUND", "Không tìm thấy cây với barcode \"$barcode\"")

        when {
            item.partnerId != partnerId ->
                throw ApiException(HttpStatus.FORBIDDEN, "BARCODE_WRONG_PARTNER", "Barcode cây này không thuộc kho của địa điểm bạn")
            item.status == "redeemed" ->
                throw ApiException(HttpStatus.CONFLICT, "BARCODE_ALREADY_REDEEMED", "Cây \"$barcode\" đã được đổi trước đó")
            item.status != "available" ->
                throw ApiException(HttpStatus.BAD_REQUEST, "BARCODE_UNAVAILABLE", "Cây \"$barcode\" hiện không khả dụng (${item.status})")
            item.plantId != rd.plantId ->
                throw ApiException(
                    HttpStatus.BAD_REQUEST,
                    "PLANT_MISMATCH",
                    "Cây \"$barcode\" là \"${item.plantName}\", không khớp loại cây khách đổi (\"${rd.plantName}\")",
                )
        }

        // Phiếu "trạm bất kỳ" chỉ được lấy cây chưa bị giữ cho phiếu đã chọn trạm này,
        // nếu không khách đặt trước tại trạm sẽ đến nơi mà hết cây.
        if (rd.partnerId == null && partnerRepository.countUnreservedStock(partnerId, rd.plantId) <= 0L) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "STOCK_RESERVED_AT_PARTNER",
                "Toàn bộ \"${rd.plantName}\" tại trạm này đã được giữ cho khách đặt trước. Vui lòng hướng dẫn khách tới trạm khác còn cây.",
            )
        }

        // Thực thi tường minh trong cùng @Transactional (thay cho SQL Trigger cũ)
        if (partnerRepository.markPlantItemRedeemed(item.id) == 0) {
            throw ApiException(HttpStatus.CONFLICT, "BARCODE_ALREADY_REDEEMED", "Cây \"$barcode\" vừa được giao ở giao dịch khác")
        }
        if (partnerRepository.markRedemptionRedeemed(rd.id, partnerId, item.id, staffUserId) == 0) {
            throw ApiException(HttpStatus.CONFLICT, "QR_ALREADY_USED", "Phiếu QR này vừa được xử lý ở giao dịch khác")
        }

        val receiptNo = "HD-${rd.todayYmd}-%06d".format(rd.id)
        partnerRepository.insertReceipt(
            receiptNo = receiptNo,
            redemptionId = rd.id,
            userId = rd.userId,
            partnerId = partnerId,
            plantItemId = item.id,
            issuedBy = staffUserId,
            customerName = rd.customerName,
            partnerName = partner.name,
            partnerAddress = partner.address,
            plantName = rd.plantName,
            plantBarcode = item.barcode,
            pointsSpent = rd.pointsSpent,
        )

        val receipt = partnerRepository.findReceiptByRedemptionId(rd.id, staffName)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được hóa đơn vừa tạo")

        return VerifyRedemptionResponse(
            message = "Xác nhận đổi cây thành công. Mã QR check-in đã hết hiệu lực.",
            redemptionStatus = "redeemed",
            receipt = receipt,
        )
    }

    @Transactional(readOnly = true)
    fun getReceipt(receiptNo: String, requester: AuthenticatedUser): ReceiptDto {
        val lookup = partnerRepository.findReceiptByNo(receiptNo)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "RECEIPT_NOT_FOUND", "Không tìm thấy hóa đơn")

        val isOwner = lookup.userId == requester.id
        val isSamePartner = requester.role == "partner" && requester.partnerId == lookup.partnerId
        val isAdmin = requester.role == "admin"

        if (!isOwner && !isSamePartner && !isAdmin) {
            throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn không có quyền xem hóa đơn này")
        }

        return lookup.dto
    }

    @Transactional(readOnly = true)
    fun listStaff(partnerId: Long): List<PartnerStaffDto> {
        partnerRepository.findPartnerById(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại")
        return partnerRepository.listStaffByPartner(partnerId)
    }

    @Transactional
    fun createStaff(
        requester: AuthenticatedUser,
        partnerId: Long,
        request: CreatePartnerStaffRequest,
    ): PartnerStaffDto {
        val partner = partnerRepository.findActivePartner(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại")

        val targetRole = request.staffRole?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: "staff"
        if (targetRole !in setOf("manager", "staff")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STAFF_ROLE", "staff_role chỉ nhận 'manager' hoặc 'staff'")
        }
        if (requester.role != "admin" && targetRole != "staff") {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "FORBIDDEN",
                "Quản lý trạm chỉ được tạo tài khoản nhân viên (staff)",
            )
        }

        val username = request.username.trim().lowercase()
        val email = request.email.trim().lowercase()
        val fullName = request.fullName?.trim()?.takeIf { it.isNotEmpty() }
        val staffCode = request.staffCode?.trim()?.takeIf { it.isNotEmpty() }

        if (authRepository.existsByUsernameOrEmail(username, email)) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tên đăng nhập hoặc email đã tồn tại")
        }

        val passwordHash = passwordEncoder.encode(request.password)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "HASH_ERROR", "Không thể mã hóa mật khẩu")

        val userId = try {
            val id = authRepository.insertUser(username, email, passwordHash, fullName, role = "partner")
            partnerRepository.insertPartnerStaff(id, partnerId, staffCode, targetRole)
            id
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "DUPLICATE_STAFF", "Tên đăng nhập, email hoặc mã nhân viên đã tồn tại")
        }

        emailService?.sendIssuedAccountEmail(
            email = email,
            fullName = fullName,
            roleLabel = if (targetRole == "manager") "Quản lý trạm (Partner Manager)" else "Nhân viên quầy (Partner Staff)",
            username = username,
            rawPassword = request.password,
            stationName = partner.name,
        )

        return partnerRepository.findStaffInPartner(userId, partnerId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được tài khoản nhân viên vừa tạo")
    }

    @Transactional
    fun updateStaffStatus(
        requester: AuthenticatedUser,
        partnerId: Long,
        targetUserId: Long,
        isActive: Boolean,
    ): PartnerStaffDto {
        if (targetUserId == requester.id) {
            throw ApiException(HttpStatus.BAD_REQUEST, "CANNOT_MODIFY_SELF", "Không thể tự thay đổi trạng thái tài khoản của chính mình")
        }

        val target = partnerRepository.findStaffInPartner(targetUserId, partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "STAFF_NOT_FOUND", "Không tìm thấy nhân viên thuộc trạm này")

        if (requester.role != "admin" && target.staffRole == "manager") {
            throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Không thể thay đổi trạng thái của quản lý trạm khác")
        }

        partnerRepository.updateUserActiveStatus(targetUserId, isActive)
        if (!isActive) {
            authRepository.revokeAllUserSessions(targetUserId)
        }

        return partnerRepository.findStaffInPartner(targetUserId, partnerId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được nhân viên sau cập nhật")
    }

    @Transactional
    fun updatePartnerProfile(partnerId: Long, request: UpdatePartnerProfileRequest): PartnerProfileDto {
        val current = partnerRepository.findPartnerProfile(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại")

        val phone = if (request.phone != null) request.phone.trim().takeIf { it.isNotEmpty() } else current.phone
        val opensAt = if (request.opensAt != null) parseLocalTime(request.opensAt, "opens_at") else current.opensAt
        val closesAt = if (request.closesAt != null) parseLocalTime(request.closesAt, "closes_at") else current.closesAt
        val openDays = if (request.openDays != null) request.openDays.trim() else current.openDays

        partnerRepository.updatePartnerProfile(partnerId, phone, opensAt, closesAt, openDays)
        return partnerRepository.findPartnerProfile(partnerId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được thông tin trạm")
    }

    @Transactional(readOnly = true)
    fun listStationRedemptions(
        partnerId: Long,
        status: String?,
        q: String?,
        page: Int,
        limit: Int,
    ): PageResponse<PartnerRedemptionItemDto> {
        val cleanStatus = status?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null && cleanStatus !in setOf("pending", "redeemed", "expired", "cancelled")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status không hợp lệ")
        }
        val cleanQ = q?.trim()?.takeIf { it.isNotEmpty() }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = partnerRepository.countPartnerRedemptions(partnerId, cleanStatus, cleanQ)
        val rows = partnerRepository.listPartnerRedemptions(partnerId, cleanStatus, cleanQ, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    @Transactional(readOnly = true)
    fun listStationReceipts(partnerId: Long, page: Int, limit: Int): PageResponse<ReceiptDto> {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = partnerRepository.countPartnerReceipts(partnerId)
        val rows = partnerRepository.listPartnerReceipts(partnerId, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    private fun parseLocalTime(raw: String, fieldName: String): LocalTime {
        val clean = raw.trim()
        return try {
            LocalTime.parse(clean)
        } catch (_: DateTimeParseException) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME", "$fieldName phải đúng định dạng HH:mm hoặc HH:mm:ss")
        }
    }
}
