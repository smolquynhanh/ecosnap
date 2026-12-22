package com.ecosnap.scan

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.sql.Timestamp
import java.time.LocalDate
import java.time.LocalDateTime

@Repository
class ScanRepository(
    private val jdbcClient: JdbcClient,
) {
    data class DailyLimitState(
        val scanCount: Int,
        val rewardedCount: Int,
        val pointsToday: Int,
    )

    data class ScanRow(
        val id: Long,
        val userId: Long,
        val categoryId: Long,
        val categoryCode: String,
        val categoryName: String,
        val colorHex: String = "#2E7D32",
        val confidence: Double,
        val modelVersion: String?,
        val imagePath: String?,
        val pointsEarned: Int,
        val createdAt: LocalDateTime,
        val predictedCategoryId: Long = categoryId,
    )

    fun findTodayLimit(userId: Long): DailyLimitState =
        jdbcClient.sql(
            """
            SELECT scan_count, rewarded_count, points_today
            FROM daily_scan_limits
            WHERE user_id = :userId AND scan_date = CURRENT_DATE
            LIMIT 1
            """.trimIndent()
        )
            .param("userId", userId)
            .query { rs, _ ->
                DailyLimitState(
                    scanCount = rs.getInt("scan_count"),
                    rewardedCount = rs.getInt("rewarded_count"),
                    pointsToday = rs.getInt("points_today"),
                )
            }
            .optional()
            .orElse(DailyLimitState(scanCount = 0, rewardedCount = 0, pointsToday = 0))

    fun existsByImageSha256(imageSha256: String): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM scans WHERE image_sha256 = :sha256")
            .param("sha256", imageSha256)
            .query(Long::class.java)
            .single() > 0

    fun insertScan(
        userId: Long,
        categoryId: Long,
        confidence: Double,
        modelVersionId: Long?,
        imagePath: String,
        imageSha256: String,
        pointsEarned: Int,
        predictedCategoryId: Long = categoryId,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO scans (user_id, category_id, predicted_category_id, confidence, model_version_id, image_path, image_sha256, points_earned)
            VALUES (:userId, :categoryId, :predictedCategoryId, :confidence, :modelVersionId, :imagePath, :imageSha256, :pointsEarned)
            RETURNING id
            """.trimIndent()
        )
            .param("userId", userId)
            .param("categoryId", categoryId)
            .param("predictedCategoryId", predictedCategoryId)
            .param("confidence", confidence)
            .param("modelVersionId", modelVersionId)
            .param("imagePath", imagePath)
            .param("imageSha256", imageSha256)
            .param("pointsEarned", pointsEarned)
            .query(Long::class.java)
            .single()

    fun hasFeedback(scanId: Long): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM scan_feedbacks WHERE scan_id = :scanId")
            .param("scanId", scanId)
            .query(Long::class.java)
            .single() > 0

    fun insertAutoFeedbackIfCorrected(
        scanId: Long,
        userId: Long,
        predictedCategoryId: Long,
        selectedCategoryId: Long,
    ) {
        if (predictedCategoryId == selectedCategoryId) return
        jdbcClient.sql(
            """
            INSERT INTO scan_feedbacks
              (scan_id, user_id, predicted_category_id, suggested_category_id, note, review_status)
            VALUES (:scanId, :userId, :predId, :suggId, 'Người dùng chọn lại loại rác trên màn kết quả', 'pending')
            ON CONFLICT (scan_id) DO NOTHING
            """.trimIndent()
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .param("predId", predictedCategoryId)
            .param("suggId", selectedCategoryId)
            .update()
    }

    fun recordDailyScanUsage(userId: Long, pointsEarned: Int) {
        val rewardedDelta = if (pointsEarned > 0) 1 else 0
        jdbcClient.sql(
            """
            INSERT INTO daily_scan_limits (user_id, scan_date, scan_count, rewarded_count, points_today)
            VALUES (:userId, CURRENT_DATE, 1, :rewardedDelta, :pointsEarned)
            ON CONFLICT (user_id, scan_date) DO UPDATE SET
              scan_count     = daily_scan_limits.scan_count     + 1,
              rewarded_count = daily_scan_limits.rewarded_count + EXCLUDED.rewarded_count,
              points_today   = daily_scan_limits.points_today   + EXCLUDED.points_today
            """.trimIndent()
        )
            .param("userId", userId)
            .param("rewardedDelta", rewardedDelta)
            .param("pointsEarned", pointsEarned)
            .update()
    }

    fun findById(scanId: Long): ScanRow? =
        jdbcClient.sql(
            """
            SELECT s.id, s.user_id, s.category_id, s.predicted_category_id, wc.code AS category_code, wc.name AS category_name, wc.color_hex,
                   s.confidence, mv.version AS model_version, s.image_path, s.points_earned, s.created_at
            FROM scans s
            JOIN waste_categories wc    ON wc.id = s.category_id
            LEFT JOIN model_versions mv ON mv.id = s.model_version_id
            WHERE s.id = :scanId AND s.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("scanId", scanId)
            .query { rs, _ -> mapScanRow(rs) }
            .optional()
            .orElse(null)

    fun findByIdAndUserId(scanId: Long, userId: Long): ScanRow? =
        jdbcClient.sql(
            """
            SELECT s.id, s.user_id, s.category_id, s.predicted_category_id, wc.code AS category_code, wc.name AS category_name, wc.color_hex,
                   s.confidence, mv.version AS model_version, s.image_path, s.points_earned, s.created_at
            FROM scans s
            JOIN waste_categories wc    ON wc.id = s.category_id
            LEFT JOIN model_versions mv ON mv.id = s.model_version_id
            WHERE s.id = :scanId AND s.user_id = :userId AND s.deleted_at IS NULL
            LIMIT 1
            """.trimIndent()
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .query { rs, _ -> mapScanRow(rs) }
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
            SELECT s.id, s.user_id, s.category_id, s.predicted_category_id, wc.code AS category_code, wc.name AS category_name, wc.color_hex,
                   s.confidence, mv.version AS model_version, s.image_path, s.points_earned, s.created_at
            FROM scans s
            JOIN waste_categories wc    ON wc.id = s.category_id
            LEFT JOIN model_versions mv ON mv.id = s.model_version_id
            WHERE s.user_id = :userId AND s.deleted_at IS NULL$where
            ORDER BY s.created_at DESC, s.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
        if (from != null) spec = spec.param("from", Timestamp.valueOf(from))
        if (to != null) spec = spec.param("to", Timestamp.valueOf(to))
        return spec.query { rs, _ -> mapScanRow(rs) }.list()
    }

    fun softDelete(scanId: Long, userId: Long): Int =
        jdbcClient.sql(
            "UPDATE scans SET deleted_at = NOW() WHERE id = :scanId AND user_id = :userId AND deleted_at IS NULL"
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .update()

    fun findConfirmedCategoryStats(userId: Long): List<CategoryScanStatDto> =
        jdbcClient.sql(
            """
            SELECT wc.id AS category_id, wc.code, wc.name, wc.official_group, wc.is_hazardous,
                   wc.reward_points, wc.color_hex, wc.disposal_guide,
                   COALESCE(agg.confirmed_cnt, 0) AS confirmed_count,
                   COALESCE(agg.points_sum, 0) AS points_earned
            FROM waste_categories wc
            LEFT JOIN (
              SELECT s.category_id,
                     COUNT(*) AS confirmed_cnt,
                     COALESCE(SUM(s.points_earned), 0) AS points_sum
              FROM scans s
              WHERE s.user_id = :userId AND s.deleted_at IS NULL
              GROUP BY s.category_id
            ) agg ON agg.category_id = wc.id
            ORDER BY wc.id ASC
            """.trimIndent()
        )
            .param("userId", userId)
            .query { rs, _ ->
                CategoryScanStatDto(
                    categoryId = rs.getLong("category_id"),
                    code = rs.getString("code"),
                    name = rs.getString("name"),
                    officialGroup = rs.getString("official_group"),
                    isHazardous = rs.getBoolean("is_hazardous"),
                    rewardPoints = rs.getInt("reward_points"),
                    colorHex = rs.getString("color_hex") ?: "#2E7D32",
                    disposalGuide = rs.getString("disposal_guide"),
                    confirmedCount = rs.getLong("confirmed_count"),
                    pointsEarned = rs.getLong("points_earned"),
                )
            }
            .list()

    fun findDailySeries(userId: Long, days: Int): List<DailyChartStatDto> {
        val startDate = LocalDate.now().minusDays((days - 1).toLong())
        val mapByDate = jdbcClient.sql(
            """
            SELECT s.created_at::date AS d, COUNT(*) AS cnt, COALESCE(SUM(s.points_earned), 0) AS pts
            FROM scans s
            WHERE s.user_id = :userId AND s.deleted_at IS NULL AND s.created_at::date >= :startDate
            GROUP BY s.created_at::date
            """.trimIndent()
        )
            .param("userId", userId)
            .param("startDate", java.sql.Date.valueOf(startDate))
            .query { rs, _ ->
                rs.getDate("d").toLocalDate().toString() to (rs.getInt("pts") to rs.getInt("cnt"))
            }
            .list()
            .toMap()

        return (0 until days).map { offset ->
            val d = startDate.plusDays(offset.toLong()).toString()
            val pair = mapByDate[d]
            DailyChartStatDto(date = d, points = pair?.first ?: 0, scans = pair?.second ?: 0)
        }
    }

    fun findClassBreakdownInDays(userId: Long, days: Int): List<ClassChartStatDto> {
        val startDate = LocalDate.now().minusDays((days - 1).toLong())
        return jdbcClient.sql(
            """
            SELECT wc.code, wc.name, wc.color_hex, COUNT(*) AS cnt, COALESCE(SUM(s.points_earned), 0) AS pts
            FROM scans s
            JOIN waste_categories wc ON wc.id = s.category_id
            WHERE s.user_id = :userId AND s.deleted_at IS NULL AND s.created_at::date >= :startDate
            GROUP BY wc.id, wc.code, wc.name, wc.color_hex
            ORDER BY cnt DESC, pts DESC
            """.trimIndent()
        )
            .param("userId", userId)
            .param("startDate", java.sql.Date.valueOf(startDate))
            .query { rs, _ ->
                ClassChartStatDto(
                    classCode = rs.getString("code"),
                    className = rs.getString("name"),
                    color = rs.getString("color_hex") ?: "#2E7D32",
                    scans = rs.getInt("cnt"),
                    points = rs.getInt("pts"),
                )
            }
            .list()
    }

    private fun buildDateFilter(from: LocalDateTime?, to: LocalDateTime?): String = buildString {
        if (from != null) append(" AND s.created_at >= :from")
        if (to != null) append(" AND s.created_at <= :to")
    }

    private fun mapScanRow(rs: ResultSet): ScanRow {
        val catId = rs.getLong("category_id")
        val predCatId = rs.getObject("predicted_category_id")?.let { (it as Number).toLong() } ?: catId
        return ScanRow(
            id = rs.getLong("id"),
            userId = rs.getLong("user_id"),
            categoryId = catId,
            categoryCode = rs.getString("category_code"),
            categoryName = rs.getString("category_name"),
            colorHex = rs.getString("color_hex") ?: "#2E7D32",
            confidence = rs.getDouble("confidence"),
            modelVersion = rs.getString("model_version"),
            imagePath = rs.getString("image_path"),
            pointsEarned = rs.getInt("points_earned"),
            createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
            predictedCategoryId = predCatId,
        )
    }
}
