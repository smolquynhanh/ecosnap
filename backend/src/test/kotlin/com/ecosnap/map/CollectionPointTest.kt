package com.ecosnap.map

import com.ecosnap.catalog.WasteCategoryDto
import com.ecosnap.common.ApiException
import com.ecosnap.storage.StorageService
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.`when`
import java.time.LocalDateTime
import java.time.LocalTime

class CollectionPointTest {

    @Test
    fun `schedule helper formats Vietnamese days and 24-7 cleanly`() {
        assertEquals(
            "24/7",
            CollectionScheduleHelper.formatOpenHours(
                opensAt = LocalTime.of(0, 0),
                closesAt = LocalTime.of(23, 59, 59),
                openDays = "1,2,3,4,5,6,7",
            ),
        )
        assertEquals(
            "T2-CN 07:00 - 20:00",
            CollectionScheduleHelper.formatOpenHours(
                opensAt = LocalTime.of(7, 0),
                closesAt = LocalTime.of(20, 0),
                openDays = "1,2,3,4,5,6,7",
            ),
        )
        assertEquals(
            "T2-T6 08:00 - 17:00",
            CollectionScheduleHelper.formatOpenHours(
                opensAt = LocalTime.of(8, 0),
                closesAt = LocalTime.of(17, 0),
                openDays = "1,2,3,4,5",
            ),
        )
    }

    @Test
    fun `schedule helper evaluates open state by day and time`() {
        val mon10am = LocalDateTime.of(2026, 11, 30, 10, 0)
        val sun10am = LocalDateTime.of(2026, 12, 6, 10, 0)

        assertTrue(
            CollectionScheduleHelper.isOpenNow(
                LocalTime.of(8, 0),
                LocalTime.of(17, 0),
                "1,2,3,4,5",
                mon10am,
            ) == true,
        )
        assertFalse(
            CollectionScheduleHelper.isOpenNow(
                LocalTime.of(8, 0),
                LocalTime.of(17, 0),
                "1,2,3,4,5",
                sun10am,
            ) == true,
        )
        assertNull(CollectionScheduleHelper.isOpenNow(null, null, null, mon10am))
    }

    @Test
    fun `service validates coordinate pair and formats collection point`() {
        val repo = mock(CollectionPointRepository::class.java)
        val storage = mock(StorageService::class.java)
        val service = CollectionPointService(repo, storage)

        assertThrows(ApiException::class.java) {
            service.listPoints(lat = 10.85, lng = null, radiusKm = null, categoryRaw = null, query = null, openOnly = false)
        }
        assertThrows(ApiException::class.java) {
            service.listPoints(lat = 10.85, lng = 106.7, radiusKm = -1.0, categoryRaw = null, query = null, openOnly = false)
        }

        val row = CollectionPointRepository.PointRow(
            id = 1L,
            name = "Trạm Xanh Tam Bình",
            address = "638 Tô Ngọc Vân",
            latitude = 10.8698,
            longitude = 106.7429,
            opensAt = LocalTime.of(0, 0),
            closesAt = LocalTime.of(23, 59, 59),
            openDays = "1,2,3,4,5,6,7",
            description = "Nhận pin & nhựa",
            phone = "028 3897 1001",
            imagePath = null,
            distanceKm = 1.25,
        )
        `when`(repo.findApprovedPoints(10.86, 106.73, null, listOf("battery"), null)).thenReturn(listOf(row))
        `when`(repo.findCategoriesByPointIds(listOf(1L))).thenReturn(
            mapOf(
                1L to listOf(
                    WasteCategoryDto(6L, "battery", "Pin cũ", "other", true, "Gom riêng", null),
                ),
            ),
        )

        val response = service.listPoints(
            lat = 10.86,
            lng = 106.73,
            radiusKm = null,
            categoryRaw = "battery",
            query = null,
            openOnly = true,
        )
        assertEquals(1, response.collectionPoints.size)
        assertEquals("24/7", response.collectionPoints.first().openHours)
        assertEquals(true, response.collectionPoints.first().isOpenNow)
    }
}
