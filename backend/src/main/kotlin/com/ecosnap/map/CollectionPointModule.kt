package com.ecosnap.map

import com.ecosnap.catalog.WasteCategoryDto
import com.ecosnap.common.ApiException
import com.ecosnap.security.AuthenticatedUser
import com.ecosnap.storage.StorageService
import org.springframework.http.HttpStatus
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.security.core.annotation.AuthenticationPrincipal
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestBody
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController
import java.sql.ResultSet
import java.sql.Time
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

data class CollectionPointDto(
    val id: Long,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val opensAt: LocalTime?,
    val closesAt: LocalTime?,
    val openDays: String?,
    val openHours: String?,
    val isOpenNow: Boolean?,
    val description: String?,
    val phone: String?,
    val imageUrl: String?,
    val distanceKm: Double?,
    val categories: List<WasteCategoryDto>,
)

data class CollectionPointsResponse(
    val collectionPoints: List<CollectionPointDto>,
)

data class CollectionPointDetailResponse(
    val collectionPoint: CollectionPointDto,
)

data class SuggestCollectionPointRequest(
    val name: String? = null,
    val address: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val opensAt: LocalTime? = null,
    val closesAt: LocalTime? = null,
    val openDays: String? = null,
    val description: String? = null,
    val phone: String? = null,
    val categoryCodes: List<String> = emptyList(),
)

data class SuggestedCollectionPointDto(
    val id: Long,
    val name: String,
    val address: String?,
    val latitude: Double,
    val longitude: Double,
    val openHours: String?,
    val description: String?,
    val phone: String?,
    val status: String,
)

object CollectionScheduleHelper {
    private val timeFormatter: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

    fun parseOpenDays(openDays: String?): Set<Int> {
        if (openDays.isNullOrBlank()) return emptySet()
        return openDays.split(",")
            .mapNotNull { it.trim().toIntOrNull() }
            .filter { it in 1..7 }
            .toSet()
    }

    fun formatOpenDaysLabel(days: Set<Int>): String {
        if (days.isEmpty()) return ""
        if (days.size == 7) return "T2-CN"
        if (days == setOf(1, 2, 3, 4, 5)) return "T2-T6"
        if (days == setOf(1, 2, 3, 4, 5, 6)) return "T2-T7"
        val labels = mapOf(
            1 to "T2",
            2 to "T3",
            3 to "T4",
            4 to "T5",
            5 to "T6",
            6 to "T7",
            7 to "CN",
        )
        return days.sorted().mapNotNull { labels[it] }.joinToString(", ")
    }

    fun formatOpenHours(opensAt: LocalTime?, closesAt: LocalTime?, openDays: String?): String? {
        if (opensAt == null || closesAt == null) return null
        val days = parseOpenDays(openDays)
        val isFullDay = opensAt == LocalTime.MIDNIGHT &&
            (closesAt.hour == 23 && closesAt.minute == 59)
        if (isFullDay && (days.isEmpty() || days.size == 7)) {
            return "24/7"
        }
        val dayPrefix = formatOpenDaysLabel(days).takeIf { it.isNotEmpty() }?.let { "$it " } ?: ""
        return "$dayPrefix${opensAt.format(timeFormatter)} - ${closesAt.format(timeFormatter)}"
    }

    fun isOpenNow(
        opensAt: LocalTime?,
        closesAt: LocalTime?,
        openDays: String?,
        now: LocalDateTime = LocalDateTime.now(),
    ): Boolean? {
        if (opensAt == null || closesAt == null) return null
        val days = parseOpenDays(openDays)
        if (days.isNotEmpty()) {
            val todayCode = mapDayOfWeek(now.dayOfWeek)
            if (todayCode !in days) return false
        }
        val currentTime = now.toLocalTime()
        return if (!closesAt.isBefore(opensAt)) {
            !currentTime.isBefore(opensAt) && !currentTime.isAfter(closesAt)
        } else {
            !currentTime.isBefore(opensAt) || !currentTime.isAfter(closesAt)
        }
    }

    private fun mapDayOfWeek(day: DayOfWeek): Int = when (day) {
        DayOfWeek.MONDAY -> 1
        DayOfWeek.TUESDAY -> 2
        DayOfWeek.WEDNESDAY -> 3
        DayOfWeek.THURSDAY -> 4
        DayOfWeek.FRIDAY -> 5
        DayOfWeek.SATURDAY -> 6
        DayOfWeek.SUNDAY -> 7
    }
}

