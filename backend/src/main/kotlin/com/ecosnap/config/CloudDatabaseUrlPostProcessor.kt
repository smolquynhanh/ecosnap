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
 * Đổi `DATABASE_URL` / `DB_URL` dạng `postgres://user:pass@host/db` sang JDBC trước khi HikariCP và Flyway khởi tạo.
 *
 * Với Neon: chuyển endpoint `-pooler` về direct vì PgBouncer transaction mode không giữ được
 * `pg_advisory_lock` của Flyway và `SET TIME ZONE` cấp session. Muốn dùng pooler thì đặt `NEON_USE_POOLER=true`.
 */
class CloudDatabaseUrlPostProcessor : ApplicationContextInitializer<ConfigurableApplicationContext> {

    private val log = LoggerFactory.getLogger(javaClass)

    override fun initialize(applicationContext: ConfigurableApplicationContext) {
        val env = applicationContext.environment
        val rawCandidate = env.getProperty("DATABASE_URL")?.takeIf { it.isNotBlank() }
            ?: env.getProperty("DB_URL")?.takeIf { it.isNotBlank() }
            ?: env.getProperty("spring.datasource.url")?.takeIf { it.isNotBlank() }
            ?: return

        val allowNeonPooler = env.getProperty("NEON_USE_POOLER")?.trim()?.equals("true", ignoreCase = true) == true
        val parsed = parseCloudPostgresUrl(rawCandidate, allowNeonPooler) ?: return
        val overrides = linkedMapOf<String, Any>(
            "spring.datasource.url" to parsed.jdbcUrl,
        )
        if (!parsed.username.isNullOrBlank()) {
            overrides["spring.datasource.username"] = parsed.username
        }
        if (parsed.password != null) {
            overrides["spring.datasource.password"] = parsed.password
        }
        if (parsed.isNeon) {
            overrides["spring.datasource.hikari.maximum-pool-size"] =
                env.getProperty("DB_POOL_MAX_SIZE")?.takeIf { it.isNotBlank() } ?: "5"
            overrides["spring.datasource.hikari.minimum-idle"] =
                env.getProperty("DB_POOL_MIN_IDLE")?.takeIf { it.isNotBlank() } ?: "0"
            overrides["spring.datasource.hikari.connection-timeout"] = "30000"
            overrides["spring.datasource.hikari.idle-timeout"] = "30000"
            overrides["spring.datasource.hikari.max-lifetime"] = "300000"
        }
        env.propertySources.addFirst(MapPropertySource("cloudDatabaseUrlOverrides", overrides))
        if (parsed.isNeon) {
            log.info("EcoSnap DB: Configured Neon PostgreSQL JDBC endpoint ({})", parsed.host)
        }
    }

    data class ParsedJdbcConfig(
        val jdbcUrl: String,
        val username: String?,
        val password: String?,
        val host: String = "",
        val isNeon: Boolean = false,
    )

    companion object {
        fun parseCloudPostgresUrl(rawUrl: String, allowNeonPooler: Boolean = false): ParsedJdbcConfig? {
            val unwrapped = unwrapPsqlAndQuotes(rawUrl)
            var isJdbcInput = false
            val normalizedUri = when {
                unwrapped.startsWith("postgres://", ignoreCase = true) ->
                    "postgresql://" + unwrapped.substring("postgres://".length)
                unwrapped.startsWith("postgresql://", ignoreCase = true) ->
                    unwrapped
                unwrapped.startsWith("jdbc:postgresql://", ignoreCase = true) -> {
                    isJdbcInput = true
                    unwrapped.substring("jdbc:".length)
                }
                else -> return null
            }

            val uri = runCatching { URI(normalizedUri) }.getOrNull() ?: return null
            val rawHost = uri.host ?: return null
            val isNeon = rawHost.endsWith(".neon.tech", ignoreCase = true)

            if (isJdbcInput && uri.rawUserInfo.isNullOrBlank() && !isNeon) {
                return null
            }

            val finalHost = if (isNeon && !allowNeonPooler) {
                stripNeonPoolerSuffix(rawHost)
            } else {
                rawHost
            }
            val usingNeonPooler = isNeon && allowNeonPooler && isNeonPoolerHost(finalHost)

            val portPart = if (uri.port > 0) ":${uri.port}" else ""
            val pathPart = uri.rawPath?.takeIf { it.isNotEmpty() } ?: "/ecosnap"
            val queryPart = normalizeQuery(uri.rawQuery, isNeon = isNeon, usingNeonPooler = usingNeonPooler)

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
                jdbcUrl = "jdbc:postgresql://$finalHost$portPart$pathPart$queryPart",
                username = user,
                password = pass,
                host = finalHost,
                isNeon = isNeon,
            )
        }

        private fun unwrapPsqlAndQuotes(rawUrl: String): String {
            var s = rawUrl.trim()
            if (s.startsWith("psql ", ignoreCase = true)) {
                s = s.substring(5).trim()
            }
            if (s.length >= 2 && ((s.startsWith("'") && s.endsWith("'")) || (s.startsWith("\"") && s.endsWith("\"")))) {
                s = s.substring(1, s.length - 1).trim()
            }
            return s
        }

        private fun isNeonPoolerHost(host: String): Boolean {
            val dotIdx = host.indexOf('.')
            if (dotIdx <= 0) return false
            return host.substring(0, dotIdx).endsWith("-pooler", ignoreCase = true)
        }

        private fun stripNeonPoolerSuffix(host: String): String {
            val dotIdx = host.indexOf('.')
            if (dotIdx <= 0) return host
            val firstLabel = host.substring(0, dotIdx)
            if (!firstLabel.endsWith("-pooler", ignoreCase = true)) return host
            val directLabel = firstLabel.substring(0, firstLabel.length - "-pooler".length)
            return if (directLabel.isNotEmpty()) directLabel + host.substring(dotIdx) else host
        }

        private fun normalizeQuery(rawQuery: String?, isNeon: Boolean, usingNeonPooler: Boolean): String {
            if (!isNeon) {
                return rawQuery?.takeIf { it.isNotEmpty() }?.let { "?$it" }.orEmpty()
            }

            val params = rawQuery
                ?.split('&')
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                ?.filterNot { param ->
                    val key = param.substringBefore('=').trim()
                    key.equals("channel_binding", ignoreCase = true)
                }
                ?.toMutableList()
                ?: mutableListOf()

            val hasSslMode = params.any { it.substringBefore('=').trim().equals("sslmode", ignoreCase = true) }
            if (!hasSslMode) {
                params.add("sslmode=require")
            }

            if (usingNeonPooler) {
                val hasPrepareThreshold = params.any {
                    it.substringBefore('=').trim().equals("prepareThreshold", ignoreCase = true)
                }
                if (!hasPrepareThreshold) {
                    params.add("prepareThreshold=0")
                }
            }

            return if (params.isEmpty()) "" else "?" + params.joinToString("&")
        }

        private fun urlDecode(value: String): String =
            URLDecoder.decode(value, StandardCharsets.UTF_8)
    }
}

/** Chặn cấu hình không an toàn ở profile `prod` và tạo admin đầu tiên từ `INITIAL_ADMIN_EMAIL` / `INITIAL_ADMIN_PASSWORD`. */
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
