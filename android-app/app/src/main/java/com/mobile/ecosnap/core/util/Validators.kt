package com.mobile.ecosnap.core.util

import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import com.mobile.ecosnap.core.config.AppConfig

/**
 * Bộ kiểm tra dữ liệu đầu vào dùng chung (khớp 100% ràng buộc Bean Validation của Backend `AuthDtos.kt`).
 * Thuần Kotlin (không phụ thuộc Android SDK) để dễ dàng viết Unit Test tốc độ cao.
 */
object Validators {
    private val USERNAME_REGEX = Regex("^[a-zA-Z0-9_]{3,50}$")
    private val EMAIL_REGEX = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")

    fun validateUsernameForLogin(username: String): String? {
        if (username.trim().isEmpty()) {
            return "Vui lòng nhập tên đăng nhập"
        }
        return null
    }

    fun validateUsernameForRegister(username: String): String? {
        val clean = username.trim()
        if (clean.isEmpty()) {
            return "Tên đăng nhập không được để trống"
        }
        if (!USERNAME_REGEX.matches(clean)) {
            return "Tên đăng nhập gồm 3–50 ký tự: chữ không dấu, số hoặc dấu _"
        }
        return null
    }

    fun validateEmail(email: String): String? {
        val clean = email.trim()
        if (clean.isEmpty()) {
            return "Email không được để trống"
        }
        if (clean.length > 100) {
            return "Email tối đa 100 ký tự"
        }
        if (!EMAIL_REGEX.matches(clean)) {
            return "Định dạng email không hợp lệ"
        }
        return null
    }

    fun validatePasswordForLogin(password: String): String? {
        if (password.isEmpty()) {
            return "Vui lòng nhập mật khẩu"
        }
        return null
    }

    fun validatePasswordForRegister(password: String): String? {
        if (password.isEmpty()) {
            return "Mật khẩu không được để trống"
        }
        if (password.length !in 6..100) {
            return "Mật khẩu phải từ 6 đến 100 ký tự"
        }
        return null
    }

    fun validateConfirmPassword(password: String, confirmPassword: String): String? {
        if (confirmPassword.isEmpty()) {
            return "Vui lòng nhập lại mật khẩu xác nhận"
        }
        if (password != confirmPassword) {
            return "Mật khẩu xác nhận không khớp"
        }
        return null
    }

    fun validateFullName(fullName: String?): String? {
        val clean = fullName?.trim().orEmpty()
        if (clean.length > 100) {
            return "Họ tên tối đa 100 ký tự"
        }
        return null
    }

    fun validateServerUrl(rawInput: String): String? {
        val clean = rawInput.trim()
        if (clean.isEmpty()) return null // Cho phép để trống để quay về mặc định
        val normalized = AppConfig.normalizeApiBaseUrl(clean)
        val parsed = normalized.toHttpUrlOrNull()
        return if (parsed == null || parsed.host.isBlank()) {
            "Địa chỉ máy chủ không hợp lệ (VD: http://10.0.2.2:3000 hoặc http://192.168.1.10:3000)"
        } else {
            null
        }
    }
}
