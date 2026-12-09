package com.ecosnap.auth

import com.ecosnap.security.AuthenticatedUser
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.PutMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestHeader
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/auth")
class AuthController(
    private val authService: AuthService,
) {

    @PostMapping("/register")
    fun register(@Valid @RequestBody request: RegisterRequest): ResponseEntity<MessageResponse> =
        ResponseEntity.status(HttpStatus.CREATED).body(authService.register(request))

    @PostMapping("/confirm")
    fun confirm(@Valid @RequestBody request: ConfirmEmailRequest): MessageResponse =
        authService.confirmEmail(request)

    @PostMapping("/resend-code")
    fun resendCode(@Valid @RequestBody request: EmailOtpRequest): MessageResponse =
        authService.resendCode(request)

    @PostMapping("/forgot-password")
    fun forgotPassword(@Valid @RequestBody request: EmailOtpRequest): MessageResponse =
        authService.forgotPassword(request)

    @PostMapping("/reset-password")
    fun resetPassword(@Valid @RequestBody request: ResetPasswordRequest): MessageResponse =
        authService.resetPassword(request)

    @PostMapping("/login")
    fun login(
        @Valid @RequestBody request: LoginRequest,
        @RequestHeader(HttpHeaders.USER_AGENT, required = false) userAgent: String?,
    ): AuthResponse = authService.login(request, userAgent)

    @PostMapping("/logout")
    fun logout(
        @RequestHeader(HttpHeaders.AUTHORIZATION, required = false) authorization: String?,
    ): ResponseEntity<Void> {
        val token = authorization?.removePrefix("Bearer ")?.trim().orEmpty()
        authService.logout(token)
        return ResponseEntity.noContent().build()
    }

    @GetMapping("/me")
    fun me(@AuthenticationPrincipal user: AuthenticatedUser): UserSummary =
        authService.getProfile(user.id)

    @PutMapping("/me")
    fun updateMe(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @Valid @RequestBody request: UpdateProfileRequest,
    ): UserSummary = authService.updateProfile(user.id, request)

    @PostMapping("/me/avatar", consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun uploadAvatar(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestPart("avatar") avatar: MultipartFile,
    ): UserSummary = authService.uploadAvatar(user.id, avatar)
}