@Repository
class CollectionPointRepository(
    private val jdbcClient: JdbcClient,
) {
    data class PointRow(
        val id: Long,
        val name: String,
        val address: String?,
        val latitude: Double,
        val longitude: Double,
        val opensAt: LocalTime?,
        val closesAt: LocalTime?,
        val openDays: String?,
        val description: String?,
        val phone: String?,
        val imagePath: String?,
        val distanceKm: Double?,
    )

    fun findApprovedPoints(
        lat: Double?,
        lng: Double?,
        radiusKm: Double?,
        categoryCodes: List<String>,
        query: String?,
    ): List<PointRow> {
        val hasGeo = lat != null && lng != null
        val pointWkt = if (hasGeo) "POINT($lng $lat)" else null
        val distanceSelect = if (hasGeo) {
            "ROUND(ST_Distance_Sphere(cp.location, ST_GeomFromText(:pointSelect, 4326, 'axis-order=long-lat')) / 1000, 2) AS distance_km"
        } else {
            "NULL AS distance_km"
        }

        val conditions = mutableListOf("cp.status = 'approved'")
        if (!query.isNullOrBlank()) {
            conditions += "(cp.name LIKE :q OR cp.address LIKE :q)"
        }
        if (categoryCodes.isNotEmpty()) {
            conditions += """
                EXISTS (
                  SELECT 1
                  FROM point_categories pc
                  JOIN waste_categories wc ON wc.id = pc.category_id
                  WHERE pc.point_id = cp.id AND wc.code IN (:categoryCodes)
                )
            """.trimIndent()
        }
        if (hasGeo && radiusKm != null && radiusKm > 0) {
            conditions += "ST_Distance_Sphere(cp.location, ST_GeomFromText(:pointFilter, 4326, 'axis-order=long-lat')) <= :radiusMeters"
        }

        val orderBy = if (hasGeo) "ORDER BY distance_km ASC, cp.id ASC" else "ORDER BY cp.name ASC"
        var spec = jdbcClient.sql(
            """
            SELECT cp.id, cp.name, cp.address, cp.latitude, cp.longitude,
                   cp.opens_at, cp.closes_at, cp.open_days,
                   cp.description, cp.phone, cp.image_path,
                   $distanceSelect
            FROM collection_points cp
            WHERE ${conditions.joinToString(" AND ")}
            $orderBy
            """.trimIndent()
        )

        if (hasGeo && pointWkt != null) spec = spec.param("pointSelect", pointWkt)
        if (!query.isNullOrBlank()) spec = spec.param("q", "%${query.trim()}%")
        if (categoryCodes.isNotEmpty()) spec = spec.param("categoryCodes", categoryCodes)
        if (hasGeo && pointWkt != null && radiusKm != null && radiusKm > 0) {
            spec = spec.param("pointFilter", pointWkt).param("radiusMeters", radiusKm * 1000.0)
        }

        return spec.query { rs, _ -> mapPointRow(rs) }.list()
    }

    fun findApprovedById(id: Long, lat: Double?, lng: Double?): PointRow? {
        val hasGeo = lat != null && lng != null
        val pointWkt = if (hasGeo) "POINT($lng $lat)" else null
        val distanceSelect = if (hasGeo) {
            "ROUND(ST_Distance_Sphere(cp.location, ST_GeomFromText(:pointSelect, 4326, 'axis-order=long-lat')) / 1000, 2) AS distance_km"
        } else {
            "NULL AS distance_km"
        }

        var spec = jdbcClient.sql(
            """
            SELECT cp.id, cp.name, cp.address, cp.latitude, cp.longitude,
                   cp.opens_at, cp.closes_at, cp.open_days,
                   cp.description, cp.phone, cp.image_path,
                   $distanceSelect
            FROM collection_points cp
            WHERE cp.id = :id AND cp.status = 'approved'
            LIMIT 1
            """.trimIndent()
        ).param("id", id)

        if (hasGeo && pointWkt != null) spec = spec.param("pointSelect", pointWkt)

        return spec.query { rs, _ -> mapPointRow(rs) }
            .optional()
            .orElse(null)
    }

    fun findCategoriesByPointIds(pointIds: List<Long>): Map<Long, List<WasteCategoryDto>> {
        if (pointIds.isEmpty()) return emptyMap()
        val result = linkedMapOf<Long, MutableList<WasteCategoryDto>>()
        jdbcClient.sql(
            """
            SELECT pc.point_id, wc.id, wc.code, wc.name, wc.official_group,
                   wc.is_hazardous, wc.disposal_guide, wc.icon_url
            FROM point_categories pc
            JOIN waste_categories wc ON wc.id = pc.category_id
            WHERE pc.point_id IN (:pointIds)
            ORDER BY wc.id ASC
            """.trimIndent()
        )
            .param("pointIds", pointIds)
            .query { rs, _ ->
                val pointId = rs.getLong("point_id")
                val category = WasteCategoryDto(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    officialGroup = rs.getString("official_group"),
                    isHazardous = rs.getBoolean("is_hazardous"),
                    disposalGuide = rs.getString("disposal_guide"),
                    iconUrl = rs.getString("icon_url"),
                )
                result.getOrPut(pointId) { mutableListOf() }.add(category)
            }
            .list()
        return result
    }

    fun findCategoryIdsByCodes(codes: List<String>): List<Long> {
        if (codes.isEmpty()) return emptyList()
        return jdbcClient.sql("SELECT id FROM waste_categories WHERE code IN (:codes)")
            .param("codes", codes)
            .query { rs, _ -> rs.getLong("id") }
            .list()
    }

    fun insertSuggestedPoint(
        userId: Long,
        name: String,
        address: String?,
        latitude: Double,
        longitude: Double,
        opensAt: LocalTime?,
        closesAt: LocalTime?,
        openDays: String?,
        description: String?,
        phone: String?,
    ): Long {
        val keyHolder = GeneratedKeyHolder()
        val pointWkt = "POINT($longitude $latitude)"
        jdbcClient.sql(
            """
            INSERT INTO collection_points
              (name, address, latitude, longitude, location, opens_at, closes_at, open_days, description, phone, status, suggested_by)
            VALUES
              (:name, :address, :latitude, :longitude,
               ST_GeomFromText(:pointWkt, 4326, 'axis-order=long-lat'),
               :opensAt, :closesAt, :openDays, :description, :phone, 'pending', :suggestedBy)
            """.trimIndent()
        )
            .param("name", name)
            .param("address", address)
            .param("latitude", latitude)
            .param("longitude", longitude)
            .param("pointWkt", pointWkt)
            .param("opensAt", opensAt?.let(Time::valueOf))
            .param("closesAt", closesAt?.let(Time::valueOf))
            .param("openDays", openDays)
            .param("description", description)
            .param("phone", phone)
            .param("suggestedBy", userId)
            .update(keyHolder)
        return keyHolder.key!!.toLong()
    }

    fun insertPointCategories(pointId: Long, categoryIds: List<Long>) {
        categoryIds.forEach { categoryId ->
            jdbcClient.sql(
                "INSERT IGNORE INTO point_categories (point_id, category_id) VALUES (:pointId, :categoryId)"
            )
                .param("pointId", pointId)
                .param("categoryId", categoryId)
                .update()
        }
    }

    private fun mapPointRow(rs: ResultSet): PointRow = PointRow(
        id = rs.getLong("id"),
        name = rs.getString("name"),
        address = rs.getString("address"),
        latitude = rs.getDouble("latitude"),
        longitude = rs.getDouble("longitude"),
        opensAt = rs.getTime("opens_at")?.toLocalTime(),
        closesAt = rs.getTime("closes_at")?.toLocalTime(),
        openDays = rs.getString("open_days"),
        description = rs.getString("description"),
        phone = rs.getString("phone"),
        imagePath = rs.getString("image_path"),
        distanceKm = rs.getObject("distance_km")?.let { (it as Number).toDouble() },
    )
}

