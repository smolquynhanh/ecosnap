package com.ecosnap

import com.ecosnap.admin.AdminManagementController
import com.ecosnap.admin.AdminManagementService
import com.ecosnap.admin.DatabaseBrowserController
import com.ecosnap.admin.DatabaseBrowserService
import com.ecosnap.admin.DbTableDto
import com.ecosnap.auth.AuthController
import com.ecosnap.auth.AuthService
import com.ecosnap.catalog.CategoryController
import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.catalog.ItemLookupController
import com.ecosnap.config.SecurityConfig
import com.ecosnap.feedback.AdminFeedbackController
import com.ecosnap.feedback.CategoryLabelRef
import com.ecosnap.feedback.CreateFeedbackRequest
import com.ecosnap.feedback.DatasetExportService
import com.ecosnap.feedback.FeedbackController
import com.ecosnap.feedback.FeedbackService
import com.ecosnap.feedback.ScanFeedbackDto
import com.ecosnap.health.HealthController
import com.ecosnap.map.AdminCollectionPointController
import com.ecosnap.map.CollectionPointController
import com.ecosnap.map.CollectionPointDto
import com.ecosnap.map.CollectionPointService
import com.ecosnap.map.CollectionPointsResponse
import com.ecosnap.model.AdminModelController
import com.ecosnap.model.ModelController
import com.ecosnap.model.ModelService
import com.ecosnap.model.ModelVersionDto
import com.ecosnap.partner.PartnerController
import com.ecosnap.partner.PartnerService
import com.ecosnap.partner.PartnerStaffDto
import com.ecosnap.partner.ReceiptDto
import com.ecosnap.partner.VerifyRedemptionResponse
import com.ecosnap.reward.RewardController
import com.ecosnap.reward.RewardService
import com.ecosnap.scan.CreateScanResponse
import com.ecosnap.scan.ScanCategoryRef
import com.ecosnap.scan.ScanController
import com.ecosnap.scan.ScanItemDto
import com.ecosnap.scan.ScanService
import com.ecosnap.security.AuthenticatedUser
import com.ecosnap.security.JwtAuthFilter
import com.ecosnap.security.JwtService
import org.junit.jupiter.api.Test
import org.mockito.BDDMockito.given
import org.springframework.beans.factory.annotation.Autowired
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest
import org.springframework.context.annotation.Import
import org.springframework.http.MediaType
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.mock.web.MockMultipartFile
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication
import org.springframework.test.context.bean.override.mockito.MockitoBean
import org.springframework.test.web.servlet.MockMvc
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath
import org.springframework.test.web.servlet.result.MockMvcResultMatchers.status
import java.time.LocalDateTime

@WebMvcTest(
    controllers = [
        HealthController::class,
        AuthController::class,
        CategoryController::class,
        ItemLookupController::class,
        ScanController::class,
        RewardController::class,
        PartnerController::class,
        FeedbackController::class,
        AdminFeedbackController::class,
        ModelController::class,
        AdminModelController::class,
        CollectionPointController::class,
        AdminCollectionPointController::class,
        AdminManagementController::class,
        DatabaseBrowserController::class,
    ]
)
@Import(SecurityConfig::class, JwtAuthFilter::class)
class ApiSecurityAndControllerTest {

    @Autowired
    private lateinit var mockMvc: MockMvc

    @MockitoBean
    private lateinit var jwtService: JwtService

    @MockitoBean
    private lateinit var jdbcClient: JdbcClient

    @MockitoBean
    private lateinit var authService: AuthService

    @MockitoBean
    private lateinit var categoryRepository: CategoryRepository

    @MockitoBean
    private lateinit var scanService: ScanService

    @MockitoBean
    private lateinit var rewardService: RewardService

    @MockitoBean
    private lateinit var partnerService: PartnerService

    @MockitoBean
    private lateinit var feedbackService: FeedbackService

    @MockitoBean
    private lateinit var datasetExportService: DatasetExportService

    @MockitoBean
    private lateinit var modelService: ModelService

    @MockitoBean
    private lateinit var collectionPointService: CollectionPointService

    @MockitoBean
    private lateinit var adminManagementService: AdminManagementService

    @MockitoBean
    private lateinit var databaseBrowserService: DatabaseBrowserService

    private fun authAs(
        role: String,
        partnerId: Long? = null,
        staffRole: String? = null,
    ): UsernamePasswordAuthenticationToken {
        val principal = AuthenticatedUser(
            id = 10L,
            username = "minh123",
            role = role,
            partnerId = partnerId,
            staffRole = staffRole,
            displayName = "Minh",
        )
        return UsernamePasswordAuthenticationToken(principal, "mock-token", principal.authorities())
    }

