package com.ecosnap.feedback

import com.ecosnap.common.PageResponse
import com.ecosnap.security.AuthenticatedUser
import jakarta.validation.Valid
import org.springframework.http.HttpHeaders
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.servlet.mvc.method.annotation.StreamingResponseBody

@RestController
@RequestMapping("/api/v1/scans")
class FeedbackController(
    private val feedbackService: FeedbackService,
) {

    @PostMapping("/{scanId}/feedback")
    fun submitFeedback(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable scanId: Long,
        @Valid @RequestBody request: CreateFeedbackRequest,
    ): ResponseEntity<ScanFeedbackDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(feedbackService.submitFeedback(user.id, scanId, request))

    @GetMapping("/feedbacks/me")
    fun myFeedbacks(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<ScanFeedbackDto> = feedbackService.listMyFeedbacks(user.id, page, limit)
}

@RestController
@RequestMapping("/api/v1/admin")
class AdminFeedbackController(
    private val feedbackService: FeedbackService,
    private val datasetExportService: DatasetExportService,
) {

    @GetMapping("/feedbacks")
    fun listFeedbacks(
        @RequestParam(required = false) status: String?,
        @RequestParam(name = "only_untrained", defaultValue = "false") onlyUntrained: Boolean,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "20") limit: Int,
    ): PageResponse<ScanFeedbackDto> =
        feedbackService.listAdminFeedbacks(status, onlyUntrained, page, limit)

    @PatchMapping("/feedbacks/{id}/review")
    fun reviewFeedback(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @Valid @RequestBody request: ReviewFeedbackRequest,
    ): ScanFeedbackDto = feedbackService.reviewFeedback(admin.id, id, request)

    @GetMapping("/dataset/export")
    fun exportDataset(
        @RequestParam(name = "only_untrained", defaultValue = "true") onlyUntrained: Boolean,
        @RequestParam(defaultValue = "2000") limit: Int,
        @RequestParam(name = "after_id", defaultValue = "0") afterId: Long,
    ): ResponseEntity<StreamingResponseBody> {
        val body = StreamingResponseBody { out ->
            datasetExportService.writeApprovedDatasetZip(out, onlyUntrained, limit, afterId)
        }
        return ResponseEntity.ok()
            .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"ecosnap-feedback-dataset.zip\"")
            .contentType(MediaType.parseMediaType("application/zip"))
            .body(body)
    }

    @PostMapping("/dataset/mark-trained")
    fun markTrained(
        @Valid @RequestBody request: MarkTrainedRequest,
    ): MarkTrainedResponse = feedbackService.markTrained(request)
}
