package com.ecosnap.auth

import com.ecosnap.config.AppProperties
import com.ecosnap.storage.StorageService
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant
import java.time.LocalDateTime

@Repository
class AuthRepository(
    private val jdbcClient: JdbcClient,
    private val properties: AppProperties,
    private val storageService: StorageService,
) {
    data class UserRecord(
        val id: Long,
        val username: String,
        val email: String,
        val passwordHash: String,
        val fullName: String?,
        val phone: String?,
        val avatarUrl: String?,
        val role: String,
        val isConfirmed: Boolean,
        val isActive: Boolean,
        val partnerId: Long?,
        val partnerName: String?,
        val partnerAddress: String?,
        val staffRole: String?,
        val adminLevel: String?,
        val totalPoints: Int?,
        val lifetimePoints: Int?,
        val pointsToday: Int?,
        val dailyPointsCap: Int?,
        val totalScans: Int?,
    ) {
        fun toSummary(): UserSummary = UserSummary(
            id = id,
            username = username,
            email = email,
            fullName = fullName,
            phone = phone,
            avatarUrl = avatarUrl,
            role = role,
            isConfirmed = isConfirmed,
            isLocked = !isActive,
            partnerId = partnerId,
            partnerName = partnerName,
            partnerAddress = partnerAddress,
            staffRole = staffRole,
            adminLevel = adminLevel,
            totalPoints = totalPoints,
            lifetimePoints = lifetimePoints,
            pointsToday = pointsToday,
            dailyPointsCap = dailyPointsCap,
            totalScans = totalScans,
        )
    }

    data class OtpRecord(
        val id: Long,
        val code: String,
        val expiresAt: LocalDateTime,
        val used: Boolean,
        val attempts: Int = 0,
    )

    private val profileSelect = """
        SELECT u.id, u.username, u.email, u.password_hash, u.full_name, u.phone, u.avatar_url,
               u.role, u.is_confirmed, u.is_active,
               c.total_points, c.lifetime_points,
               ps.partner_id, pt.name AS partner_name, pt.address AS partner_address, ps.staff_role,
               a.admin_level,
               COALESCE(dsl.points_today, 0) AS points_today,
               (SELECT COUNT(*) FROM scans s WHERE s.user_id = u.id AND s.deleted_at IS NULL) AS total_scans
        FROM users u
        LEFT JOIN customers c          ON c.user_id = u.id
        LEFT JOIN partner_staffs ps    ON ps.user_id = u.id
        LEFT JOIN partners pt          ON pt.id = ps.partner_id
        LEFT JOIN admins a             ON a.user_id = u.id
        LEFT JOIN daily_scan_limits dsl ON dsl.user_id = u.id AND dsl.scan_date = CURRENT_DATE
    """.trimIndent()

    fun existsByUsernameOrEmail(username: String, email: String): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM users WHERE LOWER(username) = LOWER(:username) OR LOWER(email) = LOWER(:email)")
            .param("username", username)
            .param("email", email)
            .query(Long::class.java)
            .single() > 0

    fun existsByUsername(username: String): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM users WHERE LOWER(username) = LOWER(:username)")
            .param("username", username)
            .query(Long::class.java)
            .single() > 0

    fun existsByEmail(email: String): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM users WHERE LOWER(email) = LOWER(:email)")
            .param("email", email)
            .query(Long::class.java)
            .single() > 0

    fun existsByEmailExcludingUser(email: String, excludeUserId: Long): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM users WHERE LOWER(email) = LOWER(:email) AND id <> :userId")
            .param("email", email)
            .param("userId", excludeUserId)
            .query(Long::class.java)
            .single() > 0

    fun insertUser(
        username: String,
        email: String,
        passwordHash: String,
        fullName: String?,
        role: String = "user",
        isConfirmed: Boolean = true,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO users (username, email, password_hash, full_name, role, is_confirmed)
            VALUES (:username, :email, :passwordHash, :fullName, :role, :isConfirmed)
            RETURNING id
            """.trimIndent()
        )
            .param("username", username)
            .param("email", email)
            .param("passwordHash", passwordHash)
            .param("fullName", fullName)
            .param("role", role)
            .param("isConfirmed", isConfirmed)
            .query(Long::class.java)
            .single()

    fun insertCustomerProfile(userId: Long) {
        jdbcClient.sql("INSERT INTO customers (user_id, total_points, lifetime_points) VALUES (:userId, 0, 0)")
            .param("userId", userId)
            .update()
    }

    fun findById(id: Long): UserRecord? =
        jdbcClient.sql("$profileSelect WHERE u.id = :id AND u.deleted_at IS NULL LIMIT 1")
            .param("id", id)
            .query { rs, _ -> mapUser(rs) }
            .optional()
            .orElse(null)

    fun findByUsername(username: String): UserRecord? =
        jdbcClient.sql("$profileSelect WHERE LOWER(u.username) = LOWER(:username) AND u.deleted_at IS NULL LIMIT 1")
            .param("username", username)
            .query { rs, _ -> mapUser(rs) }
            .optional()
            .orElse(null)

    fun findByUsernameOrEmail(identifier: String): UserRecord? =
        jdbcClient.sql(
            "$profileSelect WHERE (LOWER(u.username) = LOWER(:id) OR LOWER(u.email) = LOWER(:id)) AND u.deleted_at IS NULL LIMIT 1"
        )
            .param("id", identifier)
            .query { rs, _ -> mapUser(rs) }
            .optional()
            .orElse(null)

    data class OtpIssueStats(val secondsSinceLast: Long?, val sentLastHour: Long)

    /**
     * Thống kê số mã đã gửi cho (email, purpose) trong 1 giờ qua để chặn spam gửi mã.
     * Giữ advisory lock theo (email, purpose) tới hết transaction để các request song song
     * không cùng vượt qua bước kiểm tra.
     */
    fun lockAndGetOtpIssueStats(email: String, purpose: String): OtpIssueStats {
        val cleanEmail = email.trim().lowercase()
        jdbcClient.sql("SELECT pg_advisory_xact_lock(hashtext(:key))")
            .param("key", "otp:$purpose:$cleanEmail")
            .query { _, _ -> 1 }
            .list()
        return jdbcClient.sql(
            """
            SELECT FLOOR(EXTRACT(EPOCH FROM (NOW() - MAX(created_at))))::bigint AS seconds_since_last,
                   COUNT(*) AS sent_last_hour
            FROM email_codes
            WHERE email = :email AND purpose = :purpose AND created_at > NOW() - INTERVAL '1 hour'
            """.trimIndent()
        )
            .param("email", cleanEmail)
            .param("purpose", purpose)
            .query { rs, _ ->
                OtpIssueStats(
                    secondsSinceLast = rs.getObject("seconds_since_last")?.let { (it as Number).toLong() },
                    sentLastHour = rs.getLong("sent_last_hour"),
                )
            }
            .single()
    }

    fun lockLatestActiveOtp(email: String, purpose: String): OtpRecord? =
        jdbcClient.sql(
            """
            SELECT id, code, expires_at, used, attempts
            FROM email_codes
            WHERE email = :email AND purpose = :purpose AND used = FALSE AND expires_at > NOW()
            ORDER BY id DESC
            LIMIT 1
            FOR UPDATE
            """.trimIndent()
        )
            .param("email", email.trim().lowercase())
            .param("purpose", purpose)
            .query { rs, _ ->
                OtpRecord(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    expiresAt = rs.getTimestamp("expires_at").toLocalDateTime(),
                    used = rs.getBoolean("used"),
                    attempts = rs.getInt("attempts"),
                )
            }
            .optional()
            .orElse(null)

    fun recordFailedOtpAttempt(otpId: Long, rawOtpToRedact: String, lockNow: Boolean) {
        if (lockNow) {
            jdbcClient.sql(
                """
                UPDATE email_codes
                SET attempts = attempts + 1,
                    used = TRUE,
                    code = 'LOCKED',
                    subject = REPLACE(subject, :rawCode, '******'),
                    body = REPLACE(body, :rawCode, '******')
                WHERE id = :id
                """.trimIndent()
            )
                .param("rawCode", rawOtpToRedact)
                .param("id", otpId)
                .update()
        } else {
            jdbcClient.sql("UPDATE email_codes SET attempts = attempts + 1 WHERE id = :id")
                .param("id", otpId)
                .update()
        }
    }

    fun markOtpUsed(otpId: Long, rawOtpToRedact: String) {
        jdbcClient.sql(
            """
            UPDATE email_codes
            SET used = TRUE,
                code = 'USED',
                subject = REPLACE(subject, :rawCode, '******'),
                body = REPLACE(body, :rawCode, '******')
            WHERE id = :id
            """.trimIndent()
        )
            .param("rawCode", rawOtpToRedact)
            .param("id", otpId)
            .update()
    }

    fun markUserConfirmed(email: String) {
        jdbcClient.sql("UPDATE users SET is_confirmed = TRUE WHERE LOWER(email) = LOWER(:email)")
            .param("email", email.trim())
            .update()
    }

    fun updatePassword(userId: Long, passwordHash: String) {
        jdbcClient.sql("UPDATE users SET password_hash = :hash WHERE id = :id")
            .param("hash", passwordHash)
            .param("id", userId)
            .update()
    }

    fun updateProfile(userId: Long, fullName: String?, phone: String?, email: String) {
        jdbcClient.sql("UPDATE users SET full_name = :name, phone = :phone, email = :email WHERE id = :id")
            .param("name", fullName)
            .param("phone", phone)
            .param("email", email)
            .param("id", userId)
            .update()
    }

    fun updateAvatar(userId: Long, relativePath: String) {
        jdbcClient.sql("UPDATE users SET avatar_url = :path WHERE id = :id")
            .param("path", relativePath)
            .param("id", userId)
            .update()
    }

    fun insertSession(userId: Long, tokenHash: String, deviceInfo: String?, expiresAt: Instant) {
        jdbcClient.sql(
            """
            INSERT INTO sessions (user_id, token_hash, device_info, expires_at)
            VALUES (:userId, :tokenHash, :deviceInfo, :expiresAt)
            """.trimIndent()
        )
            .param("userId", userId)
            .param("tokenHash", tokenHash)
            .param("deviceInfo", deviceInfo?.take(255))
            .param("expiresAt", Timestamp.from(expiresAt))
            .update()
    }

    fun revokeSession(tokenHash: String) {
        jdbcClient.sql("UPDATE sessions SET revoked = TRUE WHERE token_hash = :tokenHash")
            .param("tokenHash", tokenHash)
            .update()
    }

    fun revokeAllUserSessions(userId: Long) {
        jdbcClient.sql("UPDATE sessions SET revoked = TRUE WHERE user_id = :userId")
            .param("userId", userId)
            .update()
    }

    private fun resolveAvatarUrl(raw: String?): String? {
        if (raw.isNullOrBlank()) return null
        if (raw.startsWith("http://") || raw.startsWith("https://")) return raw
        if (raw.startsWith("/")) return "${properties.normalizedBaseUrl()}$raw"
        return storageService.urlFor(raw)
    }

    private fun mapUser(rs: ResultSet): UserRecord = UserRecord(
        id = rs.getLong("id"),
        username = rs.getString("username"),
        email = rs.getString("email"),
        passwordHash = rs.getString("password_hash"),
        fullName = rs.getString("full_name"),
        phone = rs.getString("phone"),
        avatarUrl = resolveAvatarUrl(rs.getString("avatar_url")),
        role = rs.getString("role"),
        isConfirmed = rs.getBoolean("is_confirmed"),
        isActive = rs.getBoolean("is_active"),
        partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
        partnerName = rs.getString("partner_name"),
        partnerAddress = rs.getString("partner_address"),
        staffRole = rs.getString("staff_role"),
        adminLevel = rs.getString("admin_level"),
        totalPoints = rs.getObject("total_points")?.let { (it as Number).toInt() },
        lifetimePoints = rs.getObject("lifetime_points")?.let { (it as Number).toInt() },
        pointsToday = rs.getObject("points_today")?.let { (it as Number).toInt() },
        dailyPointsCap = properties.scan.dailyPointsCap,
        totalScans = rs.getObject("total_scans")?.let { (it as Number).toInt() },
    )
}
