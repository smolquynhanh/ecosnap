package com.ecosnap.auth

import com.ecosnap.common.ApiException
import com.ecosnap.security.JwtService
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional

@Service
class AuthService(
    private val authRepository: AuthRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtService: JwtService,
) {

    @Transactional
    fun register(request: RegisterRequest, deviceInfo: String?): AuthResponse {
        val username = request.username.trim()
        val email = request.email.trim().lowercase()
        val fullName = request.fullName?.trim()?.takeIf { it.isNotEmpty() }

        if (authRepository.existsByUsernameOrEmail(username, email)) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tên đăng nhập hoặc email đã tồn tại")
        }

        val passwordHash = passwordEncoder.encode(request.password)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "HASH_ERROR", "Không thể mã hóa mật khẩu")

        val userId = try {
            val id = authRepository.insertUser(username, email, passwordHash, fullName)
            authRepository.insertCustomerProfile(id)
            id
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tên đăng nhập hoặc email đã tồn tại")
        }

        val generated = jwtService.generateToken(userId)
        authRepository.insertSession(userId, generated.tokenHash, deviceInfo, generated.expiresAt)

        val user = authRepository.findById(userId)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được tài khoản vừa tạo")

        return AuthResponse(token = generated.rawToken, user = user.toSummary())
    }

    @Transactional
    fun login(request: LoginRequest, deviceInfo: String?): AuthResponse {
        val username = request.username.trim()
        val user = authRepository.findByUsername(username)

        if (user == null || !passwordEncoder.matches(request.password, user.passwordHash)) {
            throw ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Sai tên đăng nhập hoặc mật khẩu")
        }
        if (!user.isActive) {
            throw ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_DISABLED", "Tài khoản đã bị vô hiệu hóa")
        }

        val generated = jwtService.generateToken(user.id)
        authRepository.insertSession(user.id, generated.tokenHash, deviceInfo, generated.expiresAt)

        return AuthResponse(token = generated.rawToken, user = user.toSummary())
    }

    fun logout(rawToken: String) {
        if (rawToken.isBlank()) return
        authRepository.revokeSession(jwtService.sha256(rawToken))
    }
}
