package com.ecosnap.auth

import com.ecosnap.common.ApiException
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.security.JwtService
import com.ecosnap.security.OtpHasher
import com.ecosnap.storage.StorageService
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.security.SecureRandom

@Service
class AuthService(
    private val authRepository: AuthRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jwtService: JwtService,
    private val emailService: RedemptionEmailService,
    private val storageService: StorageService,
    private val otpHasher: OtpHasher,
) {
    private val random = SecureRandom()

    @Transactional
    fun register(request: RegisterRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        val fullName = request.fullName?.trim()?.takeIf { it.isNotEmpty() }

        val existing = authRepository.findByUsernameOrEmail(email)
        if (existing != null) {
            if (!existing.isConfirmed) {
                issueOtp(email, existing.fullName ?: fullName, "confirm")
                return MessageResponse(
                    message = "Tài khoản đã đăng ký nhưng chưa xác nhận. Chúng tôi đã gửi mã 6 số mới tới $email.",
                    email = email,
                    requiresConfirmation = true,
                )
            }
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Địa chỉ email này đã được đăng ký")
        }

        val username = resolveUniqueUsername(request.username, email)
        val passwordHash = passwordEncoder.encode(request.password)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "HASH_ERROR", "Không thể mã hóa mật khẩu")

        try {
            val id = authRepository.insertUser(
                username = username,
                email = email,
                passwordHash = passwordHash,
                fullName = fullName,
                role = "user",
                isConfirmed = false,
            )
            authRepository.insertCustomerProfile(id)
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tên đăng nhập hoặc email đã tồn tại")
        }

        issueOtp(email, fullName, "confirm")

        return MessageResponse(
            message = "Đã tạo tài khoản! Vui lòng nhập mã 6 chữ số gửi tới $email.",
            email = email,
            requiresConfirmation = true,
        )
    }

    @Transactional(noRollbackFor = [ApiException::class])
    fun confirmEmail(request: ConfirmEmailRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        verifyAndConsumeOtpOrThrow(email, "confirm", request.code)
        authRepository.markUserConfirmed(email)
        return MessageResponse(message = "Xác nhận email thành công! Bạn có thể đăng nhập ngay.", email = email)
    }

    @Transactional
    fun resendCode(request: EmailOtpRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        val purpose = if (request.purpose == "reset") "reset" else "confirm"
        val user = authRepository.findByUsernameOrEmail(email)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy tài khoản với email $email")
        if (purpose == "confirm" && user.isConfirmed) {
            return MessageResponse(message = "Tài khoản này đã được xác nhận trước đó.", email = email)
        }
        issueOtp(email, user.fullName, purpose)
        return MessageResponse(message = "Đã gửi mã 6 chữ số mới tới $email.", email = email)
    }

    @Transactional
    fun forgotPassword(request: EmailOtpRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        val user = authRepository.findByUsernameOrEmail(email)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy tài khoản gắn với email $email")
        issueOtp(email, user.fullName, "reset")
        return MessageResponse(message = "Đã gửi mã 6 số đặt lại mật khẩu tới $email.", email = email)
    }

    @Transactional(noRollbackFor = [ApiException::class])
    fun resetPassword(request: ResetPasswordRequest): MessageResponse {
        val email = request.email.trim().lowercase()
        val user = authRepository.findByUsernameOrEmail(email)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy tài khoản với email $email")
        verifyAndConsumeOtpOrThrow(email, "reset", request.code)

        val hash = passwordEncoder.encode(request.newPassword)
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "HASH_ERROR", "Không thể mã hóa mật khẩu")
        authRepository.updatePassword(user.id, hash)
        authRepository.markUserConfirmed(email)
        authRepository.revokeAllUserSessions(user.id)
        return MessageResponse(message = "Đổi mật khẩu thành công! Vui lòng đăng nhập lại.", email = email)
    }

    /**
     * Sinh và gửi OTP sau khi kiểm tra giới hạn tần suất ở server (không chỉ dựa vào đồng hồ đếm ngược trên app):
     * tối thiểu [OTP_RESEND_COOLDOWN_SEC] giây giữa 2 lần gửi và tối đa [OTP_MAX_PER_HOUR] mã mỗi giờ
     * cho cùng (email, mục đích). Chặn spam hộp thư và việc xin mã mới liên tục để có thêm lượt đoán.
     */
    private fun issueOtp(email: String, fullName: String?, purpose: String) {
        val stats = authRepository.lockAndGetOtpIssueStats(email, purpose)
        val sinceLast = stats.secondsSinceLast
        if (sinceLast != null && sinceLast < OTP_RESEND_COOLDOWN_SEC) {
            throw ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "OTP_COOLDOWN",
                "Vui lòng đợi ${OTP_RESEND_COOLDOWN_SEC - sinceLast} giây trước khi yêu cầu mã mới",
            )
        }
        if (stats.sentLastHour >= OTP_MAX_PER_HOUR) {
            throw ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "OTP_RATE_LIMITED",
                "Bạn đã yêu cầu quá $OTP_MAX_PER_HOUR mã trong 1 giờ. Vui lòng thử lại sau.",
            )
        }
        emailService.sendOtpEmail(email, fullName, purpose, generateSixDigitCode())
    }

    private fun verifyAndConsumeOtpOrThrow(email: String, purpose: String, inputCodeRaw: String) {
        val inputCode = inputCodeRaw.trim()
        val otp = authRepository.lockLatestActiveOtp(email, purpose)
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_OTP", "Mã 6 số không đúng hoặc đã hết hạn")

        if (otp.attempts >= MAX_OTP_ATTEMPTS) {
            authRepository.recordFailedOtpAttempt(otp.id, otp.code, lockNow = true)
            throw ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "OTP_LOCKED",
                "Mã xác nhận đã bị hủy do nhập sai quá $MAX_OTP_ATTEMPTS lần. Vui lòng bấm Gửi lại mã mới.",
            )
        }

        // otp.code là HMAC của mã (xem OtpHasher), không phải mã thô
        if (!otpHasher.matches(email, purpose, inputCode, otp.code)) {
            val nextAttempts = otp.attempts + 1
            val lockNow = nextAttempts >= MAX_OTP_ATTEMPTS
            authRepository.recordFailedOtpAttempt(otp.id, otp.code, lockNow = lockNow)
            if (lockNow) {
                throw ApiException(
                    HttpStatus.TOO_MANY_REQUESTS,
                    "OTP_LOCKED",
                    "Bạn đã nhập sai $MAX_OTP_ATTEMPTS lần liên tiếp. Mã đã bị hủy, vui lòng bấm Gửi lại mã mới.",
                )
            }
            val left = MAX_OTP_ATTEMPTS - nextAttempts
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_OTP",
                "Mã 6 số chưa đúng (còn $left lần thử)",
            )
        }

        authRepository.markOtpUsed(otp.id, otp.code)
    }

    @Transactional
    fun login(request: LoginRequest, deviceInfo: String?): AuthResponse {
        val identifier = request.email?.trim()?.takeIf { it.isNotEmpty() }
            ?: request.username?.trim()?.takeIf { it.isNotEmpty() }
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "MISSING_IDENTIFIER", "Vui lòng nhập email hoặc tên đăng nhập")

        val user = authRepository.findByUsernameOrEmail(identifier)
        if (user == null || !passwordEncoder.matches(request.password, user.passwordHash)) {
            throw ApiException(HttpStatus.UNAUTHORIZED, "INVALID_CREDENTIALS", "Sai email/tên đăng nhập hoặc mật khẩu")
        }
        if (!user.isActive) {
            throw ApiException(HttpStatus.FORBIDDEN, "ACCOUNT_LOCKED", "Tài khoản đã bị khóa, vui lòng liên hệ Quản trị viên")
        }
        if (!user.isConfirmed) {
            throw ApiException(
                HttpStatus.FORBIDDEN,
                "EMAIL_NOT_CONFIRMED",
                "Email ${user.email} chưa xác nhận mã 6 chữ số",
            )
        }

        val generated = jwtService.generateToken(user.id)
        authRepository.insertSession(user.id, generated.tokenHash, deviceInfo, generated.expiresAt)

        return AuthResponse(token = generated.rawToken, user = user.toSummary())
    }

    fun logout(rawToken: String) {
        if (rawToken.isBlank()) return
        authRepository.revokeSession(jwtService.sha256(rawToken))
    }

    @Transactional(readOnly = true)
    fun getProfile(userId: Long): UserSummary {
        val user = authRepository.findById(userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy thông tin tài khoản")
        return user.toSummary()
    }

    @Transactional
    fun updateProfile(userId: Long, req: UpdateProfileRequest): UserSummary {
        val user = authRepository.findById(userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy tài khoản")

        val newName = req.fullName?.trim()?.takeIf { it.isNotEmpty() } ?: user.fullName
        val newPhone = if (req.phone != null) req.phone.trim().takeIf { it.isNotEmpty() } else user.phone
        val newEmail = req.email?.trim()?.lowercase()?.takeIf { it.isNotEmpty() } ?: user.email

        if (!newEmail.equals(user.email, ignoreCase = true) &&
            authRepository.existsByEmailExcludingUser(newEmail, userId)
        ) {
            throw ApiException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "Địa chỉ email này đã được sử dụng bởi tài khoản khác")
        }

        try {
            authRepository.updateProfile(userId, newName, newPhone, newEmail)
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "EMAIL_EXISTS", "Địa chỉ email này đã được sử dụng bởi tài khoản khác")
        }

        if (!req.newPassword.isNullOrBlank()) {
            val cur = req.currentPassword.orEmpty()
            if (cur.isBlank() || !passwordEncoder.matches(cur, user.passwordHash)) {
                throw ApiException(HttpStatus.BAD_REQUEST, "WRONG_PASSWORD", "Mật khẩu hiện tại chưa đúng")
            }
            val newHash = passwordEncoder.encode(req.newPassword)!!
            authRepository.updatePassword(userId, newHash)
        }

        return authRepository.findById(userId)!!.toSummary()
    }

    @Transactional
    fun uploadAvatar(userId: Long, avatarFile: MultipartFile): UserSummary {
        authRepository.findById(userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy tài khoản")
        val relative = storageService.saveAvatarImage(avatarFile)
        storageService.deleteOnRollback(relative)
        authRepository.updateAvatar(userId, relative)
        return authRepository.findById(userId)!!.toSummary()
    }

    private fun resolveUniqueUsername(requested: String?, email: String): String {
        val explicit = requested?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (explicit != null) {
            if (!explicit.matches(Regex("^[a-z0-9_]{3,50}$"))) {
                throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_USERNAME", "Username gồm 3–50 ký tự chữ, số hoặc _")
            }
            if (authRepository.existsByUsername(explicit)) {
                throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tên đăng nhập đã tồn tại")
            }
            return explicit
        }

        val base = email.substringBefore("@")
            .lowercase()
            .replace(Regex("[^a-z0-9_]"), "_")
            .trim('_')
            .take(36)
            .let { if (it.length < 3) "eco_user" else it }

        if (!authRepository.existsByUsername(base)) return base
        repeat(20) {
            val candidate = "${base}_${1000 + random.nextInt(9000)}"
            if (!authRepository.existsByUsername(candidate)) return candidate
        }
        return "${base}_${System.currentTimeMillis() % 100000}"
    }

    private fun generateSixDigitCode(): String =
        String.format("%06d", random.nextInt(1_000_000))

    companion object {
        const val MAX_OTP_ATTEMPTS = 5
        const val OTP_RESEND_COOLDOWN_SEC = 60L
        const val OTP_MAX_PER_HOUR = 5L
    }
}
