package com.ecosnap.scan

import com.ecosnap.common.PageResponse
import com.ecosnap.security.AuthenticatedUser
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.web.bind.annotation.DeleteMapping
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile

@RestController
@RequestMapping("/api/v1/scans")
class ScanController(
    private val scanService: ScanService,
) {

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun create(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestPart("image") image: MultipartFile,
        @RequestParam("category_code") categoryCode: String,
        @RequestParam("confidence") confidence: Double,
        @RequestParam("model_version", required = false) modelVersion: String?,
        @RequestParam("confirmed", defaultValue = "true") confirmed: Boolean,
        @RequestParam("predicted_category_code", required = false) predictedCategoryCode: String?,
    ): ResponseEntity<CreateScanResponse> {
        val result = if (predictedCategoryCode == null) {
            scanService.createScan(
                userId = user.id,
                categoryCode = categoryCode,
                confidence = confidence,
                modelVersion = modelVersion,
                imageFile = image,
                confirmed = confirmed,
            )
        } else {
            scanService.createScanWithPrediction(
                userId = user.id,
                categoryCode = categoryCode,
                confidence = confidence,
                modelVersion = modelVersion,
                imageFile = image,
                confirmed = confirmed,
                predictedCategoryCode = predictedCategoryCode,
            )
        }
        return ResponseEntity.status(HttpStatus.CREATED).body(result)
    }

    @GetMapping("/stats")
    fun stats(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(defaultValue = "week") range: String,
    ): ScanStatsResponse = scanService.getScanStats(user.id, range)

    @GetMapping
    fun list(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "50") limit: Int,
        @RequestParam(required = false) from: String?,
        @RequestParam(required = false) to: String?,
    ): PageResponse<ScanItemDto> = scanService.listScans(user.id, page, limit, from, to)

    @GetMapping("/{id}")
    fun getOne(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
    ): ScanItemDto = scanService.getScan(user.id, id)

    @DeleteMapping("/{id}")
    fun delete(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @PathVariable id: Long,
    ): ResponseEntity<Void> {
        scanService.deleteScan(user.id, id)
        return ResponseEntity.noContent().build()
    }
}
