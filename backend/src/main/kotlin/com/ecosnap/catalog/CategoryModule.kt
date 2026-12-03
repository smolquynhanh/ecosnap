package com.ecosnap.catalog

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RestController

data class WasteCategoryDto(
    val id: Long,
    val code: String,
    val name: String,
    val officialGroup: String,
    val isHazardous: Boolean,
    val disposalGuide: String?,
    val iconUrl: String?,
)

@Repository
class CategoryRepository(
    private val jdbcClient: JdbcClient,
) {
    fun findAll(): List<WasteCategoryDto> =
        jdbcClient.sql(
            """
            SELECT id, code, name, official_group, is_hazardous, disposal_guide, icon_url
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
                    disposalGuide = rs.getString("disposal_guide"),
                    iconUrl = rs.getString("icon_url"),
                )
            }
            .list()

    fun findIdAndNameByCode(code: String): CategoryRef? =
        jdbcClient.sql("SELECT id, code, name FROM waste_categories WHERE code = :code LIMIT 1")
            .param("code", code)
            .query { rs, _ ->
                CategoryRef(
                    id = rs.getLong("id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                )
            }
            .optional()
            .orElse(null)

    data class CategoryRef(
        val id: Long,
        val code: String,
        val name: String,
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
