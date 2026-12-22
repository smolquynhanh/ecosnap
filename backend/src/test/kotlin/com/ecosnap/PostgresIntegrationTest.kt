package com.ecosnap

import com.ecosnap.admin.AdminManagementService
import com.ecosnap.admin.CreatePartnerRequest
import com.ecosnap.admin.CreatePlantRequest
import com.ecosnap.auth.AuthRepository
import com.ecosnap.auth.AuthService
import com.ecosnap.auth.ConfirmEmailRequest
import com.ecosnap.auth.LoginRequest
import com.ecosnap.auth.RegisterRequest
import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.feedback.CreateFeedbackRequest
import com.ecosnap.feedback.FeedbackService
import com.ecosnap.feedback.MarkTrainedRequest
import com.ecosnap.feedback.FeedbackRepository
import com.ecosnap.feedback.ReviewFeedbackRequest
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.map.CollectionPointService
import com.ecosnap.map.SuggestCollectionPointRequest
import com.ecosnap.partner.PartnerRepository
import com.ecosnap.partner.PartnerService
import com.ecosnap.portal.PortalExtensionService
import com.ecosnap.portal.ProposePlantRequest
import com.ecosnap.portal.UpsertPlantCatalogRequest
import com.ecosnap.reward.RewardService
import com.ecosnap.scan.ScanService
import com.ecosnap.security.AuthenticatedUser
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.test.context.SpringBootTest
import org.springframework.boot.testcontainers.service.connection.ServiceConnection
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockMultipartFile
import org.springframework.test.context.DynamicPropertyRegistry
import org.springframework.test.context.DynamicPropertySource
import org.springframework.transaction.PlatformTransactionManager
import org.springframework.transaction.support.TransactionTemplate
import org.testcontainers.junit.jupiter.Container
import org.testcontainers.junit.jupiter.Testcontainers
import org.testcontainers.postgresql.PostgreSQLContainer
import java.nio.file.Path
import java.time.LocalDateTime

/** Chạy trên PostgreSQL 16 thật (Testcontainers), tự skip khi máy không có Docker. */
@SpringBootTest
@Testcontainers(disabledWithoutDocker = true)
class PostgresIntegrationTest {

    companion object {
        @TempDir
        @JvmStatic
        lateinit var tempUploadDir: Path

        @Container
        @ServiceConnection
        @JvmStatic
        val postgres: PostgreSQLContainer = PostgreSQLContainer("postgres:16-alpine")
            .withDatabaseName("ecosnap_test")
            .withUsername("postgres")
            .withPassword("postgres")

        @DynamicPropertySource
        @JvmStatic
        fun registerProperties(registry: DynamicPropertyRegistry) {
            registry.add("app.demo-bootstrap") { "false" }
            registry.add("app.upload-dir") { tempUploadDir.toAbsolutePath().toString() }
            registry.add("app.jwt.secret") { "integration-test-jwt-secret-at-least-32-bytes-long!" }
        }
    }

    @Autowired
    private lateinit var jdbcClient: JdbcClient

    @Autowired
    private lateinit var authService: AuthService

    @Autowired
    private lateinit var authRepository: AuthRepository

    @Autowired
    private lateinit var categoryRepository: CategoryRepository

    @Autowired
    private lateinit var scanService: ScanService

    @Autowired
    private lateinit var rewardService: RewardService

    @Autowired
    private lateinit var partnerService: PartnerService

    @Autowired
    private lateinit var partnerRepository: PartnerRepository

    @Autowired
    private lateinit var feedbackRepository: FeedbackRepository

    @Autowired
    private lateinit var feedbackService: FeedbackService

    @Autowired
    private lateinit var adminManagementService: AdminManagementService

    @Autowired
    private lateinit var collectionPointService: CollectionPointService

    @Autowired
    private lateinit var portalExtensionService: PortalExtensionService

    @Autowired
    private lateinit var pointLedgerService: PointLedgerService

    @Autowired
    private lateinit var emailService: RedemptionEmailService

    @Autowired
    private lateinit var transactionManager: PlatformTransactionManager