@Service
class CollectionPointService(
    private val repository: CollectionPointRepository,
    private val storageService: StorageService,
) {

    fun listPoints(
        lat: Double?,
        lng: Double?,
        radiusKm: Double?,
        categoryRaw: String?,
        query: String?,
        openOnly: Boolean,
    ): CollectionPointsResponse {
        validateCoordinatePair(lat, lng)
        if (radiusKm != null && (!radiusKm.isFinite() || radiusKm <= 0.0)) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_RADIUS", "radius_km phải là số dương")
        }

        val categoryCodes = parseCategoryCodes(categoryRaw)
        val rows = repository.findApprovedPoints(lat, lng, radiusKm, categoryCodes, query)
        val categoriesByPoint = repository.findCategoriesByPointIds(rows.map { it.id })

        val formatted = rows.map { row ->
            formatRow(row, categoriesByPoint[row.id].orEmpty())
        }.let { items ->
            if (openOnly) items.filter { it.isOpenNow == true } else items
        }

        return CollectionPointsResponse(collectionPoints = formatted)
    }

    fun getPointDetail(id: Long, lat: Double?, lng: Double?): CollectionPointDetailResponse {
        if (id <= 0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_ID", "ID điểm thu gom không hợp lệ")
        }
        validateCoordinatePair(lat, lng)

        val row = repository.findApprovedById(id, lat, lng)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "POINT_NOT_FOUND", "Không tìm thấy điểm thu gom")
        val categories = repository.findCategoriesByPointIds(listOf(id))[id].orEmpty()

        return CollectionPointDetailResponse(collectionPoint = formatRow(row, categories))
    }

    @Transactional
    fun suggestPoint(userId: Long, request: SuggestCollectionPointRequest): SuggestedCollectionPointDto {
        val name = request.name?.trim().orEmpty()
        if (name.isEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "MISSING_NAME", "Thiếu tên điểm thu gom")
        }
        val lat = request.latitude
        val lng = request.longitude
        if (lat == null || !lat.isFinite() || lat < -90.0 || lat > 90.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_LATITUDE", "latitude không hợp lệ")
        }
        if (lng == null || !lng.isFinite() || lng < -180.0 || lng > 180.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_LONGITUDE", "longitude không hợp lệ")
        }

        val codes = request.categoryCodes
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinct()

        val categoryIds = if (codes.isNotEmpty()) {
            val found = repository.findCategoryIdsByCodes(codes)
            if (found.size != codes.size) {
                throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "Có category_code không hợp lệ")
            }
            found
        } else {
            emptyList()
        }

        val address = request.address?.trim()?.takeIf { it.isNotEmpty() }
        val openDays = request.openDays?.trim()?.takeIf { it.isNotEmpty() }
        val description = request.description?.trim()?.takeIf { it.isNotEmpty() }
        val phone = request.phone?.trim()?.takeIf { it.isNotEmpty() }

        val id = repository.insertSuggestedPoint(
            userId = userId,
            name = name,
            address = address,
            latitude = lat,
            longitude = lng,
            opensAt = request.opensAt,
            closesAt = request.closesAt,
            openDays = openDays,
            description = description,
            phone = phone,
        )
        if (categoryIds.isNotEmpty()) {
            repository.insertPointCategories(id, categoryIds)
        }

        return SuggestedCollectionPointDto(
            id = id,
            name = name,
            address = address,
            latitude = lat,
            longitude = lng,
            openHours = CollectionScheduleHelper.formatOpenHours(request.opensAt, request.closesAt, openDays),
            description = description,
            phone = phone,
            status = "pending",
        )
    }

    private fun validateCoordinatePair(lat: Double?, lng: Double?) {
        if (lat == null && lng == null) return
        if (lat == null || lng == null) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDINATES", "Cần truyền đầy đủ cả lat và lng")
        }
        if (!lat.isFinite() || !lng.isFinite() || lat < -90.0 || lat > 90.0 || lng < -180.0 || lng > 180.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_COORDINATES", "Tọa độ lat/lng không hợp lệ")
        }
    }

    private fun parseCategoryCodes(raw: String?): List<String> =
        raw?.split(",")?.map { it.trim() }?.filter { it.isNotEmpty() }?.distinct().orEmpty()

    private fun formatRow(
        row: CollectionPointRepository.PointRow,
        categories: List<WasteCategoryDto>,
    ): CollectionPointDto = CollectionPointDto(
        id = row.id,
        name = row.name,
        address = row.address,
        latitude = row.latitude,
        longitude = row.longitude,
        opensAt = row.opensAt,
        closesAt = row.closesAt,
        openDays = row.openDays,
        openHours = CollectionScheduleHelper.formatOpenHours(row.opensAt, row.closesAt, row.openDays),
        isOpenNow = CollectionScheduleHelper.isOpenNow(row.opensAt, row.closesAt, row.openDays),
        description = row.description,
        phone = row.phone,
        imageUrl = storageService.urlFor(row.imagePath),
        distanceKm = row.distanceKm,
        categories = categories,
    )
}

