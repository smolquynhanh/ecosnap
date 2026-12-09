package com.ecosnap.mail

import com.ecosnap.config.AppProperties
import com.ecosnap.security.OtpHasher
import com.google.zxing.BinaryBitmap
import com.google.zxing.client.j2se.BufferedImageLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import jakarta.mail.Session
import jakarta.mail.internet.MimeMessage
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentCaptor
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyString
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.beans.factory.ObjectProvider
import org.springframework.dao.DataIntegrityViolationException
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mail.javamail.JavaMailSender
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.SimpleTransactionStatus
import org.springframework.transaction.support.TransactionSynchronizationManager
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.util.Properties
import javax.imageio.ImageIO

class RedemptionEmailServiceTxTest {

    @Suppress("UNCHECKED_CAST")
    private fun <T : Any> providerOf(value: T?): ObjectProvider<T> =
        (mock(ObjectProvider::class.java) as ObjectProvider<T>).also {
            `when`(it.ifAvailable).thenReturn(value)
        }

    private fun failingJdbcClient(): JdbcClient {
        val jdbc = mock(JdbcClient::class.java)
        val spec = mock(JdbcClient.StatementSpec::class.java)
        `when`(jdbc.sql(anyString())).thenReturn(spec)
        `when`(spec.param(anyString(), any())).thenReturn(spec)
        `when`(spec.update()).thenThrow(DataIntegrityViolationException("simulated DB failure"))
        return jdbc
    }

    @Test
    fun `critical OTP email write propagates DB error instead of swallowing it`() {
        val txManager = mock(PlatformTransactionManager::class.java)
        val service = RedemptionEmailService(
            jdbcClientProvider = providerOf(failingJdbcClient()),
            transactionManagerProvider = providerOf(txManager),
            properties = AppProperties(),
            otpHasher = OtpHasher(AppProperties()),
            smtpSender = SmtpSender(providerOf<JavaMailSender>(null), AppProperties(), ""),
        )

        assertThrows(DataIntegrityViolationException::class.java) {
            service.recordEmailCode(
                email = "user@ecosnap.vn",
                purpose = "confirm",
                code = "a".repeat(64),
                subject = "OTP",
                body = "OTP body",
                expiresAt = LocalDateTime.now().plusMinutes(15),
            )
        }
    }

    @Test
    fun `non-critical email log runs in PROPAGATION_NESTED savepoint and rolls back only savepoint on failure`() {
        val txManager = mock(PlatformTransactionManager::class.java)
        val status = SimpleTransactionStatus()
        `when`(txManager.getTransaction(any())).thenReturn(status)

        val service = RedemptionEmailService(
            jdbcClientProvider = providerOf(failingJdbcClient()),
            transactionManagerProvider = providerOf(txManager),
            properties = AppProperties(),
            otpHasher = OtpHasher(AppProperties()),
            smtpSender = SmtpSender(providerOf<JavaMailSender>(null), AppProperties(), ""),
        )

        // Không ném lỗi ra ngoài transaction nghiệp vụ
        service.recordEmailCode(
            email = "partner@ecosnap.vn",
            purpose = "account",
            code = "partner_mgr",
            subject = "Cấp tài khoản",
            body = "Nội dung",
            expiresAt = LocalDateTime.now().plusDays(7),
        )

        val defCaptor = ArgumentCaptor.forClass(TransactionDefinition::class.java)
        verify(txManager).getTransaction(defCaptor.capture())
        assertEquals(TransactionDefinition.PROPAGATION_NESTED, defCaptor.value.propagationBehavior)
        verify(txManager).rollback(status)
    }

    @Test
    fun `SMTP send is deferred until the business transaction commits`() {
        val smtpSender = mock(SmtpSender::class.java)
        `when`(smtpSender.isConfigured()).thenReturn(true)
        val service = RedemptionEmailService(
            jdbcClientProvider = providerOf<JdbcClient>(null),
            transactionManagerProvider = providerOf<PlatformTransactionManager>(null),
            properties = AppProperties(),
            otpHasher = OtpHasher(AppProperties()),
            smtpSender = smtpSender,
        )

        org.springframework.transaction.support.TransactionSynchronizationManager.initSynchronization()
        try {
            service.sendOtpEmail("user@ecosnap.vn", "Minh", "confirm", "123456")
            // Chưa commit: chưa được gửi
            fun sends() = org.mockito.Mockito.mockingDetails(smtpSender).invocations.filter { it.method.name == "send" }
            org.junit.jupiter.api.Assertions.assertTrue(sends().isEmpty())

            org.springframework.transaction.support.TransactionSynchronizationManager.getSynchronizations()
                .forEach { it.afterCommit() }
            val call = sends().single()
            assertEquals("user@ecosnap.vn", call.arguments[0])
            // Mail thật chứa mã thô, còn DB chỉ giữ bản đã che
            assertTrue((call.arguments[2] as String).contains("123456"))
        } finally {
            TransactionSynchronizationManager.clearSynchronization()
        }
    }

