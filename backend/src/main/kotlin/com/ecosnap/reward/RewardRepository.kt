package com.ecosnap.reward

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import org.springframework.transaction.annotation.Propagation
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDateTime

@Repository
class RewardRepository(
    private val jdbcClient: JdbcClient,
) {
    data class CustomerPoints(val userId: Long, val totalPoints: Int)

    data class PlantRow(
        val id: Long,
        val code: String,
        val name: String,
        val description: String?,
        val careGuide: String?,
        val imageUrl: String?,
        val pointsRequired: Int,
        val isActive: Boolean,
        val availableStock: Long,
    )

    data class PartnerSummaryRow(
        val id: Long,
        val code: String,
        val name: String,
        val address: String,
        val isActive: Boolean,
    )

    data class LockedRedemptionRow(
        val id: Long,
        val status: String,
        val pointsSpent: Int,
        val isExpired: Boolean,
    )

    data class CreatedRedemptionRow(
        val id: Long,
        val qrToken: String,
        val pointsSpent: Int,
        val status: String,
        val expiresAt: LocalDateTime,
        val createdAt: LocalDateTime,
        val totalPoints: Int,
    )

    fun findCustomerPoints(userId: Long): Int? =
        jdbcClient.sql("SELECT total_points FROM customers WHERE user_id = :userId LIMIT 1")
            .param("userId", userId)
            .query(Int::class.java)
            .optional()
            .orElse(null)

    fun lockCustomer(userId: Long): CustomerPoints? =
        jdbcClient.sql("SELECT user_id, total_points FROM customers WHERE user_id = :userId FOR UPDATE")
            .param("userId", userId)
            .query { rs, _ -> CustomerPoints(rs.getLong("user_id"), rs.getInt("total_points")) }
            .optional()
            .orElse(null)

    fun findActivePlantsWithStock(): List<PlantRow> =
        jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.description, p.care_guide, p.image_url, p.points_required, p.is_active,
                   COALESCE(SUM(CASE WHEN pi.status = 'available' AND pt.is_active = 1 THEN 1 ELSE 0 END), 0) AS available_stock
            FROM plants p
            LEFT JOIN plant_items pi ON pi.plant_id = p.id
            LEFT JOIN partners pt    ON pt.id = pi.partner_id
            WHERE p.is_active = 1
            GROUP BY p.id
            ORDER BY p.points_required ASC, p.id ASC
            """.trimIndent()
        )
            .query { rs, _ ->
                PlantRow(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    description = rs.getString("description"),
                    careGuide = rs.getString("care_guide"),
                    imageUrl = rs.getString("image_url"),
                    pointsRequired = rs.getInt("points_required"),
                    isActive = rs.getBoolean("is_active"),
                    availableStock = rs.getLong("available_stock"),
                )
            }
            .list()

    fun findPlantById(plantId: Long): PlantRow? =
        jdbcClient.sql(
            "SELECT id, code, name, description, care_guide, image_url, points_required, is_active, 0 AS available_stock FROM plants WHERE id = :id LIMIT 1"
        )
            .param("id", plantId)
            .query { rs, _ ->
                PlantRow(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    description = rs.getString("description"),
                    careGuide = rs.getString("care_guide"),
                    imageUrl = rs.getString("image_url"),
                    pointsRequired = rs.getInt("points_required"),
                    isActive = rs.getBoolean("is_active"),
                    availableStock = 0L,
                )
            }
            .optional()
            .orElse(null)

    fun findActivePartners(plantId: Long?, lat: Double?, lng: Double?, radiusKm: Double?): List<PartnerLocationDto> {
        val hasGeo = lat != null && lng != null
        val pointWkt = if (hasGeo) "POINT($lng $lat)" else null
        val selectDistance = if (hasGeo) {
            "ROUND(ST_Distance_Sphere(p.location, ST_GeomFromText(:pointSelect, 4326, 'axis-order=long-lat')) / 1000, 2) AS distance_km,"
        } else {
            "NULL AS distance_km,"
        }
        val stockFilter = buildString {
            append("pi.status = 'available'")
            if (plantId != null) append(" AND pi.plant_id = :plantId")
        }
        val whereGeo = if (hasGeo && radiusKm != null && radiusKm > 0) {
            " AND ST_Distance_Sphere(p.location, ST_GeomFromText(:pointFilter, 4326, 'axis-order=long-lat')) <= :radiusMeters"
        } else {
            ""
        }
        val having = if (plantId != null) "HAVING available_stock > 0" else ""
        val orderBy = if (hasGeo) "ORDER BY distance_km ASC" else "ORDER BY p.id ASC"

        var spec = jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.address, p.phone, p.latitude, p.longitude,
                   p.opens_at, p.closes_at, p.open_days,
                   $selectDistance
                   COUNT(CASE WHEN $stockFilter THEN 1 END) AS available_stock
            FROM partners p
            LEFT JOIN plant_items pi ON pi.partner_id = p.id
            WHERE p.is_active = 1$whereGeo
            GROUP BY p.id
            $having
            $orderBy
            """.trimIndent()
        )
        if (hasGeo && pointWkt != null) spec = spec.param("pointSelect", pointWkt)
        if (plantId != null) spec = spec.param("plantId", plantId)
        if (hasGeo && pointWkt != null && radiusKm != null && radiusKm > 0) {
            spec = spec.param("pointFilter", pointWkt).param("radiusMeters", radiusKm * 1000.0)
        }

        return spec.query { rs, _ ->
            PartnerLocationDto(
                id = rs.getLong("id"),
                code = rs.getString("code"),
                name = rs.getString("name"),
                address = rs.getString("address"),
                phone = rs.getString("phone"),
                latitude = rs.getDouble("latitude"),
                longitude = rs.getDouble("longitude"),
                opensAt = rs.getTime("opens_at")?.toLocalTime(),
                closesAt = rs.getTime("closes_at")?.toLocalTime(),
                openDays = rs.getString("open_days"),
                distanceKm = rs.getObject("distance_km")?.let { (it as Number).toDouble() },
                availableStock = rs.getLong("available_stock"),
            )
        }.list()
    }

    fun findPartnerSummaryById(partnerId: Long): PartnerSummaryRow? =
        jdbcClient.sql("SELECT id, code, name, address, is_active FROM partners WHERE id = :id LIMIT 1")
            .param("id", partnerId)
            .query { rs, _ ->
                PartnerSummaryRow(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    address = rs.getString("address"),
                    isActive = rs.getBoolean("is_active"),
                )
            }
            .optional()
            .orElse(null)

    fun countPartnerStock(partnerId: Long, plantId: Long): Long =
        jdbcClient.sql(
            "SELECT COUNT(*) FROM plant_items WHERE partner_id = :partnerId AND plant_id = :plantId AND status = 'available'"
        )
            .param("partnerId", partnerId)
            .param("plantId", plantId)
            .query(Long::class.java)
            .single()

    fun countGlobalStock(plantId: Long): Long =
        jdbcClient.sql(
            """
            SELECT COUNT(*)
            FROM plant_items pi
            JOIN partners pt ON pt.id = pi.partner_id
            WHERE pi.plant_id = :plantId AND pi.status = 'available' AND pt.is_active = 1
            """.trimIndent()
        )
            .param("plantId", plantId)
            .query(Long::class.java)
            .single()

    fun insertRedemption(
        userId: Long,
        plantId: Long,
        partnerId: Long?,
        qrToken: String,
        pointsSpent: Int,
        qrValidDays: Int,
    ): Long {
        val keyHolder = GeneratedKeyHolder()
        jdbcClient.sql(
            """
            INSERT INTO redemptions (user_id, plant_id, partner_id, qr_token, points_spent, expires_at)
            VALUES (:userId, :plantId, :partnerId, :qrToken, :pointsSpent, DATE_ADD(NOW(), INTERVAL :days DAY))
            """.trimIndent()
        )
            .param("userId", userId)
            .param("plantId", plantId)
            .param("partnerId", partnerId)
            .param("qrToken", qrToken)
            .param("pointsSpent", pointsSpent)
            .param("days", qrValidDays)
            .update(keyHolder)
        return keyHolder.key!!.toLong()
    }

    fun findCreatedRedemption(redemptionId: Long): CreatedRedemptionRow? =
        jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.points_spent, r.status, r.expires_at, r.created_at, c.total_points
            FROM redemptions r
            JOIN customers c ON c.user_id = r.user_id
            WHERE r.id = :id
            LIMIT 1
            """.trimIndent()
        )
            .param("id", redemptionId)
            .query { rs, _ ->
                CreatedRedemptionRow(
                    id = rs.getLong("id"),
                    qrToken = rs.getString("qr_token"),
                    pointsSpent = rs.getInt("points_spent"),
                    status = rs.getString("status"),
                    expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                    totalPoints = rs.getInt("total_points"),
                )
            }
            .optional()
            .orElse(null)

    fun syncExpiredForUser(userId: Long) {
        jdbcClient.sql(
            "UPDATE redemptions SET status = 'expired' WHERE user_id = :userId AND status = 'pending' AND expires_at <= NOW()"
        )
            .param("userId", userId)
            .update()
    }

    fun countRedemptions(userId: Long, status: String?): Long {
        val statusFilter = if (status != null) " AND r.status = :status" else ""
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM redemptions r WHERE r.user_id = :userId$statusFilter")
            .param("userId", userId)
        if (status != null) spec = spec.param("status", status)
        return spec.query(Long::class.java).single()
    }

    fun listRedemptions(userId: Long, status: String?, limit: Int, offset: Int): List<RedemptionListItemDto> {
        val statusFilter = if (status != null) " AND r.status = :status" else ""
        var spec = jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.points_spent, r.status, r.expires_at, r.redeemed_at, r.created_at,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.image_url AS plant_image_url,
                   pt.id AS partner_id, pt.name AS partner_name, pt.address AS partner_address,
                   rr.receipt_no, rr.plant_barcode, rr.issued_at
            FROM redemptions r
            JOIN plants pl                 ON pl.id = r.plant_id
            LEFT JOIN partners pt          ON pt.id = r.partner_id
            LEFT JOIN redemption_receipts rr ON rr.redemption_id = r.id
            WHERE r.user_id = :userId$statusFilter
            ORDER BY r.created_at DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
        if (status != null) spec = spec.param("status", status)
        return spec.query { rs, _ ->
            RedemptionListItemDto(
                id = rs.getLong("id"),
                qrToken = rs.getString("qr_token"),
                pointsSpent = rs.getInt("points_spent"),
                status = rs.getString("status"),
                expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                plantId = rs.getLong("plant_id"),
                plantCode = rs.getString("plant_code"),
                plantName = rs.getString("plant_name"),
                plantImageUrl = rs.getString("plant_image_url"),
                partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                partnerName = rs.getString("partner_name"),
                partnerAddress = rs.getString("partner_address"),
                receiptNo = rs.getString("receipt_no"),
                plantBarcode = rs.getString("plant_barcode"),
                issuedAt = rs.getTimestamp("issued_at")?.toLocalDateTime(),
            )
        }.list()
    }

    fun findRedemptionDetail(userId: Long, redemptionId: Long): RedemptionDetailDto? =
        jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.points_spent, r.status, r.expires_at, r.redeemed_at, r.created_at,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.image_url AS plant_image_url, pl.care_guide,
                   pt.id AS partner_id, pt.name AS partner_name, pt.address AS partner_address, pt.phone AS partner_phone,
                   rr.receipt_no, rr.plant_barcode, rr.customer_name, rr.issued_at
            FROM redemptions r
            JOIN plants pl                 ON pl.id = r.plant_id
            LEFT JOIN partners pt          ON pt.id = r.partner_id
            LEFT JOIN redemption_receipts rr ON rr.redemption_id = r.id
            WHERE r.id = :redemptionId AND r.user_id = :userId
            LIMIT 1
            """.trimIndent()
        )
            .param("redemptionId", redemptionId)
            .param("userId", userId)
            .query { rs, _ ->
                RedemptionDetailDto(
                    id = rs.getLong("id"),
                    qrToken = rs.getString("qr_token"),
                    pointsSpent = rs.getInt("points_spent"),
                    status = rs.getString("status"),
                    expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                    redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                    plantId = rs.getLong("plant_id"),
                    plantCode = rs.getString("plant_code"),
                    plantName = rs.getString("plant_name"),
                    plantImageUrl = rs.getString("plant_image_url"),
                    careGuide = rs.getString("care_guide"),
                    partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                    partnerName = rs.getString("partner_name"),
                    partnerAddress = rs.getString("partner_address"),
                    partnerPhone = rs.getString("partner_phone"),
                    receiptNo = rs.getString("receipt_no"),
                    plantBarcode = rs.getString("plant_barcode"),
                    customerName = rs.getString("customer_name"),
                    issuedAt = rs.getTimestamp("issued_at")?.toLocalDateTime(),
                )
            }
            .optional()
            .orElse(null)

    fun lockRedemptionForCancel(redemptionId: Long, userId: Long): LockedRedemptionRow? =
        jdbcClient.sql(
            """
            SELECT id, status, points_spent, (expires_at <= NOW()) AS is_expired
            FROM redemptions
            WHERE id = :id AND user_id = :userId
            FOR UPDATE
            """.trimIndent()
        )
            .param("id", redemptionId)
            .param("userId", userId)
            .query { rs, _ ->
                LockedRedemptionRow(
                    id = rs.getLong("id"),
                    status = rs.getString("status"),
                    pointsSpent = rs.getInt("points_spent"),
                    isExpired = rs.getBoolean("is_expired"),
                )
            }
            .optional()
            .orElse(null)

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    fun markExpiredInNewTx(redemptionId: Long) {
        jdbcClient.sql("UPDATE redemptions SET status = 'expired' WHERE id = :id AND status = 'pending'")
            .param("id", redemptionId)
            .update()
    }

    fun markCancelled(redemptionId: Long) {
        jdbcClient.sql("UPDATE redemptions SET status = 'cancelled' WHERE id = :id")
            .param("id", redemptionId)
            .update()
    }

    fun syncAllExpiredPending(): Int =
        jdbcClient.sql("UPDATE redemptions SET status = 'expired' WHERE status = 'pending' AND expires_at <= NOW()")
            .update()

    fun cleanupExpiredSessions(): Int =
        jdbcClient.sql("DELETE FROM sessions WHERE expires_at < DATE_SUB(NOW(), INTERVAL 7 DAY)")
            .update()

    fun countPointTransactions(userId: Long): Long =
        jdbcClient.sql("SELECT COUNT(*) FROM point_transactions WHERE user_id = :userId")
            .param("userId", userId)
            .query(Long::class.java)
            .single()

    fun listPointTransactions(userId: Long, limit: Int, offset: Int): List<PointTransactionDto> =
        jdbcClient.sql(
            """
            SELECT id, delta, balance_after, reason, ref_table, ref_id, note, created_at
            FROM point_transactions
            WHERE user_id = :userId
            ORDER BY created_at DESC, id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
            .query { rs, _ ->
                PointTransactionDto(
                    id = rs.getLong("id"),
                    delta = rs.getInt("delta"),
                    balanceAfter = rs.getInt("balance_after"),
                    reason = rs.getString("reason"),
                    refTable = rs.getString("ref_table"),
                    refId = rs.getObject("ref_id")?.let { (it as Number).toLong() },
                    note = rs.getString("note"),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                )
            }
            .list()
}