    @Test
    fun `health endpoint is public`() {
        mockMvc.perform(get("/api/v1/health"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.status").value("ok"))
    }

    @Test
    fun `protected endpoint without token returns 401 JSON error envelope`() {
        mockMvc.perform(get("/api/v1/scans/feedbacks/me"))
            .andExpect(status().isUnauthorized)
            .andExpect(jsonPath("$.error.code").value("UNAUTHORIZED"))
    }

    @Test
    fun `admin endpoint forbids non-admin user with 403 JSON error envelope`() {
        mockMvc.perform(
            get("/api/v1/admin/feedbacks")
                .with(authentication(authAs("user")))
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
    }

    @Test
    fun `database browser is admin only`() {
        given(databaseBrowserService.listTables()).willReturn(listOf(DbTableDto("users", 3L)))

        mockMvc.perform(get("/api/v1/admin/database/tables"))
            .andExpect(status().isUnauthorized)
        for (role in listOf("user", "partner")) {
            mockMvc.perform(get("/api/v1/admin/database/tables").with(authentication(authAs(role))))
                .andExpect(status().isForbidden)
        }
        mockMvc.perform(get("/api/v1/admin/database/tables").with(authentication(authAs("admin"))))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].row_count").value(3))
    }

    @Test
    fun `partner verify endpoint allows partner role and rejects customer or admin`() {
        mockMvc.perform(
            post("/api/v1/partner/redemptions/verify")
                .with(authentication(authAs("user")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"qr_token":"ECO-123","barcode":"ECO-SD-Q1-0001"}""")
        ).andExpect(status().isForbidden)

        val receipt = ReceiptDto(
            id = 1L,
            receiptNo = "HD-20261203-000001",
            redemptionId = 2L,
            customerName = "Minh",
            partnerName = "Eco Garden Q1",
            partnerAddress = "123 Nguyễn Huệ",
            plantName = "Sen đá nâu mini",
            plantBarcode = "ECO-SD-Q1-0001",
            pointsSpent = 50,
            issuedAt = LocalDateTime.of(2026, 12, 3, 16, 30),
            issuedByName = "Minh",
        )
        val partnerAuth = authAs("partner", partnerId = 1L, staffRole = "staff")
        given(partnerService.resolvePartnerId(partnerAuth.principal as AuthenticatedUser, null)).willReturn(1L)
        given(
            partnerService.verifyAndIssueReceipt(
                partnerId = 1L,
                staffUserId = 10L,
                staffName = "Minh",
                qrToken = "ECO-123",
                barcode = "ECO-SD-Q1-0001",
            )
        ).willReturn(VerifyRedemptionResponse("OK", "redeemed", receipt))

        mockMvc.perform(
            post("/api/v1/partner/redemptions/verify")
                .with(authentication(partnerAuth))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"qr_token":"ECO-123","barcode":"ECO-SD-Q1-0001"}""")
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.redemption_status").value("redeemed"))
            .andExpect(jsonPath("$.receipt.receipt_no").value("HD-20261203-000001"))
    }

    @Test
    fun `submitFeedback serializes snake_case JSON and returns 201`() {
        val expected = ScanFeedbackDto(
            id = 1L,
            scanId = 5L,
            userId = 10L,
            imageUrl = "http://localhost:3000/uploads/scans/a.jpg",
            confidence = 0.62,
            modelVersion = "mobilenetv3_v1.0.0",
            predictedCategory = CategoryLabelRef("paper", "Giấy / Carton"),
            suggestedCategory = CategoryLabelRef("plastic", "Nhựa tái chế"),
            verifiedCategory = null,
            note = "Chai nhựa bị móp",
            reviewStatus = "pending",
            trainedModelVersion = null,
            reviewedAt = null,
            createdAt = LocalDateTime.of(2026, 12, 3, 16, 10),
        )
        given(
            feedbackService.submitFeedback(
                10L,
                5L,
                CreateFeedbackRequest("plastic", "Chai nhựa bị móp"),
            )
        ).willReturn(expected)

        mockMvc.perform(
            post("/api/v1/scans/5/feedback")
                .with(authentication(authAs("user")))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"suggested_category_code":"plastic","note":"Chai nhựa bị móp"}""")
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.scan_id").value(5))
            .andExpect(jsonPath("$.model_version").value("mobilenetv3_v1.0.0"))
            .andExpect(jsonPath("$.review_status").value("pending"))
            .andExpect(jsonPath("$.predicted_category.code").value("paper"))
            .andExpect(jsonPath("$.suggested_category.code").value("plastic"))
    }

    @Test
    fun `create scan multipart endpoint parses model_version and serializes snake_case`() {
        val image = MockMultipartFile("image", "bottle.jpg", "image/jpeg", byteArrayOf(1, 2, 3))
        val expected = CreateScanResponse(
            scan = ScanItemDto(
                id = 99L,
                category = ScanCategoryRef("plastic", "Nhựa tái chế"),
                confidence = 0.92,
                modelVersion = "mobilenetv3_v1.0.0",
                imageUrl = "http://localhost:3000/uploads/scans/a.jpg",
                pointsEarned = 10,
                createdAt = LocalDateTime.of(2026, 12, 3, 16, 15),
            ),
            totalPoints = 10,
            lifetimePoints = 60,
            dailyLimitReached = false,
        )
        given(
            scanService.createScan(
                userId = 10L,
                categoryCode = "plastic",
                confidence = 0.92,
                modelVersion = "mobilenetv3_v1.0.0",
                imageFile = image,
                confirmed = true,
            )
        ).willReturn(expected)

        mockMvc.perform(
            multipart("/api/v1/scans")
                .file(image)
                .param("category_code", "plastic")
                .param("confidence", "0.92")
                .param("model_version", "mobilenetv3_v1.0.0")
                .with(authentication(authAs("user")))
        )
            .andExpect(status().isCreated)
            .andExpect(jsonPath("$.total_points").value(10))
            .andExpect(jsonPath("$.lifetime_points").value(60))
            .andExpect(jsonPath("$.daily_limit_reached").value(false))
            .andExpect(jsonPath("$.scan.model_version").value("mobilenetv3_v1.0.0"))
            .andExpect(jsonPath("$.scan.points_earned").value(10))
    }

    @Test
    fun `latest model endpoint is public`() {
        given(modelService.getLatestActive()).willReturn(
            ModelVersionDto(
                id = 1L,
                version = "mobilenetv3_v1.0.0",
                architecture = "MobileNetV3",
                runtime = "MediaPipe",
                downloadUrl = null,
                sha256 = null,
                notes = "Initial model",
                isActive = true,
                createdAt = LocalDateTime.of(2026, 12, 3, 16, 0),
            )
        )

        mockMvc.perform(get("/api/v1/models/latest"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.version").value("mobilenetv3_v1.0.0"))
            .andExpect(jsonPath("$.is_active").value(true))
    }

    @Test
    fun `station management endpoints forbid regular staff and allow manager`() {
        mockMvc.perform(
            get("/api/v1/partner/staff")
                .with(authentication(authAs("partner", partnerId = 1L, staffRole = "staff")))
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))

        val managerAuth = authAs("partner", partnerId = 1L, staffRole = "manager")
        val managerPrincipal = managerAuth.principal as AuthenticatedUser
        given(partnerService.resolveManagerPartnerId(managerPrincipal, null)).willReturn(1L)
        given(partnerService.listStaff(1L)).willReturn(
            listOf(
                PartnerStaffDto(
                    userId = 20L,
                    username = "staff_q1",
                    email = "staff.q1@ecosnap.vn",
                    fullName = "Nhân viên Eco Garden Q1",
                    staffCode = "NV-Q1-02",
                    staffRole = "staff",
                    isActive = true,
                    createdAt = LocalDateTime.of(2026, 12, 3, 17, 0),
                )
            )
        )

        mockMvc.perform(
            get("/api/v1/partner/staff")
                .with(authentication(managerAuth))
        )
            .andExpect(status().isOk)
            .andExpect(jsonPath("$[0].staff_role").value("staff"))
            .andExpect(jsonPath("$[0].staff_code").value("NV-Q1-02"))
    }

    @Test
    fun `collection-points GET is public while POST requires authentication`() {
        given(collectionPointService.listPoints(10.86, 106.73, null, null, null, false)).willReturn(
            CollectionPointsResponse(
                collectionPoints = listOf(
                    CollectionPointDto(
                        id = 1L,
                        name = "Trạm Xanh Tam Bình",
                        address = "638 Tô Ngọc Vân",
                        latitude = 10.8698,
                        longitude = 106.7429,
                        opensAt = null,
                        closesAt = null,
                        openDays = null,
                        openHours = "T2-CN 07:00 - 20:00",
                        isOpenNow = true,
                        description = null,
                        phone = null,
                        imageUrl = null,
                        distanceKm = 1.5,
                        categories = emptyList(),
                    )
                )
            )
        )

        mockMvc.perform(get("/api/v1/collection-points").param("lat", "10.86").param("lng", "106.73"))
            .andExpect(status().isOk)
            .andExpect(jsonPath("$.collection_points[0].name").value("Trạm Xanh Tam Bình"))
            .andExpect(jsonPath("$.collection_points[0].distance_km").value(1.5))

        mockMvc.perform(
            post("/api/v1/collection-points")
                .contentType(MediaType.APPLICATION_JSON)
                .content("""{"name":"Điểm mới","latitude":10.85,"longitude":106.75}""")
        )
            .andExpect(status().isUnauthorized)
    }

    @Test
    fun `unsupported HTTP method returns 405 instead of 500`() {
        mockMvc.perform(
            post("/api/v1/health")
                .with(authentication(authAs("user")))
        )
            .andExpect(status().isMethodNotAllowed)
            .andExpect(jsonPath("$.error.code").value("METHOD_NOT_ALLOWED"))
    }

    @Test
    fun `scans endpoint forbids partner account with 403`() {
        mockMvc.perform(
            get("/api/v1/scans")
                .with(authentication(authAs("partner", partnerId = 1L, staffRole = "staff")))
        )
            .andExpect(status().isForbidden)
            .andExpect(jsonPath("$.error.code").value("FORBIDDEN"))
    }
}
