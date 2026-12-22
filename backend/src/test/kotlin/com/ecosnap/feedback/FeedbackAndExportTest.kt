package com.ecosnap.feedback

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.model.ModelRepository
import com.ecosnap.scan.ScanRepository
import com.ecosnap.storage.StorageService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import tools.jackson.databind.json.JsonMapper
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.nio.charset.StandardCharsets
import java.time.LocalDateTime
import java.util.zip.ZipInputStream

class FeedbackAndExportTest {

    private val feedbackRepository = mock(FeedbackRepository::class.java)
    private val scanRepository = mock(ScanRepository::class.java)
    private val categoryRepository = mock(CategoryRepository::class.java)
    private val modelRepository = mock(ModelRepository::class.java)
    private val storageService = mock(StorageService::class.java)
    private val jsonMapper = JsonMapper.builder().build()

    private val feedbackService = FeedbackService(
        feedbackRepository,
        scanRepository,
        categoryRepository,
        modelRepository,
        storageService,
        jsonMapper,
    )
    private val exportService = DatasetExportService(feedbackRepository, storageService)

    @Test
    fun `submitFeedback rejects when suggested category matches predicted category`() {
        `when`(scanRepository.findByIdAndUserId(5L, 10L)).thenReturn(
            ScanRepository.ScanRow(
                id = 5L,
                userId = 10L,
                categoryId = 2L,
                categoryCode = "paper",
                categoryName = "Giấy / Carton",
                confidence = 0.61,
                modelVersion = "mobilenetv3_v1.0.0",
                imagePath = "scans/s5.jpg",
                pointsEarned = 0,
                createdAt = LocalDateTime.now(),
            )
        )
        `when`(categoryRepository.findIdAndNameByCode("paper"))
            .thenReturn(CategoryRepository.CategoryRef(2L, "paper", "Giấy / Carton"))

        val err = assertThrows(ApiException::class.java) {
            feedbackService.submitFeedback(10L, 5L, CreateFeedbackRequest("paper"))
        }
        assertEquals("SAME_CATEGORY", err.code)
    }

    @Test
    fun `reviewFeedback updates pending feedback and writes audit log when approved`() {
        val pendingRow = FeedbackRepository.FeedbackRow(
            id = 11L,
            scanId = 5L,
            userId = 10L,
            imagePath = "scans/s5.jpg",
            confidence = 0.61,
            modelVersion = "mobilenetv3_v1.0.0",
            predictedCategoryId = 2L,
            predictedCode = "paper",
            predictedName = "Giấy / Carton",
            suggestedCategoryId = 1L,
            suggestedCode = "plastic",
            suggestedName = "Nhựa tái chế",
            verifiedCategoryId = null,
            verifiedCode = null,
            verifiedName = null,
            note = "Chai nhựa bị bẹp",
            reviewStatus = "pending",
            trainedModelVersion = null,
            reviewedAt = null,
            createdAt = LocalDateTime.now(),
        )
        val approvedRow = pendingRow.copy(
            verifiedCategoryId = 1L,
            verifiedCode = "plastic",
            verifiedName = "Nhựa tái chế",
            reviewStatus = "approved",
            reviewedAt = LocalDateTime.now(),
        )

        `when`(feedbackRepository.isAdminProfilePresent(1L)).thenReturn(true)
        `when`(feedbackRepository.lockById(11L)).thenReturn(pendingRow)
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(feedbackRepository.updateReview(11L, "approved", 1L, 1L)).thenReturn(1)
        `when`(feedbackRepository.findById(11L)).thenReturn(approvedRow)

        val result = feedbackService.reviewFeedback(1L, 11L, ReviewFeedbackRequest(status = "approved"))
        assertEquals("approved", result.reviewStatus)
        verify(feedbackRepository).updateReview(11L, "approved", 1L, 1L)
        verify(feedbackRepository).insertAuditLog(
            1L,
            "APPROVE_FEEDBACK",
            "scan_feedbacks",
            11L,
            jsonMapper.writeValueAsString(
                mapOf(
                    "status" to "approved",
                    "scan_id" to 5L,
                    "predicted_code" to "paper",
                    "suggested_code" to "plastic",
                    "verified_code" to "plastic",
                )
            ),
        )
    }

