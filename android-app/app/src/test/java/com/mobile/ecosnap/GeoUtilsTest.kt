package com.mobile.ecosnap

import com.mobile.ecosnap.util.GeoUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Calendar

class GeoUtilsTest {

    @Test
    fun haversineDistanceKm_computesAccurateDistance() {
        val km = GeoUtils.haversineDistanceKm(10.8698, 106.7429, 10.8655, 106.7295)
        assertTrue("Expected ~1.54km, got $km", km in 1.4..1.7)
        assertEquals(0.0, GeoUtils.haversineDistanceKm(10.8, 106.7, 10.8, 106.7), 0.0001)
    }

    @Test
    fun formatDistance_formatsMetersAndKilometers() {
        assertEquals("", GeoUtils.formatDistance(null))
        assertEquals("450 m", GeoUtils.formatDistance(0.45))
        assertEquals("1.5 km", GeoUtils.formatDistance(1.52))
    }

    @Test
    fun normalizeForSearch_stripsVietnameseAccents() {
        assertEquals("thu duc", GeoUtils.normalizeForSearch("Thủ Đức"))
        assertEquals("duong so 10", GeoUtils.normalizeForSearch("Đường số 10"))
    }

    @Test
    fun isOpenNow_evaluatesSchedulesCorrectly() {
        val monday10am = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 10, 0, 0)
        }
        val sunday10am = Calendar.getInstance().apply {
            set(2026, Calendar.DECEMBER, 6, 10, 0, 0)
        }
        val monday9pm = Calendar.getInstance().apply {
            set(2026, Calendar.NOVEMBER, 30, 21, 0, 0)
        }

        assertEquals(true, GeoUtils.isOpenNow("24/7", sunday10am))
        assertEquals(true, GeoUtils.isOpenNow("T2-T6 08:00 - 17:00", monday10am))
        assertEquals(false, GeoUtils.isOpenNow("T2-T6 08:00 - 17:00", sunday10am))
        assertEquals(true, GeoUtils.isOpenNow("T2-CN 07:00 - 20:00", sunday10am))
        assertEquals(false, GeoUtils.isOpenNow("T2-CN 07:00 - 20:00", monday9pm))
        assertNull(GeoUtils.isOpenNow("Liên hệ trước", monday10am))
    }
}
