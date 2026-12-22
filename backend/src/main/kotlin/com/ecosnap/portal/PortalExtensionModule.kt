package com.ecosnap.portal

import com.ecosnap.auth.AuthRepository
import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.partner.PartnerService
import com.ecosnap.reward.ReservationRebalanceService
import com.ecosnap.reward.RewardRepository
import com.ecosnap.security.AuthenticatedUser
import com.ecosnap.security.OtpHasher
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

@Service
class PortalExtensionService(
    private val jdbcClient: JdbcClient,
    private val dashboard: AdminDashboardService,
    private val rewardRepository: RewardRepository,
    private val partnerService: PartnerService,
    private val pointLedgerService: PointLedgerService,
    private val authRepository: AuthRepository,
    private val passwordEncoder: PasswordEncoder,
    private val emailService: RedemptionEmailService,
    private val properties: AppProperties,
    private val reservationRebalanceService: ReservationRebalanceService,
) {
    private companion object {
        val OTP_PURPOSES = setOf("confirm", "reset")

        /** Số đề xuất cây chờ duyệt tối đa của một tiệm (chống spam danh mục). */
        const val MAX_PENDING_PROPOSALS = 5L
    }

    @Transactional(readOnly = true)
    fun getPlantDetail(userId: Long, plantId: Long): PlantDetailResponse {
        val totalPoints = rewardRepository.findCustomerPoints(userId) ?: 0
        val row = jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.description, p.benefits, p.care_guide, p.image_url, p.points_required
            FROM plants p
            WHERE p.id = :id AND p.is_active = TRUE
            LIMIT 1
            """.trimIndent()
        )
            .param("id", plantId)
            .query { rs, _ ->
                arrayOf(
                    rs.getLong("id"),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("description") ?: "Cây cảnh xanh tươi phù hợp bàn học và không gian sống.",
                    rs.getString("benefits") ?: "Thanh lọc không khí, giảm căng thẳng và làm đẹp góc làm việc.",
                    rs.getString("care_guide") ?: "Tưới 1–2 lần/tuần, đặt nơi thoáng sáng tự nhiên.",
                    rs.getString("image_url"),
                    rs.getInt("points_required"),
                )
            }
            .optional()
            .orElseThrow { ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy thông tin cây") }

        val stock = rewardRepository.countEffectiveGlobalStock(plantId)
        val partners = rewardRepository.findActivePartners(plantId, null, null, null)
        return PlantDetailResponse(
            id = row[0] as Long,
            code = row[1] as String,
            name = row[2] as String,
            characteristics = row[3] as String,
            benefits = row[4] as String,
            care = row[5] as String,
            imageUrl = row[6] as String?,
            pointsRequired = row[7] as Int,
            availableStock = stock,
            userTotalPoints = totalPoints,
            partners = partners,
        )
    }

    @Transactional(readOnly = true)
    fun getRedemptionByCode(requester: AuthenticatedUser, rawCode: String): RedemptionContractDto {
        val trimmed = rawCode.trim()
        val code = if (trimmed.startsWith("ECOSNAP:", ignoreCase = true)) {
            trimmed.substring("ECOSNAP:".length).trim().uppercase()
        } else {
            trimmed.uppercase()
        }
        val row = jdbcClient.sql(
            """
            SELECT r.id, r.qr_token, r.user_id, r.plant_id, r.partner_id, r.points_spent, r.status,
                   (r.status = 'pending' AND r.expires_at < NOW()) AS is_expired,
                   r.created_at, r.expires_at, r.redeemed_at,
                   COALESCE(u.full_name, u.username) AS customer_name, u.email AS customer_email,
                   pl.name AS plant_name, pl.image_url AS plant_image_url,
                   pt.name AS partner_name, pt.address AS partner_address,
                   rc.receipt_no, rc.plant_barcode, COALESCE(su.full_name, su.username) AS issued_by_name
            FROM redemptions r
            JOIN users u  ON u.id = r.user_id
            JOIN plants pl ON pl.id = r.plant_id
            LEFT JOIN partners pt ON pt.id = r.partner_id
            LEFT JOIN redemption_receipts rc ON rc.redemption_id = r.id
            LEFT JOIN users su ON su.id = rc.issued_by
            WHERE r.qr_token = :code
            LIMIT 1
            """.trimIndent()
        )
            .param("code", code)
            .query { rs, _ ->
                val rawStatus = rs.getString("status")
                val effectiveStatus = if (rs.getBoolean("is_expired")) "expired" else rawStatus
                val pId = rs.getObject("partner_id")?.let { (it as Number).toLong() }
                val plId = rs.getLong("plant_id")
                val stockLeft = if (pId != null) {
                    rewardRepository.countEffectivePartnerStock(pId, plId)
                } else {
                    rewardRepository.countEffectiveGlobalStock(plId)
                }
                RedemptionContractDto(
                    id = rs.getLong("id"),
                    code = rs.getString("qr_token"),
                    userId = rs.getLong("user_id"),
                    customerName = rs.getString("customer_name"),
                    customerEmail = rs.getString("customer_email"),
                    plantId = plId,
                    plantName = rs.getString("plant_name"),
                    plantImageUrl = rs.getString("plant_image_url"),
                    partnerId = pId,
                    shopName = rs.getString("partner_name"),
                    shopAddress = rs.getString("partner_address"),
                    pointsSpent = rs.getInt("points_spent"),
                    status = effectiveStatus,
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                    expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                    redeemedAt = rs.getTimestamp("redeemed_at")?.toLocalDateTime(),
                    receiptNo = rs.getString("receipt_no"),
                    plantBarcode = rs.getString("plant_barcode"),
                    issuedByName = rs.getString("issued_by_name"),
                    plantStockLeft = stockLeft,
                )
            }
            .optional()
            .orElseThrow { ApiException(HttpStatus.NOT_FOUND, "CODE_NOT_FOUND", "Mã đổi cây không tồn tại") }

        val canAccess = when (requester.role) {
            "admin" -> true
            "partner" -> true
            else -> row.userId == requester.id
        }
        if (!canAccess) {
            throw ApiException(HttpStatus.FORBIDDEN, "FORBIDDEN", "Bạn không có quyền xem mã đổi cây này")
        }
        return row
    }

    @Transactional(readOnly = true)
    fun getPartnerStationSummary(user: AuthenticatedUser, requestedPartnerId: Long?): PartnerStationSummaryDto {
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        val station = jdbcClient.sql("SELECT id, code, name, address, phone FROM partners WHERE id = :id LIMIT 1")
            .param("id", partnerId)
            .query { rs, _ ->
                arrayOf(
                    rs.getLong("id"),
                    rs.getString("code"),
                    rs.getString("name"),
                    rs.getString("address"),
                    rs.getString("phone"),
                )
            }
            .optional()
            .orElseThrow { ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Không tìm thấy trạm đối tác") }

        val redeemedToday = jdbcClient.sql(
            "SELECT COUNT(*) FROM redemptions WHERE partner_id = :id AND status = 'redeemed' AND redeemed_at::date = CURRENT_DATE"
        ).param("id", partnerId).query(Long::class.java).single()

        val totalRedeemed = jdbcClient.sql(
            "SELECT COUNT(*) FROM redemptions WHERE partner_id = :id AND status = 'redeemed'"
        ).param("id", partnerId).query(Long::class.java).single()

        val availablePlants = jdbcClient.sql(
            "SELECT COUNT(*) FROM plant_items WHERE partner_id = :id AND status = 'available'"
        ).param("id", partnerId).query(Long::class.java).single()

        val pendingRedemptions = jdbcClient.sql(
            "SELECT COUNT(*) FROM redemptions WHERE partner_id = :id AND status = 'pending' AND expires_at >= NOW()"
        ).param("id", partnerId).query(Long::class.java).single()

        val lowStock = jdbcClient.sql(
            """
            SELECT COUNT(*) FROM (
              SELECT pl.id,
                     (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :id AND pi.plant_id = pl.id AND pi.status = 'available') AS cnt
              FROM plants pl WHERE pl.is_active = TRUE
            ) t WHERE t.cnt <= 2
            """.trimIndent()
        ).param("id", partnerId).query(Long::class.java).single()

        return PartnerStationSummaryDto(
            id = station[0] as Long,
            code = station[1] as String,
            name = station[2] as String,
            address = station[3] as String,
            phone = station[4] as String?,
            staffRole = user.staffRole ?: "manager",
            redeemedToday = redeemedToday,
            totalRedeemed = totalRedeemed,
            availablePlants = availablePlants,
            lowStock = lowStock,
            pendingRedemptions = pendingRedemptions,
        )
    }

    @Transactional(readOnly = true)
    fun getPartnerStats(user: AuthenticatedUser, requestedPartnerId: Long?): PartnerStatsDto {
        val partnerId = partnerService.resolveManagerPartnerId(user, requestedPartnerId)
        fun count(sql: String): Long =
            jdbcClient.sql(sql).param("id", partnerId).query(Long::class.java).single()

        val base = "FROM redemptions WHERE partner_id = :id AND status = 'redeemed'"
        val days = 14
        val startDate = LocalDate.now().minusDays((days - 1).toLong())
        val dailyMap = jdbcClient.sql(
            """
            SELECT redeemed_at::date AS d, COUNT(*) AS cnt
            FROM redemptions
            WHERE partner_id = :id AND status = 'redeemed' AND redeemed_at::date >= :startDate
            GROUP BY redeemed_at::date
            """.trimIndent()
        )
            .param("id", partnerId)
            .param("startDate", java.sql.Date.valueOf(startDate))
            .query { rs, _ -> rs.getDate("d").toLocalDate().toString() to rs.getInt("cnt") }
            .list()
            .toMap()
        val daily = (0 until days).map { i ->
            val d = startDate.plusDays(i.toLong()).toString()
            PartnerDailyStatDto(d, dailyMap[d] ?: 0)
        }

        val byPlant = jdbcClient.sql(
            """
            SELECT pl.id, pl.name,
                   (SELECT COUNT(*) FROM redemptions r WHERE r.partner_id = :id AND r.plant_id = pl.id AND r.status = 'redeemed') AS redeemed,
                   (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :id AND pi.plant_id = pl.id AND pi.status = 'available') AS available,
                   (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :id AND pi.plant_id = pl.id AND pi.status = 'damaged') AS damaged,
                   (SELECT COUNT(*) FROM redemptions r WHERE r.partner_id = :id AND r.plant_id = pl.id AND r.status = 'pending' AND r.expires_at >= NOW()) AS pending
            FROM plants pl
            WHERE pl.code NOT LIKE :proposalLike
            ORDER BY pl.points_required ASC, pl.id ASC
            """.trimIndent()
        )
            .param("id", partnerId)
            .param("proposalLike", PlantProposalCode.LIKE_ANY)
            .query { rs, _ ->
                PartnerPlantStatDto(
                    plantId = rs.getLong("id"),
                    name = rs.getString("name"),
                    redeemed = rs.getLong("redeemed"),
                    available = rs.getLong("available"),
                    damaged = rs.getLong("damaged"),
                    pending = rs.getLong("pending"),
                )
            }
            .list()

        return PartnerStatsDto(
            redeemedToday = count("SELECT COUNT(*) $base AND redeemed_at::date = CURRENT_DATE"),
            redeemedWeek = count("SELECT COUNT(*) $base AND redeemed_at::date >= CURRENT_DATE - INTERVAL '6 days'"),
            redeemedMonth = count("SELECT COUNT(*) $base AND redeemed_at::date >= CURRENT_DATE - INTERVAL '29 days'"),
            totalRedeemed = count("SELECT COUNT(*) $base"),
            uniqueCustomers = count("SELECT COUNT(DISTINCT user_id) $base"),
            pendingRedemptions = count(
                "SELECT COUNT(*) FROM redemptions WHERE partner_id = :id AND status = 'pending' AND expires_at >= NOW()"
            ),
            availablePlants = count("SELECT COUNT(*) FROM plant_items WHERE partner_id = :id AND status = 'available'"),
            damagedPlants = count("SELECT COUNT(*) FROM plant_items WHERE partner_id = :id AND status = 'damaged'"),
            daily = daily,
            byPlant = byPlant,
        )
    }

    @Transactional(readOnly = true)
    fun listPartnerPlantStockSummary(user: AuthenticatedUser, requestedPartnerId: Long?): List<PartnerPlantStockSummaryDto> {
        val partnerId = partnerService.resolvePartnerId(user, requestedPartnerId)
        return jdbcClient.sql(
            """
            SELECT pl.id, pl.code, pl.name, pl.image_url, pl.points_required,
                   pl.description, pl.benefits, pl.care_guide, pl.is_active,
                   (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :pid AND pi.plant_id = pl.id AND pi.status = 'available') AS avail_cnt,
                   (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :pid AND pi.plant_id = pl.id AND pi.status = 'damaged') AS dmg_cnt,
                   (SELECT COUNT(*) FROM plant_items pi WHERE pi.partner_id = :pid AND pi.plant_id = pl.id AND pi.status = 'redeemed') AS red_cnt,
                   (SELECT COUNT(*) FROM redemptions r WHERE r.partner_id = :pid AND r.plant_id = pl.id AND r.status = 'pending' AND r.expires_at >= NOW()) AS res_cnt
            FROM plants pl
            -- Đề xuất chờ duyệt chỉ hiện với chính tiệm đã gửi
            WHERE pl.code NOT LIKE :proposalLike OR pl.code LIKE :ownProposalLike
            ORDER BY pl.is_active DESC, pl.points_required ASC, pl.id ASC
            """.trimIndent()
        )
            .param("pid", partnerId)
            .param("proposalLike", PlantProposalCode.LIKE_ANY)
            .param("ownProposalLike", PlantProposalCode.likeForPartner(partnerId))
            .query { rs, _ ->
                val stock = rs.getLong("avail_cnt")
                val reserved = rs.getLong("res_cnt")
                PartnerPlantStockSummaryDto(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    imageUrl = rs.getString("image_url"),
                    pointsCost = rs.getInt("points_required"),
                    stock = stock,
                    available = (stock - reserved).coerceAtLeast(0L),
                    damagedCount = rs.getLong("dmg_cnt"),
                    redeemedCount = rs.getLong("red_cnt"),
                    characteristics = rs.getString("description") ?: "",
                    benefits = rs.getString("benefits") ?: "",
                    care = rs.getString("care_guide") ?: "",
                    active = rs.getBoolean("is_active"),
                    approvalStatus = if (PlantProposalCode.isProposal(rs.getString("code"))) "pending" else "approved",
                )
            }
            .list()
    }

    fun getAdminStats(): AdminDashboardStatsDto = dashboard.getAdminStats()

    @Transactional(readOnly = true)
    fun getEmailLogs(): List<EmailLogItemDto> =
        jdbcClient.sql(
            """
            SELECT id, email, purpose, code, subject, body, created_at, expires_at, used
            FROM email_codes
            ORDER BY id DESC
            LIMIT 500
            """.trimIndent()
        ).query { rs, _ ->
            val purpose = rs.getString("purpose")
            val storedCode = rs.getString("code")
            // OTP confirm/reset được lưu dạng HMAC; không trả chuỗi băm ra ngoài
            val displayCode = if (purpose in OTP_PURPOSES && storedCode.length == OtpHasher.HASH_LENGTH) {
                RedemptionEmailService.MASKED_OTP
            } else {
                storedCode
            }
            EmailLogItemDto(
                id = rs.getLong("id"),
                email = rs.getString("email"),
                purpose = purpose,
                code = displayCode,
                subject = rs.getString("subject"),
                body = rs.getString("body"),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                used = rs.getBoolean("used"),
            )
        }.list()

    @Transactional
    fun adminUpdateUser(adminId: Long, targetId: Long, req: AdminUserFullUpdateRequest): SimpleOkResponse {
        if (adminId == targetId) {
            throw ApiException(HttpStatus.BAD_REQUEST, "CANNOT_MODIFY_SELF", "Không thể tự thay đổi tài khoản quản trị đang đăng nhập")
        }
        val target = authRepository.findById(targetId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy người dùng")

        if (req.isLocked != null) {
            val active = !req.isLocked
            jdbcClient.sql("UPDATE users SET is_active = :active WHERE id = :id")
                .param("active", active)
                .param("id", targetId)
                .update()
            if (!active) authRepository.revokeAllUserSessions(targetId)
        }

        if (req.role != null && req.role in setOf("user", "partner", "admin")) {
            jdbcClient.sql("UPDATE users SET role = :role WHERE id = :id")
                .param("role", req.role)
                .param("id", targetId)
                .update()
            when (req.role) {
                "user" -> {
                    val hasCust = rewardRepository.findCustomerPoints(targetId) != null
                    if (!hasCust) authRepository.insertCustomerProfile(targetId)
                }
                "partner" -> {
                    val pId = req.partnerId ?: jdbcClient.sql("SELECT id FROM partners WHERE is_active = TRUE ORDER BY id ASC LIMIT 1")
                        .query(Long::class.java).optional().orElse(null)
                        ?: throw ApiException(HttpStatus.BAD_REQUEST, "NO_PARTNER", "Chưa có trạm đối tác nào để gán")
                    val sRole = if (req.staffRole == "staff") "staff" else "manager"
                    jdbcClient.sql(
                        """
                        INSERT INTO partner_staffs (user_id, partner_id, staff_role)
                        VALUES (:uid, :pid, :sr)
                        ON CONFLICT (user_id) DO UPDATE SET partner_id = EXCLUDED.partner_id, staff_role = EXCLUDED.staff_role
                        """.trimIndent()
                    ).param("uid", targetId).param("pid", pId).param("sr", sRole).update()
                }
                "admin" -> {
                    jdbcClient.sql("INSERT INTO admins (user_id, admin_level) VALUES (:uid, 'moderator') ON CONFLICT (user_id) DO NOTHING")
                        .param("uid", targetId).update()
                }
            }
            authRepository.revokeAllUserSessions(targetId)
        }

        if (req.points != null && req.points >= 0) {
            val hasCust = rewardRepository.findCustomerPoints(targetId) != null
            if (!hasCust) authRepository.insertCustomerProfile(targetId)
            val current = pointLedgerService.lockBalanceOrThrow(targetId, "Tài khoản chưa có hồ sơ điểm")
            val delta = req.points - current.totalPoints
            if (delta != 0) {
                pointLedgerService.apply(
                    userId = targetId,
                    delta = delta,
                    reason = "admin_adjust",
                    refTable = null,
                    refId = null,
                    note = "Admin điều chỉnh điểm cho @${target.username}",
                    affectLifetime = delta > 0,
                )
            }
        }

        return SimpleOkResponse(message = "Đã cập nhật tài khoản ${target.fullName ?: target.username}")
    }

    @Transactional
    fun issuePartnerManagerAccount(partnerId: Long, req: IssuePartnerManagerRequest): SimpleOkResponse {
        val partnerName = jdbcClient.sql("SELECT name FROM partners WHERE id = :id LIMIT 1")
            .param("id", partnerId).query(String::class.java).optional()
            .orElseThrow { ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Không tìm thấy trạm đối tác") }

        val cleanUser = req.username.trim().lowercase()
        val cleanEmail = req.email.trim().lowercase()
        if (authRepository.existsByUsernameOrEmail(cleanUser, cleanEmail)) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Username hoặc email đã tồn tại")
        }
        val hash = passwordEncoder.encode(req.password)!!
        val userId = try {
            authRepository.insertUser(
                username = cleanUser,
                email = cleanEmail,
                passwordHash = hash,
                fullName = req.fullName?.trim()?.takeIf { it.isNotEmpty() } ?: "Quản lý $partnerName",
                role = "partner",
                isConfirmed = true,
            )
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Username hoặc email đã tồn tại")
        }

        jdbcClient.sql(
            "INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role) VALUES (:uid, :pid, :code, 'manager')"
        )
            .param("uid", userId)
            .param("pid", partnerId)
            .param("code", "MGR-$partnerId-${userId % 1000}")
            .update()

        emailService.sendIssuedAccountEmail(
            email = cleanEmail,
            fullName = req.fullName,
            roleLabel = "Quản lý trạm đối tác (Partner Manager)",
            username = cleanUser,
            rawPassword = req.password,
            stationName = partnerName,
        )
        return SimpleOkResponse(message = "Đã cấp tài khoản Quản lý @$cleanUser cho $partnerName")
    }

    @Transactional
    fun updatePartnerStation(partnerId: Long, req: UpdatePartnerInfoRequest): SimpleOkResponse {
        val exists = jdbcClient.sql("SELECT COUNT(*) FROM partners WHERE id = :id")
            .param("id", partnerId).query(Long::class.java).single() > 0
        if (!exists) throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Không tìm thấy cửa hàng đối tác")

        req.name?.trim()?.takeIf { it.isNotEmpty() }?.let {
            jdbcClient.sql("UPDATE partners SET name = :v WHERE id = :id").param("v", it).param("id", partnerId).update()
        }
        req.address?.trim()?.takeIf { it.isNotEmpty() }?.let {
            jdbcClient.sql("UPDATE partners SET address = :v WHERE id = :id").param("v", it).param("id", partnerId).update()
        }
        if (req.phone != null) {
            jdbcClient.sql("UPDATE partners SET phone = :v WHERE id = :id")
                .param("v", req.phone.trim().takeIf { it.isNotEmpty() }).param("id", partnerId).update()
        }
        if (req.isActive != null) {
            jdbcClient.sql("UPDATE partners SET is_active = :v WHERE id = :id")
                .param("v", req.isActive).param("id", partnerId).update()
            if (!req.isActive) reservationRebalanceService.rebalanceAfterCommit()
        }
        if (!req.managerUsername.isNullOrBlank() && !req.managerEmail.isNullOrBlank() && !req.managerPassword.isNullOrBlank()) {
            issuePartnerManagerAccount(
                partnerId,
                IssuePartnerManagerRequest(
                    username = req.managerUsername,
                    email = req.managerEmail,
                    password = req.managerPassword,
                    fullName = req.managerFullName,
                ),
            )
        }
        return SimpleOkResponse(message = "Đã cập nhật cửa hàng đối tác")
    }

    @Transactional
    fun deletePartnerStation(partnerId: Long): SimpleOkResponse {
        // Dù tạm ngưng hay xóa hẳn (kéo theo xóa cây trong kho), số cây khả dụng đều giảm
        reservationRebalanceService.rebalanceAfterCommit()
        // Kiểm tra trước mọi tham chiếu FK thay vì đợi DELETE lỗi (tránh PostgreSQL abort cả transaction)
        val linkedHistory = jdbcClient.sql(
            """
            SELECT (SELECT COUNT(*) FROM redemptions WHERE partner_id = :id)
                 + (SELECT COUNT(*) FROM redemption_receipts WHERE partner_id = :id)
                 + (SELECT COUNT(*) FROM plant_items WHERE partner_id = :id AND status = 'redeemed')
            """.trimIndent()
        ).param("id", partnerId).query(Long::class.java).single()
        if (linkedHistory > 0) {
            jdbcClient.sql("UPDATE partners SET is_active = FALSE WHERE id = :id").param("id", partnerId).update()
            return SimpleOkResponse(message = "Trạm đã có lịch sử đổi cây nên được chuyển sang trạng thái tạm ngưng")
        }
        jdbcClient.sql("DELETE FROM plant_items WHERE partner_id = :id AND status <> 'redeemed'")
            .param("id", partnerId).update()
        jdbcClient.sql("DELETE FROM partner_staffs WHERE partner_id = :id").param("id", partnerId).update()
        jdbcClient.sql("DELETE FROM partners WHERE id = :id").param("id", partnerId).update()
        return SimpleOkResponse(message = "Đã xóa trạm đối tác")
    }

    @Transactional
    fun updatePlantFull(plantId: Long, req: UpsertPlantCatalogRequest): SimpleOkResponse {
        val code = plantCode(plantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy loại cây")
        if (req.active == true && PlantProposalCode.isProposal(code)) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "PLANT_NOT_APPROVED",
                "Cây đang chờ Admin duyệt nên chưa thể hiển thị trong cửa hàng đổi thưởng",
            )
        }

        req.name?.trim()?.takeIf { it.isNotEmpty() }?.let {
            jdbcClient.sql("UPDATE plants SET name = :v WHERE id = :id").param("v", it).param("id", plantId).update()
        }
        req.pointsCost?.takeIf { it > 0 }?.let {
            jdbcClient.sql("UPDATE plants SET points_required = :v WHERE id = :id").param("v", it).param("id", plantId).update()
        }
        if (req.characteristics != null) {
            jdbcClient.sql("UPDATE plants SET description = :v WHERE id = :id")
                .param("v", req.characteristics.trim()).param("id", plantId).update()
        }
        if (req.benefits != null) {
            jdbcClient.sql("UPDATE plants SET benefits = :v WHERE id = :id")
                .param("v", req.benefits.trim()).param("id", plantId).update()
        }
        if (req.care != null) {
            jdbcClient.sql("UPDATE plants SET care_guide = :v WHERE id = :id")
                .param("v", req.care.trim()).param("id", plantId).update()
        }
        if (!req.imageUrl.isNullOrBlank()) {
            jdbcClient.sql("UPDATE plants SET image_url = :v WHERE id = :id")
                .param("v", req.imageUrl.trim()).param("id", plantId).update()
        }
        if (req.active != null) {
            jdbcClient.sql("UPDATE plants SET is_active = :v WHERE id = :id")
                .param("v", req.active).param("id", plantId).update()
        }
        return SimpleOkResponse(message = "Đã lưu thông tin cây xanh")
    }

    @Transactional
    fun updatePlantByManager(user: AuthenticatedUser, plantId: Long, req: UpsertPlantCatalogRequest): SimpleOkResponse {
        val partnerId = partnerService.resolveManagerPartnerId(user, null)
        val code = plantCode(plantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy loại cây")
        if (!PlantProposalCode.isProposal(code)) return updatePlantFull(plantId, req)

        // Đề xuất chờ duyệt: chỉ tiệm đã gửi được sửa, và không tự bật hiển thị được
        if (user.role != "admin" && PlantProposalCode.partnerOf(code) != partnerId) {
            throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy loại cây")
        }
        req.name?.trim()?.takeIf { it.isNotEmpty() }?.let { ensurePlantNameAvailable(it, excludeId = plantId) }
        updatePlantFull(plantId, req.copy(active = null))
        return SimpleOkResponse(message = "Đã lưu đề xuất (đang chờ Admin duyệt)")
    }

    private fun plantCode(plantId: Long): String? =
        jdbcClient.sql("SELECT code FROM plants WHERE id = :id")
            .param("id", plantId).query(String::class.java).optional().orElse(null)

    /** Tránh danh mục bị trùng tên (không phân biệt hoa thường), tính cả đề xuất đang chờ duyệt. */
    private fun ensurePlantNameAvailable(name: String, excludeId: Long? = null) {
        val dup = jdbcClient.sql(
            "SELECT COUNT(*) FROM plants WHERE LOWER(TRIM(name)) = LOWER(:name) AND id <> :excludeId"
        ).param("name", name.trim()).param("excludeId", excludeId ?: -1L)
            .query(Long::class.java).single()
        if (dup > 0) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "PLANT_NAME_EXISTS",
                "Đã có loại cây \"${name.trim()}\" trong danh mục hoặc đang chờ duyệt",
            )
        }
    }

    @Transactional
    fun proposePlant(user: AuthenticatedUser, req: ProposePlantRequest): PlantProposalResponse {
        val partnerId = partnerService.resolveManagerPartnerId(user, null)
        val name = req.name.trim()
        if (name.length !in 2..100) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_NAME", "Tên cây gồm 2–100 ký tự")
        }
        val points = req.pointsCost
        if (points == null || points <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_POINTS", "Điểm đổi phải lớn hơn 0")
        }
        val pendingCount = jdbcClient.sql("SELECT COUNT(*) FROM plants WHERE code LIKE :like")
            .param("like", PlantProposalCode.likeForPartner(partnerId)).query(Long::class.java).single()
        if (pendingCount >= MAX_PENDING_PROPOSALS) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "TOO_MANY_PROPOSALS",
                "Tiệm đang có $pendingCount đề xuất chờ duyệt. Hãy đợi Admin duyệt trước khi đề xuất thêm.",
            )
        }
        ensurePlantNameAvailable(name)

        val plantId = jdbcClient.sql(
            """
            INSERT INTO plants (code, name, description, benefits, care_guide, image_url, points_required, is_active)
            VALUES (:code, :name, :description, :benefits, :care, :imageUrl, :points, FALSE)
            RETURNING id
            """.trimIndent()
        )
            .param("code", PlantProposalCode.forProposal(partnerId, name))
            .param("name", name)
            .param("description", req.characteristics?.trim()?.takeIf { it.isNotEmpty() })
            .param("benefits", req.benefits?.trim()?.takeIf { it.isNotEmpty() })
            .param("care", req.care?.trim()?.takeIf { it.isNotEmpty() })
            .param("imageUrl", req.imageUrl?.trim()?.takeIf { it.isNotEmpty() })
            .param("points", points)
            .query(Long::class.java)
            .single()
        return PlantProposalResponse(
            message = "Đã gửi đề xuất \"$name\". Cây sẽ xuất hiện sau khi Admin duyệt.",
            plantId = plantId,
            approvalStatus = "pending",
        )
    }

    @Transactional
    fun approvePlant(adminId: Long, plantId: Long): SimpleOkResponse {
        val (code, name) = lockProposal(plantId)
        jdbcClient.sql("UPDATE plants SET code = :code, is_active = TRUE WHERE id = :id")
            .param("code", PlantProposalCode.forApproved(name))
            .param("id", plantId)
            .update()
        writePlantReviewAudit(adminId, "APPROVE_PLANT", plantId, code, name, null)
        return SimpleOkResponse(message = "Đã duyệt \"$name\". Cây đã hiện trong danh mục, các tiệm có thể nhập chậu.")
    }

    @Transactional
    fun rejectPlant(adminId: Long, plantId: Long, note: String?): SimpleOkResponse {
        val (code, name) = lockProposal(plantId)
        val cleanNote = note?.trim()?.takeIf { it.isNotEmpty() }
        jdbcClient.sql("DELETE FROM plants WHERE id = :id").param("id", plantId).update()
        writePlantReviewAudit(adminId, "REJECT_PLANT", plantId, code, name, cleanNote)
        return SimpleOkResponse(message = "Đã từ chối và xóa đề xuất \"$name\"")
    }

    private fun lockProposal(plantId: Long): Pair<String, String> {
        val row = jdbcClient.sql("SELECT code, name FROM plants WHERE id = :id FOR UPDATE")
            .param("id", plantId)
            .query { rs, _ -> rs.getString("code") to rs.getString("name") }
            .optional()
            .orElseThrow { ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy loại cây") }
        if (!PlantProposalCode.isProposal(row.first)) {
            throw ApiException(HttpStatus.CONFLICT, "PLANT_NOT_PENDING", "Cây này không ở trạng thái chờ duyệt")
        }
        return row
    }

    /** Ghi vào bảng audit_logs có sẵn (lưu cả tên/mã vì đề xuất bị từ chối sẽ bị xóa). */
    private fun writePlantReviewAudit(adminId: Long, action: String, plantId: Long, code: String, name: String, note: String?) {
        jdbcClient.sql(
            """
            INSERT INTO audit_logs (admin_id, action, target_table, target_id, detail)
            VALUES (:adminId, :action, 'plants', :plantId,
                    jsonb_build_object('code', CAST(:code AS TEXT), 'name', CAST(:name AS TEXT),
                                       'proposed_by_partner_id', CAST(:partnerId AS BIGINT), 'note', CAST(:note AS TEXT)))
            """.trimIndent()
        )
            .param("adminId", adminId)
            .param("action", action)
            .param("plantId", plantId)
            .param("code", code)
            .param("name", name)
            .param("partnerId", PlantProposalCode.partnerOf(code))
            .param("note", note)
            .update()
    }

    @Transactional
    fun deleteOrArchivePlant(plantId: Long): SimpleOkResponse {
        jdbcClient.sql("UPDATE plants SET is_active = FALSE WHERE id = :id").param("id", plantId).update()
        return SimpleOkResponse(message = "Đã ẩn cây khỏi danh mục đổi thưởng")
    }

    @Transactional
    fun deleteCollectionPoint(pointId: Long): SimpleOkResponse {
        jdbcClient.sql("DELETE FROM collection_points WHERE id = :id").param("id", pointId).update()
        return SimpleOkResponse(message = "Đã xóa điểm thu gom")
    }
}
