package com.ecosnap.partner

import com.ecosnap.auth.AuthRepository
import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import com.ecosnap.ledger.CustomerBalance
import com.ecosnap.ledger.PointLedgerRepository
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.reward.ReservationRebalanceService
import com.ecosnap.reward.RewardRepository
import com.ecosnap.reward.RewardService
import com.ecosnap.security.AuthenticatedUser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.ArgumentMatchers.anyLong
import org.mockito.ArgumentMatchers.anyString
import org.mockito.ArgumentMatchers.eq
import org.mockito.Mockito.times
import org.mockito.Mockito.mock
import org.mockito.Mockito.never
import org.mockito.Mockito.verify
import org.mockito.Mockito.`when`
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.SimpleTransactionStatus
import java.time.LocalDateTime

class PartnerAndRewardServiceTest {

    private val rewardRepository = mock(RewardRepository::class.java)
    private val partnerRepository = mock(PartnerRepository::class.java)
    private val authRepository = mock(AuthRepository::class.java)
    private val ledgerRepository = mock(PointLedgerRepository::class.java)
    private val pointLedgerService = PointLedgerService(ledgerRepository)
    private val passwordEncoder = mock(PasswordEncoder::class.java)
    private val properties = AppProperties()
    private val rewardService = RewardService(rewardRepository, pointLedgerService, properties)
    private val partnerService = PartnerService(partnerRepository, authRepository, passwordEncoder, properties)

    @Test
    fun `createRedemption rejects when customer has insufficient points`() {
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(40, 100))
        `when`(rewardRepository.lockPlantById(1L)).thenReturn(
            RewardRepository.PlantRow(1L, "sen_da_nau", "Sen đá nâu mini", null, null, null, 50, true, 0L)
        )

