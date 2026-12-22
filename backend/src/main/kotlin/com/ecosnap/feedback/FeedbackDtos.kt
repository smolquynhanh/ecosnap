package com.ecosnap.feedback

import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotEmpty
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import java.time.LocalDateTime

data class CreateFeedbackRequest(
    @field:NotBlank(message = "Thiếu nhãn rác đúng đề xuất (suggested_category_code)")
    val suggestedCategoryCode: String,

    @field:Size(max = 255, message = "Ghi chú tối đa 255 ký tự")
    val note: String? = null,
)

data class ReviewFeedbackRequest(
    @field:NotBlank(message = "Thiếu trạng thái duyệt (status)")
    @field:Pattern(
        regexp = "^(approved|rejected)$",
        message = "status chỉ chấp nhận 'approved' hoặc 'rejected'",
    )
    val status: String,

    val verifiedCategoryCode: String? = null,
)

data class MarkTrainedRequest(
    @field:NotEmpty(message = "Danh sách feedback_ids không được rỗng")
    val feedbackIds: List<Long>,

    @field:NotBlank(message = "Thiếu phiên bản model mới (model_version)")
    @field:Size(max = 50, message = "model_version tối đa 50 ký tự")
    val modelVersion: String,
    val holdoutIds: List<Long> = emptyList(),
)

data class MarkTrainedResponse(
    val updatedCount: Int,
    val modelVersion: String,
    /** Số id bị bỏ qua: không tồn tại, chưa approved hoặc đã gắn với một phiên bản model trước đó. */
    val skippedCount: Int = 0,
    val holdoutCount: Int = 0,
)

data class CategoryLabelRef(
    val code: String,
    val name: String,
)

data class ScanFeedbackDto(
    val id: Long,
    val scanId: Long,
    val userId: Long,
    val imageUrl: String?,
    val confidence: Double,
    val modelVersion: String?,
    val predictedCategory: CategoryLabelRef,
    val suggestedCategory: CategoryLabelRef,
    val verifiedCategory: CategoryLabelRef?,
    val note: String?,
    val reviewStatus: String,
    val trainedModelVersion: String?,
    val holdoutModelVersion: String? = null,
    val reviewedAt: LocalDateTime?,
    val createdAt: LocalDateTime,
)
