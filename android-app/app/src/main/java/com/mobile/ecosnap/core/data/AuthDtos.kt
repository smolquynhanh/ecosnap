package com.mobile.ecosnap.core.data

import com.mobile.ecosnap.core.model.UserSummary

data class HealthResponse(val status: String?)

data class MessageResponseDto(
    val message: String,
    val email: String? = null,
    val requiresConfirmation: Boolean? = null,
    val ok: Boolean? = null,
)

data class RegisterRequestDto(
    val email: String,
    val password: String,
    val fullName: String,
    val username: String? = null,
)

data class ConfirmEmailRequestDto(
    val email: String,
    val code: String,
)

data class EmailOtpRequestDto(
    val email: String,
    val purpose: String? = "confirm",
)

data class ResetPasswordRequestDto(
    val email: String,
    val code: String,
    val newPassword: String,
)

data class LoginRequestDto(
    val email: String? = null,
    val username: String? = null,
    val password: String,
)

data class AuthResponseDto(
    val token: String,
    val user: UserSummary,
)

data class UpdateProfileRequestDto(
    val fullName: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val currentPassword: String? = null,
    val newPassword: String? = null,
)
