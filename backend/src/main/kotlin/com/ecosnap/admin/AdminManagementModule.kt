package com.ecosnap.admin

import com.ecosnap.auth.AuthRepository
import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.mail.RedemptionEmailService
import com.ecosnap.portal.PlantProposalCode
import com.ecosnap.reward.ReservationRebalanceService
import com.ecosnap.security.AuthenticatedUser
import jakarta.validation.Valid
import jakarta.validation.constraints.Email
import jakarta.validation.constraints.Min
import jakarta.validation.constraints.NotBlank
import jakarta.validation.constraints.NotNull
import jakarta.validation.constraints.Pattern
import jakarta.validation.constraints.Size
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.security.crypto.password.PasswordEncoder
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PatchMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import tools.jackson.databind.json.JsonMapper
import java.sql.Time
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeParseException

data class AdminUserItemDto(
    val id: Long,
    val username: String,
    val email: String,
    val fullName: String?,
    val role: String,
    val isActive: Boolean,
    val totalPoints: Int?,
    val lifetimePoints: Int?,
    val partnerId: Long?,
    val partnerName: String?,
    val staffRole: String?,
    val createdAt: LocalDateTime,
)

data class UpdateUserActiveRequest(
    @field:NotNull(message = "Thiếu trạng thái is_active")
    val isActive: Boolean? = null,
)

data class AdminPartnerItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val address: String,
    val phone: String?,
    val latitude: Double,
    val longitude: Double,
    val opensAt: LocalTime?,
    val closesAt: LocalTime?,
    val openDays: String?,
    val isActive: Boolean,
    val staffCount: Long,
    val availablePlants: Long,
)

data class CreatePartnerRequest(
    @field:NotBlank(message = "Mã trạm đối tác không được để trống")
    @field:Pattern(regexp = "^[A-Za-z0-9_]{3,30}$", message = "Mã đối tác gồm 3–30 ký tự chữ, số hoặc _")
    val code: String,

    @field:NotBlank(message = "Tên đối tác không được để trống")
    @field:Size(max = 150, message = "Tên đối tác tối đa 150 ký tự")
    val name: String,

    @field:NotBlank(message = "Địa chỉ không được để trống")
    @field:Size(max = 255, message = "Địa chỉ tối đa 255 ký tự")
    val address: String,

    @field:Size(max = 20, message = "Số điện thoại tối đa 20 ký tự")
    val phone: String? = null,

    @field:NotNull(message = "Thiếu vĩ độ latitude")
    val latitude: Double? = null,

    @field:NotNull(message = "Thiếu kinh độ longitude")
    val longitude: Double? = null,

    val opensAt: String? = "08:00",
    val closesAt: String? = "20:00",
    val openDays: String? = "1,2,3,4,5,6,7",

    val managerUsername: String? = null,
    @field:Email(message = "Email quản lý không hợp lệ")
    val managerEmail: String? = null,
    val managerPassword: String? = null,
    val managerFullName: String? = null,
)

data class UpdatePartnerStatusRequest(
    @field:NotNull(message = "Thiếu trạng thái is_active")
    val isActive: Boolean? = null,
)

data class AdminPlantItemDto(
    val id: Long,
    val code: String,
    val name: String,
    val description: String?,
    val careGuide: String?,
    val imageUrl: String?,
    val pointsRequired: Int,
    val isActive: Boolean,
    val totalAvailableStock: Long,
    /** Số khách khác nhau đã nhận loại cây này (đơn đã hoàn tất) */
    val redeemerCount: Long = 0,
    val redeemedCount: Long = 0,
    /** approved | pending (Quản lý tiệm đề xuất, chờ Admin duyệt) */
    val approvalStatus: String = "approved",
    /** Tên tiệm đã đề xuất (chỉ có khi đang chờ duyệt) */
    val proposedByPartnerName: String? = null,
)

