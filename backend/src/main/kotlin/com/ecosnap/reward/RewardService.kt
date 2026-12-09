package com.ecosnap.reward

import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.config.AppProperties
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.mail.RedemptionEmailService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom

@Service
class RewardService(
    private val rewardRepository: RewardRepository,
    private val pointLedgerService: PointLedgerService,
    private val properties: AppProperties,
    private val redemptionEmailService: RedemptionEmailService? = null,
) {
    private val random = SecureRandom()
    private val qrAlphabet = "23456789ABCDEFGHJKLMNPQRSTUVWXYZ"

    @Transactional(readOnly = true)
    fun listPlants(userId: Long): PlantsListResponse {
        val totalPoints = rewardRepository.findCustomerPoints(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản khách hàng mới có thể đổi cây")

        val plants = rewardRepository.findActivePlantsWithStock().map { row ->
            PlantCatalogItemDto(
                id = row.id,
                code = row.code,
                name = row.name,
                description = row.description,
                careGuide = row.careGuide,
                imageUrl = row.imageUrl,
                pointsRequired = row.pointsRequired,
                availableStock = row.availableStock,
                canRedeem = totalPoints >= row.pointsRequired && row.availableStock > 0,
            )
        }

        return PlantsListResponse(
            userTotalPoints = totalPoints,
            qrValidDays = properties.reward.qrValidDays,
            plants = plants,
        )
    }

    @Transactional(readOnly = true)
    fun listPartners(plantId: Long?, lat: Double?, lng: Double?, radiusKm: Double?): List<PartnerLocationDto> {
        if ((lat == null) != (lng == null)) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Cần truyền đầy đủ cả lat và lng")
        }
        if (lat != null && lng != null) {
            if (!lat.isFinite() || !lng.isFinite() || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
                throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Tọa độ lat/lng không hợp lệ")
            }
        }
        if (radiusKm != null && (!radiusKm.isFinite() || radiusKm <= 0.0)) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_RADIUS", "radius_km phải là số dương")
        }
        return rewardRepository.findActivePartners(plantId, lat, lng, radiusKm)
    }

    @Transactional
    fun createRedemption(userId: Long, plantId: Long, partnerId: Long?): CreateRedemptionResponse {
        // Thứ tự khóa cố định: customers -> plants để tránh deadlock giữa nhiều khách đổi cùng loại cây
        val customer = pointLedgerService.lockBalanceOrThrow(
            userId = userId,
            forbiddenMessage = "Chỉ tài khoản khách hàng mới có thể đổi cây",
        )

        val plant = rewardRepository.lockPlantById(plantId)
        if (plant == null || !plant.isActive) {
            throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Loại cây không tồn tại hoặc đã ngừng đổi")
        }

        if (customer.totalPoints < plant.pointsRequired) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INSUFFICIENT_POINTS",
                "Bạn cần ${plant.pointsRequired} điểm để đổi \"${plant.name}\" (hiện có ${customer.totalPoints} điểm)",
            )
        }

        val globalStock = rewardRepository.countEffectiveGlobalStock(plantId)
        if (globalStock <= 0L) {
            throw ApiException(HttpStatus.BAD_REQUEST, "OUT_OF_STOCK", "Hiện không còn suất \"${plant.name}\" khả dụng tại các điểm đối tác")
        }

        val partnerSummary = if (partnerId != null) {
            val pt = rewardRepository.findPartnerSummaryById(partnerId)
            if (pt == null || !pt.isActive) {
                throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại hoặc tạm ngưng")
            }
            if (rewardRepository.countEffectivePartnerStock(partnerId, plantId) <= 0L) {
                throw ApiException(HttpStatus.BAD_REQUEST, "OUT_OF_STOCK", "\"${pt.name}\" hiện đã hết suất \"${plant.name}\"")
            }
            RedemptionPartnerSummary(pt.id, pt.code, pt.name, pt.address)
        } else {
            null
        }

        val qrToken = generateQrToken()
        val redemptionId = rewardRepository.insertRedemption(
            userId = userId,
            plantId = plantId,
            partnerId = partnerId,
            qrToken = qrToken,
            pointsSpent = plant.pointsRequired,
            qrValidDays = properties.reward.qrValidDays,
        )

        val updatedBalance = pointLedgerService.apply(
            userId = userId,
            delta = -plant.pointsRequired,
            reason = "plant_redemption",
            refTable = "redemptions",
            refId = redemptionId,
            note = "Đổi cây: ${plant.name}",
            affectLifetime = false,
        )

        val created = rewardRepository.findCreatedRedemption(redemptionId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được phiếu đổi vừa tạo")

        rewardRepository.findCustomerContact(userId)?.let { contact ->
            redemptionEmailService?.sendRedemptionConfirmation(
                recipientEmail = contact.email,
                customerName = contact.displayName,
                qrToken = created.qrToken,
                plantName = plant.name,
                partnerName = partnerSummary?.name,
                partnerAddress = partnerSummary?.address,
                pointsSpent = created.pointsSpent,
                expiresAt = created.expiresAt,
            )
        }

        return CreateRedemptionResponse(
            redemption = RedemptionSummaryDto(
                id = created.id,
                qrToken = created.qrToken,
                status = created.status,
                pointsSpent = created.pointsSpent,
                expiresAt = created.expiresAt,
                createdAt = created.createdAt,
                plant = RedemptionPlantSummary(plant.id, plant.code, plant.name, plant.imageUrl),
                partner = partnerSummary,
            ),
            totalPoints = updatedBalance.totalPoints,
        )
    }

    @Transactional(readOnly = true)
    fun listRedemptions(userId: Long, status: String?, page: Int, limit: Int): PageResponse<RedemptionListItemDto> {
        rewardRepository.findCustomerPoints(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản khách hàng mới có danh sách phiếu đổi")

        val cleanStatus = status?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null && cleanStatus !in setOf("pending", "redeemed", "expired", "cancelled")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status không hợp lệ")
        }

        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val offset = (safePage - 1) * safeLimit

        val total = rewardRepository.countRedemptions(userId, cleanStatus)
        val rows = rewardRepository.listRedemptions(userId, cleanStatus, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    @Transactional(readOnly = true)
    fun getRedemptionDetail(userId: Long, redemptionId: Long): RedemptionDetailDto {
        rewardRepository.findCustomerPoints(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản khách hàng mới có thể xem phiếu đổi")

        return rewardRepository.findRedemptionDetail(userId, redemptionId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "REDEMPTION_NOT_FOUND", "Không tìm thấy phiếu đổi thưởng")
    }

    @Transactional
    fun cancelRedemption(userId: Long, redemptionId: Long): CancelRedemptionResponse {
        pointLedgerService.lockBalanceOrThrow(
            userId = userId,
            forbiddenMessage = "Chỉ tài khoản khách hàng mới có thể hủy phiếu đổi",
        )

        val rd = rewardRepository.lockRedemptionForCancel(redemptionId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "REDEMPTION_NOT_FOUND", "Không tìm thấy phiếu đổi thưởng")

        // Quá hạn 30 ngày: mất mã và mất điểm (không mở REQUIRES_NEW để tránh self-deadlock)
        if (rd.status == "expired" || (rd.status == "pending" && rd.isExpired)) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "QR_EXPIRED",
                "Mã QR đã quá hạn ${properties.reward.qrValidDays} ngày, mã đã mất hiệu lực và không được hoàn điểm",
            )
        }

        if (rd.status != "pending") {
            throw ApiException(HttpStatus.BAD_REQUEST, "CANNOT_CANCEL", "Chỉ có thể hủy phiếu đổi đang chờ check-in")
        }

        val updated = rewardRepository.markCancelled(rd.id)
        if (updated == 0) {
            throw ApiException(HttpStatus.CONFLICT, "CANNOT_CANCEL", "Trạng thái phiếu đổi đã thay đổi")
        }

        val updatedBalance = pointLedgerService.apply(
            userId = userId,
            delta = rd.pointsSpent,
            reason = "redemption_refund",
            refTable = "redemptions",
            refId = rd.id,
            note = "Hoàn điểm hủy phiếu đổi: ${rd.plantName}",
            affectLifetime = false,
        )

        return CancelRedemptionResponse(
            id = rd.id,
            status = "cancelled",
            refundedPoints = rd.pointsSpent,
            totalPoints = updatedBalance.totalPoints,
        )
    }

    @Transactional(readOnly = true)
    fun listPointHistory(userId: Long, page: Int, limit: Int): PageResponse<PointTransactionDto> {
        rewardRepository.findCustomerPoints(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản khách hàng mới có lịch sử điểm")

        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = rewardRepository.countPointTransactions(userId)
        val rows = rewardRepository.listPointTransactions(userId, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    /**
     * Sinh mã chữ-số dễ nhập tay `ECO-XXXX-XXXX` (bỏ 0/O/1/I tránh nhầm lẫn khi đối tác gõ phím).
     */
    private fun generateQrToken(): String {
        val part1 = (1..4).map { qrAlphabet[random.nextInt(qrAlphabet.length)] }.joinToString("")
        val part2 = (1..4).map { qrAlphabet[random.nextInt(qrAlphabet.length)] }.joinToString("")
        return "ECO-$part1-$part2"
    }
}