        val err = assertThrows(ApiException::class.java) {
            rewardService.createRedemption(10L, 1L, null)
        }
        assertEquals("INSUFFICIENT_POINTS", err.code)
    }

    @Test
    fun `createRedemption rejects when pending reservations exhaust partner stock`() {
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(100, 200))
        `when`(rewardRepository.lockPlantById(1L)).thenReturn(
            RewardRepository.PlantRow(1L, "sen_da_nau", "Sen đá nâu mini", null, null, null, 50, true, 0L)
        )
        `when`(rewardRepository.countEffectiveGlobalStock(1L)).thenReturn(2L)
        `when`(rewardRepository.findPartnerSummaryById(1L)).thenReturn(
            RewardRepository.PartnerSummaryRow(1L, "ECO_GARDEN_Q1", "Eco Garden Q1", "123 Nguyễn Huệ", true)
        )
        `when`(rewardRepository.countEffectivePartnerStock(1L, 1L)).thenReturn(0L)

        val err = assertThrows(ApiException::class.java) {
            rewardService.createRedemption(10L, 1L, 1L)
        }
        assertEquals("OUT_OF_STOCK", err.code)
    }

    @Test
    fun `cancelRedemption throws QR_EXPIRED with 30 days message without nested tx deadlock`() {
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(30, 100))
        `when`(rewardRepository.lockRedemptionForCancel(7L, 10L)).thenReturn(
            RewardRepository.LockedRedemptionRow(7L, "pending", 50, isExpired = true, plantName = "Sen đá nâu mini")
        )

        val err = assertThrows(ApiException::class.java) {
            rewardService.cancelRedemption(10L, 7L)
        }
        assertEquals("QR_EXPIRED", err.code)
        assertTrue(err.message.contains("30 ngày"))
    }

    @Test
    fun `verifyAndIssueReceipt locks item, marks redeemed and inserts receipt in service layer`() {
        `when`(partnerRepository.isPartnerStaff(15L, 1L)).thenReturn(true)
        `when`(partnerRepository.findPlantIdForQr("ECO-ABC")).thenReturn(1L)
        `when`(partnerRepository.lockRedemptionByQr("ECO-ABC")).thenReturn(
            PartnerRepository.LockedVerifyRedemptionRow(
                id = 9L,
                userId = 10L,
                plantId = 1L,
                partnerId = 1L,
                pointsSpent = 50,
                status = "pending",
                isExpired = false,
                todayYmd = "20261205",
                customerName = "Minh",
                plantName = "Sen đá nâu mini",
            )
        )
        `when`(partnerRepository.findPartnerById(1L)).thenReturn(
            PartnerRepository.PartnerRef(1L, "Eco Garden Q1", "123 Nguyễn Huệ", true)
        )
        `when`(partnerRepository.lockPlantItemByBarcode("ECO-SD-Q1-0001")).thenReturn(
            PartnerRepository.LockedPlantItemRow(3L, 1L, 1L, "ECO-SD-Q1-0001", "available", "Sen đá nâu mini")
        )
        `when`(partnerRepository.markPlantItemRedeemed(3L)).thenReturn(1)
        `when`(partnerRepository.markRedemptionRedeemed(9L, 1L, 3L, 15L)).thenReturn(1)

        val expectedReceipt = ReceiptDto(
            id = 1L,
            receiptNo = "HD-20261205-000009",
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
        `when`(partnerRepository.findReceiptByRedemptionId(9L, "Staff A")).thenReturn(expectedReceipt)

        val res = partnerService.verifyAndIssueReceipt(1L, 15L, "Staff A", "ECO-ABC", "ECO-SD-Q1-0001")
        assertEquals("redeemed", res.redemptionStatus)
        assertEquals("HD-20261205-000009", res.receipt.receiptNo)
        verify(partnerRepository).insertReceipt(
            "HD-20261205-000009",
            9L,
            10L,
            1L,
            3L,
            15L,
            "Minh",
            "Eco Garden Q1",
            "123 Nguyễn Huệ",
            "Sen đá nâu mini",
            "ECO-SD-Q1-0001",
            50,
        )
    }

    private fun stubAnyStationRedemptionAtPartner1() {
        `when`(partnerRepository.isPartnerStaff(15L, 1L)).thenReturn(true)
        `when`(partnerRepository.findPlantIdForQr("ECO-ANY")).thenReturn(1L)
        `when`(partnerRepository.lockRedemptionByQr("ECO-ANY")).thenReturn(
            PartnerRepository.LockedVerifyRedemptionRow(
                id = 21L,
                userId = 10L,
                plantId = 1L,
                partnerId = null,
                pointsSpent = 50,
                status = "pending",
                isExpired = false,
                todayYmd = "20261208",
                customerName = "Minh",
                plantName = "Sen đá nâu mini",
            )
        )
        `when`(partnerRepository.findPartnerById(1L)).thenReturn(
            PartnerRepository.PartnerRef(1L, "Eco Garden Q1", "123 Nguyễn Huệ", true)
        )
        `when`(partnerRepository.lockPlantItemByBarcode("ECO-SD-Q1-0002")).thenReturn(
            PartnerRepository.LockedPlantItemRow(4L, 1L, 1L, "ECO-SD-Q1-0002", "available", "Sen đá nâu mini")
        )
    }

    @Test
    fun `verifyAndIssueReceipt refuses any-station redemption when partner stock is fully reserved`() {
        stubAnyStationRedemptionAtPartner1()
        // Trạm còn 1 cây nhưng đã có 1 phiếu chọn đích danh trạm này
        `when`(partnerRepository.countUnreservedStock(1L, 1L)).thenReturn(0L)

        val err = assertThrows(ApiException::class.java) {
            partnerService.verifyAndIssueReceipt(1L, 15L, "Staff A", "ECO-ANY", "ECO-SD-Q1-0002")
        }
        assertEquals("STOCK_RESERVED_AT_PARTNER", err.code)
        verify(partnerRepository).lockPlant(1L)
        verify(partnerRepository, never()).markPlantItemRedeemed(4L)
    }

    @Test
    fun `verifyAndIssueReceipt lets any-station redemption take unreserved stock`() {
        stubAnyStationRedemptionAtPartner1()
        `when`(partnerRepository.countUnreservedStock(1L, 1L)).thenReturn(1L)
        `when`(partnerRepository.markPlantItemRedeemed(4L)).thenReturn(1)
        `when`(partnerRepository.markRedemptionRedeemed(21L, 1L, 4L, 15L)).thenReturn(1)
        `when`(partnerRepository.findReceiptByRedemptionId(21L, "Staff A")).thenReturn(
            ReceiptDto(2L, "HD-20261208-000021", 21L, "Minh", "Eco Garden Q1", "123 Nguyễn Huệ",
                "Sen đá nâu mini", "ECO-SD-Q1-0002", 50, LocalDateTime.now(), "Staff A")
        )

        val res = partnerService.verifyAndIssueReceipt(1L, 15L, "Staff A", "ECO-ANY", "ECO-SD-Q1-0002")
        assertEquals("redeemed", res.redemptionStatus)
    }

    @Test
    fun `rebalance releases reservations at inactive station and refunds any-station overflow`() {
        val txManager = mock(PlatformTransactionManager::class.java)
        `when`(txManager.getTransaction(any())).thenReturn(SimpleTransactionStatus())
        val rebalance = ReservationRebalanceService(rewardRepository, pointLedgerService, txManager)

        // Phiếu #30 gắn trạm vừa tạm ngưng -> chuyển sang "trạm bất kỳ"
        `when`(rewardRepository.findPendingAtInactivePartners())
            .thenReturn(listOf(RewardRepository.AffectedRedemptionRow(30L, 10L, 50, "Sen đá")))
        `when`(rewardRepository.findStationExcessReservations()).thenReturn(emptyList())
        // Không còn cây dư ở trạm nào -> 1 phiếu "trạm bất kỳ" phải hủy + hoàn điểm
        `when`(rewardRepository.findAnyStationOverflow())
            .thenReturn(listOf(RewardRepository.AnyStationOverflowRow(plantId = 1L, overflow = 1)))
        `when`(rewardRepository.findNewestAnyStationPending(1L, 1))
            .thenReturn(listOf(RewardRepository.AffectedRedemptionRow(30L, 10L, 50, "Sen đá")))
        `when`(rewardRepository.markCancelled(30L)).thenReturn(1)
        `when`(ledgerRepository.lockCustomerBalance(10L)).thenReturn(CustomerBalance(5, 100))

        val result = rebalance.rebalanceAll()

        verify(rewardRepository).lockAllPlants()
        verify(rewardRepository).releasePartnerReservations(listOf(30L))
        verify(ledgerRepository).updateCustomerBalance(10L, 55, 100)
        verify(ledgerRepository).insertTransaction(
            10L, 50, 55, "redemption_refund", "redemptions", 30L,
            "Hoàn điểm do hết cây tại các trạm đối tác: Sen đá", 0,
        )
        assertEquals(0, result.released)
        assertEquals(1, result.cancelled)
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

    @Test
    fun `generatePlantBarcode uses plant tag and unambiguous random suffix`() {
        val random = java.util.Random(42)
        val codes = List(50) { PartnerService.generatePlantBarcode("sen_da_nau", random) }
        codes.forEach { assertTrue(Regex("^ES-SENDA-[ABCDEFGHJKMNPQRSTUVWXYZ23456789]{8}$").matches(it), it) }
        assertEquals(50, codes.toSet().size)
        assertTrue(PartnerService.generatePlantBarcode("__", random).startsWith("ES-PLANT-"))
    }

    @Test
    fun `generatePlantItems rejects quantity outside 1 to 100`() {
        listOf(0, -1, PartnerService.MAX_GENERATED_ITEMS + 1).forEach { qty ->
            val err = assertThrows(ApiException::class.java) { partnerService.generatePlantItems(1L, 1L, qty) }
            assertEquals("INVALID_QUANTITY", err.code)
        }
        verify(partnerRepository, never()).insertPlantItemIfAbsent(anyLong(), anyLong(), anyString())
    }

    @Test
    fun `generatePlantItems retries with a new barcode on collision`() {
        stubActivePlantAndPartner()
        `when`(partnerRepository.insertPlantItemIfAbsent(eq(1L), eq(2L), anyString()))
            .thenReturn(null, 10L, 11L)

        val res = partnerService.generatePlantItems(2L, 1L, 2)

        assertEquals(listOf(10L, 11L), res.items.map { it.id })
        assertEquals(2, res.items.map { it.barcode }.toSet().size)
        assertTrue(res.items.all { it.barcode.startsWith("ES-SENDA-") && it.status == "available" })
        verify(partnerRepository, times(3)).insertPlantItemIfAbsent(eq(1L), eq(2L), anyString())
    }

    @Test
    fun `generatePlantItems gives up after repeated collisions`() {
        stubActivePlantAndPartner()
        `when`(partnerRepository.insertPlantItemIfAbsent(eq(1L), eq(2L), anyString())).thenReturn(null)

        val err = assertThrows(ApiException::class.java) { partnerService.generatePlantItems(2L, 1L, 1) }

        assertEquals("BARCODE_GENERATION_FAILED", err.code)
        verify(partnerRepository, times(5)).insertPlantItemIfAbsent(eq(1L), eq(2L), anyString())
    }

    private fun stubActivePlantAndPartner() {
        `when`(partnerRepository.findActivePlant(1L))
            .thenReturn(PartnerRepository.PlantRef(1L, "Sen đá", "sen_da_nau"))
        `when`(partnerRepository.findActivePartner(2L))
            .thenReturn(PartnerRepository.PartnerRef(2L, "Vườn Xanh", "TP.HCM", true))
    }
}
