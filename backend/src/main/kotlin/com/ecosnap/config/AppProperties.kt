package com.ecosnap.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app")
data class AppProperties(
    val publicBaseUrl: String = "http://localhost:3000",
    val uploadDir: String = "./uploads",
    val jwt: JwtProperties = JwtProperties(),
    val scan: ScanProperties = ScanProperties(),
    val reward: RewardProperties = RewardProperties(),
) {
    data class JwtProperties(
        val secret: String = "dev-only-secret-change-me-at-least-32-bytes-long",
        val expirationMs: Long = 604_800_000L,
    )

    data class ScanProperties(
        val minConfidence: Double = 0.7,
        val pointsPerScan: Int = 10,
        val dailyScanLimit: Int = 5,
        val maxImageMb: Int = 5,
    )

    data class RewardProperties(
        val qrValidDays: Int = 28,
    )

    fun normalizedBaseUrl(): String = publicBaseUrl.trimEnd('/')
}
