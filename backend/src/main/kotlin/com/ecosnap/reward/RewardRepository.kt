package com.ecosnap.reward

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.time.LocalDateTime

@Repository
class RewardRepository(
    private val jdbcClient: JdbcClient,
) {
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
        val plantName: String,
    )

    data class CreatedRedemptionRow(
        val id: Long,
        val qrToken: String,
        val pointsSpent: Int,
        val status: String,
        val expiresAt: LocalDateTime,
        val createdAt: LocalDateTime,
    )

    data class CustomerContact(
        val email: String,
        val displayName: String,
    )

    fun findCustomerPoints(userId: Long): Int? =
        jdbcClient.sql("SELECT total_points FROM customers WHERE user_id = :userId LIMIT 1")
            .param("userId", userId)
            .query(Int::class.java)
            .optional()
            .orElse(null)

    fun findCustomerContact(userId: Long): CustomerContact? =
        jdbcClient.sql(
            """
            SELECT email, COALESCE(full_name, username) AS display_name
            FROM users
            WHERE id = :userId AND deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("userId", userId)
            .query { rs, _ ->
                CustomerContact(
                    email = rs.getString("email"),
                    displayName = rs.getString("display_name"),
                )
            }
            .optional()
            .orElse(null)

    fun findActivePlantsWithStock(): List<PlantRow> =
        jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.description, p.care_guide, p.image_url, p.points_required, p.is_active,
                   GREATEST(
                     0,
                     COALESCE(stock.available_cnt, 0) - COALESCE(reserved.pending_cnt, 0)
                   ) AS available_stock
            FROM plants p
            LEFT JOIN (
              SELECT pi.plant_id, COUNT(*) AS available_cnt
              FROM plant_items pi
              JOIN partners pt ON pt.id = pi.partner_id
              WHERE pi.status = 'available' AND pt.is_active = TRUE
              GROUP BY pi.plant_id
            ) stock ON stock.plant_id = p.id
            LEFT JOIN (
              SELECT r.plant_id, COUNT(*) AS pending_cnt
              FROM redemptions r
              WHERE r.status = 'pending' AND r.expires_at > NOW()
              GROUP BY r.plant_id
            ) reserved ON reserved.plant_id = p.id
            WHERE p.is_active = TRUE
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

    fun lockPlantById(plantId: Long): PlantRow? =
        jdbcClient.sql(
            """
            SELECT id, code, name, description, care_guide, image_url, points_required, is_active
            FROM plants
            WHERE id = :id
            FOR UPDATE
            """.trimIndent()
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
        val selectDistance = if (hasGeo) {
            "ROUND((earth_distance(ll_to_earth(p.latitude, p.longitude), ll_to_earth(:latSelect, :lngSelect)) / 1000.0)::numeric, 2)::double precision AS distance_km,"
        } else {
            "NULL::double precision AS distance_km,"
        }
        val plantItemFilter = if (plantId != null) " AND pi.plant_id = :plantIdItem" else ""
        val redemptionFilter = if (plantId != null) " AND r.plant_id = :plantIdRd" else ""
        val whereGeo = if (hasGeo && radiusKm != null && radiusKm > 0) {
            """
             AND earth_box(ll_to_earth(:latFilter, :lngFilter), :radiusMeters) @> ll_to_earth(p.latitude, p.longitude)
             AND earth_distance(ll_to_earth(p.latitude, p.longitude), ll_to_earth(:latFilter, :lngFilter)) <= :radiusMeters
            """.trimIndent()
        } else {
            ""
        }
        val whereStock = if (plantId != null) {
            " AND GREATEST(0, COALESCE(stock.available_cnt, 0) - COALESCE(reserved.pending_cnt, 0)) > 0"
        } else {
            ""
        }
        val orderBy = if (hasGeo) "ORDER BY distance_km ASC, p.id ASC" else "ORDER BY p.id ASC"

        var spec = jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.address, p.phone, p.latitude, p.longitude,
                   p.opens_at, p.closes_at, p.open_days,
                   $selectDistance
                   GREATEST(
                     0,
                     COALESCE(stock.available_cnt, 0) - COALESCE(reserved.pending_cnt, 0)
                   ) AS available_stock
            FROM partners p
            LEFT JOIN (
              SELECT pi.partner_id, COUNT(*) AS available_cnt
              FROM plant_items pi
              WHERE pi.status = 'available'$plantItemFilter
              GROUP BY pi.partner_id
            ) stock ON stock.partner_id = p.id
            LEFT JOIN (
              SELECT r.partner_id, COUNT(*) AS pending_cnt
              FROM redemptions r
              WHERE r.partner_id IS NOT NULL AND r.status = 'pending' AND r.expires_at > NOW()$redemptionFilter
              GROUP BY r.partner_id
            ) reserved ON reserved.partner_id = p.id
            WHERE p.is_active = TRUE$whereGeo$whereStock
            $orderBy
            LIMIT 100
            """.trimIndent()
        )
        if (hasGeo) spec = spec.param("latSelect", lat).param("lngSelect", lng)
        if (plantId != null) {
            spec = spec.param("plantIdItem", plantId).param("plantIdRd", plantId)
        }
        if (hasGeo && radiusKm != null && radiusKm > 0) {
            spec = spec
                .param("latFilter", lat)
                .param("lngFilter", lng)
                .param("radiusMeters", radiusKm * 1000.0)
        }

        val rows = spec.query { rs, _ ->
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

        if (plantId == null || rows.isEmpty()) return rows
        val globalCap = countEffectiveGlobalStock(plantId)
        if (globalCap <= 0L) return emptyList()
        return rows.map { it.copy(availableStock = minOf(it.availableStock, globalCap)) }
            .filter { it.availableStock > 0L }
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

    fun countEffectivePartnerStock(partnerId: Long, plantId: Long): Long =
        jdbcClient.sql(
            """
            SELECT GREATEST(
              0,
              (SELECT COUNT(*) FROM plant_items
               WHERE partner_id = :partnerId AND plant_id = :plantId AND status = 'available')
              -
              (SELECT COUNT(*) FROM redemptions
               WHERE partner_id = :partnerId AND plant_id = :plantId AND status = 'pending' AND expires_at > NOW())
            )
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("plantId", plantId)
            .query(Long::class.java)
            .single()

    fun countEffectiveGlobalStock(plantId: Long): Long =
        jdbcClient.sql(
            """
            SELECT GREATEST(
              0,
              (SELECT COUNT(*)
               FROM plant_items pi
               JOIN partners pt ON pt.id = pi.partner_id
               WHERE pi.plant_id = :plantId AND pi.status = 'available' AND pt.is_active = TRUE)
              -
              (SELECT COUNT(*)
               FROM redemptions r
               WHERE r.plant_id = :plantId AND r.status = 'pending' AND r.expires_at > NOW())
            )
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
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO redemptions (user_id, plant_id, partner_id, qr_token, points_spent, expires_at)
            VALUES (:userId, :plantId, :partnerId, :qrToken, :pointsSpent, NOW() + MAKE_INTERVAL(days => :days))
            RETURNING id
            """.trimIndent()
        )
            .param("userId", userId)
            .param("plantId", plantId)
            .param("partnerId", partnerId)
            .param("qrToken", qrToken)
            .param("pointsSpent", pointsSpent)
            .param("days", qrValidDays)
            .query(Long::class.java)
            .single()

    fun findCreatedRedemption(redemptionId: Long): CreatedRedemptionRow? =
        jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.points_spent, r.status, r.expires_at, r.created_at
            FROM redemptions r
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
                )
            }
            .optional()
            .orElse(null)

    fun countRedemptions(userId: Long, status: String?): Long {
        val statusFilter = buildEffectiveStatusFilter(status)
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM redemptions r WHERE r.user_id = :userId$statusFilter")
            .param("userId", userId)
        if (status != null && status !in setOf("pending", "expired")) {
            spec = spec.param("status", status)
        }
        return spec.query(Long::class.java).single()
    }

    fun listRedemptions(userId: Long, status: String?, limit: Int, offset: Int): List<RedemptionListItemDto> {
        val statusFilter = buildEffectiveStatusFilter(status)
        var spec = jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.points_spent,
                   CASE WHEN r.status = 'pending' AND r.expires_at <= NOW() THEN 'expired' ELSE r.status END AS effective_status,
                   r.expires_at, r.redeemed_at, r.created_at,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.image_url AS plant_image_url,
                   pt.id AS partner_id, pt.name AS partner_name, pt.address AS partner_address,
                   rr.receipt_no, rr.plant_barcode, rr.issued_at
            FROM redemptions r
            JOIN plants pl                   ON pl.id = r.plant_id
            LEFT JOIN partners pt            ON pt.id = r.partner_id
            LEFT JOIN redemption_receipts rr ON rr.redemption_id = r.id
            WHERE r.user_id = :userId$statusFilter
            ORDER BY r.created_at DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
        if (status != null && status !in setOf("pending", "expired")) {
            spec = spec.param("status", status)
        }
        return spec.query { rs, _ ->
            RedemptionListItemDto(
                id = rs.getLong("id"),
                qrToken = rs.getString("qr_token"),
                pointsSpent = rs.getInt("points_spent"),
                status = rs.getString("effective_status"),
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
            SELECT r.id, r.qr_token, r.points_spent,
                   CASE WHEN r.status = 'pending' AND r.expires_at <= NOW() THEN 'expired' ELSE r.status END AS effective_status,
                   r.expires_at, r.redeemed_at, r.created_at,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.image_url AS plant_image_url, pl.care_guide,
                   pt.id AS partner_id, pt.name AS partner_name, pt.address AS partner_address, pt.phone AS partner_phone,
                   rr.receipt_no, rr.plant_barcode, rr.customer_name, rr.issued_at
            FROM redemptions r
            JOIN plants pl                   ON pl.id = r.plant_id
            LEFT JOIN partners pt            ON pt.id = r.partner_id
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
                    status = rs.getString("effective_status"),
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
            SELECT r.id, r.status, r.points_spent, (r.expires_at <= NOW()) AS is_expired, pl.name AS plant_name
            FROM redemptions r
            JOIN plants pl ON pl.id = r.plant_id
            WHERE r.id = :id AND r.user_id = :userId
            FOR UPDATE OF r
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
                    plantName = rs.getString("plant_name"),
                )
            }
            .optional()
            .orElse(null)

    fun markCancelled(redemptionId: Long): Int {
        val updated = jdbcClient.sql(
            "UPDATE redemptions SET status = 'cancelled' WHERE id = :id AND status = 'pending' AND expires_at > NOW()"
        )
            .param("id", redemptionId)
            .update()

        if (updated > 0) {
            jdbcClient.sql(
                """
                UPDATE email_codes ec
                SET used = TRUE,
                    code = 'CANCELLED',
                    subject = REPLACE(ec.subject, r.qr_token, 'ECO-****-****'),
                    body = REPLACE(ec.body, r.qr_token, 'ECO-****-****')
                FROM redemptions r
                WHERE r.id = :id AND ec.purpose = 'redemption' AND ec.code = r.qr_token AND ec.used = FALSE
                """.trimIndent()
            ).param("id", redemptionId).update()
        }
        return updated
    }

    fun syncAllExpiredPending(): Int {
        val updated = jdbcClient.sql(
            "UPDATE redemptions SET status = 'expired' WHERE status = 'pending' AND expires_at <= NOW()"
        ).update()

        jdbcClient.sql(
            """
            UPDATE email_codes ec
            SET used = TRUE,
                code = 'EXPIRED',
                subject = REPLACE(ec.subject, r.qr_token, 'ECO-****-****'),
                body = REPLACE(ec.body, r.qr_token, 'ECO-****-****')
            FROM redemptions r
            WHERE ec.code = r.qr_token AND ec.purpose = 'redemption' AND ec.used = FALSE AND r.expires_at <= NOW()
            """.trimIndent()
        ).update()
        return updated
    }

    // ==================== Cân bằng giữ chỗ (ReservationRebalanceService) ====================

    data class AffectedRedemptionRow(
        val id: Long,
        val userId: Long,
        val pointsSpent: Int,
        val plantName: String,
    )

    data class StationExcessRow(val partnerId: Long, val plantId: Long, val excess: Int)

    data class AnyStationOverflowRow(val plantId: Long, val overflow: Int)

    /** Khóa toàn bộ dòng plants theo thứ tự id: cùng khóa mà createRedemption / verify dùng để tuần tự hóa tồn kho. */
    fun lockAllPlants() {
        jdbcClient.sql("SELECT id FROM plants ORDER BY id FOR UPDATE").query(Long::class.java).list()
    }

    /** Phiếu còn hạn đang gắn cứng vào trạm đã tạm ngưng. */
    fun findPendingAtInactivePartners(): List<AffectedRedemptionRow> =
        jdbcClient.sql(
            """
            SELECT r.id, r.user_id, r.points_spent, pl.name AS plant_name
            FROM redemptions r
            JOIN partners pt ON pt.id = r.partner_id
            JOIN plants pl   ON pl.id = r.plant_id
            WHERE r.status = 'pending' AND r.expires_at > NOW() AND pt.is_active = FALSE
            ORDER BY r.id ASC
            """.trimIndent()
        ).query { rs, _ -> mapAffected(rs) }.list()

    /** Cặp (trạm đang hoạt động, loại cây) có số phiếu giữ chỗ vượt số cây 'available' tại trạm. */
    fun findStationExcessReservations(): List<StationExcessRow> =
        jdbcClient.sql(
            """
            SELECT fx.partner_id, fx.plant_id, fx.cnt - COALESCE(st.cnt, 0) AS excess
            FROM (
              SELECT partner_id, plant_id, COUNT(*) AS cnt
              FROM redemptions
              WHERE status = 'pending' AND expires_at > NOW() AND partner_id IS NOT NULL
              GROUP BY partner_id, plant_id
            ) fx
            JOIN partners pt ON pt.id = fx.partner_id AND pt.is_active = TRUE
            LEFT JOIN (
              SELECT partner_id, plant_id, COUNT(*) AS cnt
              FROM plant_items
              WHERE status = 'available'
              GROUP BY partner_id, plant_id
            ) st ON st.partner_id = fx.partner_id AND st.plant_id = fx.plant_id
            WHERE fx.cnt > COALESCE(st.cnt, 0)
            """.trimIndent()
        ).query { rs, _ ->
            StationExcessRow(rs.getLong("partner_id"), rs.getLong("plant_id"), rs.getInt("excess"))
        }.list()

    fun findNewestPendingAtPartner(partnerId: Long, plantId: Long, limit: Int): List<AffectedRedemptionRow> =
        jdbcClient.sql(
            """
            SELECT r.id, r.user_id, r.points_spent, pl.name AS plant_name
            FROM redemptions r
            JOIN plants pl ON pl.id = r.plant_id
            WHERE r.partner_id = :partnerId AND r.plant_id = :plantId
              AND r.status = 'pending' AND r.expires_at > NOW()
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT :limit
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("plantId", plantId)
            .param("limit", limit)
            .query { rs, _ -> mapAffected(rs) }
            .list()

    /** Bỏ gắn trạm: phiếu trở thành "đổi tại trạm bất kỳ còn cây". */
    fun releasePartnerReservations(redemptionIds: List<Long>): Int {
        if (redemptionIds.isEmpty()) return 0
        return jdbcClient.sql(
            "UPDATE redemptions SET partner_id = NULL WHERE id IN (:ids) AND status = 'pending' AND expires_at > NOW()"
        ).param("ids", redemptionIds).update()
    }

    /**
     * Loại cây có số phiếu "trạm bất kỳ" vượt phần cây dư ở các trạm đang hoạt động
     * (dư của trạm = cây 'available' trừ phiếu gắn cứng trạm đó, không âm).
     */
    fun findAnyStationOverflow(): List<AnyStationOverflowRow> =
        jdbcClient.sql(
            """
            SELECT a.plant_id, a.cnt - COALESCE(sl.slack, 0) AS overflow
            FROM (
              SELECT plant_id, COUNT(*) AS cnt
              FROM redemptions
              WHERE status = 'pending' AND expires_at > NOW() AND partner_id IS NULL
              GROUP BY plant_id
            ) a
            LEFT JOIN (
              SELECT st.plant_id, SUM(GREATEST(0, st.avail - COALESCE(fx.cnt, 0))) AS slack
              FROM (
                SELECT pi.partner_id, pi.plant_id, COUNT(*) AS avail
                FROM plant_items pi
                JOIN partners pt ON pt.id = pi.partner_id AND pt.is_active = TRUE
                WHERE pi.status = 'available'
                GROUP BY pi.partner_id, pi.plant_id
              ) st
              LEFT JOIN (
                SELECT partner_id, plant_id, COUNT(*) AS cnt
                FROM redemptions
                WHERE status = 'pending' AND expires_at > NOW() AND partner_id IS NOT NULL
                GROUP BY partner_id, plant_id
              ) fx ON fx.partner_id = st.partner_id AND fx.plant_id = st.plant_id
              GROUP BY st.plant_id
            ) sl ON sl.plant_id = a.plant_id
            WHERE a.cnt > COALESCE(sl.slack, 0)
            """.trimIndent()
        ).query { rs, _ ->
            AnyStationOverflowRow(rs.getLong("plant_id"), rs.getInt("overflow"))
        }.list()

    fun findNewestAnyStationPending(plantId: Long, limit: Int): List<AffectedRedemptionRow> =
        jdbcClient.sql(
            """
            SELECT r.id, r.user_id, r.points_spent, pl.name AS plant_name
            FROM redemptions r
            JOIN plants pl ON pl.id = r.plant_id
            WHERE r.plant_id = :plantId AND r.partner_id IS NULL
              AND r.status = 'pending' AND r.expires_at > NOW()
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT :limit
            """.trimIndent()
        )
            .param("plantId", plantId)
            .param("limit", limit)
            .query { rs, _ -> mapAffected(rs) }
            .list()

    private fun mapAffected(rs: java.sql.ResultSet) = AffectedRedemptionRow(
        id = rs.getLong("id"),
        userId = rs.getLong("user_id"),
        pointsSpent = rs.getInt("points_spent"),
        plantName = rs.getString("plant_name"),
    )

    fun cleanupExpiredSessions(): Int =
        jdbcClient.sql("DELETE FROM sessions WHERE expires_at < NOW() - INTERVAL '7 days'")
            .update()

    fun cleanupExpiredEmailCodes(): Int =
        jdbcClient.sql(
            """
            DELETE FROM email_codes
            WHERE expires_at < NOW() - INTERVAL '1 day'
               OR (used = TRUE AND created_at < NOW() - INTERVAL '1 day')
            """.trimIndent()
        ).update()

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

    private fun buildEffectiveStatusFilter(status: String?): String = when (status) {
        null -> ""
        "pending" -> " AND (r.status = 'pending' AND r.expires_at > NOW())"
        "expired" -> " AND (r.status = 'expired' OR (r.status = 'pending' AND r.expires_at <= NOW()))"
        else -> " AND r.status = :status"
    }
}
