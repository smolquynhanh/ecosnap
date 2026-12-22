package com.ecosnap.admin

import com.ecosnap.common.ApiException
import org.springframework.http.HttpStatus
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PathVariable
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RestController

data class DbTableDto(
    val name: String,
    val rowCount: Long,
)

data class DbColumnDto(
    val name: String,
    val type: String,
    val primaryKey: Boolean,
    /** Cột bí mật (mật khẩu, token, OTP...): chỉ báo có tồn tại, không bao giờ trả giá trị */
    val masked: Boolean,
)

data class DbTablePageDto(
    val table: String,
    val page: Int,
    val limit: Int,
    val total: Long,
    val columns: List<DbColumnDto>,
    val rows: List<List<String?>>,
)

/**
 * Xem dữ liệu các bảng cho trang quản trị web. Chỉ đọc: mọi thay đổi phải đi qua API nghiệp vụ
 * để giữ đúng ràng buộc, sổ cái điểm và audit_logs.
 */
@Service
class DatabaseBrowserService(
    private val jdbcClient: JdbcClient,
) {
    @Transactional(readOnly = true)
    fun listTables(): List<DbTableDto> =
        tableNames().map { DbTableDto(it, countRows(it)) }

    @Transactional(readOnly = true)
    fun readTable(table: String, page: Int, limit: Int): DbTablePageDto {
        // Tên bảng không truyền được qua tham số SQL nên bắt buộc khớp danh sách lấy từ information_schema
        if (table !in tableNames()) {
            throw ApiException(HttpStatus.NOT_FOUND, "TABLE_NOT_FOUND", "Không tìm thấy bảng dữ liệu")
        }
        val safePage = page.coerceIn(1, 1_000_000)
        val safeLimit = limit.coerceIn(1, 100)
        val columns = columnsOf(table)

        val selectList = columns.joinToString(", ") {
            if (it.masked) {
                "CASE WHEN ${quote(it.name)} IS NULL THEN NULL ELSE '$MASK' END"
            } else {
                "LEFT(${quote(it.name)}::text, $MAX_CELL_CHARS)"
            }
        }
        val orderBy = columns.filter { it.primaryKey }
            .joinToString(", ") { "${quote(it.name)} DESC" }
            .ifEmpty { "1" }

        val rows = jdbcClient.sql("SELECT $selectList FROM public.${quote(table)} ORDER BY $orderBy LIMIT :limit OFFSET :offset")
            .param("limit", safeLimit)
            .param("offset", (safePage - 1) * safeLimit.toLong())
            .query { rs, _ -> columns.indices.map { rs.getString(it + 1) } }
            .list()

        return DbTablePageDto(table, safePage, safeLimit, countRows(table), columns, rows)
    }

    private fun tableNames(): List<String> =
        jdbcClient.sql(
            """
            SELECT table_name FROM information_schema.tables
            WHERE table_schema = 'public' AND table_type = 'BASE TABLE'
            ORDER BY table_name
            """.trimIndent()
        ).query(String::class.java).list().filterNotNull()

    private fun columnsOf(table: String): List<DbColumnDto> =
        jdbcClient.sql(
            """
            SELECT c.column_name, c.data_type,
                   EXISTS (
                       SELECT 1
                       FROM information_schema.table_constraints tc
                       JOIN information_schema.key_column_usage k
                         ON k.constraint_name = tc.constraint_name
                        AND k.table_schema = tc.table_schema
                        AND k.table_name = tc.table_name
                       WHERE tc.constraint_type = 'PRIMARY KEY'
                         AND tc.table_schema = 'public'
                         AND tc.table_name = c.table_name
                         AND k.column_name = c.column_name
                   ) AS is_pk
            FROM information_schema.columns c
            WHERE c.table_schema = 'public' AND c.table_name = :table
            ORDER BY c.ordinal_position
            """.trimIndent()
        )
            .param("table", table)
            .query { rs, _ ->
                val name = rs.getString("column_name")
                DbColumnDto(name, rs.getString("data_type"), rs.getBoolean("is_pk"), isSecret(table, name))
            }
            .list()

    private fun countRows(table: String): Long =
        jdbcClient.sql("SELECT COUNT(*) FROM public.${quote(table)}").query(Long::class.java).single()

    private fun quote(identifier: String) = "\"" + identifier.replace("\"", "\"\"") + "\""

    companion object {
        const val MASK = "••••••"
        private const val MAX_CELL_CHARS = 300
        private val SECRET_NAME = Regex("password|token|secret|_hash$", RegexOption.IGNORE_CASE)

        // Email có thể chứa OTP, mã QR hoặc mật khẩu cấp cho quản lý trạm
        private val SECRET_COLUMNS = setOf("email_codes.code", "email_codes.body")

        fun isSecret(table: String, column: String): Boolean =
            SECRET_NAME.containsMatchIn(column) || "$table.$column" in SECRET_COLUMNS
    }
}

@RestController
@RequestMapping("/api/v1/admin/database")
class DatabaseBrowserController(
    private val service: DatabaseBrowserService,
) {
    @GetMapping("/tables")
    fun tables(): List<DbTableDto> = service.listTables()

    @GetMapping("/tables/{table}")
    fun rows(
        @PathVariable table: String,
        @RequestParam(defaultValue = "1") page: Int,
        @RequestParam(defaultValue = "25") limit: Int,
    ): DbTablePageDto = service.readTable(table, page, limit)
}
