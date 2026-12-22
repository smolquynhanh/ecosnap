package com.ecosnap.portal

import com.ecosnap.scan.ClassChartStatDto
import com.ecosnap.scan.DailyChartStatDto
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import java.time.LocalDate

@Service
class AdminDashboardService(private val jdbcClient: JdbcClient) {
    @Transactional(readOnly = true)
    fun getAdminStats(): AdminDashboardStatsDto {
        val totalUsers = jdbcClient.sql("SELECT COUNT(*) FROM users WHERE deleted_at IS NULL").query(Long::class.java).single()
        val newUsersWeek = jdbcClient.sql(
            "SELECT COUNT(*) FROM users WHERE deleted_at IS NULL AND created_at >= NOW() - INTERVAL '7 days'"
        ).query(Long::class.java).single()
        val scansToday = jdbcClient.sql(
            "SELECT COUNT(*) FROM scans WHERE deleted_at IS NULL AND created_at::date = CURRENT_DATE"
        ).query(Long::class.java).single()
        val scansWeek = jdbcClient.sql(
            "SELECT COUNT(*) FROM scans WHERE deleted_at IS NULL AND created_at::date >= CURRENT_DATE - INTERVAL '6 days'"
        ).query(Long::class.java).single()
        val pointsAwarded = jdbcClient.sql(
            "SELECT COALESCE(SUM(points_earned), 0) FROM scans WHERE deleted_at IS NULL"
        ).query(Long::class.java).single()
        val redemptionsTotal = jdbcClient.sql("SELECT COUNT(*) FROM redemptions").query(Long::class.java).single()
        val redemptionsRedeemed = jdbcClient.sql(
            "SELECT COUNT(*) FROM redemptions WHERE status = 'redeemed'"
        ).query(Long::class.java).single()
        val pendingPoints = jdbcClient.sql(
            "SELECT COUNT(*) FROM collection_points WHERE status = 'pending'"
        ).query(Long::class.java).single()
        val approvedPoints = jdbcClient.sql(
            "SELECT COUNT(*) FROM collection_points WHERE status = 'approved'"
        ).query(Long::class.java).single()
        val pendingFeedbacks = jdbcClient.sql(
            "SELECT COUNT(*) FROM scan_feedbacks WHERE review_status = 'pending'"
        ).query(Long::class.java).single()

        val startDate = LocalDate.now().minusDays(6)
        val dailyMap = jdbcClient.sql(
            """
            SELECT created_at::date AS d, COUNT(*) AS cnt, COALESCE(SUM(points_earned), 0) AS pts
            FROM scans
            WHERE deleted_at IS NULL AND created_at::date >= :startDate
            GROUP BY created_at::date
            """.trimIndent()
        )
            .param("startDate", java.sql.Date.valueOf(startDate))
            .query { rs, _ -> rs.getDate("d").toLocalDate().toString() to (rs.getInt("pts") to rs.getInt("cnt")) }
            .list()
            .toMap()

        val daily = (0 until 7).map { i ->
            val d = startDate.plusDays(i.toLong()).toString()
            val p = dailyMap[d]
            DailyChartStatDto(d, p?.first ?: 0, p?.second ?: 0)
        }

        val byClass = jdbcClient.sql(
            """
            SELECT wc.code, wc.name, wc.color_hex, COUNT(s.id) AS cnt, COALESCE(SUM(s.points_earned), 0) AS pts
            FROM waste_categories wc
            LEFT JOIN scans s ON s.category_id = wc.id AND s.deleted_at IS NULL
            GROUP BY wc.id, wc.code, wc.name, wc.color_hex
            ORDER BY cnt DESC, wc.id ASC
            """.trimIndent()
        ).query { rs, _ ->
            ClassChartStatDto(
                classCode = rs.getString("code"),
                className = rs.getString("name"),
                color = rs.getString("color_hex") ?: "#2E7D32",
                scans = rs.getInt("cnt"),
                points = rs.getInt("pts"),
            )
        }.list()

        val model = buildModelQuality(pendingFeedbacks)

        return AdminDashboardStatsDto(
            totalUsers = totalUsers,
            newUsersWeek = newUsersWeek,
            scansToday = scansToday,
            scansWeek = scansWeek,
            pointsAwarded = pointsAwarded,
            redemptionsTotal = redemptionsTotal,
            redemptionsRedeemed = redemptionsRedeemed,
            pendingPoints = pendingPoints,
            approvedPoints = approvedPoints,
            pendingFeedbacks = pendingFeedbacks,
            byClass = byClass,
            daily = daily,
            model = model,
        )
    }

