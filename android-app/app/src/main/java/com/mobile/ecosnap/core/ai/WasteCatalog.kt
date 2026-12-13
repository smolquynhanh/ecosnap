package com.mobile.ecosnap.core.ai

import android.graphics.Color
import androidx.annotation.DrawableRes
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.WasteCategoryDto

data class WasteClassUiInfo(
    val code: String,
    val name: String,
    val points: Int,
    val color: Int,
    @DrawableRes val icon: Int,
    val guidance: String,
)

/**
 * Danh mục hiển thị thống nhất cho 8 nhóm rác chuẩn (tự động cập nhật điểm & hướng dẫn mới nhất từ Backend).
 */
object WasteCatalog {

    /**
     * Thứ tự 8 nhóm rác chuẩn khớp `V2__seed_catalog.sql`, `assets/labels.txt` và TFLite Metadata.
     */
    val CANONICAL_CODES: List<String> = listOf(
        "plastic",
        "paper",
        "metal",
        "glass",
        "organic",
        "battery",
        "electronics",
        "general",
    )

    /** Nhãn "không phải rác": chỉ có trong model, không phải một nhóm rác (không hiển thị chip, không lưu lên server). */
    const val NOT_WASTE = "not_waste"

    /** Thứ tự nhãn đầu ra của model: 8 nhóm rác rồi tới [NOT_WASTE]. */
    val MODEL_LABELS: List<String> = CANONICAL_CODES + NOT_WASTE

    private val aliasMap: Map<String, String> = mapOf(
        NOT_WASTE to NOT_WASTE,
        "plastic" to "plastic",
        "paper" to "paper",
        "cardboard" to "paper",
        "carton" to "paper",
        "metal" to "metal",
        "glass" to "glass",
        "organic" to "organic",
        "biological" to "organic",
        "food" to "organic",
        "battery" to "battery",
        "hazardous" to "battery",
        "electronics" to "electronics",
        "e-waste" to "electronics",
        "ewaste" to "electronics",
        "general" to "general",
        "trash" to "general",
        "other" to "general",
    )

    private val defaultList = listOf(
        WasteClassUiInfo(
            code = "plastic",
            name = "Nhựa tái chế",
            points = 10,
            color = 0xFF1E88E5.toInt(),
            icon = R.drawable.ic_local_drink,
            guidance = "1. Đổ sạch nước, tráng sơ chai/hộp.\n2. Bóp dẹp để tiết kiệm chỗ.\n3. Bỏ vào thùng tái chế hoặc mang đến điểm thu gom nhựa.",
        ),
        WasteClassUiInfo(
            code = "paper",
            name = "Giấy/Carton",
            points = 8,
            color = 0xFF8D6E63.toInt(),
            icon = R.drawable.ic_description,
            guidance = "1. Giữ giấy khô, không dính dầu mỡ.\n2. Gấp phẳng thùng carton, gỡ băng keo.\n3. Hộp sữa giấy: tráng sạch, ép dẹp.",
        ),
        WasteClassUiInfo(
            code = "metal",
            name = "Kim loại",
            points = 12,
            color = 0xFF607D8B.toInt(),
            icon = R.drawable.ic_build,
            guidance = "1. Tráng sạch lon, hộp kim loại.\n2. Bóp dẹp lon nhôm.\n3. Mang đến điểm thu mua phế liệu/tái chế.",
        ),
        WasteClassUiInfo(
            code = "glass",
            name = "Thủy tinh",
            points = 10,
            color = 0xFF00897B.toInt(),
            icon = R.drawable.ic_wine_bar,
            guidance = "1. Tháo nắp, tráng sạch chai lọ.\n2. Không bỏ chung kính vỡ, gương, bóng đèn.\n3. Đặt nhẹ vào thùng thủy tinh.",
        ),
        WasteClassUiInfo(
            code = "organic",
            name = "Rác hữu cơ",
            points = 5,
            color = 0xFF4C8240.toInt(),
            icon = R.drawable.ic_eco,
            guidance = "1. Tách riêng thức ăn thừa, vỏ trái cây.\n2. Để ráo nước, không lẫn túi nilon.\n3. Có thể ủ compost để bón cây.",
        ),
        WasteClassUiInfo(
            code = "battery",
            name = "Rác nguy hại/Pin",
            points = 20,
            color = 0xFFE53935.toInt(),
            icon = R.drawable.ic_battery_alert,
            guidance = "1. KHÔNG bỏ chung rác sinh hoạt.\n2. Dán băng keo hai cực pin, cho vào hộp kín.\n3. Mang đến điểm thu gom pin/rác nguy hại.",
        ),
        WasteClassUiInfo(
            code = "electronics",
            name = "Rác điện tử",
            points = 15,
            color = 0xFFFB8C00.toInt(),
            icon = R.drawable.ic_build,
            guidance = "1. Không tháo rời pin bị phồng.\n2. Mang dây sạc, tai nghe, thiết bị hỏng tới điểm thu gom e-waste.",
        ),
        WasteClassUiInfo(
            code = "general",
            name = "Rác sinh hoạt khác",
            points = 5,
            color = 0xFF757575.toInt(),
            icon = R.drawable.ic_eco,
            guidance = "1. Buộc gọn trong túi rác sinh hoạt.\n2. Tách riêng các phần có thể tái chế trước khi bỏ.",
        ),
    )

    @Volatile
    var all: List<WasteClassUiInfo> = defaultList
        private set

    fun syncFromServer(dtos: List<WasteCategoryDto>) {
        if (dtos.isEmpty()) return
        all = dtos.map { dto ->
            val fallback = defaultList.firstOrNull { it.code == dto.code } ?: defaultList[0]
            val parsedColor = runCatching { Color.parseColor(dto.colorHex) }.getOrDefault(fallback.color)
            WasteClassUiInfo(
                code = dto.code,
                name = dto.name,
                points = dto.rewardPoints.takeIf { it > 0 } ?: fallback.points,
                color = parsedColor,
                icon = fallback.icon,
                guidance = dto.disposalGuide?.takeIf { it.isNotBlank() } ?: fallback.guidance,
            )
        }
    }

    /**
     * Chuẩn hóa nhãn đầu ra từ MediaPipe / TFLite Metadata về 1 trong [MODEL_LABELS].
     * Hỗ trợ cả nhãn chuỗi (có thể kèm chỉ số đầu dòng như `"0 plastic"`), bí danh phổ biến của dataset
     * (`cardboard`, `trash`, `biological`...), hoặc rơi về `fallbackIndex` (`0..8`) nếu metadata chỉ trả index.
     */
    fun normalizeCategoryCode(rawLabel: String?, fallbackIndex: Int = -1): String? {
        val cleaned = rawLabel
            ?.trim()
            ?.lowercase()
            ?.replace(Regex("^\\d+[\\s:._-]+"), "")
            ?.trim()
            .orEmpty()

        if (cleaned.isNotEmpty()) {
            aliasMap[cleaned]?.let { return it }
            cleaned.toIntOrNull()?.let { idx ->
                if (idx in MODEL_LABELS.indices) return MODEL_LABELS[idx]
            }
        }
        return MODEL_LABELS.getOrNull(fallbackIndex)
    }

    fun of(code: String?): WasteClassUiInfo {
        val normalized = normalizeCategoryCode(code) ?: code
        return all.firstOrNull { it.code == normalized } ?: all.last()
    }
}
