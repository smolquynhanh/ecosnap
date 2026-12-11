package com.mobile.ecosnap.core.config

import com.mobile.ecosnap.BuildConfig

/**
 * Cấu hình dùng chung toàn ứng dụng EcoSnap.
 * Tập trung hằng số mạng, khóa lưu trữ và chuẩn hóa URL máy chủ ở một nơi duy nhất.
 */
object AppConfig {
    const val DEFAULT_BASE_URL: String = BuildConfig.DEFAULT_BASE_URL
    const val EMULATOR_BASE_URL: String = "http://10.0.2.2:3000/api/v1/"
    const val ADB_LOOPBACK_BASE_URL: String = "http://127.0.0.1:3000/api/v1/"

    // Đủ rộng để chịu được cả cold-start ~30-60s của Cloud miễn phí (Render) khi server ngủ đông
    const val CONNECT_TIMEOUT_SEC: Long = 30L
    const val READ_TIMEOUT_SEC: Long = 65L
    const val WRITE_TIMEOUT_SEC: Long = 65L

    const val SESSION_PREFS_NAME: String = "ecosnap_session_prefs"
    const val DEFAULT_CLICK_DEBOUNCE_MS: Long = 600L

    fun isLocalHostUrl(url: String): Boolean {
        val lower = url.trim().lowercase()
        val host = lower
            .removePrefix("http://")
            .removePrefix("https://")
            .substringBefore('/')
            .substringBefore(':')
        return host == "localhost" ||
            host == "127.0.0.1" ||
            host == "10.0.2.2" ||
            host.startsWith("192.168.") ||
            host.startsWith("10.")
    }

    fun isDefaultBaseLocal(): Boolean = isLocalHostUrl(DEFAULT_BASE_URL)

    /**
     * Chuẩn hóa địa chỉ máy chủ do người dùng nhập (VD: "192.168.1.150:3000" hoặc "https://abc.ngrok-free.app")
     * về đúng định dạng Base URL của Retrofit kết thúc bằng `/api/v1/`.
     */
    fun normalizeApiBaseUrl(rawInput: String?): String {
        val trimmed = rawInput?.trim().orEmpty()
        if (trimmed.isEmpty()) return DEFAULT_BASE_URL

        val withScheme = if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            trimmed
        } else {
            "http://$trimmed"
        }

        val noTrailingSlash = withScheme.trimEnd('/')
        return when {
            noTrailingSlash.endsWith("/api/v1", ignoreCase = true) -> "$noTrailingSlash/"
            noTrailingSlash.endsWith("/api", ignoreCase = true) -> "$noTrailingSlash/v1/"
            else -> "$noTrailingSlash/api/v1/"
        }
    }
}
