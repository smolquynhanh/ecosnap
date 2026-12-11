package com.ecosnap.security

import com.ecosnap.config.AppProperties
import io.jsonwebtoken.JwtException
import io.jsonwebtoken.Jwts
import io.jsonwebtoken.security.Keys
import org.springframework.stereotype.Service
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.time.Instant
import java.util.Date
import java.util.UUID
import javax.crypto.SecretKey

@Service
class JwtService(
    private val properties: AppProperties,
) {
    private val secretKey: SecretKey by lazy {
        val bytes = properties.jwt.secret.toByteArray(StandardCharsets.UTF_8)
        require(bytes.size >= 32) {
            "JWT_SECRET phải có độ dài tối thiểu 32 byte cho thuật toán HS256"
        }
        Keys.hmacShaKeyFor(bytes)
    }

    fun generateToken(userId: Long, now: Instant = Instant.now()): GeneratedToken {
        val expiresAt = now.plusMillis(properties.jwt.expirationMs)
        val token = Jwts.builder()
            // jti ngẫu nhiên: hai lần đăng nhập trong cùng 1 giây vẫn ra token khác nhau (token_hash là UNIQUE)
            .id(UUID.randomUUID().toString())
            .subject(userId.toString())
            .issuedAt(Date.from(now))
            .expiration(Date.from(expiresAt))
            .signWith(secretKey)
            .compact()
        return GeneratedToken(
            rawToken = token,
            tokenHash = sha256(token),
            expiresAt = expiresAt,
        )
    }

    fun parseUserId(token: String): Long? =
        try {
            val claims = Jwts.parser()
                .verifyWith(secretKey)
                .build()
                .parseSignedClaims(token)
                .payload
            claims.subject?.toLongOrNull()
        } catch (_: JwtException) {
            null
        } catch (_: IllegalArgumentException) {
            null
        }

    fun sha256(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(input.toByteArray(StandardCharsets.UTF_8))
        return digest.joinToString("") { "%02x".format(it) }
    }

    data class GeneratedToken(
        val rawToken: String,
        val tokenHash: String,
        val expiresAt: Instant,
    )
}