    @Test
    fun `reviewFeedback rejects re-reviewing already approved feedback`() {
        val approvedRow = FeedbackRepository.FeedbackRow(
            id = 11L,
            scanId = 5L,
            userId = 10L,
            imagePath = "scans/s5.jpg",
            confidence = 0.61,
            modelVersion = "mobilenetv3_v1.0.0",
            predictedCategoryId = 2L,
            predictedCode = "paper",
            predictedName = "Giấy / Carton",
            suggestedCategoryId = 1L,
            suggestedCode = "plastic",
            suggestedName = "Nhựa tái chế",
            verifiedCategoryId = 1L,
            verifiedCode = "plastic",
            verifiedName = "Nhựa tái chế",
            note = null,
            reviewStatus = "approved",
            trainedModelVersion = "mobilenetv3_v2.0.0",
            reviewedAt = LocalDateTime.now(),
            createdAt = LocalDateTime.now(),
        )
        `when`(feedbackRepository.isAdminProfilePresent(1L)).thenReturn(true)
        `when`(feedbackRepository.lockById(11L)).thenReturn(approvedRow)

        val err = assertThrows(ApiException::class.java) {
            feedbackService.reviewFeedback(1L, 11L, ReviewFeedbackRequest(status = "rejected"))
        }
        assertEquals("FEEDBACK_ALREADY_REVIEWED", err.code)
    }

    @Test
    fun `markTrained reports samples skipped because they were already trained`() {
        `when`(modelRepository.findIdByVersion("mobilenetv3_v2.0.0")).thenReturn(2L)
        // 3 id gửi lên (1 id trùng) -> chỉ 1 mẫu chưa train được gắn phiên bản mới
        `when`(feedbackRepository.markTrained(listOf(11L, 12L), 2L)).thenReturn(1)

        val res = feedbackService.markTrained(MarkTrainedRequest(listOf(11L, 12L, 11L), "mobilenetv3_v2.0.0"))
        assertEquals(1, res.updatedCount)
        assertEquals(1, res.skippedCount)
    }

    @Test
    fun `exportDataset builds ImageFolder zip with manifest csv`() {
        val sample = FeedbackRepository.ExportSample(
            feedbackId = 11L,
            scanId = 5L,
            imagePath = "scans/bottle.jpg",
            predictedCode = "paper",
            suggestedCode = "plastic",
            verifiedCode = "plastic",
            confidence = 0.61,
            modelVersion = "mobilenetv3_v1.0.0",
            createdAt = LocalDateTime.of(2026, 12, 3, 16, 0),
        )
        `when`(feedbackRepository.findApprovedForExport(true, 2000)).thenReturn(listOf(sample))
        `when`(storageService.readBytes("scans/bottle.jpg")).thenReturn(byteArrayOf(10, 20, 30))

        val out = ByteArrayOutputStream()
        exportService.writeApprovedDatasetZip(out, onlyUntrained = true, limit = 2000)

        val entries = mutableMapOf<String, ByteArray>()
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                entries[entry.name] = zip.readAllBytes()
                zip.closeEntry()
                entry = zip.nextEntry
            }
        }

        assertTrue(entries.containsKey("plastic/5_bottle.jpg"))
        assertTrue(entries.containsKey("manifest.csv"))
        val manifest = entries["manifest.csv"]!!.toString(StandardCharsets.UTF_8)
        assertTrue(manifest.contains("plastic/5_bottle.jpg"))
        assertTrue(manifest.contains("mobilenetv3_v1.0.0"))
    }

    @Test
    fun distinctHoldoutIsRecordedSeparately() {
        `when`(modelRepository.findIdByVersion("v2")).thenReturn(2L)
        `when`(feedbackRepository.markTrained(listOf(5L), 2L)).thenReturn(1)
        `when`(feedbackRepository.markTrained(listOf(9L), 2L, true)).thenReturn(1)
        val result = feedbackService.markTrained(MarkTrainedRequest(listOf(5), "v2", listOf(9)))
        assertEquals(1, result.updatedCount)
        assertEquals(1, result.holdoutCount)
        assertEquals(0, result.skippedCount)
        assertThrows(ApiException::class.java) {
            feedbackService.markTrained(MarkTrainedRequest(listOf(5), "v2", listOf(5)))
        }
    }

    @Test
    fun cursorAdvancesEvenWhenImageIsMissing() {
        val sample = FeedbackRepository.ExportSample(
            13, 7, "scans/missing.jpg", "paper", "metal", "metal", 0.8, "v1", LocalDateTime.now()
        )
        `when`(feedbackRepository.findApprovedForExport(false, 1, 12)).thenReturn(listOf(sample))
        val out = ByteArrayOutputStream()
        exportService.writeApprovedDatasetZip(out, false, 1, 12)
        ZipInputStream(ByteArrayInputStream(out.toByteArray())).use { zip ->
            assertEquals("next_cursor.txt", zip.nextEntry.name)
            assertEquals("13", zip.readAllBytes().decodeToString())
        }
    }
}
