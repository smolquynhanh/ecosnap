package com.ecosnap.reward

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class ScheduledMaintenanceJob(
    private val rewardRepository: RewardRepository,
    private val reservationRebalanceService: ReservationRebalanceService,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Định kỳ mỗi giờ đánh dấu các phiếu QR quá hạn sang 'expired' (mất mã, không hoàn điểm)
     * và dọn các phiên đăng nhập đã hết hạn quá 7 ngày.
     */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    fun runMaintenance() {
        val expiredRedemptions = runCatching { rewardRepository.syncAllExpiredPending() }
            .onFailure { log.error("Failed to sync expired redemptions", it) }
            .getOrDefault(0)

        // Lưới an toàn: nhả / hủy-hoàn điểm các phiếu không còn cây để giao (trạm tạm ngưng, cây hỏng…)
        reservationRebalanceService.runSafely()

        val deletedSessions = runCatching { rewardRepository.cleanupExpiredSessions() }
            .onFailure { log.error("Failed to cleanup expired sessions", it) }
            .getOrDefault(0)

        val deletedEmailCodes = runCatching { rewardRepository.cleanupExpiredEmailCodes() }
            .onFailure { log.error("Failed to cleanup expired email codes", it) }
            .getOrDefault(0)

        if (expiredRedemptions > 0 || deletedSessions > 0 || deletedEmailCodes > 0) {
            log.info(
                "Maintenance completed: expiredRedemptions={}, deletedSessions={}, deletedEmailCodes={}",
                expiredRedemptions,
                deletedSessions,
                deletedEmailCodes,
            )
        }
    }
}
