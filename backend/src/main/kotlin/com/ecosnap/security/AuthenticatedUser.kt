package com.ecosnap.security

import org.springframework.security.core.GrantedAuthority
import org.springframework.security.core.authority.SimpleGrantedAuthority

data class AuthenticatedUser(
    val id: Long,
    val username: String,
    val role: String,
    val partnerId: Long? = null,
    val staffRole: String? = null,
    val adminLevel: String? = null,
    val displayName: String = username,
) {
    fun authorities(): List<GrantedAuthority> = buildList {
        add(SimpleGrantedAuthority("ROLE_${role.uppercase()}"))
        if (role == "partner" && !staffRole.isNullOrBlank()) {
            add(SimpleGrantedAuthority("ROLE_PARTNER_${staffRole.uppercase()}"))
        }
        if (role == "admin" && !adminLevel.isNullOrBlank()) {
            add(SimpleGrantedAuthority("ROLE_ADMIN_${adminLevel.uppercase()}"))
        }
    }
}
