package com.ecosnap.feedback

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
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
    private val storageService = mock(StorageService::class.java)
    private val jsonMapper = JsonMapper.builder().build()

    private val feedbackService = FeedbackService(
        feedbackRepository,
        scanRepository,
        categoryRepository,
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
                totalPoints = null,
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
    fun `reviewFeedback updates feedback and writes audit log when approved`() {
        `when`(feedbackRepository.isAdminProfilePresent(1L)).thenReturn(true)
        `when`(feedbackRepository.findById(11L)).thenReturn(
            FeedbackRepository.FeedbackRow(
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
        )
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))

        feedbackService.reviewFeedback(1L, 11L, ReviewFeedbackRequest(status = "approved"))
        verify(feedbackRepository).updateReview(11L, "approved", 1L, 1L)
        verify(feedbackRepository).insertAuditLog(
            1L,
            "APPROVE_FEEDBACK",
            "scan_feedbacks",
            11L,
            jsonMapper.writeValueAsString(
                mapOf(
                    "scan_id" to 5L,
                    "predicted_code" to "paper",
                    "suggested_code" to "plastic",
                    "verified_code" to "plastic",
                )
            ),
        )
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
}
