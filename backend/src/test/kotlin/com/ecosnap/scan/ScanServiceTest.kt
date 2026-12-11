package com.ecosnap.scan

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.ledger.CustomerBalance
import com.ecosnap.ledger.PointLedgerRepository
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.model.ModelRepository
import com.ecosnap.storage.StorageService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockMultipartFile
import java.time.LocalDateTime

class ScanServiceTest {

    private val scanRepository = mock(ScanRepository::class.java)
    private val categoryRepository = mock(CategoryRepository::class.java)
    private val modelRepository = mock(ModelRepository::class.java)
    private val ledgerRepository = mock(PointLedgerRepository::class.java)
    private val pointLedgerService = PointLedgerService(ledgerRepository)
    private val storageService = mock(StorageService::class.java)
    private val properties = AppProperties(
        scan = AppProperties.ScanProperties(
            minConfidence = 0.7,
            pointsPerScan = 10,
            dailyPointsCap = 100,
            maxImageMb = 5,
        )
    )
    private val scanService = ScanService(
        scanRepository,
        categoryRepository,
        modelRepository,
        pointLedgerService,
        storageService,
        properties,
    )
    private val dummyImage = MockMultipartFile("image", "test.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
    private val prepared = StorageService.PreparedScanImage(
        bytes = byteArrayOf(1, 2, 3),
        extension = ".jpg",
        sha256 = "a".repeat(64),
    )

    @Test
    fun `createScan awards points even after blurry zero-point scans and records ledger`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(20, 70))
        // 5 lần quét ảnh mờ trước đó (scanCount = 5) nhưng mới có 2 lần được cộng điểm (rewardedCount = 2)
        `when`(scanRepository.findTodayLimit(10L))
            .thenReturn(ScanRepository.DailyLimitState(scanCount = 5, rewardedCount = 2, pointsToday = 20))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(false)
        `when`(storageService.savePreparedScanImage(prepared)).thenReturn("scans/abc.jpg")
        `when`(storageService.urlFor("scans/abc.jpg")).thenReturn("http://localhost:3000/uploads/scans/abc.jpg")
        `when`(modelRepository.findIdByVersion("mobilenetv3_v1.0.0")).thenReturn(1L)
        `when`(scanRepository.insertScan(10L, 1L, 0.91, 1L, "scans/abc.jpg", prepared.sha256, 10, 1L)).thenReturn(99L)
        `when`(scanRepository.findById(99L)).thenReturn(
            ScanRepository.ScanRow(
                id = 99L,
                userId = 10L,
                categoryId = 1L,
                categoryCode = "plastic",
                categoryName = "Nhựa tái chế",
                confidence = 0.91,
                modelVersion = "mobilenetv3_v1.0.0",
                imagePath = "scans/abc.jpg",
                pointsEarned = 10,
                createdAt = LocalDateTime.now(),
            )
        )

