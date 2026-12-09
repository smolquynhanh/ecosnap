package com.ecosnap.scan

import java.time.LocalDateTime

data class ScanCategoryRef(
    val code: String,
    val name: String,
    val colorHex: String = "#2E7D32",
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
    val scansToday: Int = 0,
    val dailyLimit: Int = 20,
)

data class CategoryScanStatDto(
    val categoryId: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val rewardPoints: Int = 10,
    val colorHex: String = "#2E7D32",
    val disposalGuide: String?,
    val confirmedCount: Long,
    val pointsEarned: Long,
)

data class DailyChartStatDto(
    val date: String,
    val points: Int,
    val scans: Int,
)

data class ClassChartStatDto(
    val classCode: String,
    val className: String,
    val color: String,
    val scans: Int,
    val points: Int,
)

data class ScanStatsResponse(
    val range: String = "week",
    val totalPoints: Int = 0,
    val totalScans: Int = 0,
    val totalConfirmedScans: Long,
    val todayRewardedScans: Int,
    val dailyScanLimit: Int,
    val categories: List<CategoryScanStatDto>,
    val daily: List<DailyChartStatDto> = emptyList(),
    val byClass: List<ClassChartStatDto> = emptyList(),
)
