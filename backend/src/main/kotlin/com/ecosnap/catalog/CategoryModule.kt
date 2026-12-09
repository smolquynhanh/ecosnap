package com.ecosnap.catalog

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class WasteCategoryDto(
    val id: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val disposalGuide: String?,
    val iconUrl: String?,
    val rewardPoints: Int = 10,
    val colorHex: String = "#2E7D32",
)

data class WasteItemGuideDto(
    val id: Long,
    val name: String,
    val keywords: String?,
    val note: String?,
    val category: WasteCategoryDto,
)

@Repository
class CategoryRepository(
    private val jdbcClient: JdbcClient,
) {
    fun findAll(): List<WasteCategoryDto> =
        jdbcClient.sql(
            """
            SELECT id, code, name, official_group, is_hazardous, reward_points, color_hex, disposal_guide, icon_url
            FROM waste_categories
            ORDER BY id ASC
            """.trimIndent()
        )
            .query { rs, _ ->
                WasteCategoryDto(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    officialGroup = rs.getString("official_group"),
                    isHazardous = rs.getBoolean("is_hazardous"),
                    rewardPoints = rs.getInt("reward_points"),
                    colorHex = rs.getString("color_hex") ?: "#2E7D32",
                    disposalGuide = rs.getString("disposal_guide"),
                    iconUrl = rs.getString("icon_url"),
                )
            }
            .list()

    fun findIdAndNameByCode(code: String): CategoryRef? =
        jdbcClient.sql("SELECT id, code, name, reward_points FROM waste_categories WHERE code = :code LIMIT 1")
            .param("code", code)
            .query { rs, _ ->
                CategoryRef(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    rewardPoints = rs.getInt("reward_points"),
                )
            }
            .optional()
            .orElse(null)

    fun searchItems(query: String?, categoryCode: String?, limit: Int = 40): List<WasteItemGuideDto> {
        val safeLimit = limit.coerceIn(1, 100)
        val cleanQ = query?.trim()?.takeIf { it.isNotEmpty() }
        val cleanCat = categoryCode?.trim()?.takeIf { it.isNotEmpty() }
        val tokens = cleanQ
            ?.split(Regex("\\s+"))
            ?.map { it.trim() }
            ?.filter { it.isNotEmpty() }
            ?.take(8)
            .orEmpty()

        val conditions = mutableListOf<String>()
        if (cleanCat != null) {
            conditions += "wc.code = :categoryCode"
        }
        tokens.forEachIndexed { idx, _ ->
            conditions += """
                (immutable_unaccent_lower(i.name || ' ' || COALESCE(i.keywords, '')) LIKE '%' || immutable_unaccent_lower(:tok$idx) || '%'
                 OR immutable_unaccent_lower(wc.name) LIKE '%' || immutable_unaccent_lower(:tok$idx) || '%')
            """.trimIndent()
        }
        val whereClause = if (conditions.isNotEmpty()) "WHERE ${conditions.joinToString(" AND ")}" else ""

        var spec = jdbcClient.sql(
            """
            SELECT i.id AS item_id, i.name AS item_name, i.keywords, i.note,
                   wc.id AS cat_id, wc.code AS cat_code, wc.name AS cat_name,
                   wc.official_group, wc.is_hazardous, wc.reward_points, wc.color_hex, wc.disposal_guide, wc.icon_url
            FROM items i
            JOIN waste_categories wc ON wc.id = i.category_id
            $whereClause
            ORDER BY i.name ASC
            LIMIT :limit
            """.trimIndent()
        ).param("limit", safeLimit)

        if (cleanCat != null) spec = spec.param("categoryCode", cleanCat)
        tokens.forEachIndexed { idx, token ->
            spec = spec.param("tok$idx", token)
        }

        return spec.query { rs, _ ->
            WasteItemGuideDto(
                id = rs.getLong("item_id"),
                name = rs.getString("item_name"),
                keywords = rs.getString("keywords"),
                note = rs.getString("note"),
                category = WasteCategoryDto(
                    id = rs.getLong("cat_id"),
                    code = rs.getString("cat_code"),
                    name = rs.getString("cat_name"),
                    officialGroup = rs.getString("official_group"),
                    isHazardous = rs.getBoolean("is_hazardous"),
                    rewardPoints = rs.getInt("reward_points"),
                    colorHex = rs.getString("color_hex") ?: "#2E7D32",
                    disposalGuide = rs.getString("disposal_guide"),
                    iconUrl = rs.getString("icon_url"),
                ),
            )
        }.list()
    }

    data class CategoryRef(
        val id: Long,
        val code: String,
        val name: String,
        val rewardPoints: Int = 10,
    )
}

@RestController
@RequestMapping("/api/v1/categories")
class CategoryController(
    private val categoryRepository: CategoryRepository,
) {
    @GetMapping
    fun list(): List<WasteCategoryDto> = categoryRepository.findAll()
}

@RestController
@RequestMapping("/api/v1/items")
class ItemLookupController(
    private val categoryRepository: CategoryRepository,
) {
    @GetMapping
    fun search(
        @RequestParam(required = false) q: String?,
        @RequestParam(name = "category_code", required = false) categoryCode: String?,
        @RequestParam(defaultValue = "40") limit: Int,
    ): List<WasteItemGuideDto> = categoryRepository.searchItems(q, categoryCode, limit)
}
