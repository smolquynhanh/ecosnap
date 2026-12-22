package com.ecosnap.feedback

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.model.ModelRepository
import com.ecosnap.scan.ScanRepository
import com.ecosnap.storage.StorageService
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import tools.jackson.databind.json.JsonMapper

@Service
class FeedbackService(
    private val feedbackRepository: FeedbackRepository,
    private val scanRepository: ScanRepository,
    private val categoryRepository: CategoryRepository,
    private val modelRepository: ModelRepository,
    private val storageService: StorageService,
    private val jsonMapper: JsonMapper,
) {

    @Transactional
    fun submitFeedback(userId: Long, scanId: Long, request: CreateFeedbackRequest): ScanFeedbackDto {
        val scan = scanRepository.findByIdAndUserId(scanId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "SCAN_NOT_FOUND", "Không tìm thấy lần quét")

        val suggested = categoryRepository.findIdAndNameByCode(request.suggestedCategoryCode.trim())
            ?: throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_CATEGORY",
                "suggested_category_code không tồn tại",
            )

        if (suggested.id == scan.predictedCategoryId) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "SAME_CATEGORY",
                "Nhãn đề xuất trùng với kết quả nhận diện ban đầu",
            )
        }

        val note = request.note?.trim()?.takeIf { it.isNotEmpty() }
        val feedbackId = try {
            feedbackRepository.insertFeedback(
                scanId = scan.id,
                userId = userId,
                predictedCategoryId = scan.predictedCategoryId,
                suggestedCategoryId = suggested.id,
                note = note,
            )
        } catch (_: DuplicateKeyException) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "FEEDBACK_ALREADY_EXISTS",
                "Lần quét này đã được báo sai trước đó",
            )
        }

        return feedbackRepository.findById(feedbackId)?.toDto()
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được phản hồi vừa tạo")
    }

    fun listMyFeedbacks(userId: Long, page: Int, limit: Int): PageResponse<ScanFeedbackDto> {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = feedbackRepository.countByUser(userId)
        val rows = feedbackRepository.listByUser(userId, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows.map { it.toDto() })
    }

    fun listAdminFeedbacks(
        status: String?,
        onlyUntrained: Boolean,
        page: Int,
        limit: Int,
    ): PageResponse<ScanFeedbackDto> {
        val normalizedStatus = status?.trim()?.takeIf { it.isNotEmpty() }
        if (normalizedStatus != null && normalizedStatus !in setOf("pending", "approved", "rejected")) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_STATUS",
                "status chỉ chấp nhận pending, approved hoặc rejected",
            )
        }

        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = feedbackRepository.countAdmin(normalizedStatus, onlyUntrained)
        val rows = feedbackRepository.listAdmin(normalizedStatus, onlyUntrained, safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows.map { it.toDto() })
    }

    @Transactional
    fun reviewFeedback(
        adminUserId: Long,
        feedbackId: Long,
        request: ReviewFeedbackRequest,
    ): ScanFeedbackDto {
        if (!feedbackRepository.isAdminProfilePresent(adminUserId)) {
            throw ApiException(HttpStatus.FORBIDDEN, "ADMIN_PROFILE_REQUIRED", "Tài khoản chưa có hồ sơ quản trị (admins)")
        }

        val existing = feedbackRepository.lockById(feedbackId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "FEEDBACK_NOT_FOUND", "Không tìm thấy phản hồi")

        if (existing.reviewStatus != "pending") {
            throw ApiException(
                HttpStatus.CONFLICT,
                "FEEDBACK_ALREADY_REVIEWED",
                "Phản hồi này đã được duyệt trước đó (${existing.reviewStatus})",
            )
        }

        var verifiedCode: String? = null
        val verifiedCategoryId = if (request.status == "approved") {
            val targetCode = request.verifiedCategoryCode?.trim()?.takeIf { it.isNotEmpty() }
                ?: existing.suggestedCode
            val category = categoryRepository.findIdAndNameByCode(targetCode)
                ?: throw ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_CATEGORY",
                    "verified_category_code không tồn tại",
                )
            verifiedCode = category.code
            category.id
        } else {
            null
        }

        val updated = feedbackRepository.updateReview(
            feedbackId = feedbackId,
            reviewStatus = request.status,
            verifiedCategoryId = verifiedCategoryId,
            adminUserId = adminUserId,
        )
        if (updated == 0) {
            throw ApiException(HttpStatus.CONFLICT, "FEEDBACK_ALREADY_REVIEWED", "Phản hồi này đã được duyệt trước đó")
        }

        val action = if (request.status == "approved") "APPROVE_FEEDBACK" else "REJECT_FEEDBACK"
        val auditDetail = jsonMapper.writeValueAsString(
            mapOf(
                "status" to request.status,
                "scan_id" to existing.scanId,
                "predicted_code" to existing.predictedCode,
                "suggested_code" to existing.suggestedCode,
                "verified_code" to verifiedCode,
            )
        )
        feedbackRepository.insertAuditLog(
            adminId = adminUserId,
            action = action,
            targetTable = "scan_feedbacks",
            targetId = feedbackId,
            detailJson = auditDetail,
        )

        return feedbackRepository.findById(feedbackId)?.toDto()
            ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được phản hồi sau duyệt")
    }

    @Transactional
    fun markTrained(request: MarkTrainedRequest): MarkTrainedResponse {
        val cleanVersion = request.modelVersion.trim()
        val modelVersionId = modelRepository.findIdByVersion(cleanVersion)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "MODEL_VERSION_NOT_FOUND", "Không tìm thấy phiên bản model $cleanVersion")
        val distinctIds = request.feedbackIds.distinct()
        // Mẫu đã gắn phiên bản model trước đó giữ nguyên (không ghi đè lịch sử train)
        val holdoutIds = request.holdoutIds.distinct()
        if (distinctIds.intersect(holdoutIds.toSet()).isNotEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "OVERLAPPING_SPLITS", "Mẫu đánh giá trùng với mẫu huấn luyện")
        }
        val updatedCount = distinctIds.chunked(1000).sumOf { feedbackRepository.markTrained(it, modelVersionId) }
        val holdoutCount = holdoutIds.chunked(1000).sumOf { feedbackRepository.markTrained(it, modelVersionId, true) }
        return MarkTrainedResponse(
            updatedCount = updatedCount,
            modelVersion = cleanVersion,
            holdoutCount = holdoutCount,
            skippedCount = distinctIds.size + holdoutIds.size - updatedCount - holdoutCount,
        )
    }

    private fun FeedbackRepository.FeedbackRow.toDto(): ScanFeedbackDto = ScanFeedbackDto(
        id = id,
        scanId = scanId,
        userId = userId,
        imageUrl = storageService.urlFor(imagePath),
        confidence = confidence,
        modelVersion = modelVersion,
        predictedCategory = CategoryLabelRef(code = predictedCode, name = predictedName),
        suggestedCategory = CategoryLabelRef(code = suggestedCode, name = suggestedName),
        verifiedCategory = if (verifiedCode != null && verifiedName != null) {
            CategoryLabelRef(code = verifiedCode, name = verifiedName)
        } else {
            null
        },
        note = note,
        reviewStatus = reviewStatus,
        trainedModelVersion = trainedModelVersion,
        holdoutModelVersion = holdoutModelVersion,
        reviewedAt = reviewedAt,
        createdAt = createdAt,
    )
}
