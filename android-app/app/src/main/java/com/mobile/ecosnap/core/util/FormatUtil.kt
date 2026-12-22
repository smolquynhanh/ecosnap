package com.mobile.ecosnap.core.util

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

object FormatUtil {
    private val viLocale = Locale.forLanguageTag("vi-VN")
    private val outDateTime = SimpleDateFormat("HH:mm, dd/MM/yyyy", viLocale)
    private val outDate = SimpleDateFormat("dd/MM/yyyy", viLocale)

    fun points(value: Number): String = NumberFormat.getIntegerInstance(viLocale).format(value.toLong())

    fun parseServerTime(raw: String?): Date? {
        if (raw.isNullOrBlank()) return null
        // LocalDateTime của backend là giờ Việt Nam. Ưu tiên offset nếu API có gửi.
        val match = timestamp.matchEntire(raw.trim()) ?: return null
        val (day, clock, fraction, offset) = match.destructured
        val zone = when (offset) {
            "" -> "Asia/Ho_Chi_Minh"
            "Z" -> "UTC"
            else -> "GMT$offset"
        }
        val millis = fraction.take(3).padEnd(3, '0')
        val time = clock.ifEmpty { "00:00:00" }
        return runCatching {
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss.SSS", Locale.US).apply {
                isLenient = false
                timeZone = TimeZone.getTimeZone(zone)
            }.parse("$day $time.$millis")
        }.getOrNull()
    }

    private val timestamp = Regex(
        """(\d{4}-\d\d-\d\d)(?:[T ](\d\d:\d\d:\d\d)(?:\.(\d+))?)?(Z|[+-]\d\d:\d\d)?"""
    )

    fun dateTime(raw: String?): String =
        parseServerTime(raw)?.let { outDateTime.format(it) } ?: (raw ?: "—")

    fun date(raw: String?): String =
        parseServerTime(raw)?.let { outDate.format(it) } ?: (raw ?: "—")

    fun dayShort(yyyyMmDd: String): String {
        val parts = yyyyMmDd.split("-")
        return if (parts.size == 3) "${parts[2]}/${parts[1]}" else yyyyMmDd
    }

    fun countdown(msLeft: Long): String {
        if (msLeft <= 0L) return "Đã hết hạn"
        val totalSec = msLeft / 1000L
        val days = totalSec / 86_400L
        val hours = (totalSec % 86_400L) / 3600L
        val mins = (totalSec % 3600L) / 60L
        val secs = totalSec % 60L
        return String.format(viLocale, "Còn %d ngày %02d:%02d:%02d", days, hours, mins, secs)
    }

    fun statusLabel(status: String?): String = when (status) {
        "pending", "active" -> "Còn hiệu lực"
        "redeemed" -> "Đã nhận cây"
        "cancelled" -> "Đã huỷ"
        "expired" -> "Đã hết hạn"
        else -> status ?: "—"
    }

    fun roleLabel(role: String?, staffRole: String? = null): String = when (role) {
        "user" -> "Người dùng"
        "partner", "shop" -> when (staffRole) {
            "staff" -> "Nhân viên tiệm"
            "manager" -> "Quản lý tiệm"
            else -> "Cửa hàng"
        }
        "admin" -> "Quản trị"
        else -> role ?: "—"
    }
}