    /** Ảnh JPEG tối thiểu hợp lệ magic bytes (`FF D8 FF`). */
    private fun fakeJpeg(seedByte: Int): MockMultipartFile =
        MockMultipartFile(
            "image",
            "scan_$seedByte.jpg",
            "image/jpeg",
            byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), seedByte.toByte(), 0x01, 0x02),
        )

    private fun createConfirmedCustomer(username: String, email: String): Long {
        val userId = authRepository.insertUser(
            username = username.lowercase(),
            email = email.lowercase(),
            passwordHash = "\$2a\$10\$abcdefghijklmnopqrstuvC1e2f3g4h5i6j7k8l9m0n1o2p3q4r5s",
            fullName = "Nguyễn $username",
            role = "user",
            isConfirmed = true,
        )
        authRepository.insertCustomerProfile(userId)
        return userId
    }

    private fun createAdmin(username: String, email: String): AuthenticatedUser {
        val userId = authRepository.insertUser(
            username = username.lowercase(),
            email = email.lowercase(),
            passwordHash = "\$2a\$10\$abcdefghijklmnopqrstuvC1e2f3g4h5i6j7k8l9m0n1o2p3q4r5s",
            fullName = "Admin $username",
            role = "admin",
            isConfirmed = true,
        )
        jdbcClient.sql("INSERT INTO admins (user_id, admin_level) VALUES (:id, 'super_admin')")
            .param("id", userId)
            .update()
        return AuthenticatedUser(
            id = userId,
            username = username.lowercase(),
            role = "admin",
            partnerId = null,
            staffRole = null,
            adminLevel = "super_admin",
            displayName = "Admin $username",
        )
    }

    @Test
    fun `flyway applies V1 schema and V2 reference catalog cleanly on PostgreSQL`() {
        val categoryCount = jdbcClient.sql("SELECT COUNT(*) FROM waste_categories").query(Long::class.java).single()
        val badgeCount = jdbcClient.sql("SELECT COUNT(*) FROM badges").query(Long::class.java).single()
        val itemCount = jdbcClient.sql("SELECT COUNT(*) FROM items").query(Long::class.java).single()
        assertEquals(8L, categoryCount)
        assertTrue(badgeCount >= 7L)
        assertTrue(itemCount >= 16L)
    }

    @Test
    fun `username and email are case-insensitive across register, duplicate check, and login`() {
        authService.register(
            RegisterRequest(
                username = "Minh_Anh_PG",
                email = "MinhAnh.PG@EcoSnap.vn",
                password = "Password123!",
                fullName = "Nguyễn Minh Anh",
            )
        )

        val dupErr = assertThrows(ApiException::class.java) {
            authService.register(
                RegisterRequest(
                    username = "MINH_ANH_PG",
                    email = "other.pg@ecosnap.vn",
                    password = "Password123!",
                    fullName = "Khác",
                )
            )
        }
        assertEquals("USER_EXISTS", dupErr.code)

        // Xác nhận email trực tiếp rồi thử đăng nhập bằng username viết hoa khác kiểu
        authRepository.markUserConfirmed("minhanh.pg@ecosnap.vn")
        val loginRes = authService.login(
            LoginRequest(username = "mInH_aNh_pG", password = "Password123!"),
            deviceInfo = "JUnit-PG",
        )
        assertEquals("minh_anh_pg", loginRes.user.username)
        assertNotNull(loginRes.token)
    }

    @Test
    fun `unaccent + pg_trgm search matches Vietnamese items and collection points without accents`() {
        // "chai nhua" khớp "Chai nhựa PET nước suối / nước ngọt"
        val items = categoryRepository.searchItems("chai nhua", null, 20)
        assertTrue(items.any { it.name.contains("nhựa", ignoreCase = true) })

        val admin = createAdmin("adm_search", "adm_search@ecosnap.vn")
        collectionPointService.suggestPoint(
            admin,
            SuggestCollectionPointRequest(
                name = "Trạm Tái Chế Thủ Đức",
                address = "Đường Võ Văn Ngân, TP. Thủ Đức",
                latitude = 10.8505,
                longitude = 106.7719,
                categoryCodes = listOf("plastic", "battery"),
            ),
        )

        // Tìm không dấu "thu duc" và có bán kính earth_box + earth_distance
        val nearby = collectionPointService.listPoints(
            lat = 10.8510,
            lng = 106.7720,
            radiusKm = 5.0,
            categoryRaw = "plastic",
            query = "thu duc",
            openOnly = false,
        )
        assertEquals(1, nearby.collectionPoints.size)
        assertNotNull(nearby.collectionPoints.first().distanceKm)
        assertTrue(nearby.collectionPoints.first().distanceKm!! < 1.0)
    }

    @Test
    fun `scan flow handles ON CONFLICT daily limit, duplicate SHA-256, auto-feedback, and soft-delete revert`() {
        val userId = createConfirmedCustomer("scan_pg_user", "scan_pg@ecosnap.vn")

        // Quét với nhãn sửa khác nhãn AI -> tự ghi scan_feedbacks (ON CONFLICT DO NOTHING)
        val first = scanService.createScanWithPrediction(
            userId = userId,
            categoryCode = "paper",
            confidence = 0.92,
            modelVersion = "mobilenetv3_v1.0.0",
            imageFile = fakeJpeg(11),
            predictedCategoryCode = "plastic",
        )
        assertEquals(8, first.scan.pointsEarned)
        assertEquals(8, first.totalPoints)

        val dup = assertThrows(ApiException::class.java) {
            scanService.createScan(
                userId = userId,
                categoryCode = "plastic",
                confidence = 0.95,
                modelVersion = "mobilenetv3_v1.0.0",
                imageFile = fakeJpeg(11),
            )
        }
        assertEquals("DUPLICATE_IMAGE", dup.code)

        scanService.deleteScan(userId, first.scan.id)
        val balanceAfterDelete = jdbcClient.sql("SELECT total_points FROM customers WHERE user_id = :id")
            .param("id", userId).query(Int::class.java).single()
        assertEquals(0, balanceAfterDelete)
    }

    @Test
    fun `reward redemption, cancel with UPDATE FROM email_codes, verify QR with FOR UPDATE OF, and delete partner station`() {
        val admin = createAdmin("adm_reward", "adm_reward@ecosnap.vn")
        val customerId = createConfirmedCustomer("cust_reward", "cust_reward@ecosnap.vn")
        pointLedgerService.apply(
            userId = customerId,
            delta = 300,
            reason = "admin_adjust",
            note = "Cấp điểm test tích hợp",
            affectLifetime = true,
        )

        val partner = adminManagementService.createPartner(
            admin.id,
            CreatePartnerRequest(
                code = "PG_STATION_01",
                name = "Vườn Xanh Test PG",
                address = "123 Lê Lợi, Q.1, TP.HCM",
                latitude = 10.7738,
                longitude = 106.7037,
                managerUsername = "Mgr_Pg_01",
                managerEmail = "mgr.pg01@ecosnap.vn",
                managerPassword = "Password123!",
                managerFullName = "Quản Lý Trạm PG",
            ),
        )
        val plant = adminManagementService.createPlant(
            admin.id,
            CreatePlantRequest(
                code = "pg_sen_da",
                name = "Sen Đá PG",
                description = "Cây test",
                pointsRequired = 100,
            ),
        )
        partnerService.addPlantItems(partner.id, plant.id, listOf("PG-BC-001", "PG-BC-002"))

        // Không lỗi HAVING alias khi tìm đối tác gần nhất
        val partnersNearby = rewardService.listPartners(plant.id, 10.7740, 106.7040, 10.0)
        assertTrue(partnersNearby.any { it.id == partner.id && it.availableStock == 2L })

        // Tạo phiếu rồi hủy
        val rdToCancel = rewardService.createRedemption(customerId, plant.id, partner.id)
        assertEquals(200, rdToCancel.totalPoints)
        val cancelRes = rewardService.cancelRedemption(customerId, rdToCancel.redemption.id)
        assertEquals(300, cancelRes.totalPoints)

        // Tạo phiếu mới rồi nhân viên quét QR + barcode
        val rdToVerify = rewardService.createRedemption(customerId, plant.id, partner.id)
        val mgrUser = authRepository.findByUsername("mgr_pg_01")!!
        val verifyRes = partnerService.verifyAndIssueReceipt(
            partnerId = partner.id,
            staffUserId = mgrUser.id,
            staffName = mgrUser.fullName ?: mgrUser.username,
            qrToken = rdToVerify.redemption.qrToken,
            barcode = "PG-BC-001",
        )
        assertEquals("PG-BC-001", verifyRes.receipt.plantBarcode)
        assertTrue(verifyRes.receipt.receiptNo.startsWith("HD-"))

        // Trùng barcode trả null, không hủy transaction
        assertEquals(null, partnerRepository.insertPlantItemIfAbsent(plant.id, partner.id, "PG-BC-002"))
        val generated = partnerService.generatePlantItems(partner.id, plant.id, 3)
        assertEquals(3, generated.items.map { it.barcode }.toSet().size)
        assertTrue(generated.items.all { it.barcode.matches(Regex("^ES-PGSEN-[A-Z2-9]{8}$")) })
        val stored = jdbcClient.sql("SELECT COUNT(*) FROM plant_items WHERE partner_id = :pid AND barcode LIKE 'ES-%'")
            .param("pid", partner.id).query(Long::class.java).single()
        assertEquals(3L, stored)

        // Trạm đã có lịch sử đổi cây: chuyển is_active = FALSE, không gây lỗi 25P02
        val delMsg = portalExtensionService.deletePartnerStation(partner.id)
        assertTrue(delMsg.ok)
        val isActive = jdbcClient.sql("SELECT is_active FROM partners WHERE id = :id")
            .param("id", partner.id).query(Boolean::class.java).single()
        assertFalse(isActive)

        val unusedPartner = adminManagementService.createPartner(
            admin.id,
            CreatePartnerRequest(
                code = "PG_STATION_UNUSED",
                name = "Trạm Chưa Dùng",
                address = "456 Nguyễn Huệ, Q.1",
                latitude = 10.7750,
                longitude = 106.7045,
            ),
        )
        portalExtensionService.deletePartnerStation(unusedPartner.id)
        val remaining = jdbcClient.sql("SELECT COUNT(*) FROM partners WHERE id = :id")
            .param("id", unusedPartner.id).query(Long::class.java).single()
        assertEquals(0L, remaining)
    }

    @Test
    fun `feedback review works with LEFT JOIN FOR UPDATE OF f and writes JSONB audit log`() {
        val admin = createAdmin("adm_fb", "adm_fb@ecosnap.vn")
        val userId = createConfirmedCustomer("cust_fb", "cust_fb@ecosnap.vn")
        val scan = scanService.createScan(userId, "plastic", 0.85, "mobilenetv3_v1.0.0", fakeJpeg(77))

        val fb = feedbackService.submitFeedback(
            userId,
            scan.scan.id,
            CreateFeedbackRequest(suggestedCategoryCode = "glass", note = "Đây là chai thủy tinh"),
        )
        val reviewed = feedbackService.reviewFeedback(
            admin.id,
            fb.id,
            ReviewFeedbackRequest(status = "approved", verifiedCategoryCode = "glass"),
        )
        assertEquals("approved", reviewed.reviewStatus)

        val auditJson = jdbcClient.sql(
            "SELECT detail->>'status' FROM audit_logs WHERE target_table = 'scan_feedbacks' AND target_id = :id"
        ).param("id", fb.id).query(String::class.java).single()
        assertEquals("approved", auditJson)

        val scan2 = scanService.createScan(userId, "paper", 0.92, "mobilenetv3_v1.0.0", fakeJpeg(78))
        val second = feedbackService.submitFeedback(userId, scan2.scan.id, CreateFeedbackRequest("glass"))
        feedbackService.reviewFeedback(admin.id, second.id, ReviewFeedbackRequest("approved"))
        assertEquals(second.id, feedbackRepository.findApprovedForExport(false, 1, fb.id).single().feedbackId)
        val usage = feedbackService.markTrained(MarkTrainedRequest(listOf(fb.id), "mobilenetv3_v1.0.0", listOf(second.id)))
        assertEquals(1, usage.updatedCount)
        assertEquals(1, usage.holdoutCount)
        assertEquals("mobilenetv3_v1.0.0", feedbackRepository.findById(second.id)?.holdoutModelVersion)
        assertTrue(feedbackRepository.findApprovedForExport(true, 100).none { it.feedbackId in listOf(fb.id, second.id) })
    }

    @Test
    fun `non-critical email log failure inside active transaction rolls back only SAVEPOINT without aborting outer tx`() {
        val tx = TransactionTemplate(transactionManager)
        val savedUserId = tx.execute {
            val uid = createConfirmedCustomer("savepoint_user", "savepoint@ecosnap.vn")
            // Dài hơn cột email VARCHAR(100) để kích lỗi SQL thật
            emailService.recordEmailCode(
                email = "${"x".repeat(120)}@ecosnap.vn",
                purpose = "notice",
                code = "NOTICE",
                subject = "Test savepoint",
                body = "Body",
                expiresAt = LocalDateTime.now().plusDays(1),
            )
            // Transaction ngoài không bị abort nhờ savepoint
            val count = jdbcClient.sql("SELECT COUNT(*) FROM users WHERE id = :id")
                .param("id", uid).query(Long::class.java).single()
            assertEquals(1L, count)
            uid
        }!!

        val persisted = jdbcClient.sql("SELECT COUNT(*) FROM users WHERE id = :id")
            .param("id", savedUserId).query(Long::class.java).single()
        assertEquals(1L, persisted)
    }

    @Test
    fun `manager proposes plant, it stays hidden until admin approves, and reject deletes it`() {
        val admin = createAdmin("adm_proposal", "adm_proposal@ecosnap.vn")
        val partner = adminManagementService.createPartner(
            admin.id,
            CreatePartnerRequest(
                code = "PG_PROPOSAL_01",
                name = "Tiệm Đề Xuất",
                address = "1 Hai Bà Trưng, Q.1",
                latitude = 10.7760,
                longitude = 106.7010,
                managerUsername = "Mgr_Prop_01",
                managerEmail = "mgr.prop01@ecosnap.vn",
                managerPassword = "Password123!",
                managerFullName = "Quản Lý Đề Xuất",
            ),
        )
        val other = adminManagementService.createPartner(
            admin.id,
            CreatePartnerRequest(
                code = "PG_PROPOSAL_02",
                name = "Tiệm Khác",
                address = "2 Hai Bà Trưng, Q.1",
                latitude = 10.7761,
                longitude = 106.7011,
            ),
        )
        val mgrRow = authRepository.findByUsername("mgr_prop_01")!!
        val manager = AuthenticatedUser(
            id = mgrRow.id, username = mgrRow.username, role = "partner", partnerId = partner.id,
            staffRole = "manager", adminLevel = null, displayName = "Quản Lý Đề Xuất",
        )
        val otherAdminView = AuthenticatedUser(
            id = admin.id, username = admin.username, role = "admin", partnerId = other.id,
            staffRole = null, adminLevel = "super_admin", displayName = admin.displayName,
        )

        val proposed = portalExtensionService.proposePlant(
            manager,
            ProposePlantRequest(name = "Kim Ngân PG", pointsCost = 120, characteristics = "Dễ trồng"),
        )
        assertEquals("pending", proposed.approvalStatus)

        // Trùng tên -> 409
        assertThrows(ApiException::class.java) {
            portalExtensionService.proposePlant(manager, ProposePlantRequest(name = "kim ngân pg", pointsCost = 50))
        }
        // Chưa duyệt: ẩn khỏi cửa hàng đổi thưởng, chỉ tiệm đề xuất thấy, không tự bật được, không nhập chậu được
        val customerId = createConfirmedCustomer("cust_proposal", "cust_proposal@ecosnap.vn")
        assertTrue(rewardService.listPlants(customerId).plants.none { it.id == proposed.plantId })
        val own = portalExtensionService.listPartnerPlantStockSummary(manager, null).single { it.id == proposed.plantId }
        assertEquals("pending", own.approvalStatus)
        assertTrue(portalExtensionService.listPartnerPlantStockSummary(otherAdminView, other.id).none { it.id == proposed.plantId })
        portalExtensionService.updatePlantByManager(manager, proposed.plantId, UpsertPlantCatalogRequest(active = true, pointsCost = 130))
        val stillHidden = jdbcClient.sql("SELECT is_active FROM plants WHERE id = :id")
            .param("id", proposed.plantId).query(Boolean::class.java).single()
        assertFalse(stillHidden)
        assertThrows(ApiException::class.java) { partnerService.generatePlantItems(partner.id, proposed.plantId, 1) }
        assertEquals("pending", adminManagementService.listPlants().first().approvalStatus)
        assertEquals("Tiệm Đề Xuất", adminManagementService.listPlants().first().proposedByPartnerName)

        // Duyệt: hiện cho mọi người, mã thành mã thường, nhập chậu được
        portalExtensionService.approvePlant(admin.id, proposed.plantId)
        val approved = adminManagementService.listPlants().single { it.id == proposed.plantId }
        assertEquals("approved", approved.approvalStatus)
        assertTrue(approved.isActive)
        assertEquals(130, approved.pointsRequired)
        assertTrue(approved.code.startsWith("kim_ngan_pg_"))
        assertEquals(1, partnerService.generatePlantItems(partner.id, proposed.plantId, 1).items.size)
        assertThrows(ApiException::class.java) { portalExtensionService.approvePlant(admin.id, proposed.plantId) }

        // Từ chối: xóa đề xuất, ghi audit log
        val toReject = portalExtensionService.proposePlant(manager, ProposePlantRequest(name = "Cây Bị Loại", pointsCost = 80))
        portalExtensionService.rejectPlant(admin.id, toReject.plantId, "Trùng với Kim tiền")
        val left = jdbcClient.sql("SELECT COUNT(*) FROM plants WHERE id = :id")
            .param("id", toReject.plantId).query(Long::class.java).single()
        assertEquals(0L, left)
        val audits = jdbcClient.sql("SELECT COUNT(*) FROM audit_logs WHERE action IN ('APPROVE_PLANT', 'REJECT_PLANT')")
            .query(Long::class.java).single()
        assertEquals(2L, audits)
    }

    @Test
    fun `admin dashboard and catalog statistics queries run on real PostgreSQL`() {
        val stats = portalExtensionService.getAdminStats()
        // Tỷ lệ đồng ý với AI luôn nằm trong [0, 1] hoặc null khi chưa có lượt quét
        stats.model.agreementRate?.let { assertTrue(it in 0.0..1.0) }
        assertTrue(stats.model.corrected <= stats.model.scans)
        assertTrue(stats.model.byClass.isNotEmpty())

        val plants = adminManagementService.listPlants()
        plants.forEach { assertTrue(it.redeemerCount <= it.redeemedCount) }

        val partner = adminManagementService.listPartners().firstOrNull()
        if (partner != null) {
            val inv = adminManagementService.partnerInventory(partner.id)
            assertEquals(partner.availablePlants, inv.sumOf { it.available })
        }
    }

    @Test
    fun `admin user list sorts by points or date and filters by status`() {
        val admin = createAdmin("sortq_admin", "sortq_admin@ecosnap.vn")
        val (low, high, locked) = listOf("low" to 10, "high" to 90, "locked" to 50).map { (name, points) ->
            createConfirmedCustomer("sortq_$name", "sortq_$name@ecosnap.vn")
                .also { pointLedgerService.apply(it, points, "admin_adjust", affectLifetime = true) }
        }
        adminManagementService.updateUserStatus(admin.id, locked, false)
        fun ids(isActive: Boolean? = null, sort: String = "created_at", order: String = "desc") =
            adminManagementService.listUsers(null, "sortq_", 1, 100, isActive, sort, order).data.map { it.id }

        // Quản trị viên không có điểm nên đứng cuối ở cả hai chiều
        assertEquals(listOf(high, locked, low, admin.id), ids(sort = "points"))
        assertEquals(listOf(low, locked, high, admin.id), ids(sort = "points", order = "asc"))
        assertEquals(ids().reversed(), ids(order = "asc"))
        assertEquals(listOf(locked), ids(isActive = false))
        assertFalse(locked in ids(isActive = true))
        assertThrows(ApiException::class.java) { ids(sort = "password_hash") }
    }

    @Test
    fun concurrentReservationsCannotSpendTheLastPlantTwice() {
        val admin = createAdmin("adm_race", "adm_race@ecosnap.vn")
        val partner = adminManagementService.createPartner(admin.id, CreatePartnerRequest(
            code = "RACE_STATION", name = "Trạm đồng thời", address = "123 Lê Lợi, Q.1",
            latitude = 10.77, longitude = 106.70,
        ))
        val plant = adminManagementService.createPlant(admin.id, CreatePlantRequest(
            code = "race_plant", name = "Cây kiểm thử đồng thời", pointsRequired = 100,
        ))
        partnerService.addPlantItems(partner.id, plant.id, listOf("RACE-PLANT-001"))
        val customers = (1..2).map {
            val id = createConfirmedCustomer("race_$it", "race_$it@ecosnap.vn")
            pointLedgerService.apply(id, 100, "admin_adjust", affectLifetime = true)
            id
        }
        val start = java.util.concurrent.CyclicBarrier(2)
        val pool = java.util.concurrent.Executors.newFixedThreadPool(2)
        try {
            val results = customers.map { id ->
                pool.submit<String> {
                    start.await(5, java.util.concurrent.TimeUnit.SECONDS)
                    try {
                        rewardService.createRedemption(id, plant.id, partner.id)
                        "created"
                    } catch (e: ApiException) {
                        e.code
                    }
                }
            }.map { it.get(15, java.util.concurrent.TimeUnit.SECONDS) }
            assertEquals(setOf("created", "OUT_OF_STOCK"), results.toSet())
            assertEquals(100, customers.sumOf { authRepository.findById(it)!!.totalPoints ?: 0 })
        } finally {
            pool.shutdownNow()
        }
    }
}