        val res = scanService.createScan(10L, "plastic", 0.91, "mobilenetv3_v1.0.0", dummyImage)
        assertEquals(10, res.scan.pointsEarned)
        assertEquals(30, res.totalPoints)
        assertEquals(80, res.lifetimePoints)
        assertFalse(res.dailyLimitReached)
        verify(scanRepository).recordDailyScanUsage(10L, 10)
        verify(ledgerRepository).updateCustomerBalance(10L, 30, 80)
        verify(ledgerRepository).insertTransaction(10L, 10, 30, "scan_reward", "scans", 99L, "Quét rác: Nhựa tái chế", 10)
    }

    @Test
    fun `createScan rejects non-customer before writing image to disk`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(99L)).thenReturn(null)

        val err = assertThrows(ApiException::class.java) {
            scanService.createScan(99L, "plastic", 0.9, null, dummyImage)
        }
        assertEquals("CUSTOMER_ONLY", err.code)
        verify(storageService, never()).savePreparedScanImage(prepared)
    }

    @Test
    fun `createScan rejects duplicate sha256 image before writing to disk`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(20, 70))
        `when`(scanRepository.findTodayLimit(10L)).thenReturn(ScanRepository.DailyLimitState(1, 1, 10))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(true)

        val err = assertThrows(ApiException::class.java) {
            scanService.createScan(10L, "plastic", 0.95, null, dummyImage)
        }
        assertEquals("DUPLICATE_IMAGE", err.code)
        verify(storageService, never()).savePreparedScanImage(prepared)
    }

    @Test
    fun `createScan awards nothing and forfeits points when daily cap already reached`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(50, 150))
        `when`(scanRepository.findTodayLimit(10L))
            .thenReturn(ScanRepository.DailyLimitState(scanCount = 25, rewardedCount = 10, pointsToday = 100))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(false)
        `when`(storageService.savePreparedScanImage(prepared)).thenReturn("scans/limit.jpg")
        `when`(scanRepository.insertScan(10L, 1L, 0.85, null, "scans/limit.jpg", prepared.sha256, 0, 1L)).thenReturn(100L)
        `when`(scanRepository.findById(100L)).thenReturn(
            ScanRepository.ScanRow(
                id = 100L,
                userId = 10L,
                categoryId = 1L,
                categoryCode = "plastic",
                categoryName = "Nhựa tái chế",
                confidence = 0.85,
                modelVersion = null,
                imagePath = "scans/limit.jpg",
                pointsEarned = 0,
                createdAt = LocalDateTime.now(),
            )
        )

        val res = scanService.createScan(10L, "plastic", 0.85, null, dummyImage)
        assertEquals(0, res.scan.pointsEarned)
        assertTrue(res.dailyLimitReached)
        assertEquals(10, res.pointsForfeited)
        assertEquals(100, res.pointsToday)
    }

    @Test
    fun `createScan truncates reward to remaining points of the day cap`() {
        // Đã có 91 điểm hôm nay, lần quét này đáng 12 điểm -> chỉ cộng 9, bỏ 3 điểm
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế", rewardPoints = 12))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(91, 91))
        `when`(scanRepository.findTodayLimit(10L))
            .thenReturn(ScanRepository.DailyLimitState(scanCount = 40, rewardedCount = 9, pointsToday = 91))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(false)
        `when`(storageService.savePreparedScanImage(prepared)).thenReturn("scans/cap.jpg")
        `when`(scanRepository.insertScan(10L, 1L, 0.9, null, "scans/cap.jpg", prepared.sha256, 9, 1L)).thenReturn(101L)
        `when`(scanRepository.findById(101L)).thenReturn(
            ScanRepository.ScanRow(
                id = 101L, userId = 10L, categoryId = 1L, categoryCode = "plastic", categoryName = "Nhựa tái chế",
                confidence = 0.9, modelVersion = null, imagePath = "scans/cap.jpg", pointsEarned = 9,
                createdAt = LocalDateTime.now(),
            )
        )

        val res = scanService.createScan(10L, "plastic", 0.9, null, dummyImage)
        assertEquals(9, res.scan.pointsEarned)
        assertEquals(3, res.pointsForfeited)
        assertEquals(100, res.pointsToday)
        assertEquals(100, res.dailyPointsCap)
        assertTrue(res.dailyLimitReached)
        verify(scanRepository).recordDailyScanUsage(10L, 9)
    }

    @Test
    fun `createScan has no limit on number of scans per day`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(100, 100))
        `when`(scanRepository.findTodayLimit(10L))
            .thenReturn(ScanRepository.DailyLimitState(scanCount = 500, rewardedCount = 10, pointsToday = 100))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(false)
        `when`(storageService.savePreparedScanImage(prepared)).thenReturn("scans/many.jpg")
        `when`(scanRepository.insertScan(10L, 1L, 0.9, null, "scans/many.jpg", prepared.sha256, 0, 1L)).thenReturn(102L)
        `when`(scanRepository.findById(102L)).thenReturn(
            ScanRepository.ScanRow(
                id = 102L, userId = 10L, categoryId = 1L, categoryCode = "plastic", categoryName = "Nhựa tái chế",
                confidence = 0.9, modelVersion = null, imagePath = "scans/many.jpg", pointsEarned = 0,
                createdAt = LocalDateTime.now(),
            )
        )

        // Không ném lỗi dù đã quét 500 lần trong ngày
        val res = scanService.createScan(10L, "plastic", 0.9, null, dummyImage)
        assertEquals(0, res.scan.pointsEarned)
    }

    @Test
    fun `deleteScan rejects when customer already spent points earned from the scan`() {
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(totalPoints = 5, lifetimePoints = 100))
        `when`(scanRepository.findByIdAndUserId(77L, 10L)).thenReturn(
            ScanRepository.ScanRow(
                id = 77L,
                userId = 10L,
                categoryId = 1L,
                categoryCode = "plastic",
                categoryName = "Nhựa tái chế",
                confidence = 0.9,
                modelVersion = null,
                imagePath = "scans/s77.jpg",
                pointsEarned = 10,
                createdAt = LocalDateTime.now(),
            )
        )

        val err = assertThrows(ApiException::class.java) {
            scanService.deleteScan(10L, 77L)
        }
        assertEquals("CANNOT_DELETE_SPENT_SCAN", err.code)
    }

    @Test
    fun `createScan rejects out of range confidence`() {
        val err = assertThrows(ApiException::class.java) {
            scanService.createScan(10L, "plastic", 1.5, null, dummyImage)
        }
        assertEquals("INVALID_CONFIDENCE", err.code)
    }

    @Test
    fun `createScanWithPrediction caps points at AI prediction when user switches to higher-point chip`() {
        `when`(categoryRepository.findIdAndNameByCode("battery"))
            .thenReturn(CategoryRepository.CategoryRef(6L, "battery", "Rác nguy hại / Pin", rewardPoints = 20))
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế", rewardPoints = 10))
        `when`(storageService.prepareScanImage(dummyImage)).thenReturn(prepared)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(0, 0))
        `when`(scanRepository.findTodayLimit(10L)).thenReturn(ScanRepository.DailyLimitState(0, 0, 0))
        `when`(scanRepository.existsByImageSha256(prepared.sha256)).thenReturn(false)
        `when`(storageService.savePreparedScanImage(prepared)).thenReturn("scans/battery_override.jpg")
        `when`(scanRepository.insertScan(10L, 6L, 1.0, null, "scans/battery_override.jpg", prepared.sha256, 10, 1L)).thenReturn(105L)
        `when`(scanRepository.findById(105L)).thenReturn(
            ScanRepository.ScanRow(
                id = 105L,
                userId = 10L,
                categoryId = 6L,
                categoryCode = "battery",
                categoryName = "Rác nguy hại / Pin",
                confidence = 1.0,
                modelVersion = null,
                imagePath = "scans/battery_override.jpg",
                pointsEarned = 10,
                createdAt = LocalDateTime.now(),
                predictedCategoryId = 1L,
            )
        )

        val res = scanService.createScanWithPrediction(
            userId = 10L,
            categoryCode = "battery",
            confidence = 1.0,
            modelVersion = null,
            imageFile = dummyImage,
            confirmed = true,
            predictedCategoryCode = "plastic",
        )
        assertEquals(10, res.scan.pointsEarned)
        verify(scanRepository).insertAutoFeedbackIfCorrected(105L, 10L, 1L, 6L)
        verify(ledgerRepository).insertTransaction(10L, 10, 10, "scan_reward", "scans", 105L, "Quét rác: Rác nguy hại / Pin", 10)
    }

    @Test
    fun `deleteScan keeps image file on disk when scan has training feedback and records negative lifetimeDelta`() {
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(totalPoints = 50, lifetimePoints = 100))
        `when`(scanRepository.findByIdAndUserId(88L, 10L)).thenReturn(
            ScanRepository.ScanRow(
                id = 88L,
                userId = 10L,
                categoryId = 1L,
                categoryCode = "plastic",
                categoryName = "Nhựa tái chế",
                confidence = 0.9,
                modelVersion = null,
                imagePath = "scans/train_88.jpg",
                pointsEarned = 10,
                createdAt = LocalDateTime.now(),
            )
        )
        `when`(scanRepository.softDelete(88L, 10L)).thenReturn(1)
        `when`(scanRepository.hasFeedback(88L)).thenReturn(true)

        scanService.deleteScan(10L, 88L)

        verify(ledgerRepository).updateCustomerBalance(10L, 40, 90)
        verify(ledgerRepository).insertTransaction(10L, -10, 40, "scan_revert", "scans", 88L, "Thu hồi điểm do xóa lần quét #88", -10)
        verify(storageService, never()).deleteIfExists("scans/train_88.jpg")
    }
}