data class PartnerPlantStockDto(
    val plantId: Long,
    val plantName: String,
    val available: Long,
    val redeemed: Long,
    val damaged: Long,
)

data class CreatePlantRequest(
    @field:NotBlank(message = "Mã loại cây không được để trống")
    @field:Pattern(regexp = "^[a-zA-Z0-9_]{2,50}$", message = "Mã cây gồm 2–50 ký tự chữ, số hoặc _")
    val code: String,

    @field:NotBlank(message = "Tên cây không được để trống")
    @field:Size(max = 100, message = "Tên cây tối đa 100 ký tự")
    val name: String,

    val description: String? = null,
    val careGuide: String? = null,

    @field:NotNull(message = "Thiếu số điểm yêu cầu")
    @field:Min(value = 1, message = "points_required phải lớn hơn 0")
    val pointsRequired: Int? = null,
)

data class UpdatePlantRequest(
    val name: String? = null,
    val description: String? = null,
    val careGuide: String? = null,
    val pointsRequired: Int? = null,
    val isActive: Boolean? = null,
)

@Repository
class AdminManagementRepository(
    private val jdbcClient: JdbcClient,
) {
    fun isAdminPresent(userId: Long): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM admins WHERE user_id = :userId")
            .param("userId", userId)
            .query(Long::class.java)
            .single() > 0

    fun countUsers(role: String?, q: String?, isActive: Boolean?): Long {
        val where = buildUserFilter(role, q, isActive)
        var spec = jdbcClient.sql("SELECT COUNT(*) FROM users u WHERE u.deleted_at IS NULL$where")
        if (role != null) spec = spec.param("role", role)
        if (q != null) spec = spec.param("q", "%$q%").param("qRaw", q)
        if (isActive != null) spec = spec.param("isActive", isActive)
        return spec.query(Long::class.java).single()
    }

    fun listUsers(
        role: String?,
        q: String?,
        isActive: Boolean?,
        sortByPoints: Boolean,
        ascending: Boolean,
        limit: Int,
        offset: Int,
    ): List<AdminUserItemDto> {
        val where = buildUserFilter(role, q, isActive)
        val direction = if (ascending) "ASC" else "DESC"
        // Tài khoản không có điểm (quản trị viên, nhân viên cửa hàng) luôn xếp cuối
        val orderBy = if (sortByPoints) {
            "c.total_points $direction NULLS LAST, u.created_at DESC, u.id DESC"
        } else {
            "u.created_at $direction, u.id $direction"
        }
        var spec = jdbcClient.sql(
            """
            SELECT u.id, u.username, u.email, u.full_name, u.role, u.is_active, u.created_at,
                   c.total_points, c.lifetime_points,
                   ps.partner_id, p.name AS partner_name, ps.staff_role
            FROM users u
            LEFT JOIN customers c       ON c.user_id = u.id
            LEFT JOIN partner_staffs ps ON ps.user_id = u.id
            LEFT JOIN partners p        ON p.id = ps.partner_id
            WHERE u.deleted_at IS NULL$where
            ORDER BY $orderBy
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("limit", limit)
            .param("offset", offset)
        if (role != null) spec = spec.param("role", role)
        if (q != null) spec = spec.param("q", "%$q%").param("qRaw", q)
        if (isActive != null) spec = spec.param("isActive", isActive)

        return spec.query { rs, _ ->
            AdminUserItemDto(
                id = rs.getLong("id"),
                username = rs.getString("username"),
                email = rs.getString("email"),
                fullName = rs.getString("full_name"),
                role = rs.getString("role"),
                isActive = rs.getBoolean("is_active"),
                totalPoints = rs.getObject("total_points")?.let { (it as Number).toInt() },
                lifetimePoints = rs.getObject("lifetime_points")?.let { (it as Number).toInt() },
                partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                partnerName = rs.getString("partner_name"),
                staffRole = rs.getString("staff_role"),
                createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
            )
        }.list()
    }

    fun findUserById(userId: Long): AdminUserItemDto? =
        jdbcClient.sql(
            """
            SELECT u.id, u.username, u.email, u.full_name, u.role, u.is_active, u.created_at,
                   c.total_points, c.lifetime_points,
                   ps.partner_id, p.name AS partner_name, ps.staff_role
            FROM users u
            LEFT JOIN customers c       ON c.user_id = u.id
            LEFT JOIN partner_staffs ps ON ps.user_id = u.id
            LEFT JOIN partners p        ON p.id = ps.partner_id
            WHERE u.id = :id AND u.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("id", userId)
            .query { rs, _ ->
                AdminUserItemDto(
                    id = rs.getLong("id"),
                    username = rs.getString("username"),
                    email = rs.getString("email"),
                    fullName = rs.getString("full_name"),
                    role = rs.getString("role"),
                    isActive = rs.getBoolean("is_active"),
                    totalPoints = rs.getObject("total_points")?.let { (it as Number).toInt() },
                    lifetimePoints = rs.getObject("lifetime_points")?.let { (it as Number).toInt() },
                    partnerId = rs.getObject("partner_id")?.let { (it as Number).toLong() },
                    partnerName = rs.getString("partner_name"),
                    staffRole = rs.getString("staff_role"),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                )
            }
            .optional()
            .orElse(null)

    fun updateUserActive(userId: Long, isActive: Boolean): Int =
        jdbcClient.sql("UPDATE users SET is_active = :isActive WHERE id = :id AND deleted_at IS NULL")
            .param("isActive", isActive)
            .param("id", userId)
            .update()

    fun listPartners(): List<AdminPartnerItemDto> =
        jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.address, p.phone, p.latitude, p.longitude,
                   p.opens_at, p.closes_at, p.open_days, p.is_active,
                   COALESCE(st.staff_cnt, 0) AS staff_count,
                   COALESCE(inv.avail_cnt, 0) AS available_plants
            FROM partners p
            LEFT JOIN (
              SELECT ps.partner_id, COUNT(*) AS staff_cnt
              FROM partner_staffs ps
              JOIN users u ON u.id = ps.user_id
              WHERE u.deleted_at IS NULL
              GROUP BY ps.partner_id
            ) st ON st.partner_id = p.id
            LEFT JOIN (
              SELECT partner_id, COUNT(*) AS avail_cnt
              FROM plant_items
              WHERE status = 'available'
              GROUP BY partner_id
            ) inv ON inv.partner_id = p.id
            ORDER BY p.id ASC
            """.trimIndent()
        )
            .query { rs, _ ->
                AdminPartnerItemDto(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    address = rs.getString("address"),
                    phone = rs.getString("phone"),
                    latitude = rs.getDouble("latitude"),
                    longitude = rs.getDouble("longitude"),
                    opensAt = rs.getTime("opens_at")?.toLocalTime(),
                    closesAt = rs.getTime("closes_at")?.toLocalTime(),
                    openDays = rs.getString("open_days"),
                    isActive = rs.getBoolean("is_active"),
                    staffCount = rs.getLong("staff_count"),
                    availablePlants = rs.getLong("available_plants"),
                )
            }
            .list()

    fun findPartnerById(id: Long): AdminPartnerItemDto? =
        listPartners().firstOrNull { it.id == id }

    fun insertPartner(
        code: String,
        name: String,
        address: String,
        phone: String?,
        latitude: Double,
        longitude: Double,
        opensAt: LocalTime?,
        closesAt: LocalTime?,
        openDays: String?,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO partners (code, name, address, phone, latitude, longitude, opens_at, closes_at, open_days, is_active)
            VALUES (:code, :name, :address, :phone, :latitude, :longitude,
                    :opensAt, :closesAt, :openDays, TRUE)
            RETURNING id
            """.trimIndent()
        )
            .param("code", code)
            .param("name", name)
            .param("address", address)
            .param("phone", phone)
            .param("latitude", latitude)
            .param("longitude", longitude)
            .param("opensAt", opensAt?.let(Time::valueOf))
            .param("closesAt", closesAt?.let(Time::valueOf))
            .param("openDays", openDays)
            .query(Long::class.java)
            .single()

    fun insertPartnerManager(userId: Long, partnerId: Long) {
        jdbcClient.sql(
            """
            INSERT INTO partner_staffs (user_id, partner_id, staff_code, staff_role)
            VALUES (:userId, :partnerId, 'MGR-01', 'manager')
            """.trimIndent()
        )
            .param("userId", userId)
            .param("partnerId", partnerId)
            .update()
    }

    fun updatePartnerActive(partnerId: Long, isActive: Boolean): Int =
        jdbcClient.sql("UPDATE partners SET is_active = :isActive WHERE id = :id")
            .param("isActive", isActive)
            .param("id", partnerId)
            .update()

    fun listPlants(): List<AdminPlantItemDto> =
        jdbcClient.sql(
            """
            SELECT p.id, p.code, p.name, p.description, p.care_guide, p.image_url, p.points_required, p.is_active,
                   COALESCE(SUM(CASE WHEN pi.status = 'available' THEN 1 ELSE 0 END), 0) AS avail_stock,
                   (SELECT COUNT(DISTINCT r.user_id) FROM redemptions r
                     WHERE r.plant_id = p.id AND r.status = 'redeemed') AS redeemer_count,
                   (SELECT COUNT(*) FROM redemptions r
                     WHERE r.plant_id = p.id AND r.status = 'redeemed') AS redeemed_count
            FROM plants p
            LEFT JOIN plant_items pi ON pi.plant_id = p.id
            GROUP BY p.id
            -- Đề xuất chờ duyệt lên đầu để Admin xử lý
            ORDER BY (p.code LIKE :proposalLike) DESC, p.points_required ASC, p.id ASC
            """.trimIndent()
        )
            .param("proposalLike", PlantProposalCode.LIKE_ANY)
            .query { rs, _ ->
                val code = rs.getString("code")
                AdminPlantItemDto(
                    id = rs.getLong("id"),
                    code = code,
                    name = rs.getString("name"),
                    description = rs.getString("description"),
                    careGuide = rs.getString("care_guide"),
                    imageUrl = rs.getString("image_url"),
                    pointsRequired = rs.getInt("points_required"),
                    isActive = rs.getBoolean("is_active"),
                    totalAvailableStock = rs.getLong("avail_stock"),
                    redeemerCount = rs.getLong("redeemer_count"),
                    redeemedCount = rs.getLong("redeemed_count"),
                    approvalStatus = if (PlantProposalCode.isProposal(code)) "pending" else "approved",
                )
            }
            .list()
            .let(::withProposerNames)

    private fun withProposerNames(plants: List<AdminPlantItemDto>): List<AdminPlantItemDto> {
        val ids = plants.mapNotNull { PlantProposalCode.partnerOf(it.code) }.distinct()
        if (ids.isEmpty()) return plants
        val names = jdbcClient.sql("SELECT id, name FROM partners WHERE id IN (:ids)")
            .param("ids", ids)
            .query { rs, _ -> rs.getLong("id") to rs.getString("name") }
            .list()
            .toMap()
        return plants.map { p ->
            PlantProposalCode.partnerOf(p.code)?.let { p.copy(proposedByPartnerName = names[it] ?: "Tiệm #$it") } ?: p
        }
    }

    fun listPartnerInventory(partnerId: Long): List<PartnerPlantStockDto> =
        jdbcClient.sql(
            """
            SELECT p.id, p.name,
                   COALESCE(SUM(CASE WHEN pi.status = 'available' THEN 1 ELSE 0 END), 0) AS available,
                   COALESCE(SUM(CASE WHEN pi.status = 'redeemed'  THEN 1 ELSE 0 END), 0) AS redeemed,
                   COALESCE(SUM(CASE WHEN pi.status = 'damaged'   THEN 1 ELSE 0 END), 0) AS damaged
            FROM plants p
            LEFT JOIN plant_items pi ON pi.plant_id = p.id AND pi.partner_id = :partnerId
            WHERE p.code NOT LIKE :proposalLike
            GROUP BY p.id
            ORDER BY p.points_required ASC, p.id ASC
            """.trimIndent()
        )
            .param("partnerId", partnerId)
            .param("proposalLike", PlantProposalCode.LIKE_ANY)
            .query { rs, _ ->
                PartnerPlantStockDto(
                    plantId = rs.getLong("id"),
                    plantName = rs.getString("name"),
                    available = rs.getLong("available"),
                    redeemed = rs.getLong("redeemed"),
                    damaged = rs.getLong("damaged"),
                )
            }
            .list()

    fun findPlantById(id: Long): AdminPlantItemDto? =
        listPlants().firstOrNull { it.id == id }

    fun insertPlant(
        code: String,
        name: String,
        description: String?,
        careGuide: String?,
        pointsRequired: Int,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO plants (code, name, description, care_guide, points_required, is_active)
            VALUES (:code, :name, :description, :careGuide, :pointsRequired, TRUE)
            RETURNING id
            """.trimIndent()
        )
            .param("code", code)
            .param("name", name)
            .param("description", description)
            .param("careGuide", careGuide)
            .param("pointsRequired", pointsRequired)
            .query(Long::class.java)
            .single()

    fun updatePlant(
        id: Long,
        name: String,
        description: String?,
        careGuide: String?,
        pointsRequired: Int,
        isActive: Boolean,
    ): Int =
        jdbcClient.sql(
            """
            UPDATE plants
            SET name = :name,
                description = :description,
                care_guide = :careGuide,
                points_required = :pointsRequired,
                is_active = :isActive
            WHERE id = :id
            """.trimIndent()
        )
            .param("name", name)
            .param("description", description)
            .param("careGuide", careGuide)
            .param("pointsRequired", pointsRequired)
            .param("isActive", isActive)
            .param("id", id)
            .update()

    fun insertAuditLog(adminId: Long, action: String, targetTable: String, targetId: Long, detailJson: String) {
        jdbcClient.sql(
            """
            INSERT INTO audit_logs (admin_id, action, target_table, target_id, detail)
            VALUES (:adminId, :action, :targetTable, :targetId, CAST(:detail AS jsonb))
            """.trimIndent()
        )
            .param("adminId", adminId)
            .param("action", action)
            .param("targetTable", targetTable)
            .param("targetId", targetId)
            .param("detail", detailJson)
            .update()
    }

    private fun buildUserFilter(role: String?, q: String?, isActive: Boolean?): String = buildString {
        if (role != null) append(" AND u.role = :role")
        if (isActive != null) append(" AND u.is_active = :isActive")
        if (q != null) {
            append(
                " AND (u.username ILIKE :q OR u.email ILIKE :q" +
                    " OR immutable_unaccent_lower(u.full_name) LIKE '%' || immutable_unaccent_lower(:qRaw) || '%')"
            )
        }
    }
}

@Service
class AdminManagementService(
    private val repository: AdminManagementRepository,
    private val authRepository: AuthRepository,
    private val passwordEncoder: PasswordEncoder,
    private val jsonMapper: JsonMapper,
    private val emailService: RedemptionEmailService,
    private val reservationRebalanceService: ReservationRebalanceService,
) {
    private fun requireAdminProfile(adminId: Long) {
        if (!repository.isAdminPresent(adminId)) {
            throw ApiException(HttpStatus.FORBIDDEN, "ADMIN_PROFILE_REQUIRED", "Tài khoản chưa có hồ sơ quản trị")
        }
    }

    @Transactional(readOnly = true)
    fun listUsers(
        role: String?,
        q: String?,
        page: Int,
        limit: Int,
        isActive: Boolean? = null,
        sort: String = "created_at",
        order: String = "desc",
    ): PageResponse<AdminUserItemDto> {
        val cleanRole = role?.trim()?.takeIf { it.isNotEmpty() && it != "all" }
        if (cleanRole != null && cleanRole !in setOf("user", "partner", "admin")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ROLE", "role chỉ chấp nhận user, partner hoặc admin")
        }
        if (sort !in setOf("created_at", "points") || order !in setOf("asc", "desc")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_SORT", "sort chỉ chấp nhận created_at hoặc points, order chỉ chấp nhận asc hoặc desc")
        }
        val cleanQ = q?.trim()?.takeIf { it.isNotEmpty() }
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit

        val total = repository.countUsers(cleanRole, cleanQ, isActive)
        val rows = repository.listUsers(cleanRole, cleanQ, isActive, sort == "points", order == "asc", safeLimit, offset)
        return PageResponse(safePage, safeLimit, total, rows)
    }

    @Transactional
    fun updateUserStatus(adminId: Long, targetUserId: Long, isActive: Boolean): AdminUserItemDto {
        requireAdminProfile(adminId)
        if (adminId == targetUserId) {
            throw ApiException(HttpStatus.BAD_REQUEST, "CANNOT_MODIFY_SELF", "Không thể tự khóa tài khoản của chính mình")
        }
        val existing = repository.findUserById(targetUserId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "USER_NOT_FOUND", "Không tìm thấy người dùng")

        repository.updateUserActive(targetUserId, isActive)
        if (!isActive) {
            authRepository.revokeAllUserSessions(targetUserId)
        }
        repository.insertAuditLog(
            adminId = adminId,
            action = if (isActive) "ACTIVATE_USER" else "DEACTIVATE_USER",
            targetTable = "users",
            targetId = targetUserId,
            detailJson = jsonMapper.writeValueAsString(mapOf("username" to existing.username, "is_active" to isActive)),
        )
        return repository.findUserById(targetUserId)!!
    }

    @Transactional(readOnly = true)
    fun listPartners(): List<AdminPartnerItemDto> = repository.listPartners()

    @Transactional
    fun createPartner(adminId: Long, req: CreatePartnerRequest): AdminPartnerItemDto {
        requireAdminProfile(adminId)
        val lat = req.latitude ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Thiếu latitude")
        val lng = req.longitude ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Thiếu longitude")
        if (!lat.isFinite() || !lng.isFinite() || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDS", "Tọa độ lat/lng không hợp lệ")
        }

        val opensAt = req.opensAt?.trim()?.takeIf { it.isNotEmpty() }?.let { parseTime(it, "opens_at") }
        val closesAt = req.closesAt?.trim()?.takeIf { it.isNotEmpty() }?.let { parseTime(it, "closes_at") }
        val openDays = req.openDays?.trim()?.takeIf { it.isNotEmpty() }

        val partnerId = try {
            repository.insertPartner(
                code = req.code.trim().uppercase(),
                name = req.name.trim(),
                address = req.address.trim(),
                phone = req.phone?.trim()?.takeIf { it.isNotEmpty() },
                latitude = lat,
                longitude = lng,
                opensAt = opensAt,
                closesAt = closesAt,
                openDays = openDays,
            )
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "PARTNER_CODE_EXISTS", "Mã trạm đối tác đã tồn tại")
        }

        val mgrUser = req.managerUsername?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        if (mgrUser != null) {
            val mgrEmail = req.managerEmail?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
                ?: throw ApiException(HttpStatus.BAD_REQUEST, "MANAGER_EMAIL_REQUIRED", "Cần nhập email cho quản lý trạm")
            val mgrPass = req.managerPassword?.takeIf { it.length in 6..100 }
                ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PASSWORD", "Mật khẩu quản lý phải từ 6–100 ký tự")

            if (authRepository.existsByUsernameOrEmail(mgrUser, mgrEmail)) {
                throw ApiException(HttpStatus.CONFLICT, "USER_EXISTS", "Tài khoản quản lý trạm đã tồn tại")
            }
            val hash = passwordEncoder.encode(mgrPass)
                ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "HASH_ERROR", "Không thể mã hóa mật khẩu")
            val userId = authRepository.insertUser(
                username = mgrUser,
                email = mgrEmail,
                passwordHash = hash,
                fullName = req.managerFullName?.trim()?.takeIf { it.isNotEmpty() },
                role = "partner",
            )
            repository.insertPartnerManager(userId, partnerId)
            emailService.sendIssuedAccountEmail(
                email = mgrEmail,
                fullName = req.managerFullName,
                roleLabel = "Quản lý trạm đối tác (Partner Manager)",
                username = mgrUser,
                rawPassword = mgrPass,
                stationName = req.name.trim(),
            )
        }

        repository.insertAuditLog(
            adminId = adminId,
            action = "CREATE_PARTNER",
            targetTable = "partners",
            targetId = partnerId,
            detailJson = jsonMapper.writeValueAsString(mapOf("code" to req.code.trim().uppercase(), "name" to req.name.trim())),
        )
        return repository.findPartnerById(partnerId)!!
    }

    @Transactional
    fun updatePartnerStatus(adminId: Long, partnerId: Long, isActive: Boolean): AdminPartnerItemDto {
        requireAdminProfile(adminId)
        repository.findPartnerById(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Không tìm thấy đối tác")
        repository.updatePartnerActive(partnerId, isActive)
        if (!isActive) {
            // Phiếu đang gắn trạm này không được kẹt lại tới khi hết hạn và mất điểm
            reservationRebalanceService.rebalanceAfterCommit()
        }
        repository.insertAuditLog(
            adminId = adminId,
            action = if (isActive) "ACTIVATE_PARTNER" else "DEACTIVATE_PARTNER",
            targetTable = "partners",
            targetId = partnerId,
            detailJson = jsonMapper.writeValueAsString(mapOf("is_active" to isActive)),
        )
        return repository.findPartnerById(partnerId)!!
    }

    @Transactional(readOnly = true)
    fun listPlants(): List<AdminPlantItemDto> = repository.listPlants()

    @Transactional(readOnly = true)
    fun partnerInventory(partnerId: Long): List<PartnerPlantStockDto> {
        repository.findPartnerById(partnerId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PARTNER_NOT_FOUND", "Không tìm thấy cửa hàng")
        return repository.listPartnerInventory(partnerId)
    }

    @Transactional
    fun createPlant(adminId: Long, req: CreatePlantRequest): AdminPlantItemDto {
        requireAdminProfile(adminId)
        if (PlantProposalCode.isProposal(req.code.trim().lowercase())) {
            throw ApiException(HttpStatus.BAD_REQUEST, "RESERVED_PLANT_CODE", "Mã cây không được bắt đầu bằng \"${PlantProposalCode.PREFIX}\"")
        }
        val plantId = try {
            repository.insertPlant(
                code = req.code.trim().lowercase(),
                name = req.name.trim(),
                description = req.description?.trim()?.takeIf { it.isNotEmpty() },
                careGuide = req.careGuide?.trim()?.takeIf { it.isNotEmpty() },
                pointsRequired = req.pointsRequired!!,
            )
        } catch (_: DuplicateKeyException) {
            throw ApiException(HttpStatus.CONFLICT, "PLANT_CODE_EXISTS", "Mã loại cây đã tồn tại")
        }
        repository.insertAuditLog(
            adminId = adminId,
            action = "CREATE_PLANT",
            targetTable = "plants",
            targetId = plantId,
            detailJson = jsonMapper.writeValueAsString(mapOf("code" to req.code.trim().lowercase(), "points" to req.pointsRequired)),
        )
        return repository.findPlantById(plantId)!!
    }

    @Transactional
    fun updatePlant(adminId: Long, plantId: Long, req: UpdatePlantRequest): AdminPlantItemDto {
        requireAdminProfile(adminId)
        val current = repository.findPlantById(plantId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "PLANT_NOT_FOUND", "Không tìm thấy loại cây")

        if (req.isActive == true && current.approvalStatus != "approved") {
            throw ApiException(
                HttpStatus.CONFLICT,
                "PLANT_NOT_APPROVED",
                "Cây đang chờ duyệt: dùng chức năng Duyệt thay vì bật hiển thị trực tiếp",
            )
        }
        val points = req.pointsRequired ?: current.pointsRequired
        if (points <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_POINTS", "points_required phải lớn hơn 0")
        }
        repository.updatePlant(
            id = plantId,
            name = req.name?.trim()?.takeIf { it.isNotEmpty() } ?: current.name,
            description = if (req.description != null) req.description.trim().takeIf { it.isNotEmpty() } else current.description,
            careGuide = if (req.careGuide != null) req.careGuide.trim().takeIf { it.isNotEmpty() } else current.careGuide,
            pointsRequired = points,
            isActive = req.isActive ?: current.isActive,
        )
        return repository.findPlantById(plantId)!!
    }

    private fun parseTime(raw: String, field: String): LocalTime =
        try {
            LocalTime.parse(raw)
        } catch (_: DateTimeParseException) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_TIME", "$field phải đúng định dạng HH:mm")
        }
}

@RestController
@RequestMapping("/api/v1/admin")
class AdminManagementController(
    private val service: AdminManagementService,
) {
    @GetMapping("/users")
    fun listUsers(
        @RequestParam(required = false) role: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "30") limit: Int,
        @RequestParam(name = "is_active", required = false) isActive: Boolean?,
        @RequestParam(defaultValue = "created_at") sort: String,
        @RequestParam(defaultValue = "desc") order: String,
    ): PageResponse<AdminUserItemDto> = service.listUsers(role, q, page, limit, isActive, sort, order)

    @PatchMapping("/users/{id}/status")
    fun updateUserStatus(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdateUserActiveRequest,
    ): AdminUserItemDto = service.updateUserStatus(admin.id, id, request.isActive!!)

    @GetMapping("/partners")
    fun listPartners(): List<AdminPartnerItemDto> = service.listPartners()

    @PostMapping("/partners")
    fun createPartner(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @Valid @RequestBody request: CreatePartnerRequest,
    ): ResponseEntity<AdminPartnerItemDto> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.createPartner(admin.id, request))

    @PatchMapping("/partners/{id}/status")
    fun updatePartnerStatus(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @Valid @RequestBody request: UpdatePartnerStatusRequest,
    ): AdminPartnerItemDto = service.updatePartnerStatus(admin.id, id, request.isActive!!)

    @GetMapping("/partners/{id}/inventory")
    fun partnerInventory(@PathVariable id: Long): List<PartnerPlantStockDto> = service.partnerInventory(id)

    @GetMapping("/plants")
    fun listPlants(): List<AdminPlantItemDto> = service.listPlants()

    @PostMapping("/plants")
    fun createPlant(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @Valid @RequestBody request: CreatePlantRequest,
    ): ResponseEntity<AdminPlantItemDto> =
        ResponseEntity.status(HttpStatus.CREATED).body(service.createPlant(admin.id, request))

    @PatchMapping("/plants/{id}")
    fun updatePlant(
        @AuthenticationPrincipal admin: AuthenticatedUser,
        @PathVariable id: Long,
        @RequestBody request: UpdatePlantRequest,
    ): AdminPlantItemDto = service.updatePlant(admin.id, id, request)
}
