package com.ecosnap.mail

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.client.j2se.MatrixToImageWriter
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.io.ByteArrayOutputStream

/**
 * Sinh ảnh QR dạng PNG trong bộ nhớ (ZXing) để nhúng trực tiếp (inline CID) vào email đổi cây.
 */
object QrCodeGenerator {

    fun toPngBytes(content: String, sizePx: Int = 280): ByteArray {
        require(content.isNotBlank()) { "Nội dung QR không được để trống" }
        require(sizePx in 120..1024) { "Kích thước QR phải nằm trong 120..1024 px" }

        val hints = mapOf(
            EncodeHintType.CHARACTER_SET to Charsets.UTF_8.name(),
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 2,
        )
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        return ByteArrayOutputStream().use { out ->
            MatrixToImageWriter.writeToStream(matrix, "PNG", out)
            out.toByteArray()
        }
    }
}
