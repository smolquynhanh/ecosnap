package com.ecosnap.auth

import jakarta.validation.constraints.Email
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.Size

data class RegisterRequest(
    @field:Size(max = 50, message = "Tên đăng nhập tối đa 50 ký tự")
    val username: String? = null,

    @field:NotBlank(message = "Email không được để trống")
    @field:Email(message = "Email chưa đúng định dạng")
    @field:Size(max = 100, message = "Email tối đa 100 ký tự")
    val email: String,

    @field:NotBlank(message = "Mật khẩu không được để trống")
    @field:Size(min = 6, max = 100, message = "Mật khẩu phải từ 6 đến 100 ký tự")
    val password: String,

    @field:Size(max = 100, message = "Họ tên tối đa 100 ký tự")
    val fullName: String? = null,
)

data class LoginRequest(
    val username: String? = null,
    val email: String? = null,

    @field:NotBlank(message = "Vui lòng nhập mật khẩu")
    val password: String,
)

data class ConfirmEmailRequest(
    @field:NotBlank(message = "Thiếu địa chỉ email")
    @field:Email(message = "Email không hợp lệ")
    val email: String,

    @field:NotBlank(message = "Vui lòng nhập mã 6 số")
    val code: String,
)

data class EmailOtpRequest(
    @field:NotBlank(message = "Thiếu địa chỉ email")
    @field:Email(message = "Email không hợp lệ")
    val email: String,

    val purpose: String? = "confirm",
)

data class ResetPasswordRequest(
    @field:NotBlank(message = "Thiếu địa chỉ email")
    @field:Email(message = "Email không hợp lệ")
    val email: String,

    @field:NotBlank(message = "Vui lòng nhập mã 6 số")
    val code: String,

    @field:NotBlank(message = "Mật khẩu mới không được để trống")
    @field:Size(min = 6, max = 100, message = "Mật khẩu mới phải từ 6 đến 100 ký tự")
    val newPassword: String,
)

data class UpdateProfileRequest(
    @field:Size(max = 100, message = "Họ tên tối đa 100 ký tự")
    val fullName: String? = null,

    @field:Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    val phone: String? = null,

    @field:Email(message = "Email chưa đúng định dạng")
    @field:Size(max = 100, message = "Email tối đa 100 ký tự")
    val email: String? = null,

    val currentPassword: String? = null,

    @field:Size(min = 6, max = 100, message = "Mật khẩu mới cần ít nhất 6 ký tự")
    val newPassword: String? = null,
)

data class MessageResponse(
    val message: String,
    val email: String? = null,
    val requiresConfirmation: Boolean? = null,
)

data class UserSummary(
    val id: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val phone: String? = null,
    val avatarUrl: String?,
    val role: String,
    val isConfirmed: Boolean = true,
    val isLocked: Boolean = false,
    val partnerId: Long?,
    val partnerName: String? = null,
    val partnerAddress: String? = null,
    val staffRole: String?,
    val adminLevel: String?,
    val totalPoints: Int?,
    val lifetimePoints: Int?,
    val pointsToday: Int? = null,
    val dailyPointsCap: Int? = null,
    val totalScans: Int? = null,
)

data class AuthResponse(
    val token: String,
    val user: UserSummary,
)
