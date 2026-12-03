package com.ecosnap.scan

import java.time.LocalDateTime

data class ScanCategoryRef(
    val code: String,
    val name: String,
)

data class ScanItemDto(
    val id: Long,
    val category: ScanCategoryRef,
    val confidence: Double,
    val modelVersion: String?,
    val imageUrl: String?,
    val pointsEarned: Int,
    val createdAt: LocalDateTime,
)

data class CreateScanResponse(
    val scan: ScanItemDto,
    val totalPoints: Int,
    val lifetimePoints: Int,
    val dailyLimitReached: Boolean,
)
