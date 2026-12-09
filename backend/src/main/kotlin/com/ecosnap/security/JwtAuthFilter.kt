package com.ecosnap.security

import jakarta.servlet.FilterChain
import jakarta.servlet.http.HttpServletRequest
import jakarta.servlet.http.HttpServletResponse
import org.springframework.http.HttpHeaders
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.core.context.SecurityContextHolder
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource
import org.springframework.stereotype.Component
import org.springframework.web.filter.OncePerRequestFilter

@Component
class JwtAuthFilter(
    private val jwtService: JwtService,
    private val jdbcClient: JdbcClient,
) : OncePerRequestFilter() {

    override fun doFilterInternal(
        request: HttpServletRequest,
        response: HttpServletResponse,
        filterChain: FilterChain,
    ) {
        val token = extractBearerToken(request)
        if (token != null && SecurityContextHolder.getContext().authentication == null) {
            val userId = jwtService.parseUserId(token)
            if (userId != null) {
                val activeUser = findActiveSessionUser(userId, jwtService.sha256(token))
                if (activeUser != null) {
                    val auth = UsernamePasswordAuthenticationToken(
                        activeUser,
                        token,
                        activeUser.authorities(),
                    ).apply {
                        details = WebAuthenticationDetailsSource().buildDetails(request)
                    }
                    SecurityContextHolder.getContext().authentication = auth
                }
            }
        }
        filterChain.doFilter(request, response)
    }

    private fun findActiveSessionUser(userId: Long, tokenHash: String): AuthenticatedUser? =
        jdbcClient.sql(
            """
            SELECT u.id, u.username, u.role, u.is_active,
                   COALESCE(u.full_name, u.username) AS display_name,
                   ps.partner_id, ps.staff_role, a.admin_level
            FROM sessions s
            JOIN users u                ON u.id = s.user_id
            LEFT JOIN partner_staffs ps ON ps.user_id = u.id
            LEFT JOIN admins a          ON a.user_id = u.id
            WHERE s.user_id = :userId
              AND s.token_hash = :tokenHash
              AND s.revoked = FALSE
              AND s.expires_at > NOW()
              AND u.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("userId", userId)
            .param("tokenHash", tokenHash)
            .query { rs, _ ->
                if (!rs.getBoolean("is_active")) {
                    null
                } else {
                    AuthenticatedUser(
                        id = rs.getLong("id"),
                        username = rs.getString("username"),
                        role = rs.getString("role"),
                        partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                        staffRole = rs.getString("staff_role"),
                        adminLevel = rs.getString("admin_level"),
                        displayName = rs.getString("display_name"),
                    )
                }
            }
            .optional()
            .orElse(null)

    private fun extractBearerToken(request: HttpServletRequest): String? {
        val header = request.getHeader(HttpHeaders.AUTHORIZATION) ?: return null
        if (!header.startsWith("Bearer ")) return null
        return header.substring(7).trim().takeIf { it.isNotEmpty() }
    }
}
