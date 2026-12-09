package com.mobile.ecosnap.core.util

import android.graphics.Bitmap
import android.graphics.Color
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter

/**
 * Tạo và trích xuất mã QR check-in đổi cây bằng ZXing Core.
 */
object QrCodeGenerator {
    private const val PREFIX = "ECOSNAP:"

    fun buildPayload(code: String): String = "$PREFIX${code.trim().uppercase()}"

    fun parsePayload(raw: String?): String? {
        val clean = raw?.trim().orEmpty()
        if (clean.isEmpty()) return null
        return if (clean.startsWith(PREFIX, ignoreCase = true)) {
            clean.substring(PREFIX.length).trim().uppercase()
        } else {
            clean.uppercase()
        }
    }

    fun generate(content: String, sizePx: Int = 720): Bitmap {
        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to "UTF-8",
            EncodeHintType.MARGIN to 1,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val pixels = IntArray(sizePx * sizePx)
        for (y in 0 until sizePx) {
            val offset = y * sizePx
            for (x in 0 until sizePx) {
                pixels[offset + x] = if (matrix.get(x, y)) Color.BLACK else Color.WHITE
            }
        }
        return Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, sizePx, 0, 0, sizePx, sizePx)
        }
    }
}