    @Test
    fun `QrCodeGenerator produces a valid PNG decodable back to the exact QR token`() {
        val token = "ECO-8F2K-9Q7M"
        val png = QrCodeGenerator.toPngBytes(token)

        // PNG magic bytes: 89 50 4E 47
        assertTrue(png.size > 100)
        assertEquals(0x89.toByte(), png[0])
        assertEquals(0x50.toByte(), png[1])
        assertEquals(0x4E.toByte(), png[2])
        assertEquals(0x47.toByte(), png[3])

        val image = ImageIO.read(ByteArrayInputStream(png))
        val bitmap = BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(image)))
        assertEquals(token, QRCodeReader().decode(bitmap).text)
    }

    @Test
    fun `sendRedemptionConfirmation sends HTML with inline QR image after commit and escapes HTML`() {
        val smtpSender = mock(SmtpSender::class.java)
        `when`(smtpSender.isConfigured()).thenReturn(true)
        val service = RedemptionEmailService(
            jdbcClientProvider = providerOf<JdbcClient>(null),
            transactionManagerProvider = providerOf<PlatformTransactionManager>(null),
            properties = AppProperties(),
            otpHasher = OtpHasher(AppProperties()),
            smtpSender = smtpSender,
        )

        TransactionSynchronizationManager.initSynchronization()
        try {
            service.sendRedemptionConfirmation(
                recipientEmail = "user@ecosnap.vn",
                customerName = "Minh <script>alert(1)</script>",
                qrToken = "ECO-QR77-2026",
                plantName = "Sen đá & Xương rồng",
                partnerName = "Eco Garden Q1",
                partnerAddress = "123 Nguyễn Huệ",
                pointsSpent = 120,
                expiresAt = LocalDateTime.of(2026, 12, 31, 18, 0),
            )

            fun htmlSends() = org.mockito.Mockito.mockingDetails(smtpSender).invocations
                .filter { it.method.name == "sendHtmlWithInlineImage" }
            assertTrue(htmlSends().isEmpty())

            TransactionSynchronizationManager.getSynchronizations().forEach { it.afterCommit() }

            val call = htmlSends().single()
            assertEquals("user@ecosnap.vn", call.arguments[0])
            val html = call.arguments[3] as String
            assertTrue(html.contains("cid:${RedemptionEmailService.QR_CONTENT_ID}"))
            assertTrue(html.contains("ECO-QR77-2026"))
            assertFalse(html.contains("<script>"))
            assertTrue(html.contains("&lt;script&gt;"))

            val qrBytes = call.arguments[5] as ByteArray
            val decoded = QRCodeReader().decode(
                BinaryBitmap(HybridBinarizer(BufferedImageLuminanceSource(ImageIO.read(ByteArrayInputStream(qrBytes)))))
            ).text
            assertEquals("ECO-QR77-2026", decoded)
        } finally {
            TransactionSynchronizationManager.clearSynchronization()
        }
    }

    @Test
    fun `SmtpSender builds multipart MIME message with inline PNG QR attachment`() {
        val mailSender = mock(JavaMailSender::class.java)
        val mime = MimeMessage(Session.getInstance(Properties()))
        `when`(mailSender.createMimeMessage()).thenReturn(mime)

        val sender = SmtpSender(providerOf(mailSender), AppProperties(), "sender@ecosnap.vn")
        val png = QrCodeGenerator.toPngBytes("ECO-MIME-0001")
        sender.sendHtmlWithInlineImage(
            to = "customer@ecosnap.vn",
            subject = "EcoSnap QR",
            plainTextBody = "Mã: ECO-MIME-0001",
            htmlBody = "<html><body><img src=\"cid:redemption-qr\" /></body></html>",
            contentId = "redemption-qr",
            imageBytes = png,
        )

        verify(mailSender).send(mime)
        val raw = ByteArrayOutputStream().use { out ->
            mime.writeTo(out)
            out.toString(Charsets.UTF_8)
        }
        assertTrue(raw.contains("Content-ID: <redemption-qr>"))
        assertTrue(raw.contains("image/png"))
        assertTrue(raw.contains("cid:redemption-qr"))
        assertTrue(raw.contains("ECO-MIME-0001"))
    }
}
