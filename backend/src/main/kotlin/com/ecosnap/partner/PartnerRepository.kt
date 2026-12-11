package com.ecosnap.partner

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.Time
import java.time.LocalDateTime
import java.time.LocalTime

@Repository
class PartnerRepository(
    private val jdbcClient: JdbcClient,
) {
    data class PlantRef(val id: Long, val name: String)
    data class PartnerRef(val id: Long, val name: String, val address: String, val isActive: Boolean)
    data class PlantItemStatusRow(val id: Long, val status: String)

    data class QrCheckRow(
        val id: Long,
        val qrToken: String,
        val partnerId: Long?,
        val status: String,
        val pointsSpent: Int,
        val expiresAt: LocalDateTime,
        val redeemedAt: LocalDateTime?,
        val isExpired: Boolean,
        val customerName: String,
        val plantId: Long,
        val plantCode: String,
        val plantName: String,
        val plantImageUrl: String?,
        val preferredPartnerName: String?,
    )

    data class LockedVerifyRedemptionRow(
        val id: Long,
        val userId: Long,
        val plantId: Long,
        val partnerId: Long?,
        val pointsSpent: Int,
        val status: String,
        val isExpired: Boolean,
        val todayYmd: String,
        val customerName: String,
        val plantName: String,
    )

    data class LockedPlantItemRow(
        val id: Long,
        val plantId: Long,
        val partnerId: Long,
        val barcode: String,
        val status: String,
        val plantName: String,
    )

    data class ReceiptLookupRow(
        val userId: Long,
        val partnerId: Long,
        val dto: ReceiptDto,
    )

    fun countPlantItems(partnerId: Long, status: String?, plantId: Long?, q: String?): Long {
        val filters = buildItemFilters(status, plantId, q)
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :partnerId$filters")
            .param("partnerId", partnerId)
        if (status != null) spec = spec.param("status", status)
        if (plantId != null) spec = spec.param("plantId", plantId)
        if (q != null) spec = spec.param("q", "%$q%")
        return spec.query(Long::class.java).single()
    }

    fun listPlantItems(
        partnerId: Long,
        status: String?,
        plantId: Long?,
        q: String?,
        limit: Int,
        offset: Int,
    ): List<PlantInventoryItemDto> {
        val filters = buildItemFilters(status, plantId, q)
        var spec = jdbcClient.sql(
            """
            SELECT pi.id, pi.barcode, pi.status, pi.redeemed_at, pi.created_at,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.points_required
            FROM plant_items pi
            JOIN plants pl ON pl.id = pi.plant_id
            WHERE pi.partner_id = :partnerId$filters
            ORDER BY pi.created_at DESC, pi.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("limit", limit)
            .param("offset", offset)
        if (status != null) spec = spec.param("status", status)
        if (plantId != null) spec = spec.param("plantId", plantId)
        if (q != null) spec = spec.param("q", "%$q%")

        return spec.query { rs, _ ->
            PlantInventoryItemDto(
                id = rs.getLong("id"),
                barcode = rs.getString("barcode"),
                status = rs.getString("status"),
                redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                plantId = rs.getLong("plant_id"),
                plantCode = rs.getString("plant_code"),
                plantName = rs.getString("plant_name"),
                pointsRequired = rs.getInt("points_required"),
            )
        }.list()
    }

    fun listActivePlants(): List<PartnerPlantOptionDto> =
        jdbcClient.sql(
            """
            SELECT id, code, name, points_required
            FROM plants
            WHERE is_active = TRUE
            ORDER BY points_required ASC, id ASC
            """.trimIndent()
        ).query { rs, _ ->
            PartnerPlantOptionDto(
                id = rs.getLong("id"),
                code = rs.getString("code"),
                name = rs.getString("name"),
                pointsRequired = rs.getInt("points_required"),
            )
        }.list()

    fun findActivePlant(plantId: Long): PlantRef? =
        jdbcClient.sql("SELECT id, name FROM plants WHERE id = :id AND is_active = TRUE LIMIT 1")
            .param("id", plantId)
            .query { rs, _ -> PlantRef(rs.getLong("id"), rs.getString("name")) }
            .optional()
            .orElse(null)

    fun findActivePartner(partnerId: Long): PartnerRef? =
        jdbcClient.sql("SELECT id, name, address, is_active FROM partners WHERE id = :id AND is_active = TRUE LIMIT 1")
            .param("id", partnerId)
            .query { rs, _ ->
                PartnerRef(
                    id = rs.getLong("id"),
                    name = rs.getString("name"),
                    address = rs.getString("address"),
                    isActive = rs.getBoolean("is_active"),
                )
            }
            .optional()
            .orElse(null)

    fun findPartnerById(partnerId: Long): PartnerRef? =
        jdbcClient.sql("SELECT id, name, address, is_active FROM partners WHERE id = :id LIMIT 1")
            .param("id", partnerId)
            .query { rs, _ ->
                PartnerRef(
                    id = rs.getLong("id"),
                    name = rs.getString("name"),
                    address = rs.getString("address"),
                    isActive = rs.getBoolean("is_active"),
                )
            }
            .optional()
            .orElse(null)

    fun insertPlantItem(plantId: Long, partnerId: Long, barcode: String): Long =
        jdbcClient.sql(
            """
            INSERT INTO plant_items (plant_id, partner_id, barcode, status)
            VALUES (:plantId, :partnerId, :barcode, 'available')
            RETURNING id
            """.trimIndent()
        )
            .param("plantId", plantId)
            .param("partnerId", partnerId)
            .param("barcode", barcode)
            .query(Long::class.java)
            .single()

    fun findItemStatus(itemId: Long, partnerId: Long): PlantItemStatusRow? =
        jdbcClient.sql("SELECT id, status FROM plant_items WHERE id = :id AND partner_id = :partnerId FOR UPDATE")
            .param("id", itemId)
            .param("partnerId", partnerId)
            .query { rs, _ -> PlantItemStatusRow(rs.getLong("id"), rs.getString("status")) }
            .optional()
            .orElse(null)

    fun updateItemStatus(itemId: Long, status: String) {
        jdbcClient.sql("UPDATE plant_items SET status = :status WHERE id = :id")
            .param("status", status)
            .param("id", itemId)
            .update()
    }

    fun findRedemptionByQrForCheck(qrToken: String): QrCheckRow? =
        jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.partner_id, r.status, r.points_spent, r.expires_at, r.redeemed_at,
                   (r.expires_at <= NOW()) AS is_expired,
                   COALESCE(u.full_name, u.username) AS customer_name,
                   pl.id AS plant_id, pl.code AS plant_code, pl.name AS plant_name, pl.image_url AS plant_image_url,
                   pt.name AS preferred_partner_name
            FROM redemptions r
            JOIN users u          ON u.id = r.user_id
            JOIN plants pl        ON pl.id = r.plant_id
            LEFT JOIN partners pt ON pt.id = r.partner_id
            WHERE r.qr_token = :qrToken
            LIMIT 1
            """.trimIndent()
        )
            .param("qrToken", qrToken)
            .query { rs, _ ->
                QrCheckRow(
                    id = rs.getLong("id"),
                    qrToken = rs.getString("qr_token"),
                    partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                    status = rs.getString("status"),
                    pointsSpent = rs.getInt("points_spent"),
                    expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                    redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                    isExpired = rs.getBoolean("is_expired"),
                    customerName = rs.getString("customer_name"),
                    plantId = rs.getLong("plant_id"),
                    plantCode = rs.getString("plant_code"),
                    plantName = rs.getString("plant_name"),
                    plantImageUrl = rs.getString("plant_image_url"),
                    preferredPartnerName = rs.getString("preferred_partner_name"),
                )
            }
            .optional()
            .orElse(null)

    fun isPartnerStaff(staffUserId: Long, partnerId: Long): Boolean =
        jdbcClient.sql(
            "SELECT COUNT(*) FROM partner_staffs WHERE user_id = :userId AND partner_id = :partnerId"
        )
            .param("userId", staffUserId)
            .param("partnerId", partnerId)
            .query(Long::class.java)
            .single() > 0

    fun lockRedemptionByQr(qrToken: String): LockedVerifyRedemptionRow? =
        jdbcClient.sql(
            """
            SELECT r.id, r.user_id, r.plant_id, r.partner_id, r.points_spent, r.status,
                   (r.expires_at <= NOW()) AS is_expired,
                   TO_CHAR(NOW(), 'YYYYMMDD') AS today_ymd,
                   COALESCE(u.full_name, u.username) AS customer_name,
                   pl.name AS plant_name
            FROM redemptions r
            JOIN users u   ON u.id = r.user_id
            JOIN plants pl ON pl.id = r.plant_id
            WHERE r.qr_token = :qrToken
            FOR UPDATE OF r
            """.trimIndent()
        )
            .param("qrToken", qrToken)
            .query { rs, _ ->
                LockedVerifyRedemptionRow(
                    id = rs.getLong("id"),
                    userId = rs.getLong("user_id"),
                    plantId = rs.getLong("plant_id"),
                    partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                    pointsSpent = rs.getInt("points_spent"),
                    status = rs.getString("status"),
                    isExpired = rs.getBoolean("is_expired"),
                    todayYmd = rs.getString("today_ymd"),
                    customerName = rs.getString("customer_name"),
                    plantName = rs.getString("plant_name"),
                )
            }
            .optional()
            .orElse(null)

    fun lockPlantItemByBarcode(barcode: String): LockedPlantItemRow? =
        jdbcClient.sql(
            """
            SELECT pi.id, pi.plant_id, pi.partner_id, pi.barcode, pi.status, pl.name AS plant_name
            FROM plant_items pi
            JOIN plants pl ON pl.id = pi.plant_id
            WHERE pi.barcode = :barcode
            FOR UPDATE OF pi
            """.trimIndent()
        )
            .param("barcode", barcode)
            .query { rs, _ ->
                LockedPlantItemRow(
                    id = rs.getLong("id"),
                    plantId = rs.getLong("plant_id"),
                    partnerId = rs.getLong("partner_id"),
                    barcode = rs.getString("barcode"),
                    status = rs.getString("status"),
                    plantName = rs.getString("plant_name"),
                )
            }
            .optional()
            .orElse(null)

    /** Khóa dòng plants: cùng khóa với createRedemption để tuần tự hóa việc giữ chỗ và giao cây của một loại cây. */
    fun lockPlant(plantId: Long) {
        jdbcClient.sql("SELECT id FROM plants WHERE id = :id FOR UPDATE")
            .param("id", plantId)
            .query(Long::class.java)
            .optional()
    }

    /**
     * Số cây tại trạm CHƯA bị giữ cho phiếu gắn cứng trạm này
     * (cây 'available' trừ phiếu 'pending' còn hạn có partner_id = trạm). Có thể âm khi cây bị báo hỏng.
     */
    fun countUnreservedStock(partnerId: Long, plantId: Long): Long =
        jdbcClient.sql(
            """
            SELECT
              (SELECT COUNT(*) FROM plant_items
               WHERE partner_id = :partnerId AND plant_id = :plantId AND status = 'available')
              -
              (SELECT COUNT(*) FROM redemptions
               WHERE partner_id = :partnerId AND plant_id = :plantId AND status = 'pending' AND expires_at > NOW())
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("plantId", plantId)
            .query(Long::class.java)
            .single()

    fun markPlantItemRedeemed(itemId: Long): Int =
        jdbcClient.sql("UPDATE plant_items SET status = 'redeemed', redeemed_at = NOW() WHERE id = :id AND status = 'available'")
            .param("id", itemId)
            .update()

    fun markRedemptionRedeemed(redemptionId: Long, partnerId: Long, itemId: Long, staffUserId: Long): Int {
        val updated = jdbcClient.sql(
            """
            UPDATE redemptions
            SET status = 'redeemed', partner_id = :partnerId, plant_item_id = :itemId,
                verified_by = :staffUserId, redeemed_at = NOW()
            WHERE id = :id AND status = 'pending' AND expires_at > NOW()
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("itemId", itemId)
            .param("staffUserId", staffUserId)
            .param("id", redemptionId)
            .update()

        if (updated > 0) {
            jdbcClient.sql(
                """
                UPDATE email_codes ec
                SET used = TRUE,
                    code = 'USED',
                    subject = REPLACE(ec.subject, r.qr_token, 'ECO-****-****'),
                    body = REPLACE(ec.body, r.qr_token, 'ECO-****-****')
                FROM redemptions r
                WHERE r.id = :id AND ec.purpose = 'redemption' AND ec.code = r.qr_token AND ec.used = FALSE
                """.trimIndent()
            ).param("id", redemptionId).update()
        }
        return updated
    }

    fun insertReceipt(
        receiptNo: String,
        redemptionId: Long,
        userId: Long,
        partnerId: Long,
        plantItemId: Long,
        issuedBy: Long,
        customerName: String,
        partnerName: String,
        partnerAddress: String,
        plantName: String,
        plantBarcode: String,
        pointsSpent: Int,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO redemption_receipts
              (receipt_no, redemption_id, user_id, partner_id, plant_item_id, issued_by,
               customer_name, partner_name, partner_address, plant_name, plant_barcode, points_spent)
            VALUES
              (:receiptNo, :redemptionId, :userId, :partnerId, :plantItemId, :issuedBy,
               :customerName, :partnerName, :partnerAddress, :plantName, :plantBarcode, :pointsSpent)
            RETURNING id
            """.trimIndent()
        )
            .param("receiptNo", receiptNo)
            .param("redemptionId", redemptionId)
            .param("userId", userId)
            .param("partnerId", partnerId)
            .param("plantItemId", plantItemId)
            .param("issuedBy", issuedBy)
            .param("customerName", customerName)
            .param("partnerName", partnerName)
            .param("partnerAddress", partnerAddress)
            .param("plantName", plantName)
            .param("plantBarcode", plantBarcode)
            .param("pointsSpent", pointsSpent)
            .query(Long::class.java)
            .single()

    fun findReceiptByRedemptionId(redemptionId: Long, staffName: String): ReceiptDto? =
        jdbcClient.sql(
            """
            SELECT id, receipt_no, redemption_id, customer_name, partner_name, partner_address,
                   plant_name, plant_barcode, points_spent, issued_at
            FROM redemption_receipts
            WHERE redemption_id = :redemptionId
            LIMIT 1
            """.trimIndent()
        )
            .param("redemptionId", redemptionId)
            .query { rs, _ ->
                ReceiptDto(
                    id = rs.getLong("id"),
                    receiptNo = rs.getString("receipt_no"),
                    redemptionId = rs.getLong("redemption_id"),
                    customerName = rs.getString("customer_name"),
                    partnerName = rs.getString("partner_name"),
                    partnerAddress = rs.getString("partner_address"),
                    plantName = rs.getString("plant_name"),
                    plantBarcode = rs.getString("plant_barcode"),
                    pointsSpent = rs.getInt("points_spent"),
                    issuedAt = rs.getTimestamp("issued_at").toLocalDateTime(),
                    issuedByName = staffName,
                )
            }
            .optional()
            .orElse(null)

    fun findReceiptByNo(receiptNo: String): ReceiptLookupRow? =
        jdbcClient.sql(
            """
            SELECT rr.id, rr.receipt_no, rr.redemption_id, rr.user_id, rr.partner_id,
                   rr.customer_name, rr.partner_name, rr.partner_address,
                   rr.plant_name, rr.plant_barcode, rr.points_spent, rr.issued_at,
                   COALESCE(staff.full_name, staff.username) AS issued_by_name
            FROM redemption_receipts rr
            JOIN users staff ON staff.id = rr.issued_by
            WHERE rr.receipt_no = :receiptNo
            LIMIT 1
            """.trimIndent()
        )
            .param("receiptNo", receiptNo)
            .query { rs, _ ->
                ReceiptLookupRow(
                    userId = rs.getLong("user_id"),
                    partnerId = rs.getLong("partner_id"),
                    dto = ReceiptDto(
                        id = rs.getLong("id"),
                        receiptNo = rs.getString("receipt_no"),
                        redemptionId = rs.getLong("redemption_id"),
                        customerName = rs.getString("customer_name"),
                        partnerName = rs.getString("partner_name"),
                        partnerAddress = rs.getString("partner_address"),
                        plantName = rs.getString("plant_name"),
                        plantBarcode = rs.getString("plant_barcode"),
                        pointsSpent = rs.getInt("points_spent"),
                        issuedAt = rs.getTimestamp("issued_at").toLocalDateTime(),
                        issuedByName = rs.getString("issued_by_name"),
                    ),
                )
            }
            .optional()
            .orElse(null)

    fun listStaffByPartner(partnerId: Long): List<PartnerStaffDto> =
        jdbcClient.sql(
            """
            SELECT u.id AS user_id, u.username, u.email, u.full_name,
                   ps.staff_code, ps.staff_role, u.is_active, u.created_at
            FROM partner_staffs ps
            JOIN users u ON u.id = ps.user_id
            WHERE ps.partner_id = :partnerId AND u.deleted_at IS NULL
            ORDER BY CASE ps.staff_role WHEN 'manager' THEN 1 WHEN 'staff' THEN 2 ELSE 3 END, u.created_at ASC
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .query { rs, _ ->
                PartnerStaffDto(
                    userId = rs.getLong("user_id"),
                    username = rs.getString("username"),
                    email = rs.getString("email"),
                    fullName = rs.getString("full_name"),
                    staffCode = rs.getString("staff_code"),
                    staffRole = rs.getString("staff_role"),
                    isActive = rs.getBoolean("is_active"),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                )
            }
            .list()

    fun findStaffInPartner(userId: Long, partnerId: Long): PartnerStaffDto? =
        jdbcClient.sql(
            """
            SELECT u.id AS user_id, u.username, u.email, u.full_name,
                   ps.staff_code, ps.staff_role, u.is_active, u.created_at
            FROM partner_staffs ps
            JOIN users u ON u.id = ps.user_id
            WHERE ps.user_id = :userId AND ps.partner_id = :partnerId AND u.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("userId", userId)
            .param("partnerId", partnerId)
            .query { rs, _ ->
                PartnerStaffDto(
                    userId = rs.getLong("user_id"),
                    username = rs.getString("username"),
                    email = rs.getString("email"),
                    fullName = rs.getString("full_name"),
                    staffCode = rs.getString("staff_code"),
                    staffRole = rs.getString("staff_role"),
                    isActive = rs.getBoolean("is_active"),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                )
            }
            .optional()
            .orElse(null)

    fun insertPartnerStaff(userId: Long, partnerId: Long, staffCode: String?, staffRole: String) {
        jdbcClient.sql(
            """
            INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role)
            VALUES (:userId, :partnerId, :staffCode, :staffRole)
            """.trimIndent()
        )
            .param("userId", userId)
            .param("partnerId", partnerId)
            .param("staffCode", staffCode)
            .param("staffRole", staffRole)
            .update()
    }

    fun updateUserActiveStatus(userId: Long, isActive: Boolean) {
        jdbcClient.sql("UPDATE users SET is_active = :isActive WHERE id = :userId AND deleted_at IS NULL")
            .param("isActive", isActive)
            .param("userId", userId)
            .update()
    }

    fun updatePartnerProfile(
        partnerId: Long,
        phone: String?,
        opensAt: LocalTime?,
        closesAt: LocalTime?,
        openDays: String?,
    ) {
        jdbcClient.sql(
            """
            UPDATE partners
            SET phone = :phone,
                opens_at = :opensAt,
                closes_at = :closesAt,
                open_days = :openDays
            WHERE id = :partnerId
            """.trimIndent()
        )
            .param("phone", phone)
            .param("opensAt", opensAt?.let(Time::valueOf))
            .param("closesAt", closesAt?.let(Time::valueOf))
            .param("openDays", openDays)
            .param("partnerId", partnerId)
            .update()
    }

    fun findPartnerProfile(partnerId: Long): PartnerProfileDto? =
        jdbcClient.sql(
            """
            SELECT id, code, name, address, phone, opens_at, closes_at, open_days, is_active
            FROM partners
            WHERE id = :partnerId
            LIMIT 1
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .query { rs, _ ->
                PartnerProfileDto(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    address = rs.getString("address"),
                    phone = rs.getString("phone"),
                    opensAt = rs.getTime("opens_at")?.toLocalTime(),
                    closesAt = rs.getTime("closes_at")?.toLocalTime(),
                    openDays = rs.getString("open_days"),
                    isActive = rs.getBoolean("is_active"),
                )
            }
            .optional()
            .orElse(null)

    fun findPartnerStats(partnerId: Long, partnerName: String): PartnerStatsDto {
        val stockRow = jdbcClient.sql(
            """
            SELECT COALESCE(SUM(CASE WHEN status = 'available' THEN 1 ELSE 0 END), 0) AS available_cnt,
                   COALESCE(SUM(CASE WHEN status = 'redeemed'  THEN 1 ELSE 0 END), 0) AS redeemed_cnt,
                   COALESCE(SUM(CASE WHEN status = 'damaged'   THEN 1 ELSE 0 END), 0) AS damaged_cnt
            FROM plant_items
            WHERE partner_id = :partnerId
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .query { rs, _ ->
                Triple(rs.getLong("available_cnt"), rs.getLong("redeemed_cnt"), rs.getLong("damaged_cnt"))
            }
            .single()

        val redemptionRow = jdbcClient.sql(
            """
            SELECT COALESCE(SUM(CASE WHEN status = 'pending'  AND expires_at > NOW() THEN 1 ELSE 0 END), 0) AS pending_cnt,
                   COALESCE(SUM(CASE WHEN status = 'redeemed' THEN 1 ELSE 0 END), 0) AS completed_cnt
            FROM redemptions
            WHERE partner_id = :partnerId
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .query { rs, _ ->
                Pair(rs.getLong("pending_cnt"), rs.getLong("completed_cnt"))
            }
            .single()

        return PartnerStatsDto(
            partnerId = partnerId,
            partnerName = partnerName,
            availablePlants = stockRow.first,
            redeemedPlants = stockRow.second,
            damagedPlants = stockRow.third,
            pendingRedemptions = redemptionRow.first,
            completedRedemptions = redemptionRow.second,
        )
    }

    fun countPartnerRedemptions(partnerId: Long, status: String?, q: String?): Long {
        val where = buildRedemptionFilters(status, q)
        var spec = jdbcClient.sql(
            """
            SELECT COUNT(*)
            FROM redemptions r
            JOIN users u ON u.id = r.user_id
            WHERE r.partner_id = :partnerId$where
            """.trimIndent()
        ).param("partnerId", partnerId)
        if (status != null && status !in setOf("pending", "expired")) spec = spec.param("status", status)
        if (q != null) spec = spec.param("q", "%$q%").param("qRaw", q)
        return spec.query(Long::class.java).single()
    }

    fun listPartnerRedemptions(
        partnerId: Long,
        status: String?,
        q: String?,
        limit: Int,
        offset: Int,
    ): List<PartnerRedemptionItemDto> {
        val where = buildRedemptionFilters(status, q)
        var spec = jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, u.username AS customer_username,
                   COALESCE(u.full_name, u.username) AS customer_name,
                   pl.id AS plant_id, pl.name AS plant_name, r.points_spent,
                   CASE WHEN r.status = 'pending' AND r.expires_at <= NOW() THEN 'expired' ELSE r.status END AS effective_status,
                   r.expires_at, r.redeemed_at, r.created_at,
                   rr.receipt_no, rr.plant_barcode
            FROM redemptions r
            JOIN users u                     ON u.id = r.user_id
            JOIN plants pl                   ON pl.id = r.plant_id
            LEFT JOIN redemption_receipts rr ON rr.redemption_id = r.id
            WHERE r.partner_id = :partnerId$where
            ORDER BY r.created_at DESC, r.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("limit", limit)
            .param("offset", offset)
        if (status != null && status !in setOf("pending", "expired")) spec = spec.param("status", status)
        if (q != null) spec = spec.param("q", "%$q%").param("qRaw", q)

        return spec.query { rs, _ ->
            PartnerRedemptionItemDto(
                id = rs.getLong("id"),
                qrToken = rs.getString("qr_token"),
                customerUsername = rs.getString("customer_username"),
                customerName = rs.getString("customer_name"),
                plantId = rs.getLong("plant_id"),
                plantName = rs.getString("plant_name"),
                pointsSpent = rs.getInt("points_spent"),
                status = rs.getString("effective_status"),
                expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                receiptNo = rs.getString("receipt_no"),
                plantBarcode = rs.getString("plant_barcode"),
            )
        }.list()
    }

    fun countPartnerReceipts(partnerId: Long): Long =
        jdbcClient.sql("SELECT COUNT(*) FROM redemption_receipts WHERE partner_id = :partnerId")
            .param("partnerId", partnerId)
            .query(Long::class.java)
            .single()

    fun listPartnerReceipts(partnerId: Long, limit: Int, offset: Int): List<ReceiptDto> =
        jdbcClient.sql(
            """
            SELECT rr.id, rr.receipt_no, rr.redemption_id, rr.customer_name,
                   rr.partner_name, rr.partner_address, rr.plant_name, rr.plant_barcode,
                   rr.points_spent, rr.issued_at,
                   COALESCE(staff.full_name, staff.username) AS issued_by_name
            FROM redemption_receipts rr
            JOIN users staff ON staff.id = rr.issued_by
            WHERE rr.partner_id = :partnerId
            ORDER BY rr.issued_at DESC, rr.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("limit", limit)
            .param("offset", offset)
            .query { rs, _ ->
                ReceiptDto(
                    id = rs.getLong("id"),
                    receiptNo = rs.getString("receipt_no"),
                    redemptionId = rs.getLong("redemption_id"),
                    customerName = rs.getString("customer_name"),
                    partnerName = rs.getString("partner_name"),
                    partnerAddress = rs.getString("partner_address"),
                    plantName = rs.getString("plant_name"),
                    plantBarcode = rs.getString("plant_barcode"),
                    pointsSpent = rs.getInt("points_spent"),
                    issuedAt = rs.getTimestamp("issued_at").toLocalDateTime(),
                    issuedByName = rs.getString("issued_by_name"),
                )
            }
            .list()

    private fun buildRedemptionFilters(status: String?, q: String?): String = buildString {
        when (status) {
            null -> {}
            "pending" -> append(" AND (r.status = 'pending' AND r.expires_at > NOW())")
            "expired" -> append(" AND (r.status = 'expired' OR (r.status = 'pending' AND r.expires_at <= NOW()))")
            else -> append(" AND r.status = :status")
        }
        if (q != null) {
            append(
                " AND (r.qr_token ILIKE :q OR u.username ILIKE :q" +
                    " OR immutable_unaccent_lower(u.full_name) LIKE '%' || immutable_unaccent_lower(:qRaw) || '%'" +
                    " OR EXISTS (SELECT 1 FROM plants qp WHERE qp.id = r.plant_id" +
                    " AND immutable_unaccent_lower(qp.name) LIKE '%' || immutable_unaccent_lower(:qRaw) || '%')" +
                    " OR EXISTS (SELECT 1 FROM redemption_receipts qr WHERE qr.redemption_id = r.id" +
                    " AND qr.plant_barcode ILIKE :q))"
            )
        }
    }

    private fun buildItemFilters(status: String?, plantId: Long?, q: String?): String = buildString {
        if (status != null) append(" AND pi.status = :status")
        if (plantId != null) append(" AND pi.plant_id = :plantId")
        if (q != null) append(" AND pi.barcode ILIKE :q")
    }
}
