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
    /** true khi lần quét này bị cắt bớt điểm vì chạm trần điểm ngày */
    val dailyLimitReached: Boolean,
    val pointsToday: Int = 0,
    val dailyPointsCap: Int = 100,
    /** Số điểm lẽ ra được cộng nhưng bị bỏ do vượt trần (không cộng dồn sang hôm sau) */
    val pointsForfeited: Int = 0,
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
    val todayPoints: Int,
    val dailyPointsCap: Int,
    val categories: List<CategoryScanStatDto>,
    val daily: List<DailyChartStatDto> = emptyList(),
    val byClass: List<ClassChartStatDto> = emptyList(),
)
