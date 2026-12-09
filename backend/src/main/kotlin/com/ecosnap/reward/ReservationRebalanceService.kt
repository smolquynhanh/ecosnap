package com.ecosnap.reward

import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.mail.RedemptionEmailService
import org.slf4j.LoggerFactory
import org.springframework.stereotype.Service
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.TransactionDefinition
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.transaction.support.TransactionTemplate

/**
 * Giữ cho mọi phiếu đổi cây 'pending' còn hạn luôn có cây để nhận.
 *
 * Bất biến cần giữ:
 *  - Phiếu gắn cứng trạm X: số phiếu tại X không vượt số cây 'available' tại X, và X đang hoạt động.
 *  - Phiếu "trạm bất kỳ": tổng số phiếu không vượt phần cây dư (chưa bị giữ) ở các trạm đang hoạt động.
 *
 * Bất biến có thể bị phá khi trạm tạm ngưng / bị xóa hoặc cây bị báo hỏng. Khi đó:
 *  1. Phiếu gắn vào trạm tạm ngưng → chuyển sang "trạm bất kỳ".
 *  2. Phiếu vượt số cây tại trạm (mới nhất trước) → chuyển sang "trạm bất kỳ".
 *  3. Phiếu "trạm bất kỳ" vượt tổng cây dư (mới nhất trước) → hủy và HOÀN ĐIỂM
 *     (lỗi do phía hệ thống/đối tác, khác với phiếu quá hạn 30 ngày không được hoàn).
 * Khách được báo qua email sau khi transaction commit.
 */
