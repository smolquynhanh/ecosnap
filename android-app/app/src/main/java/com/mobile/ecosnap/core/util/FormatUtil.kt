package com.mobile.ecosnap.core.util

import java.text.NumberFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Định dạng số điểm, ngày giờ và đồng hồ đếm ngược 30 ngày dùng chung toàn ứng dụng.
 */
object FormatUtil {
    private val viLocale = Locale("vi", "VN")
    private val outDateTime = SimpleDateFormat("HH:mm, dd/MM/yyyy", viLocale)
    private val outDate = SimpleDateFormat("dd/MM/yyyy", viLocale)

    fun points(value: Number): String = NumberFormat.getIntegerInstance(viLocale).format(value.toLong())

    fun parseServerTime(raw: String?): Date? {
        if (raw.isNullOrBlank()) return null
        // Cắt phần micro/nano-giây của PostgreSQL TIMESTAMPTZ (VD: .987654 -> .987) để tránh SimpleDateFormat(.SSS)
        // cộng dồn 987654 ms (+16 phút) vào thời gian hiển thị.
        val cleaned = raw.trim()
            .replace("Z", "")
            .replace(Regex("[+-]\\d{2}:\\d{2}$"), "")
            .replace(Regex("(\\.\\d{3})\\d+"), "$1")
        val patterns = listOf(
            "yyyy-MM-dd'T'HH:mm:ss.SSS",
            "yyyy-MM-dd'T'HH:mm:ss",
            "yyyy-MM-dd HH:mm:ss.SSS",
            "yyyy-MM-dd HH:mm:ss",
            "yyyy-MM-dd",
        )
        for (p in patterns) {
            runCatching {
                val sdf = SimpleDateFormat(p, Locale.US)
                sdf.timeZone = TimeZone.getDefault()
                sdf.parse(cleaned)
            }.getOrNull()?.let { return it }
        }
        return null
    }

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
