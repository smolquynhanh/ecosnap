package com.ecosnap.config

import org.slf4j.LoggerFactory
import org.springframework.boot.ApplicationArguments
import org.springframework.boot.ApplicationRunner
import org.springframework.context.ApplicationContextInitializer
import org.springframework.context.ConfigurableApplicationContext
import org.springframework.core.annotation.Order
import org.springframework.core.env.Environment
import org.springframework.core.env.MapPropertySource
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Component
import java.net.URI
import java.net.URLDecoder
import java.nio.charset.StandardCharsets

/**
 * Tự động chuẩn hóa chuỗi kết nối Cloud PostgreSQL (`DATABASE_URL` hoặc `DB_URL`) từ Neon, Supabase,
 * Render hoặc Railway dạng `postgres://user:pass@host:port/db?sslmode=require` (hoặc `postgresql://...`)
 * sang chuẩn JDBC `jdbc:postgresql://host:port/db?sslmode=require` kèm tách `username` / `password`
 * ngay trước khi HikariCP DataSource và Flyway khởi tạo.
 */
class CloudDatabaseUrlPostProcessor : ApplicationContextInitializer<ConfigurableApplicationContext> {

    override fun initialize(applicationContext: ConfigurableApplicationContext) {
        val env = applicationContext.environment
        val rawCandidate = env.getProperty("DATABASE_URL")?.takeIf { it.isNotBlank() }
            ?: env.getProperty("DB_URL")?.takeIf { it.isNotBlank() }
            ?: env.getProperty("spring.datasource.url")?.takeIf { it.isNotBlank() }
            ?: return

        val parsed = parseCloudPostgresUrl(rawCandidate) ?: return
        val overrides = linkedMapOf<String, Any>(
            "spring.datasource.url" to parsed.jdbcUrl,
        )
        if (!parsed.username.isNullOrBlank()) {
            overrides["spring.datasource.username"] = parsed.username
        }
        if (parsed.password != null) {
            overrides["spring.datasource.password"] = parsed.password
        }
        env.propertySources.addFirst(MapPropertySource("cloudDatabaseUrlOverrides", overrides))
    }

    data class ParsedJdbcConfig(
        val jdbcUrl: String,
        val username: String?,
        val password: String?,
    )

    companion object {
        fun parseCloudPostgresUrl(rawUrl: String): ParsedJdbcConfig? {
            val trimmed = rawUrl.trim()
            val normalizedUri = when {
                trimmed.startsWith("postgres://", ignoreCase = true) ->
                    "postgresql://" + trimmed.substring("postgres://".length)
                trimmed.startsWith("postgresql://", ignoreCase = true) ->
                    trimmed
                trimmed.startsWith("jdbc:postgresql://", ignoreCase = true) -> {
                    val withoutJdbc = trimmed.substring("jdbc:".length)
                    val probe = runCatching { URI(withoutJdbc) }.getOrNull()
                    if (probe?.userInfo.isNullOrBlank()) return null
                    withoutJdbc
                }
                else -> return null
            }

            val uri = URI(normalizedUri)
            val host = uri.host ?: return null
            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val pathPart = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/ecosnap"
            val queryPart = uri.rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()

            var user: String? = null
            var pass: String? = null
            val rawUserInfo = uri.rawUserInfo
            if (!rawUserInfo.isNullOrEmpty()) {
                val colonIdx = rawUserInfo.indexOf(':')
                if (colonIdx >= 0) {
                    user = urlDecode(rawUserInfo.substring(0, colonIdx))
                    pass = urlDecode(rawUserInfo.substring(colonIdx + 1))
                } else {
                    user = urlDecode(rawUserInfo)
                }
            }

            return ParsedJdbcConfig(
                jdbcUrl = "jdbc:postgresql://$host$portPart$pathPart$queryPart",
                username = user,
                password = pass,
            )
        }

        private fun urlDecode(value: String): String =
            URLDecoder.decode(value, StandardCharsets.UTF_8)
    }
}

/**
 * Kiểm tra cấu hình bảo mật khi chạy profile `prod` và hỗ trợ khởi tạo tài khoản Super Admin đầu tiên
 * thông qua biến môi trường `INITIAL_ADMIN_EMAIL` / `INITIAL_ADMIN_PASSWORD` khi tắt `DEMO_BOOTSTRAP`.
 */
@Component
@Order(0)
class ProductionStartupGuard(
    private val env: Environment,
    private val properties: AppProperties,
    private val jdbcClient: JdbcClient,
    private val passwordEncoder: PasswordEncoder,
) : ApplicationRunner {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun run(args: ApplicationArguments) {
        val activeProfiles = env.activeProfiles.map { it.lowercase() }.toSet()
        if ("prod" in activeProfiles || "production" in activeProfiles) {
            val secret = properties.jwt.secret.trim()
            val placeholderSecrets = setOf(
                AppProperties.DEV_FALLBACK_JWT_SECRET,
                "doi-thanh-chuoi-bi-mat-ngau-nhien-toi-thieu-32-ky-tu",
            )
            if (secret in placeholderSecrets || secret.toByteArray(StandardCharsets.UTF_8).size < 32) {
                throw IllegalStateException(
                    "CẤU HÌNH PRODUCTION KHÔNG AN TOÀN: Phải đặt biến môi trường JWT_SECRET dài tối thiểu 32 byte (khác chuỗi mẫu mặc định)."
                )
            }
        }

        bootstrapInitialAdminIfConfigured()
    }

    private fun bootstrapInitialAdminIfConfigured() {
        val email = properties.bootstrapAdmin.email.trim().lowercase()
        val rawPass = properties.bootstrapAdmin.password
        if (email.isEmpty() || rawPass.isBlank()) return

        if (rawPass.length < 8) {
            log.warn("Bỏ qua INITIAL_ADMIN_EMAIL vì INITIAL_ADMIN_PASSWORD ngắn hơn 8 ký tự.")
            return
        }

        val existingId = jdbcClient.sql("SELECT id FROM users WHERE LOWER(email) = LOWER(:email) LIMIT 1")
            .param("email", email)
            .query(Long::class.java)
            .optional()
            .orElse(null)

        if (existingId != null) return

        val baseUsername = properties.bootstrapAdmin.username.trim().lowercase().ifEmpty { "admin" }
        val usernameTaken = jdbcClient.sql("SELECT COUNT(*) FROM users WHERE LOWER(username) = LOWER(:u)")
            .param("u", baseUsername)
            .query(Long::class.java)
            .single() > 0
        val finalUsername = if (usernameTaken) "${baseUsername}_root" else baseUsername

        val userId = jdbcClient.sql(
            """
            INSERT INTO users (username, email, password_hash, full_name, role, is_confirmed, is_active)
            VALUES (:u, :e, :p, :n, 'admin', TRUE, TRUE)
            RETURNING id
            """.trimIndent()
        )
            .param("u", finalUsername)
            .param("e", email)
            .param("p", passwordEncoder.encode(rawPass))
            .param("n", properties.bootstrapAdmin.fullName.trim().ifEmpty { "EcoSnap Administrator" })
            .query(Long::class.java)
            .single()

        jdbcClient.sql(
            "INSERT INTO admins (user_id, admin_level) VALUES (:id, 'super_admin') ON CONFLICT (user_id) DO NOTHING"
        ).param("id", userId).update()

        log.info("EcoSnap Bootstrap: Created initial super_admin account '{}' ({})", finalUsername, email)
    }
}
