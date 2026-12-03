package com.ecosnap.scan

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.storage.StorageService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.mock.web.MockMultipartFile
import java.time.LocalDateTime

class ScanServiceTest {

    private val scanRepository = mock(ScanRepository::class.java)
    private val categoryRepository = mock(CategoryRepository::class.java)
    private val storageService = mock(StorageService::class.java)
    private val properties = AppProperties(
        scan = AppProperties.ScanProperties(
            minConfidence = 0.7,
            pointsPerScan = 10,
            dailyScanLimit = 5,
            maxImageMb = 5,
        )
    )
    private val scanService = ScanService(scanRepository, categoryRepository, storageService, properties)
    private val dummyImage = MockMultipartFile("image", "test.jpg", "image/jpeg", byteArrayOf(1, 2, 3))

    @Test
    fun `createScan awards points when confidence meets threshold and under daily limit`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.saveScanImage(dummyImage)).thenReturn("scans/abc.jpg")
        `when`(storageService.urlFor("scans/abc.jpg")).thenReturn("http://localhost:3000/uploads/scans/abc.jpg")
        `when`(scanRepository.lockCustomerPoints(10L)).thenReturn(ScanRepository.CustomerPointsState(20, 70))
        `when`(scanRepository.findTodayLimit(10L)).thenReturn(ScanRepository.DailyLimitState(scanCount = 2, pointsToday = 20))
        `when`(scanRepository.insertScan(10L, 1L, 0.91, "mobilenetv3_v1.0.0", "scans/abc.jpg", 10)).thenReturn(99L)
        `when`(scanRepository.findScanWithUserPoints(99L)).thenReturn(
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
                totalPoints = 30,
                lifetimePoints = 80,
            )
        )

        val res = scanService.createScan(10L, "plastic", 0.91, "mobilenetv3_v1.0.0", dummyImage)
        assertEquals(10, res.scan.pointsEarned)
        assertEquals(30, res.totalPoints)
        assertEquals(80, res.lifetimePoints)
        assertFalse(res.dailyLimitReached)
    }

    @Test
    fun `createScan rejects non-customer and deletes uploaded image`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.saveScanImage(dummyImage)).thenReturn("scans/noncust.jpg")
        `when`(scanRepository.lockCustomerPoints(99L)).thenReturn(null)

        val err = assertThrows(ApiException::class.java) {
            scanService.createScan(99L, "plastic", 0.9, null, dummyImage)
        }
        assertEquals("CUSTOMER_ONLY", err.code)
        verify(storageService).deleteIfExists("scans/noncust.jpg")
    }

    @Test
    fun `createScan sets dailyLimitReached true when eligible scan exceeds daily limit`() {
        `when`(categoryRepository.findIdAndNameByCode("plastic"))
            .thenReturn(CategoryRepository.CategoryRef(1L, "plastic", "Nhựa tái chế"))
        `when`(storageService.saveScanImage(dummyImage)).thenReturn("scans/limit.jpg")
        `when`(scanRepository.lockCustomerPoints(10L)).thenReturn(ScanRepository.CustomerPointsState(50, 150))
        `when`(scanRepository.findTodayLimit(10L)).thenReturn(ScanRepository.DailyLimitState(scanCount = 5, pointsToday = 50))
        `when`(scanRepository.insertScan(10L, 1L, 0.85, null, "scans/limit.jpg", 0)).thenReturn(100L)
        `when`(scanRepository.findScanWithUserPoints(100L)).thenReturn(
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
                totalPoints = 50,
                lifetimePoints = 150,
            )
        )

        val res = scanService.createScan(10L, "plastic", 0.85, null, dummyImage)
        assertEquals(0, res.scan.pointsEarned)
        assertTrue(res.dailyLimitReached)
    }

    @Test
    fun `deleteScan rejects when customer already spent points earned from the scan`() {
        `when`(scanRepository.lockCustomerPoints(10L)).thenReturn(ScanRepository.CustomerPointsState(totalPoints = 5, lifetimePoints = 100))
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
}
