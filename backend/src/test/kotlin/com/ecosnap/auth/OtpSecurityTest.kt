package com.ecosnap.auth

import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.security.JwtService
import com.ecosnap.security.OtpHasher
import com.ecosnap.storage.StorageService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.LocalDateTime

class OtpSecurityTest {

    private val authRepository = mock(AuthRepository::class.java)
    private val passwordEncoder = mock(PasswordEncoder::class.java)
    private val jwtService = mock(JwtService::class.java)
    private val emailService = mock(RedemptionEmailService::class.java)
    private val storageService = mock(StorageService::class.java)
    private val otpHasher = OtpHasher(AppProperties())

    private val authService = AuthService(
        authRepository,
        passwordEncoder,
        jwtService,
        emailService,
        storageService,
        otpHasher,
    )

    private val email = "minh@ecosnap.vn"
    private val storedHash = otpHasher.hash(email, "confirm", "654321")

    private fun stubOtp(attempts: Int) {
        `when`(authRepository.lockLatestActiveOtp(email, "confirm")).thenReturn(
            AuthRepository.OtpRecord(
                id = 12L,
                code = storedHash,
                expiresAt = LocalDateTime.now().plusMinutes(10),
                used = false,
                attempts = attempts,
            )
        )
    }

    @Test
    fun `stored OTP is a keyed hash bound to email and purpose, never the raw code`() {
        assertEquals(OtpHasher.HASH_LENGTH, storedHash.length)
        assertFalse(storedHash.contains("654321"))
        assertNotEquals(storedHash, otpHasher.hash(email, "reset", "654321"))
        assertNotEquals(storedHash, otpHasher.hash("other@ecosnap.vn", "confirm", "654321"))
        assertNotEquals(
            storedHash,
            OtpHasher(AppProperties(jwt = AppProperties.JwtProperties(secret = "another-secret-at-least-32-bytes-long!!")))
                .hash(email, "confirm", "654321"),
        )
    }

    @Test
    fun `confirmEmail increments attempts on wrong OTP and reports remaining tries`() {
        stubOtp(attempts = 1)

        val err = assertThrows(ApiException::class.java) {
            authService.confirmEmail(ConfirmEmailRequest(email, "000000"))
        }
        assertEquals("INVALID_OTP", err.code)
        assertTrue(err.message.contains("còn 3 lần thử"))
        verify(authRepository).recordFailedOtpAttempt(12L, storedHash, lockNow = false)
        verify(authRepository, never()).markUserConfirmed(email)
    }

    @Test
    fun `confirmEmail locks and scrubs OTP on 5th failed attempt`() {
        stubOtp(attempts = 4)

        val err = assertThrows(ApiException::class.java) {
            authService.confirmEmail(ConfirmEmailRequest(email, "999999"))
        }
        assertEquals("OTP_LOCKED", err.code)
        verify(authRepository).recordFailedOtpAttempt(12L, storedHash, lockNow = true)
        verify(authRepository, never()).markUserConfirmed(email)
    }

    @Test
    fun `confirmEmail marks OTP used on valid match`() {
        stubOtp(attempts = 2)

        val res = authService.confirmEmail(ConfirmEmailRequest(email, "654321"))
        assertEquals(email, res.email)
        verify(authRepository).markOtpUsed(12L, storedHash)
        verify(authRepository).markUserConfirmed(email)
    }

    @Test
    fun `submitting the stored hash itself is rejected`() {
        stubOtp(attempts = 0)

        val err = assertThrows(ApiException::class.java) {
            authService.confirmEmail(ConfirmEmailRequest(email, storedHash))
        }
        assertEquals("INVALID_OTP", err.code)
        verify(authRepository, never()).markUserConfirmed(email)
    }

    private fun stubUser() {
        `when`(authRepository.findByUsernameOrEmail(email)).thenReturn(
            AuthRepository.UserRecord(
                id = 7L, username = "minh", email = email, passwordHash = "x", fullName = "Minh",
                phone = null, avatarUrl = null, role = "user", isConfirmed = true, isActive = true,
                partnerId = null, partnerName = null, partnerAddress = null, staffRole = null, adminLevel = null,
                totalPoints = 0, lifetimePoints = 0, pointsToday = 0, dailyPointsCap = 100, totalScans = 0,
            )
        )
    }

    @Test
    fun `forgotPassword refuses a new OTP within the server-side cooldown`() {
        stubUser()
        `when`(authRepository.lockAndGetOtpIssueStats(email, "reset"))
            .thenReturn(AuthRepository.OtpIssueStats(secondsSinceLast = 20, sentLastHour = 1))

        val err = assertThrows(ApiException::class.java) {
            authService.forgotPassword(EmailOtpRequest(email, "reset"))
        }
        assertEquals("OTP_COOLDOWN", err.code)
        assertTrue(err.message.contains("40 giây"))
        org.mockito.Mockito.verifyNoInteractions(emailService)
    }

    @Test
    fun `forgotPassword refuses once the hourly OTP quota is used up`() {
        stubUser()
        `when`(authRepository.lockAndGetOtpIssueStats(email, "reset"))
            .thenReturn(AuthRepository.OtpIssueStats(secondsSinceLast = 600, sentLastHour = AuthService.OTP_MAX_PER_HOUR))

        val err = assertThrows(ApiException::class.java) {
            authService.forgotPassword(EmailOtpRequest(email, "reset"))
        }
        assertEquals("OTP_RATE_LIMITED", err.code)
    }

    @Test
    fun `forgotPassword sends a fresh 6-digit OTP when under the limits`() {
        stubUser()
        `when`(authRepository.lockAndGetOtpIssueStats(email, "reset"))
            .thenReturn(AuthRepository.OtpIssueStats(secondsSinceLast = null, sentLastHour = 0))

        authService.forgotPassword(EmailOtpRequest(email, "reset"))

        val call = org.mockito.Mockito.mockingDetails(emailService).invocations.single()
        assertEquals("sendOtpEmail", call.method.name)
        assertEquals(listOf(email, "Minh", "reset"), call.arguments.take(3).toList())
        assertTrue((call.arguments[3] as String).matches(Regex("""\d{6}""")))
    }
}
