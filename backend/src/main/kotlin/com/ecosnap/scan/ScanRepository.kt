package com.ecosnap.scan

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.jdbc.support.GeneratedKeyHolder
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDateTime

@Repository
class ScanRepository(
    private val jdbcClient: JdbcClient,
) {
    data class DailyLimitState(
        val scanCount: Int,
        val pointsToday: Int,
    )

    data class CustomerPointsState(
        val totalPoints: Int,
        val lifetimePoints: Int,
    )

    data class ScanRow(
        val id: Long,
        val userId: Long,
        val categoryId: Long,
        val categoryCode: String,
        val categoryName: String,
        val confidence: Double,
        val modelVersion: String?,
        val imagePath: String?,
        val pointsEarned: Int,
        val createdAt: LocalDateTime,
        val totalPoints: Int? = null,
        val lifetimePoints: Int? = null,
    )

    fun lockCustomerPoints(userId: Long): CustomerPointsState? =
        jdbcClient.sql("SELECT total_points, lifetime_points FROM customers WHERE user_id = :userId FOR UPDATE")
            .param("userId", userId)
            .query { rs, _ ->
                CustomerPointsState(
                    totalPoints = rs.getInt("total_points"),
                    lifetimePoints = rs.getInt("lifetime_points"),
                )
            }
            .optional()
            .orElse(null)

    fun findTodayLimit(userId: Long): DailyLimitState =
        jdbcClient.sql(
            """
            SELECT scan_count, points_today
            FROM daily_scan_limits
            WHERE user_id = :userId AND scan_date = CURDATE()
            LIMIT 1
            """.trimIndent()
        )
            .param("userId", userId)
            .query { rs, _ ->
                DailyLimitState(
                    scanCount = rs.getInt("scan_count"),
                    pointsToday = rs.getInt("points_today"),
                )
            }
            .optional()
            .orElse(DailyLimitState(scanCount = 0, pointsToday = 0))

    fun insertScan(
        userId: Long,
        categoryId: Long,
        confidence: Double,
        modelVersion: String?,
        imagePath: String,
        pointsEarned: Int,
    ): Long {
        val keyHolder = GeneratedKeyHolder()
        jdbcClient.sql(
            """
            INSERT INTO scans (user_id, category_id, confidence, model_version, image_path, points_earned)
            VALUES (:userId, :categoryId, :confidence, :modelVersion, :imagePath, :pointsEarned)
            """.trimIndent()
        )
            .param("userId", userId)
            .param("categoryId", categoryId)
            .param("confidence", confidence)
            .param("modelVersion", modelVersion)
            .param("imagePath", imagePath)
            .param("pointsEarned", pointsEarned)
            .update(keyHolder)
        return keyHolder.key!!.toLong()
    }

    fun findScanWithUserPoints(scanId: Long): ScanRow? =
        jdbcClient.sql(
            """
            SELECT s.id, s.user_id, s.category_id, wc.code AS category_code, wc.name AS category_name,
                   s.confidence, s.model_version, s.image_path, s.points_earned, s.created_at,
                   c.total_points, c.lifetime_points
            FROM scans s
            JOIN waste_categories wc ON wc.id = s.category_id
            JOIN customers c         ON c.user_id = s.user_id
            WHERE s.id = :scanId AND s.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("scanId", scanId)
            .query { rs, _ -> mapScanRow(rs, includeTotalPoints = true) }
            .optional()
            .orElse(null)

    fun findByIdAndUserId(scanId: Long, userId: Long): ScanRow? =
        jdbcClient.sql(
            """
            SELECT s.id, s.user_id, s.category_id, wc.code AS category_code, wc.name AS category_name,
                   s.confidence, s.model_version, s.image_path, s.points_earned, s.created_at
            FROM scans s
            JOIN waste_categories wc ON wc.id = s.category_id
            WHERE s.id = :scanId AND s.user_id = :userId AND s.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .query { rs, _ -> mapScanRow(rs, includeTotalPoints = false) }
            .optional()
            .orElse(null)

    fun countByUser(userId: Long, from: LocalDateTime?, to: LocalDateTime?): Long {
        val where = buildDateFilter(from, to)
        var spec = jdbcClient.sql(
            "SELECT COUNT(*) FROM scans s WHERE s.user_id = :userId AND s.deleted_at IS NULL$where"
        ).param("userId", userId)
        if (from != null) spec = spec.param("from", Timestamp.valueOf(from))
        if (to != null) spec = spec.param("to", Timestamp.valueOf(to))
        return spec.query(Long::class.java).single()
    }

    fun listByUser(
        userId: Long,
        limit: Int,
        offset: Int,
        from: LocalDateTime?,
        to: LocalDateTime?,
    ): List<ScanRow> {
        val where = buildDateFilter(from, to)
        var spec = jdbcClient.sql(
            """
            SELECT s.id, s.user_id, s.category_id, wc.code AS category_code, wc.name AS category_name,
                   s.confidence, s.model_version, s.image_path, s.points_earned, s.created_at
            FROM scans s
            JOIN waste_categories wc ON wc.id = s.category_id
            WHERE s.user_id = :userId AND s.deleted_at IS NULL$where
            ORDER BY s.created_at DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
        if (from != null) spec = spec.param("from", Timestamp.valueOf(from))
        if (to != null) spec = spec.param("to", Timestamp.valueOf(to))
        return spec.query { rs, _ -> mapScanRow(rs, includeTotalPoints = false) }.list()
    }

    fun softDelete(scanId: Long, userId: Long): Int =
        jdbcClient.sql(
            "UPDATE scans SET deleted_at = NOW() WHERE id = :scanId AND user_id = :userId AND deleted_at IS NULL"
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .update()

    private fun buildDateFilter(from: LocalDateTime?, to: LocalDateTime?): String = buildString {
        if (from != null) append(" AND s.created_at >= :from")
        if (to != null) append(" AND s.created_at <= :to")
    }

    private fun mapScanRow(rs: ResultSet, includeTotalPoints: Boolean): ScanRow = ScanRow(
        id = rs.getLong("id"),
        userId = rs.getLong("user_id"),
        categoryId = rs.getLong("category_id"),
        categoryCode = rs.getString("category_code"),
        categoryName = rs.getString("category_name"),
        confidence = rs.getDouble("confidence"),
        modelVersion = rs.getString("model_version"),
        imagePath = rs.getString("image_path"),
        pointsEarned = rs.getInt("points_earned"),
        createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
        totalPoints = if (includeTotalPoints) rs.getInt("total_points") else null,
        lifetimePoints = if (includeTotalPoints) rs.getInt("lifetime_points") else null,
    )
}
