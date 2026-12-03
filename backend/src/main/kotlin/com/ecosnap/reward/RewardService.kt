package com.ecosnap.reward

import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.config.AppProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.security.SecureRandom

@Service
class RewardService(
    private val rewardRepository: RewardRepository,
    private val properties: AppProperties,
) {
    private val random = SecureRandom()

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

    fun listPartners(plantId: Long?, lat: Double?, lng: Double?, radiusKm: Double?): List<PartnerLocationDto> {
        if ((lat != null && !lat.isFinite()) || (lng != null && !lng.isFinite())) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Tọa độ lat/lng không hợp lệ")
        }
        return rewardRepository.findActivePartners(plantId, lat, lng, radiusKm)
    }

    @Transactional
    fun createRedemption(userId: Long, plantId: Long, partnerId: Long?): CreateRedemptionResponse {
        val customer = rewardRepository.lockCustomer(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản khách hàng mới có thể đổi cây")

        val plant = rewardRepository.findPlantById(plantId)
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

        val partnerSummary = if (partnerId != null) {
            val pt = rewardRepository.findPartnerSummaryById(partnerId)
            if (pt == null || !pt.isActive) {
                throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Địa điểm đối tác không tồn tại hoặc tạm ngưng")
            }
            if (rewardRepository.countPartnerStock(partnerId, plantId) <= 0) {
                throw ApiException(HttpStatus.BAD_REQUEST, "OUT_OF_STOCK", "\"${pt.name}\" hiện đã hết \"${plant.name}\"")
            }
            RedemptionPartnerSummary(pt.id, pt.code, pt.name, pt.address)
        } else {
            if (rewardRepository.countGlobalStock(plantId) <= 0) {
                throw ApiException(HttpStatus.BAD_REQUEST, "OUT_OF_STOCK", "Hiện không còn \"${plant.name}\" tại các điểm đối tác")
            }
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

        val created = rewardRepository.findCreatedRedemption(redemptionId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được phiếu đổi vừa tạo")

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
            totalPoints = created.totalPoints,
        )
    }

    @Transactional
    fun listRedemptions(userId: Long, status: String?, page: Int, limit: Int): PageResponse<RedemptionListItemDto> {
        val cleanStatus = status?.trim()?.takeIf { it.isNotEmpty() }
        if (cleanStatus != null && cleanStatus !in setOf("pending", "redeemed", "expired", "cancelled")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_STATUS", "status không hợp lệ")
        }

        rewardRepository.syncExpiredForUser(userId)

        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 50)
        val offset = (safePage - 1) * safeLimit

        val total = rewardRepository.countRedemptions(userId, cleanStatus)
        val rows = rewardRepository.listRedemptions(userId, cleanStatus, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    @Transactional
    fun getRedemptionDetail(userId: Long, redemptionId: Long): RedemptionDetailDto {
        rewardRepository.syncExpiredForUser(userId)
        return rewardRepository.findRedemptionDetail(userId, redemptionId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "REDEMPTION_NOT_FOUND", "Không tìm thấy phiếu đổi thưởng")
    }

    @Transactional
    fun cancelRedemption(userId: Long, redemptionId: Long): CancelRedemptionResponse {
        val rd = rewardRepository.lockRedemptionForCancel(redemptionId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "REDEMPTION_NOT_FOUND", "Không tìm thấy phiếu đổi thưởng")

        if (rd.status == "expired" || (rd.status == "pending" && rd.isExpired)) {
            if (rd.status == "pending") {
                rewardRepository.markExpiredInNewTx(rd.id)
            }
            throw ApiException(HttpStatus.BAD_REQUEST, "QR_EXPIRED", "Mã QR đã quá hạn 28 ngày, không thể hủy")
        }

        if (rd.status != "pending") {
            throw ApiException(HttpStatus.BAD_REQUEST, "CANNOT_CANCEL", "Chỉ có thể hủy phiếu đổi đang chờ check-in")
        }

        rewardRepository.markCancelled(rd.id)
        val updatedPoints = rewardRepository.findCustomerPoints(userId) ?: 0
        return CancelRedemptionResponse(
            id = rd.id,
            status = "cancelled",
            refundedPoints = rd.pointsSpent,
            totalPoints = updatedPoints,
        )
    }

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

    private fun generateQrToken(): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return "ECO-" + bytes.joinToString("") { "%02X".format(it) }
    }
}
