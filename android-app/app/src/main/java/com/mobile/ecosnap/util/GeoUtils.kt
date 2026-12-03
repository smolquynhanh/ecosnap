package com.mobile.ecosnap.util

import java.text.Normalizer
import java.util.Calendar
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.sqrt

object GeoUtils {

    private const val EARTH_RADIUS_KM = 6371.0

    fun haversineDistanceKm(lat1: Double, lng1: Double, lat2: Double, lng2: Double): Double {
        val dLat = Math.toRadians(lat2 - lat1)
        val dLng = Math.toRadians(lng2 - lng1)
        val a = sin(dLat / 2) * sin(dLat / 2) +
            cos(Math.toRadians(lat1)) *
            cos(Math.toRadians(lat2)) *
            sin(dLng / 2) *
            sin(dLng / 2)
        val c = 2 * atan2(sqrt(a), sqrt(1 - a))
        return EARTH_RADIUS_KM * c
    }

    fun formatDistance(distanceKm: Double?): String {
        if (distanceKm == null) return ""
        return if (distanceKm < 1.0) {
            val meters = (distanceKm * 1000).toInt().coerceAtLeast(10)
            "$meters m"
        } else {
            String.format(Locale.US, "%.1f km", distanceKm)
        }
    }

    fun groupLabel(officialGroup: String): String = when (officialGroup) {
        "recyclable" -> "Tái chế"
        "food" -> "Thực phẩm"
        else -> "Khác"
    }

    /**
     * Bỏ dấu tiếng Việt để tìm kiếm từ khóa không phân biệt dấu (vd: "thu duc" khớp "Thủ Đức").
     */
    fun normalizeForSearch(input: String): String {
        val decomposed = Normalizer.normalize(input, Normalizer.Form.NFD)
        return decomposed
            .replace("\\p{InCombiningDiacriticalMarks}+".toRegex(), "")
            .replace('đ', 'd')
            .replace('Đ', 'D')
            .lowercase(Locale.ROOT)
            .trim()
    }

    /**
     * Kiểm tra giờ mở cửa theo định dạng phổ biến ở Việt Nam ("24/7", "T2-CN 07:00 - 20:00", "T2-T6 08:00-17:00").
     */
    fun isOpenNow(openHours: String?, now: Calendar = Calendar.getInstance()): Boolean? {
        val text = openHours?.trim().orEmpty()
        if (text.isEmpty()) return null
        if (Regex("24\\s*/\\s*7", RegexOption.IGNORE_CASE).containsMatchIn(text)) return true

        val rawDow = now.get(Calendar.DAY_OF_WEEK)
        val currentDay = if (rawDow == Calendar.SUNDAY) 8 else rawDow // T2=2..T7=7, CN=8

        val dayMatch = Regex("(T[2-7]|CN)\\s*-\\s*(T[2-7]|CN)", RegexOption.IGNORE_CASE).find(text)
        if (dayMatch != null) {
            val startDay = parseVietnameseDayToken(dayMatch.groupValues[1])
            val endDay = parseVietnameseDayToken(dayMatch.groupValues[2])
            if (startDay != null && endDay != null) {
                val inRange = if (startDay <= endDay) {
                    currentDay in startDay..endDay
                } else {
                    currentDay >= startDay || currentDay <= endDay
                }
                if (!inRange) return false
            }
        }

        val timeMatch = Regex("(\\d{1,2}):(\\d{2})\\s*-\\s*(\\d{1,2}):(\\d{2})").find(text)
            ?: return null

        val openMin = toMinutes(timeMatch.groupValues[1], timeMatch.groupValues[2]) ?: return null
        val closeMin = toMinutes(timeMatch.groupValues[3], timeMatch.groupValues[4]) ?: return null
        val nowMin = now.get(Calendar.HOUR_OF_DAY) * 60 + now.get(Calendar.MINUTE)

        return if (closeMin >= openMin) {
            nowMin in openMin..closeMin
        } else {
            nowMin >= openMin || nowMin <= closeMin
        }
    }

    private fun parseVietnameseDayToken(token: String): Int? {
        val norm = token.trim().uppercase(Locale.ROOT)
        if (norm == "CN") return 8
        val match = Regex("^T([2-7])$").find(norm) ?: return null
        return match.groupValues[1].toIntOrNull()
    }

    private fun toMinutes(hourStr: String, minStr: String): Int? {
        val h = hourStr.toIntOrNull() ?: return null
        val m = minStr.toIntOrNull() ?: return null
        if (h !in 0..24 || m !in 0..59) return null
        return h * 60 + m
    }
}