@Service
class ReservationRebalanceService(
    private val rewardRepository: RewardRepository,
    private val pointLedgerService: PointLedgerService,
    transactionManager: PlatformTransactionManager,
    private val emailService: RedemptionEmailService? = null,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    // REQUIRES_NEW vì có thể được gọi từ afterCommit, khi tài nguyên của transaction cũ vẫn còn gắn với thread
    private val txTemplate = TransactionTemplate(transactionManager).apply {
        propagationBehavior = TransactionDefinition.PROPAGATION_REQUIRES_NEW
    }

    data class RebalanceResult(val released: Int, val cancelled: Int)

    private enum class NoticeKind { RELEASED, CANCELLED }

    private data class Notice(val userId: Long, val plantName: String, val pointsSpent: Int, val kind: NoticeKind)

    /**
     * Chạy cân bằng ngay sau khi transaction hiện tại commit (để đọc được trạng thái trạm / kho mới).
     * Lỗi chỉ được ghi log: ScheduledMaintenanceJob chạy lại định kỳ.
     */
    fun rebalanceAfterCommit() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(object : TransactionSynchronization {
                override fun afterCommit() {
                    runSafely()
                }
            })
        } else {
            runSafely()
        }
    }

    fun runSafely(): RebalanceResult =
        runCatching { rebalanceAll() }
            .onFailure { log.error("Failed to rebalance plant reservations", it) }
            .getOrDefault(RebalanceResult(0, 0))

    fun rebalanceAll(): RebalanceResult {
        val notices = linkedMapOf<Long, Notice>()

        txTemplate.executeWithoutResult {
            // Khóa toàn bộ dòng plants theo thứ tự id (FOR UPDATE) TRƯỚC khi đếm tồn kho/giữ chỗ.
            // Ở READ COMMITTED của PostgreSQL, mỗi câu đọc sau khi giữ khóa đều thấy dữ liệu đã commit mới nhất
            // và tuần tự hóa an toàn với createRedemption / verifyAndIssueReceipt.
            rewardRepository.lockAllPlants()

            // 1. Trạm tạm ngưng: nhả phiếu gắn cứng sang "trạm bất kỳ"
            val atInactive = rewardRepository.findPendingAtInactivePartners()
            rewardRepository.releasePartnerReservations(atInactive.map { it.id })
            atInactive.forEach { notices[it.id] = it.toNotice(NoticeKind.RELEASED) }

            // 2. Trạm thiếu cây so với số phiếu giữ chỗ: nhả các phiếu mới nhất
            for (row in rewardRepository.findStationExcessReservations()) {
                val victims = rewardRepository.findNewestPendingAtPartner(row.partnerId, row.plantId, row.excess)
                rewardRepository.releasePartnerReservations(victims.map { it.id })
                victims.forEach { notices[it.id] = it.toNotice(NoticeKind.RELEASED) }
            }

            // 3. Toàn hệ thống không đủ cây cho phiếu "trạm bất kỳ": hủy phiếu mới nhất và hoàn điểm
            for (row in rewardRepository.findAnyStationOverflow()) {
                for (rd in rewardRepository.findNewestAnyStationPending(row.plantId, row.overflow)) {
                    if (rewardRepository.markCancelled(rd.id) == 0) continue
                    pointLedgerService.apply(
                        userId = rd.userId,
                        delta = rd.pointsSpent,
                        reason = "redemption_refund",
                        refTable = "redemptions",
                        refId = rd.id,
                        note = "Hoàn điểm do hết cây tại các trạm đối tác: ${rd.plantName}",
                        affectLifetime = false,
                    )
                    notices[rd.id] = rd.toNotice(NoticeKind.CANCELLED)
                }
            }
        }

        // Gửi trong một transaction MỚI: hàm này thường chạy ở pha afterCommit của transaction trước,
        // nơi dòng email_codes ghi vào sẽ không được commit và mail đăng ký "gửi sau commit" sẽ không bao giờ chạy.
        if (notices.isNotEmpty()) {
            runCatching { txTemplate.executeWithoutResult { notices.values.forEach { sendNotice(it) } } }
                .onFailure { log.error("Failed to send reservation notices", it) }
        }

        val result = RebalanceResult(
            released = notices.values.count { it.kind == NoticeKind.RELEASED },
            cancelled = notices.values.count { it.kind == NoticeKind.CANCELLED },
        )
        if (result.released > 0 || result.cancelled > 0) {
            log.info("Rebalanced plant reservations: released={}, cancelled={}", result.released, result.cancelled)
        }
        return result
    }

    private fun RewardRepository.AffectedRedemptionRow.toNotice(kind: NoticeKind) =
        Notice(userId = userId, plantName = plantName, pointsSpent = pointsSpent, kind = kind)

    private fun sendNotice(notice: Notice) {
        val service = emailService ?: return
        runCatching {
            val contact = rewardRepository.findCustomerContact(notice.userId) ?: return
            when (notice.kind) {
                NoticeKind.RELEASED -> service.sendRedemptionNotice(
                    recipientEmail = contact.email,
                    customerName = contact.displayName,
                    subject = "EcoSnap – Phiếu đổi \"${notice.plantName}\" đã chuyển sang nhận tại trạm bất kỳ",
                    message = "Trạm đối tác bạn chọn hiện tạm ngưng hoặc không còn đủ cây \"${notice.plantName}\". " +
                        "Phiếu của bạn vẫn còn hiệu lực và giờ có thể nhận tại bất kỳ trạm đối tác nào còn cây. " +
                        "Mở ứng dụng EcoSnap để xem các trạm gần bạn.",
                )
                NoticeKind.CANCELLED -> service.sendRedemptionNotice(
                    recipientEmail = contact.email,
                    customerName = contact.displayName,
                    subject = "EcoSnap – Phiếu đổi \"${notice.plantName}\" đã hủy và hoàn điểm",
                    message = "Rất tiếc, các trạm đối tác không còn cây \"${notice.plantName}\" để giao cho phiếu của bạn. " +
                        "Phiếu đã được hủy và ${notice.pointsSpent} điểm đã được hoàn lại vào tài khoản.",
                )
            }
        }.onFailure { log.warn("Could not send reservation notice to user {}: {}", notice.userId, it.message) }
    }
}