@RestController
@RequestMapping("/api/v1/collection-points")
class CollectionPointController(
    private val collectionPointService: CollectionPointService,
) {

    @GetMapping
    fun list(
        @RequestParam(required = false) lat: Double?,
        @RequestParam(required = false) lng: Double?,
        @RequestParam(name = "radius_km", required = false) radiusKm: Double?,
        @RequestParam(required = false) category: String?,
        @RequestParam(name = "category_code", required = false) categoryCode: String?,
        @RequestParam(required = false) q: String?,
        @RequestParam(name = "open_only", defaultValue = "false") openOnly: Boolean,
    ): CollectionPointsResponse =
        collectionPointService.listPoints(
            lat = lat,
            lng = lng,
            radiusKm = radiusKm,
            categoryRaw = category ?: categoryCode,
            query = q,
            openOnly = openOnly,
        )

    @GetMapping("/{id}")
    fun detail(
        @PathVariable id: Long,
        @RequestParam(required = false) lat: Double?,
        @RequestParam(required = false) lng: Double?,
    ): CollectionPointDetailResponse =
        collectionPointService.getPointDetail(id, lat, lng)

    @PostMapping
    fun suggest(
        @AuthenticationPrincipal user: AuthenticatedUser,
        @RequestBody request: SuggestCollectionPointRequest,
    ): ResponseEntity<SuggestedCollectionPointDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(collectionPointService.suggestPoint(user.id, request))
}
