package com.ecosnap.mail

import com.ecosnap.config.AppProperties
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.beans.factory.annotation.Value
import org.springframework.core.io.ByteArrayResource
import org.springframework.mail.SimpleMailMessage
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.mail.javamail.MimeMessageHelper
import org.springframework.scheduling.annotation.Async
import org.springframework.stereotype.Component
import java.nio.charset.StandardCharsets

/**
 * Gửi email qua SMTP trên thread nền.
 *
 * Tách thành bean riêng để `@Async` thực sự có hiệu lực: Spring chỉ áp dụng `@Async` khi gọi qua proxy,
 * lời gọi nội bộ trong cùng một class (`this.send(...)`) sẽ chạy đồng bộ.
 */
@Component
class SmtpSender(
    private val mailSenderProvider: ObjectProvider<JavaMailSender>,
    private val properties: AppProperties,
    @Value("\${spring.mail.username:}") private val mailUsername: String,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    fun isConfigured(): Boolean = mailUsername.isNotBlank() && mailSenderProvider.ifAvailable != null

    @Async
    fun send(to: String, subject: String, body: String) {
        val mailSender = mailSenderProvider.ifAvailable
        if (mailUsername.isBlank() || mailSender == null) return
        runCatching {
            val msg = SimpleMailMessage().apply {
                from = fromAddress()
                setTo(to)
                this.subject = subject
                text = body
            }
            mailSender.send(msg)
            log.info("Sent SMTP email to {} ({})", to, subject)
        }.onFailure { ex ->
            log.warn("SMTP send failed for {}: {}", to, ex.message)
        }
    }

    /**
     * Gửi email HTML kèm bản dự phòng plain-text và ảnh nhúng nội tuyến (`cid:<contentId>`).
     * Ảnh được đính kèm trực tiếp trong MIME nên hiển thị ổn định trên Gmail, Outlook, Apple Mail
     * mà không bị chặn tải ảnh từ URL ngoài.
     */
    @Async
    fun sendHtmlWithInlineImage(
        to: String,
        subject: String,
        plainTextBody: String,
        htmlBody: String,
        contentId: String,
        imageBytes: ByteArray,
        contentType: String = "image/png",
    ) {
        val mailSender = mailSenderProvider.ifAvailable
        if (mailUsername.isBlank() || mailSender == null) return
        runCatching {
            val mime = mailSender.createMimeMessage()
            val helper = MimeMessageHelper(
                mime,
                MimeMessageHelper.MULTIPART_MODE_MIXED_RELATED,
                StandardCharsets.UTF_8.name(),
            )
            helper.setFrom(fromAddress())
            helper.setTo(to)
            helper.setSubject(subject)
            helper.setText(plainTextBody, htmlBody)
            helper.addInline(contentId, ByteArrayResource(imageBytes), contentType)
            mailSender.send(mime)
            log.info("Sent SMTP HTML email with inline {} to {} ({})", contentId, to, subject)
        }.onFailure { ex ->
            log.warn("SMTP HTML send failed for {}: {}", to, ex.message)
        }
    }

    /** MAIL_FROM nếu có, ngược lại dùng chính tài khoản SMTP (Gmail chỉ cho gửi từ địa chỉ đã xác minh). */
    private fun fromAddress(): String {
        val address = properties.mail.from.trim().ifEmpty { mailUsername.trim() }
        return if (address.contains('<')) address else "EcoSnap <$address>"
    }
}
