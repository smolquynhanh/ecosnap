package com.ecosnap.auth

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size

data class RegisterRequest(
    @field:NotBlank(message = "Tên đăng nhập không được để trống")
    @field:Pattern(
        regexp = "^[a-zA-Z0-9_]{3,50}$",
        message = "Tên đăng nhập gồm 3–50 ký tự: chữ, số hoặc dấu _",
    )
    val username: String,

    @field:NotBlank(message = "Email không được để trống")
    @field:Email(message = "Email không hợp lệ")
    @field:Size(max = 100, message = "Email tối đa 100 ký tự")
    val email: String,

    @field:NotBlank(message = "Mật khẩu không được để trống")
    @field:Size(min = 6, max = 100, message = "Mật khẩu phải từ 6 đến 100 ký tự")
    val password: String,

    @field:Size(max = 100, message = "Họ tên tối đa 100 ký tự")
    val fullName: String? = null,
)

data class LoginRequest(
    @field:NotBlank(message = "Vui lòng nhập tên đăng nhập")
    val username: String,

    @field:NotBlank(message = "Vui lòng nhập mật khẩu")
    val password: String,
)

data class UserSummary(
    val id: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val avatarUrl: String?,
    val role: String,
    val partnerId: Long?,
    val staffRole: String?,
    val adminLevel: String?,
    val totalPoints: Int?,
    val lifetimePoints: Int?,
)

data class AuthResponse(
    val token: String,
    val user: UserSummary,
)
