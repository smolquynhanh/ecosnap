package com.ecosnap.admin

import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class DatabaseBrowserTest {

    @Test
    fun `credential columns are masked and ordinary columns are not`() {
        listOf(
            "users" to "password_hash",
            "sessions" to "token_hash",
            "redemptions" to "qr_token",
            "email_codes" to "code",
            "email_codes" to "body",
        ).forEach { (table, column) ->
            assertTrue(DatabaseBrowserService.isSecret(table, column), "$table.$column phải được che")
        }
        listOf("users" to "email", "plants" to "code", "scans" to "image_sha256").forEach { (table, column) ->
            assertFalse(DatabaseBrowserService.isSecret(table, column), "$table.$column không cần che")
        }
    }
}
