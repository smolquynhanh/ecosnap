package com.mobile.ecosnap.core.data

data class CategoryLabelRefDto(val code: String, val name: String)

data class ScanFeedbackDto(
    val id: Long,
    val scanId: Long,
    val userId: Long,
    val imageUrl: String?,
    val confidence: Double,
    val modelVersion: String?,
    val predictedCategory: CategoryLabelRefDto,
    val suggestedCategory: CategoryLabelRefDto,
    val verifiedCategory: CategoryLabelRefDto?,
    val note: String?,
    val reviewStatus: String,
    val trainedModelVersion: String?,
    val holdoutModelVersion: String? = null,
    val reviewedAt: String?,
    val createdAt: String,
)

data class ReviewFeedbackRequest(val status: String, val verifiedCategoryCode: String? = null)

data class MarkTrainedRequest(
    val feedbackIds: List<Long>,
    val modelVersion: String,
    val holdoutIds: List<Long>,
) {
    fun validate() {
        require(modelVersion.isNotBlank() && feedbackIds.isNotEmpty())
        require(feedbackIds.all { it > 0 } && holdoutIds.all { it > 0 })
        require(feedbackIds.intersect(holdoutIds.toSet()).isEmpty())
    }
}

data class PointTransactionDto(
    val id: Long,
    val delta: Int,
    val balanceAfter: Int,
    val reason: String,
    val note: String?,
    val createdAt: String,
)

data class CreateFeedbackRequest(val suggestedCategoryCode: String)
data class ModelRelease(val version: String, val downloadUrl: String?, val sha256: String?)

data class MarkTrainedResponse(val updatedCount: Int, val modelVersion: String, val skippedCount: Int = 0, val holdoutCount: Int = 0)

data class WasteCategoryDto(
    val id: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val disposalGuide: String?,
    val iconUrl: String?,
    val rewardPoints: Int = 10,
    val colorHex: String = "#2E7D32",
)

data class WasteItemGuideDto(
    val id: Long,
    val name: String,
    val keywords: String?,
    val note: String?,
    val category: WasteCategoryDto,
)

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
    val createdAt: String,
)

data class CreateScanResponse(
    val scan: ScanItemDto,
    val totalPoints: Int,
    val lifetimePoints: Int,
    val dailyLimitReached: Boolean,
    val pointsToday: Int = 0,
    val dailyPointsCap: Int = 100,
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
    val totalConfirmedScans: Long = 0,
    val todayPoints: Int = 0,
    val dailyPointsCap: Int = 100,
    val categories: List<CategoryScanStatDto> = emptyList(),
    val daily: List<DailyChartStatDto> = emptyList(),
    val byClass: List<ClassChartStatDto> = emptyList(),
)
