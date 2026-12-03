package com.ecosnap.auth

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.Instant

@Repository
class AuthRepository(
    private val jdbcClient: JdbcClient,
) {
    data class UserRecord(
        val id: Long,
        val username: String,
        val email: String,
        val passwordHash: String,
        val fullName: String?,
        val avatarUrl: String?,
        val role: String,
        val isActive: Boolean,
        val partnerId: Long?,
        val staffRole: String?,
        val adminLevel: String?,
        val totalPoints: Int?,
        val lifetimePoints: Int?,
    ) {
        fun toSummary(): UserSummary = UserSummary(
            id = id,
            username = username,
            email = email,
            fullName = fullName,
            avatarUrl = avatarUrl,
            role = role,
            partnerId = partnerId,
            staffRole = staffRole,
            adminLevel = adminLevel,
            totalPoints = totalPoints,
            lifetimePoints = lifetimePoints,
        )
    }

    private val profileSelect = """
        SELECT u.id, u.username, u.email, u.password_hash, u.full_name, u.avatar_url,
               u.role, u.is_active,
               c.total_points, c.lifetime_points, ps.partner_id, ps.staff_role, a.admin_level
        FROM users u
        LEFT JOIN customers c       ON c.user_id = u.id
        LEFT JOIN partner_staffs ps ON ps.user_id = u.id
        LEFT JOIN admins a          ON a.user_id = u.id
    """.trimIndent()

    fun existsByUsernameOrEmail(username: String, email: String): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM users WHERE username = :username OR email = :email")
            .param("username", username)
            .param("email", email)
            .query(Long::class.java)
            .single() > 0

    fun insertUser(
        username: String,
        email: String,
        passwordHash: String,
        fullName: String?,
        role: String = "user",
    ): Long {
        val keyHolder = GeneratedKeyHolder()
        jdbcClient.sql(
            """
            INSERT INTO users (username, email, password_hash, full_name, role)
            VALUES (:username, :email, :passwordHash, :fullName, :role)
            """.trimIndent()
        )
            .param("username", username)
            .param("email", email)
            .param("passwordHash", passwordHash)
            .param("fullName", fullName)
            .param("role", role)
            .update(keyHolder)
        return keyHolder.key!!.toLong()
    }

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
        jdbcClient.sql("$profileSelect WHERE u.username = :username AND u.deleted_at IS NULL LIMIT 1")
            .param("username", username)
            .query { rs, _ -> mapUser(rs) }
            .optional()
            .orElse(null)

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
        jdbcClient.sql("UPDATE sessions SET revoked = 1 WHERE token_hash = :tokenHash")
            .param("tokenHash", tokenHash)
            .update()
    }

    fun revokeAllUserSessions(userId: Long) {
        jdbcClient.sql("UPDATE sessions SET revoked = 1 WHERE user_id = :userId")
            .param("userId", userId)
            .update()
    }

    private fun mapUser(rs: ResultSet): UserRecord = UserRecord(
        id = rs.getLong("id"),
        username = rs.getString("username"),
        email = rs.getString("email"),
        passwordHash = rs.getString("password_hash"),
        fullName = rs.getString("full_name"),
        avatarUrl = rs.getString("avatar_url"),
        role = rs.getString("role"),
        isActive = rs.getBoolean("is_active"),
        partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
        staffRole = rs.getString("staff_role"),
        adminLevel = rs.getString("admin_level"),
        totalPoints = rs.getObject("total_points")?.let { (it as Number).toInt() },
        lifetimePoints = rs.getObject("lifetime_points")?.let { (it as Number).toInt() },
    )
}
