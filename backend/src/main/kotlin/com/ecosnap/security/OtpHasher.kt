package com.ecosnap.security

import com.ecosnap.config.AppProperties
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.HexFormat
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec

/**
 * Băm mã OTP 6 số trước khi lưu vào `email_codes.code`.
 *
 * Dùng HMAC-SHA256 có khóa bí mật phía máy chủ (không dùng SHA-256 trần): OTP chỉ có 10^6 giá trị,
 * nên người đọc được bảng mà không có khóa vẫn không dò ngược được mã. Gắn kèm email và purpose
 * để một mã băm không dùng lại được cho tài khoản hoặc mục đích khác.
 */
@Component
class OtpHasher(
    private val properties: AppProperties,
) {
    fun hash(email: String, purpose: String, rawCode: String): String {
        val mac = Mac.getInstance(ALGORITHM)
        mac.init(SecretKeySpec(properties.jwt.secret.toByteArray(StandardCharsets.UTF_8), ALGORITHM))
        val message = "${email.trim().lowercase()}|$purpose|${rawCode.trim()}"
        return HexFormat.of().formatHex(mac.doFinal(message.toByteArray(StandardCharsets.UTF_8)))
    }

    /** So sánh thời gian hằng để không lộ thông tin qua thời gian phản hồi. */
    fun matches(email: String, purpose: String, rawCode: String, storedHash: String): Boolean =
        MessageDigest.isEqual(
            hash(email, purpose, rawCode).toByteArray(StandardCharsets.UTF_8),
            storedHash.toByteArray(StandardCharsets.UTF_8),
        )

    companion object {
        private const val ALGORITHM = "HmacSHA256"

        /** Độ dài chuỗi hex của HMAC-SHA256; dùng để nhận biết dòng đang lưu mã băm. */
        const val HASH_LENGTH = 64
    }
}
