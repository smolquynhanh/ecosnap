package com.ecosnap.feedback

import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import java.sql.ResultSet
import java.time.LocalDateTime

@Repository
class FeedbackRepository(
    private val jdbcClient: JdbcClient,
) {
    data class FeedbackRow(
        val id: Long,
        val scanId: Long,
        val userId: Long,
        val imagePath: String?,
        val confidence: Double,
        val modelVersion: String?,
        val predictedCategoryId: Long,
        val predictedCode: String,
        val predictedName: String,
        val suggestedCategoryId: Long,
        val suggestedCode: String,
        val suggestedName: String,
        val verifiedCategoryId: Long?,
        val verifiedCode: String?,
        val verifiedName: String?,
        val note: String?,
        val reviewStatus: String,
        val trainedModelVersion: String?,
        val holdoutModelVersion: String? = null,
        val reviewedAt: LocalDateTime?,
        val createdAt: LocalDateTime,
    )

    data class ExportSample(
        val feedbackId: Long,
        val scanId: Long,
        val imagePath: String,
        val predictedCode: String,
        val suggestedCode: String,
        val verifiedCode: String,
        val confidence: Double,
        val modelVersion: String?,
        val createdAt: LocalDateTime,
    )

    private val baseSelect = """
        SELECT f.id, f.scan_id, f.user_id, s.image_path, s.confidence, mv.version AS model_version,
               f.predicted_category_id, pc.code AS predicted_code, pc.name AS predicted_name,
               f.suggested_category_id, sc.code AS suggested_code, sc.name AS suggested_name,
               f.verified_category_id, vc.code AS verified_code, vc.name AS verified_name,
               f.note, f.review_status, tmv.version AS trained_model_version, hmv.version AS holdout_model_version, f.reviewed_at, f.created_at
        FROM scan_feedbacks f
        JOIN scans s ON s.id = f.scan_id
        LEFT JOIN model_versions mv  ON mv.id = s.model_version_id
        LEFT JOIN model_versions hmv ON hmv.id = f.holdout_model_version_id
        LEFT JOIN model_versions tmv ON tmv.id = f.trained_model_version_id
        JOIN waste_categories pc ON pc.id = f.predicted_category_id
        JOIN waste_categories sc ON sc.id = f.suggested_category_id
        LEFT JOIN waste_categories vc ON vc.id = f.verified_category_id
    """.trimIndent()

    fun insertFeedback(
        scanId: Long,
        userId: Long,
        predictedCategoryId: Long,
        suggestedCategoryId: Long,
        note: String?,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO scan_feedbacks (scan_id, user_id, predicted_category_id, suggested_category_id, note)
            VALUES (:scanId, :userId, :predictedCategoryId, :suggestedCategoryId, :note)
            RETURNING id
            """.trimIndent()
        )
            .param("scanId", scanId)
            .param("userId", userId)
            .param("predictedCategoryId", predictedCategoryId)
            .param("suggestedCategoryId", suggestedCategoryId)
            .param("note", note)
            .query(Long::class.java)
            .single()

    fun findById(id: Long): FeedbackRow? =
        jdbcClient.sql("$baseSelect WHERE f.id = :id LIMIT 1")
            .param("id", id)
            .query { rs, _ -> mapFeedbackRow(rs) }
            .optional()
            .orElse(null)

    fun lockById(id: Long): FeedbackRow? =
        jdbcClient.sql("$baseSelect WHERE f.id = :id FOR UPDATE OF f")
            .param("id", id)
            .query { rs, _ -> mapFeedbackRow(rs) }
            .optional()
            .orElse(null)

    fun countByUser(userId: Long): Long =
        jdbcClient.sql("SELECT COUNT(*) FROM scan_feedbacks WHERE user_id = :userId")
            .param("userId", userId)
            .query(Long::class.java)
            .single()

    fun listByUser(userId: Long, limit: Int, offset: Int): List<FeedbackRow> =
        jdbcClient.sql(
            """
            $baseSelect
            WHERE f.user_id = :userId
            ORDER BY f.created_at DESC, f.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("userId", userId)
            .param("limit", limit)
            .param("offset", offset)
            .query { rs, _ -> mapFeedbackRow(rs) }
            .list()

    fun countAdmin(status: String?, onlyUntrained: Boolean): Long {
        val where = buildAdminFilter(status, onlyUntrained)
        // Không lọc scans.deleted_at: khách xóa lần quét không rút lại mẫu báo sai (ảnh vẫn được giữ trên đĩa)
        var spec = jdbcClient.sql(
            "SELECT COUNT(*) FROM scan_feedbacks f WHERE 1 = 1$where"
        )
        if (status != null) spec = spec.param("status", status)
        return spec.query(Long::class.java).single()
    }

    fun listAdmin(status: String?, onlyUntrained: Boolean, limit: Int, offset: Int): List<FeedbackRow> {
        val where = buildAdminFilter(status, onlyUntrained)
        var spec = jdbcClient.sql(
            """
            $baseSelect
            WHERE 1 = 1$where
            ORDER BY f.created_at DESC, f.id DESC
            LIMIT :limit OFFSET :offset
            """.trimIndent()
        )
            .param("limit", limit)
            .param("offset", offset)
        if (status != null) spec = spec.param("status", status)
        return spec.query { rs, _ -> mapFeedbackRow(rs) }.list()
    }

    fun isAdminProfilePresent(adminUserId: Long): Boolean =
        jdbcClient.sql("SELECT COUNT(*) FROM admins WHERE user_id = :userId")
            .param("userId", adminUserId)
            .query(Long::class.java)
            .single() > 0

    fun insertAuditLog(
        adminId: Long,
        action: String,
        targetTable: String,
        targetId: Long,
        detailJson: String,
    ) {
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

    fun updateReview(
        feedbackId: Long,
        reviewStatus: String,
        verifiedCategoryId: Long?,
        adminUserId: Long,
    ): Int =
        jdbcClient.sql(
            """
            UPDATE scan_feedbacks
            SET review_status = :reviewStatus,
                verified_category_id = :verifiedCategoryId,
                reviewed_by = :reviewedBy,
                reviewed_at = NOW()
            WHERE id = :id AND review_status = 'pending'
            """.trimIndent()
        )
            .param("reviewStatus", reviewStatus)
            .param("verifiedCategoryId", verifiedCategoryId)
            .param("reviewedBy", adminUserId)
            .param("id", feedbackId)
            .update()

    fun findApprovedForExport(onlyUntrained: Boolean, limit: Int, afterId: Long = 0): List<ExportSample> {
        val untrainedClause = if (onlyUntrained) " AND f.trained_model_version_id IS NULL AND f.holdout_model_version_id IS NULL" else ""
        return jdbcClient.sql(
            """
            SELECT f.id AS feedback_id, s.id AS scan_id, s.image_path,
                   pc.code AS predicted_code, sc.code AS suggested_code, vc.code AS verified_code,
                   s.confidence, mv.version AS model_version, s.created_at
            FROM scan_feedbacks f
            JOIN scans s ON s.id = f.scan_id
            LEFT JOIN model_versions mv ON mv.id = s.model_version_id
            JOIN waste_categories pc ON pc.id = f.predicted_category_id
            JOIN waste_categories sc ON sc.id = f.suggested_category_id
            JOIN waste_categories vc ON vc.id = f.verified_category_id
            WHERE f.review_status = 'approved'
              AND f.id > :afterId AND s.image_path IS NOT NULL$untrainedClause
            ORDER BY f.id ASC
            LIMIT :limit
            """.trimIndent()
        )
            .param("limit", limit)
            .param("afterId", afterId)
            .query { rs, _ ->
                ExportSample(
                    feedbackId = rs.getLong("feedback_id"),
                    scanId = rs.getLong("scan_id"),
                    imagePath = rs.getString("image_path"),
                    predictedCode = rs.getString("predicted_code"),
                    suggestedCode = rs.getString("suggested_code"),
                    verifiedCode = rs.getString("verified_code"),
                    confidence = rs.getDouble("confidence"),
                    modelVersion = rs.getString("model_version"),
                    createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
                )
            }
            .list()
    }

    fun markTrained(feedbackIds: List<Long>, modelVersionId: Long, holdout: Boolean = false): Int {
        val column = if (holdout) "holdout_model_version_id" else "trained_model_version_id"
        return jdbcClient.sql(
            """
            UPDATE scan_feedbacks
            SET $column = :modelVersionId
            WHERE review_status = 'approved'
              AND trained_model_version_id IS NULL AND holdout_model_version_id IS NULL
              AND id IN (:ids)
            """.trimIndent()
        )
            .param("modelVersionId", modelVersionId)
            .param("ids", feedbackIds)
            .update()
    }

    private fun buildAdminFilter(status: String?, onlyUntrained: Boolean): String = buildString {
        if (status != null) append(" AND f.review_status = :status")
        if (onlyUntrained) append(" AND f.trained_model_version_id IS NULL AND f.holdout_model_version_id IS NULL")
    }

    private fun mapFeedbackRow(rs: ResultSet): FeedbackRow {
        val verifiedId = rs.getObject("verified_category_id")?.let { (it as Number).toLong() }
        return FeedbackRow(
            id = rs.getLong("id"),
            scanId = rs.getLong("scan_id"),
            userId = rs.getLong("user_id"),
            imagePath = rs.getString("image_path"),
            confidence = rs.getDouble("confidence"),
            modelVersion = rs.getString("model_version"),
            predictedCategoryId = rs.getLong("predicted_category_id"),
            predictedCode = rs.getString("predicted_code"),
            predictedName = rs.getString("predicted_name"),
            suggestedCategoryId = rs.getLong("suggested_category_id"),
            suggestedCode = rs.getString("suggested_code"),
            suggestedName = rs.getString("suggested_name"),
            verifiedCategoryId = verifiedId,
            verifiedCode = rs.getString("verified_code"),
            verifiedName = rs.getString("verified_name"),
            note = rs.getString("note"),
            reviewStatus = rs.getString("review_status"),
            trainedModelVersion = rs.getString("trained_model_version"),
            holdoutModelVersion = rs.getString("holdout_model_version"),
            reviewedAt = rs.getTimestamp("reviewed_at")?.toLocalDateTime(),
            createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
        )
    }
}
