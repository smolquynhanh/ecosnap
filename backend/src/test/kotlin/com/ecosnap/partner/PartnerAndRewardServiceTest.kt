package com.ecosnap.partner

import com.ecosnap.auth.AuthRepository
import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.reward.RewardRepository
import com.ecosnap.reward.RewardService
import com.ecosnap.security.AuthenticatedUser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Test
import org.mockito.Mockito.mock
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.security.crypto.password.PasswordEncoder
import java.time.LocalDateTime

class PartnerAndRewardServiceTest {

    private val rewardRepository = mock(RewardRepository::class.java)
    private val partnerRepository = mock(PartnerRepository::class.java)
    private val authRepository = mock(AuthRepository::class.java)
    private val passwordEncoder = mock(PasswordEncoder::class.java)
    private val rewardService = RewardService(rewardRepository, AppProperties())
    private val partnerService = PartnerService(partnerRepository, authRepository, passwordEncoder)

    @Test
    fun `createRedemption rejects when customer has insufficient points`() {
        `when`(rewardRepository.lockCustomer(10L)).thenReturn(RewardRepository.CustomerPoints(10L, 40))
        `when`(rewardRepository.findPlantById(1L)).thenReturn(
            RewardRepository.PlantRow(1L, "sen_da_nau", "Sen đá nâu mini", null, null, null, 50, true, 2L)
        )

        val err = assertThrows(ApiException::class.java) {
            rewardService.createRedemption(10L, 1L, null)
        }
        assertEquals("INSUFFICIENT_POINTS", err.code)
    }

    @Test
    fun `cancelRedemption marks expired in new tx and throws QR_EXPIRED when overdue`() {
        `when`(rewardRepository.lockRedemptionForCancel(7L, 10L)).thenReturn(
            RewardRepository.LockedRedemptionRow(7L, "pending", 50, isExpired = true)
        )

        val err = assertThrows(ApiException::class.java) {
            rewardService.cancelRedemption(10L, 7L)
        }
        assertEquals("QR_EXPIRED", err.code)
        verify(rewardRepository).markExpiredInNewTx(7L)
    }

    @Test
    fun `getReceipt allows owner and denies unrelated customer`() {
        val dto = ReceiptDto(
            id = 1L,
            receiptNo = "HD-20261203-000001",
            redemptionId = 9L,
            customerName = "Minh",
            partnerName = "Eco Garden Q1",
            partnerAddress = "123 Nguyễn Huệ",
            plantName = "Sen đá nâu mini",
            plantBarcode = "ECO-SD-Q1-0001",
            pointsSpent = 50,
            issuedAt = LocalDateTime.now(),
            issuedByName = "Staff A",
        )
        `when`(partnerRepository.findReceiptByNo("HD-20261203-000001"))
            .thenReturn(PartnerRepository.ReceiptLookupRow(userId = 10L, partnerId = 1L, dto = dto))

        val ownerRes = partnerService.getReceipt("HD-20261203-000001", AuthenticatedUser(10L, "minh", "user"))
        assertEquals("HD-20261203-000001", ownerRes.receiptNo)

        val err = assertThrows(ApiException::class.java) {
            partnerService.getReceipt("HD-20261203-000001", AuthenticatedUser(99L, "other", "user"))
        }
        assertEquals("FORBIDDEN", err.code)
    }

    @Test
    fun `resolveManagerPartnerId allows manager and rejects staff`() {
        val staff = AuthenticatedUser(2L, "staff_q1", "partner", partnerId = 1L, staffRole = "staff")
        val err = assertThrows(ApiException::class.java) {
            partnerService.resolveManagerPartnerId(staff, null)
        }
        assertEquals("PARTNER_MANAGER_REQUIRED", err.code)

        val manager = AuthenticatedUser(3L, "partner_q1", "partner", partnerId = 1L, staffRole = "manager")
        assertEquals(1L, partnerService.resolveManagerPartnerId(manager, null))
    }

    @Test
    fun `createStaff rejects station manager trying to create another manager`() {
        val manager = AuthenticatedUser(3L, "partner_q1", "partner", partnerId = 1L, staffRole = "manager")
        `when`(partnerRepository.findActivePartner(1L))
            .thenReturn(PartnerRepository.PartnerRef(1L, "Eco Garden Q1", "123 Nguyễn Huệ", true))

        val err = assertThrows(ApiException::class.java) {
            partnerService.createStaff(
                requester = manager,
                partnerId = 1L,
                request = CreatePartnerStaffRequest(
                    username = "mgr2",
                    email = "mgr2@ecosnap.vn",
                    password = "password123",
                    staffRole = "manager",
                ),
            )
        }
        assertEquals("FORBIDDEN", err.code)
    }

    @Test
    fun `updateStaffStatus disables staff and revokes active sessions`() {
        val manager = AuthenticatedUser(3L, "partner_q1", "partner", partnerId = 1L, staffRole = "manager")
        val before = PartnerStaffDto(5L, "staff_q1", "staff@ecosnap.vn", "Staff", "NV-Q1-02", "staff", true, LocalDateTime.now())
        val after = before.copy(isActive = false)

        `when`(partnerRepository.findStaffInPartner(5L, 1L)).thenReturn(before, after)

        val res = partnerService.updateStaffStatus(manager, 1L, 5L, isActive = false)
        assertEquals(false, res.isActive)
        verify(partnerRepository).updateUserActiveStatus(5L, false)
        verify(authRepository).revokeAllUserSessions(5L)
    }
}
