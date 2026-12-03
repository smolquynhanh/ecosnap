package com.ecosnap.reward

import org.slf4j.LoggerFactory
import org.springframework.scheduling.annotation.Scheduled
import org.springframework.stereotype.Component

@Component
class ScheduledMaintenanceJob(
    private val rewardRepository: RewardRepository,
) {
    private val log = LoggerFactory.getLogger(javaClass)

    /**
     * Định kỳ mỗi giờ đánh dấu các phiếu QR quá hạn 28 ngày sang 'expired' (không hoàn điểm)
     * và dọn các phiên đăng nhập đã hết hạn quá 7 ngày.
     */
    @Scheduled(fixedDelayString = "PT1H", initialDelayString = "PT1M")
    fun runMaintenance() {
        val expiredRedemptions = rewardRepository.syncAllExpiredPending()
        val deletedSessions = rewardRepository.cleanupExpiredSessions()
        if (expiredRedemptions > 0 || deletedSessions > 0) {
            log.info(
                "Maintenance completed: expiredRedemptions={}, deletedSessions={}",
                expiredRedemptions,
                deletedSessions,
            )
        }
    }
}
