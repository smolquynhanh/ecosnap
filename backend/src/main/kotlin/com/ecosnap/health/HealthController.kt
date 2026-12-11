package com.ecosnap.health

import org.springframework.beans.factory.ObjectProvider
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

@RestController
@RequestMapping("/api/v1/health")
class HealthController(
    private val jdbcClientProvider: ObjectProvider<JdbcClient>,
) {

    @GetMapping
    fun health(): ResponseEntity<Map<String, String>> {
        val jdbc = jdbcClientProvider.ifAvailable
        return try {
            val spec = jdbc?.sql("SELECT 1")
            if (spec != null) {
                spec.query(Int::class.java).single()
                ResponseEntity.ok(mapOf("status" to "ok", "database" to "up"))
            } else {
                ResponseEntity.ok(mapOf("status" to "ok"))
            }
        } catch (_: Exception) {
            ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .body(mapOf("status" to "error", "database" to "down"))
        }
    }
}