    private fun rate(scans: Long, corrected: Long): Double? =
        if (scans > 0) (scans - corrected).toDouble() / scans else null

    private fun buildModelQuality(pendingFeedbacks: Long): ModelQualityDto {
        val windowDays = 30
        val activeVersion = jdbcClient.sql("SELECT version FROM model_versions WHERE is_active = TRUE ORDER BY id DESC LIMIT 1")
            .query(String::class.java).optional().orElse(null)

        val (scans, corrected) = jdbcClient.sql(
            """
            SELECT COUNT(*) AS total,
                   COALESCE(SUM(CASE WHEN predicted_category_id <> category_id THEN 1 ELSE 0 END), 0) AS corrected
            FROM scans
            WHERE deleted_at IS NULL AND created_at >= NOW() - INTERVAL '30 days'
            """.trimIndent()
        ).query { rs, _ -> rs.getLong("total") to rs.getLong("corrected") }.single()

        val byClass = jdbcClient.sql(
            """
            SELECT wc.code, wc.name, wc.color_hex,
                   COUNT(s.id) AS total,
                   COALESCE(SUM(CASE WHEN s.predicted_category_id <> s.category_id THEN 1 ELSE 0 END), 0) AS corrected
            FROM waste_categories wc
            LEFT JOIN scans s ON s.predicted_category_id = wc.id AND s.deleted_at IS NULL
                             AND s.created_at >= NOW() - INTERVAL '30 days'
            GROUP BY wc.id, wc.code, wc.name, wc.color_hex
            ORDER BY wc.id ASC
            """.trimIndent()
        ).query { rs, _ ->
            val t = rs.getLong("total")
            val c = rs.getLong("corrected")
            ClassAccuracyDto(
                classCode = rs.getString("code"),
                className = rs.getString("name"),
                color = rs.getString("color_hex") ?: "#2E7D32",
                scans = t,
                corrected = c,
                agreementRate = rate(t, c),
            )
        }.list()

        val versions = jdbcClient.sql(
            """
            SELECT mv.version, mv.is_active,
                   COUNT(s.id) AS total,
                   COALESCE(SUM(CASE WHEN s.predicted_category_id <> s.category_id THEN 1 ELSE 0 END), 0) AS corrected
            FROM model_versions mv
            LEFT JOIN scans s ON s.model_version_id = mv.id AND s.deleted_at IS NULL
            GROUP BY mv.id, mv.version, mv.is_active
            ORDER BY mv.id DESC
            LIMIT 5
            """.trimIndent()
        ).query { rs, _ ->
            val t = rs.getLong("total")
            val c = rs.getLong("corrected")
            ModelVersionQualityDto(
                version = rs.getString("version"),
                isActive = rs.getBoolean("is_active"),
                scans = t,
                corrected = c,
                agreementRate = rate(t, c),
            )
        }.list()

        val approvedUntrained = jdbcClient.sql(
            "SELECT COUNT(*) FROM scan_feedbacks WHERE review_status = 'approved' AND trained_model_version_id IS NULL AND holdout_model_version_id IS NULL"
        ).query(Long::class.java).single()

        return ModelQualityDto(
            activeVersion = activeVersion,
            windowDays = windowDays,
            scans = scans,
            corrected = corrected,
            agreementRate = rate(scans, corrected),
            byClass = byClass,
            versions = versions,
            feedbackPending = pendingFeedbacks,
            feedbackApprovedUntrained = approvedUntrained,
        )
    }
}
