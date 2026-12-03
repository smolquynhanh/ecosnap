package com.ecosnap.security

import com.ecosnap.config.AppProperties
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import java.time.Instant

class JwtServiceTest {

    private val properties = AppProperties(
        jwt = AppProperties.JwtProperties(
            secret = "test-secret-key-at-least-32-characters-long-12345",
            expirationMs = 3_600_000L,
        )
    )
    private val jwtService = JwtService(properties)

    @Test
    fun `generateToken and parseUserId round-trip cleanly`() {
        val generated = jwtService.generateToken(42L)
        assertEquals(42L, jwtService.parseUserId(generated.rawToken))
        assertEquals(64, generated.tokenHash.length)
        assertNotNull(generated.expiresAt)
    }

    @Test
    fun `parseUserId returns null for tampered or expired token`() {
        val generated = jwtService.generateToken(7L)
        assertNull(jwtService.parseUserId("${generated.rawToken}tamper"))

        val expired = jwtService.generateToken(7L, now = Instant.now().minusSeconds(7200))
        assertNull(jwtService.parseUserId(expired.rawToken))
    }
}
