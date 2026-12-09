package com.ecosnap.mail

import com.ecosnap.config.AppProperties
import com.ecosnap.security.OtpHasher
import org.slf4j.LoggerFactory
import org.springframework.beans.factory.ObjectProvider
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate
import org.springframework.web.util.HtmlUtils
import java.sql.Timestamp
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

@Service
class RedemptionEmailService(
    private val jdbcClientProvider: ObjectProvider<JdbcClient>,
    private val transactionManagerProvider: ObjectProvider<PlatformTransactionManager>,
    private val properties: AppProperties,
    private val otpHasher: OtpHasher,
    private val smtpSender: SmtpSender,
) {
    companion object {
        const val MASKED_OTP = "******"
        const val QR_CONTENT_ID = "redemption-qr"
        private val CRITICAL_OTP_PURPOSES = setOf("confirm", "reset")
    }

    private val log = LoggerFactory.getLogger(javaClass)
    private val dtf = DateTimeFormatter.ofPattern("dd/MM/yyyy HH:mm")

    /**
     * Ghi vào bảng `email_codes` để phục vụ xác thực OTP 6 số và tab Email log của Admin,
     * sau đó gửi SMTP bất đồng bộ nếu có cấu hình `MAIL_USERNAME`.
     *
     * Quy tắc an toàn transaction trên PostgreSQL:
     *  - Với OTP (`confirm`/`reset`): chạy trực tiếp trong transaction hiện tại và KHÔNG nuốt lỗi
     *    (nếu lưu OTP thất bại, request phải fail thay vì trả về "đã gửi mã").
     *  - Với email log phụ (`account`/`notice`/`redemption`): bọc trong `PROPAGATION_NESTED` (tạo
     *    PostgreSQL `SAVEPOINT`) để nếu có lỗi SQL thì chỉ rollback về savepoint, không làm hỏng
     *    (`25P02: current transaction is aborted`) transaction nghiệp vụ bên ngoài.
     */
    fun recordEmailCode(
        email: String,
        purpose: String,
        code: String,
        subject: String,
        body: String,
        expiresAt: LocalDateTime,
    ) {
        val cleanEmail = email.trim().lowercase()
        val isCriticalOtp = purpose in CRITICAL_OTP_PURPOSES
        jdbcClientProvider.ifAvailable?.let { jdbc ->
            val writeBlock: () -> Unit = {
                if (isCriticalOtp) {
                    jdbc.sql("UPDATE email_codes SET used = TRUE WHERE email = :email AND purpose = :purpose AND used = FALSE")
                        .param("email", cleanEmail)
                        .param("purpose", purpose)
                        .update()
                }
                jdbc.sql(
                    """
                    INSERT INTO email_codes (email, purpose, code, subject, body, expires_at, used)
                    VALUES (:email, :purpose, :code, :subject, :body, :expiresAt, FALSE)
                    """.trimIndent()
                )
                    .param("email", cleanEmail)
                    .param("purpose", purpose)
                    .param("code", code)
                    .param("subject", subject)
                    .param("body", body)
                    .param("expiresAt", Timestamp.valueOf(expiresAt))
                    .update()
            }

            if (isCriticalOtp) {
                writeBlock()
            } else {
                val txManager = transactionManagerProvider.ifAvailable
                runCatching {
                    if (txManager != null) {
                        val nestedTx = TransactionTemplate(txManager).apply {
                            propagationBehavior = TransactionDefinition.PROPAGATION_NESTED
                        }
                        nestedTx.executeWithoutResult { writeBlock() }
                    } else {
                        writeBlock()
                    }
                }.onFailure { ex ->
                    log.warn("Could not record non-critical email_codes row (rolled back to savepoint): {}", ex.message)
                }
            }
        }

        log.info(
            "\n========== [ECOSNAP EMAIL · {}] ==========\nTo      : {}\nSubject : {}\nCode    : {}\n==============================================",
            purpose.uppercase(),
            cleanEmail,
            subject,
            code,
        )
    }

    /**
     * Gửi SMTP chỉ SAU KHI transaction nghiệp vụ commit thành công: nếu transaction rollback
     * (VD: đăng ký lỗi, đổi cây lỗi) thì người dùng không nhận được mã/mail không dùng được.
     * Việc gửi chạy trên thread nền (SmtpSender là @Async) nên request không phải chờ SMTP.
     */
    fun dispatchAfterCommit(recipientEmail: String, subject: String, body: String) {
        if (!smtpSender.isConfigured()) return
        runAfterCommit {
            smtpSender.send(recipientEmail, subject, body)
        }
    }

    private fun dispatchHtmlWithInlineImageAfterCommit(
        recipientEmail: String,
        subject: String,
        plainTextBody: String,
        htmlBody: String,
        contentId: String,
        imageBytes: ByteArray,
    ) {
        if (!smtpSender.isConfigured()) return
        runAfterCommit {
            smtpSender.sendHtmlWithInlineImage(
                to = recipientEmail,
                subject = subject,
                plainTextBody = plainTextBody,
                htmlBody = htmlBody,
                contentId = contentId,
                imageBytes = imageBytes,
            )
        }
    }

    private fun runAfterCommit(action: () -> Unit) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() {
                    action()
                }
            })
        } else {
            action()
        }
    }

    fun sendOtpEmail(email: String, fullName: String?, purpose: String, code: String, validMinutes: Long = 15) {
        val expiresAt = LocalDateTime.now().plusMinutes(validMinutes)
        val actionLabel = if (purpose == "confirm") "xác nhận địa chỉ email đăng ký" else "đặt lại mật khẩu mới"
        fun subjectWith(codeDisplay: String) = if (purpose == "confirm") {
            "EcoSnap – Mã xác nhận email ($codeDisplay)"
        } else {
            "EcoSnap – Mã đặt lại mật khẩu ($codeDisplay)"
        }
        fun bodyWith(codeDisplay: String) = buildString {
            appendLine("Xin chào ${fullName?.takeIf { it.isNotBlank() } ?: email},")
            appendLine()
            appendLine("Mã 6 chữ số để $actionLabel trên EcoSnap của bạn là:")
            appendLine("   $codeDisplay")
            appendLine()
            appendLine("Mã có hiệu lực trong $validMinutes phút (đến ${expiresAt.format(dtf)}).")
            appendLine("Nếu bạn không thực hiện yêu cầu này, vui lòng bỏ qua email.")
        }

        // DB chỉ giữ mã băm và nội dung đã che mã: Admin xem Email log hay người đọc được bảng
        // email_codes đều không lấy được OTP để chiếm tài khoản người khác.
        recordEmailCode(
            email = email,
            purpose = purpose,
            code = otpHasher.hash(email, purpose, code),
            subject = subjectWith(MASKED_OTP),
            body = bodyWith(MASKED_OTP),
            expiresAt = expiresAt,
        )

        if (smtpSender.isConfigured()) {
            dispatchAfterCommit(email, subjectWith(code), bodyWith(code))
        } else {
            // Chỉ khi chạy dev chưa cấu hình SMTP mới in mã ra console để thử nghiệm offline
            log.info("[DEV · chưa cấu hình SMTP] Mã OTP {} cho {}: {}", purpose.uppercase(), email.trim().lowercase(), code)
        }
    }

    fun sendIssuedAccountEmail(
        email: String,
        fullName: String?,
        roleLabel: String,
        username: String,
        rawPassword: String,
        stationName: String?,
    ) {
        val expiresAt = LocalDateTime.now().plusDays(7)
        val subject = "EcoSnap – Cấp tài khoản $roleLabel"
        fun buildAccountBody(passwordDisplay: String) = buildString {
            appendLine("Xin chào ${fullName?.takeIf { it.isNotBlank() } ?: username},")
            appendLine()
            appendLine("Tài khoản $roleLabel của bạn trên hệ thống EcoSnap đã được khởi tạo:")
            if (!stationName.isNullOrBlank()) appendLine("• Trạm đối tác : $stationName")
            appendLine("• Email đăng nhập : $email")
            appendLine("• Username        : $username")
            appendLine("• Mật khẩu khởi tạo: $passwordDisplay")
            appendLine()
            appendLine("Vui lòng đăng nhập ứng dụng EcoSnap và đổi mật khẩu trong mục Cá nhân.")
        }
        // Không lưu mật khẩu plain-text vào bảng email_codes
        recordEmailCode(email, "account", username, subject, buildAccountBody("******** (đã ẩn trong DB)"), expiresAt)
        dispatchAfterCommit(email, subject, buildAccountBody(rawPassword))
    }

    /** Thông báo thay đổi phiếu đổi cây do hệ thống (trạm tạm ngưng, hết cây…). Không chứa mã QR. */
    fun sendRedemptionNotice(
        recipientEmail: String,
        customerName: String,
        subject: String,
        message: String,
    ) {
        val body = buildString {
            appendLine("Xin chào $customerName,")
            appendLine()
            appendLine(message)
        }
        recordEmailCode(recipientEmail, "notice", "NOTICE", subject, body, LocalDateTime.now().plusDays(7))
        dispatchAfterCommit(recipientEmail, subject, body)
    }

    fun sendRedemptionConfirmation(
        recipientEmail: String,
        customerName: String,
        qrToken: String,
        plantName: String,
        partnerName: String?,
        partnerAddress: String?,
        pointsSpent: Int,
        expiresAt: LocalDateTime,
    ) {
        val subject = "EcoSnap – Mã đổi cây \"$plantName\" ($qrToken)"
        val locationLine = if (!partnerName.isNullOrBlank()) {
            "$partnerName (${partnerAddress.orEmpty()})"
        } else {
            "Vườn Xanh Sài Gòn & các trạm đối tác EcoSnap"
        }

        val expiresFormatted = expiresAt.format(dtf)
        val body = buildString {
            appendLine("Xin chào $customerName,")
            appendLine()
            appendLine("Bạn vừa đổi điểm lấy cây xanh thành công trên ứng dụng EcoSnap!")
            appendLine("• Cây nhận thưởng : $plantName")
            appendLine("• Điểm đã dùng    : $pointsSpent điểm")
            appendLine("• Mã đổi cây      : $qrToken")
            appendLine("• Địa điểm nhận   : $locationLine")
            appendLine("• Hạn cuối        : $expiresFormatted (${properties.reward.qrValidDays} ngày)")
            appendLine()
            appendLine("Mang mã QR hoặc mã $qrToken đến quầy để đối chiếu với Barcode chậu cây và nhận Hợp đồng 2 bản.")
        }
        recordEmailCode(recipientEmail, "redemption", qrToken, subject, body, expiresAt)

        if (!smtpSender.isConfigured()) return

        val qrPng = runCatching { QrCodeGenerator.toPngBytes(qrToken) }
            .onFailure { ex -> log.warn("Could not generate QR PNG for {}: {}", qrToken, ex.message) }
            .getOrNull()

        if (qrPng != null) {
            val htmlBody = buildRedemptionHtml(
                customerName = customerName,
                qrToken = qrToken,
                plantName = plantName,
                locationLine = locationLine,
                pointsSpent = pointsSpent,
                expiresFormatted = expiresFormatted,
            )
            dispatchHtmlWithInlineImageAfterCommit(
                recipientEmail = recipientEmail,
                subject = subject,
                plainTextBody = body,
                htmlBody = htmlBody,
                contentId = QR_CONTENT_ID,
                imageBytes = qrPng,
            )
        } else {
            dispatchAfterCommit(recipientEmail, subject, body)
        }
    }

    private fun buildRedemptionHtml(
        customerName: String,
        qrToken: String,
        plantName: String,
        locationLine: String,
        pointsSpent: Int,
        expiresFormatted: String,
    ): String {
        val escName = HtmlUtils.htmlEscape(customerName)
        val escToken = HtmlUtils.htmlEscape(qrToken)
        val escPlant = HtmlUtils.htmlEscape(plantName)
        val escLocation = HtmlUtils.htmlEscape(locationLine)
        val escExpires = HtmlUtils.htmlEscape(expiresFormatted)
        val validDays = properties.reward.qrValidDays

        return """
            <!DOCTYPE html>
            <html lang="vi">
            <head><meta charset="UTF-8" /></head>
            <body style="margin:0;padding:24px;background-color:#F4F7F5;font-family:Arial,Helvetica,sans-serif;color:#1F2937;">
              <table role="presentation" width="100%" cellspacing="0" cellpadding="0" style="max-width:560px;margin:0 auto;background:#FFFFFF;border-radius:12px;overflow:hidden;border:1px solid #E5E7EB;">
                <tr>
                  <td style="background-color:#2E7D32;padding:20px 24px;color:#FFFFFF;">
                    <h1 style="margin:0;font-size:20px;line-height:1.3;">EcoSnap – Phiếu Đổi Cây Xanh</h1>
                    <p style="margin:6px 0 0;font-size:13px;opacity:0.9;">Xuất trình mã QR bên dưới tại quầy đối tác để nhận cây</p>
                  </td>
                </tr>
                <tr>
                  <td style="padding:24px;">
                    <p style="margin:0 0 16px;font-size:15px;">Xin chào <strong>$escName</strong>,</p>
                    <p style="margin:0 0 20px;font-size:14px;line-height:1.6;">
                      Bạn vừa đổi điểm lấy cây xanh thành công trên ứng dụng EcoSnap.
                    </p>
                    <div style="text-align:center;background:#F9FBF9;border:1px dashed #A5D6A7;border-radius:10px;padding:20px;margin-bottom:20px;">
                      <img src="cid:$QR_CONTENT_ID" alt="Mã QR đổi cây $escToken" width="220" height="220" style="display:block;margin:0 auto 12px;border:0;" />
                      <div style="font-family:Consolas,Monaco,'Courier New',monospace;font-size:18px;font-weight:bold;letter-spacing:1.5px;color:#1B5E20;">$escToken</div>
                    </div>
                    <table role="presentation" width="100%" cellspacing="0" cellpadding="6" style="font-size:14px;border-collapse:collapse;">
                      <tr>
                        <td style="color:#6B7280;width:36%;vertical-align:top;">Cây nhận thưởng</td>
                        <td style="font-weight:bold;color:#111827;">$escPlant</td>
                      </tr>
                      <tr>
                        <td style="color:#6B7280;vertical-align:top;">Điểm đã dùng</td>
                        <td style="color:#111827;">$pointsSpent điểm</td>
                      </tr>
                      <tr>
                        <td style="color:#6B7280;vertical-align:top;">Địa điểm nhận</td>
                        <td style="color:#111827;">$escLocation</td>
                      </tr>
                      <tr>
                        <td style="color:#6B7280;vertical-align:top;">Hạn cuối</td>
                        <td style="color:#B91C1C;font-weight:bold;">$escExpires ($validDays ngày)</td>
                      </tr>
                    </table>
                    <p style="margin:20px 0 0;font-size:13px;line-height:1.5;color:#4B5563;">
                      Mang mã QR hoặc mã <strong>$escToken</strong> đến quầy để đối chiếu với Barcode chậu cây và nhận Hợp đồng 2 bản. Quá hạn $validDays ngày mã sẽ tự hết hiệu lực và không hoàn điểm.
                    </p>
                  </td>
                </tr>
              </table>
            </body>
            </html>
        """.trimIndent()
    }
}
