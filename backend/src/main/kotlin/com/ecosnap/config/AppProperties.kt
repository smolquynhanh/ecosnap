package com.ecosnap.config

import org.springframework.boot.context.properties.ConfigurationProperties

@ConfigurationProperties(prefix = "app")
data class AppProperties(
    val publicBaseUrl: String = "http://localhost:3000",
    val uploadDir: String = "./uploads",
    val mail: MailProperties = MailProperties(),
    val jwt: JwtProperties = JwtProperties(),
    val scan: ScanProperties = ScanProperties(),
    val reward: RewardProperties = RewardProperties(),
    /**
     * Bật tạo dữ liệu demo lúc khởi động (tài khoản demo có mật khẩu cố định, cây, kho barcode,
     * lịch sử quét mẫu…). Mặc định TẮT; chỉ bật trên máy dev qua biến DEMO_BOOTSTRAP=true.
     */
    val demoBootstrap: Boolean = false,
) {
    data class MailProperties(
        val from: String = "",
    )
    data class JwtProperties(
        val secret: String = "dev-only-secret-change-me-at-least-32-bytes-long",
        val expirationMs: Long = 604_800_000L,
    )

    data class ScanProperties(
        val minConfidence: Double = 0.7,
        val pointsPerScan: Int = 10,
        val dailyScanLimit: Int = 5,
        val dailyUploadLimit: Int = 30,
        val maxImageMb: Int = 5,
    )

    data class RewardProperties(
        val qrValidDays: Int = 30,
    )

    fun normalizedBaseUrl(): String = publicBaseUrl.trimEnd('/')
}
