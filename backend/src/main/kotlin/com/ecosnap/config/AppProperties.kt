package com.ecosnap.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app")
data class AppProperties(
    val publicBaseUrl: String = "http://localhost:3000",
    val uploadDir: String = "./uploads",
    val corsAllowedOrigins: String = "*",
    val mail: MailProperties = MailProperties(),
    val jwt: JwtProperties = JwtProperties(),
    val scan: ScanProperties = ScanProperties(),
    val reward: RewardProperties = RewardProperties(),
    val bootstrapAdmin: BootstrapAdminProperties = BootstrapAdminProperties(),
    /** Tạo dữ liệu demo lúc khởi động (tài khoản demo có mật khẩu cố định), không bật trên production. */
    val demoBootstrap: Boolean = false,
) {
    data class MailProperties(
        val from: String = "",
    )
    data class JwtProperties(
        val secret: String = DEV_FALLBACK_JWT_SECRET,
        val expirationMs: Long = 604_800_000L,
    )

    data class ScanProperties(
        val minConfidence: Double = 0.85,
        val pointsPerScan: Int = 10,
        /** Trần điểm cộng mỗi ngày (không giới hạn số lần quét). Điểm vượt trần bị bỏ, không cộng dồn sang hôm sau. */
        val dailyPointsCap: Int = 100,
        val maxImageMb: Int = 8,
    )

    data class RewardProperties(
        val qrValidDays: Int = 30,
    )

    data class BootstrapAdminProperties(
        val email: String = "",
        val password: String = "",
        val username: String = "admin",
        val fullName: String = "EcoSnap Administrator",
    )

    fun normalizedBaseUrl(): String = publicBaseUrl.trimEnd('/')

    fun parsedCorsOriginPatterns(): List<String> =
        corsAllowedOrigins.split(",")
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .ifEmpty { listOf("*") }

    companion object {
        const val DEV_FALLBACK_JWT_SECRET = "dev-only-secret-change-me-at-least-32-bytes-long"
    }
}
