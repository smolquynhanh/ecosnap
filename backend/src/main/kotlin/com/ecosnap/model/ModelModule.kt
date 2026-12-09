package com.ecosnap.model

import com.ecosnap.common.ApiException
import com.ecosnap.storage.StorageService
import org.springframework.dao.DuplicateKeyException
import org.springframework.http.HttpStatus
import org.springframework.http.MediaType
import org.springframework.http.ResponseEntity
import org.springframework.jdbc.core.simple.JdbcClient
import org.springframework.stereotype.Repository
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.bind.annotation.GetMapping
import org.springframework.web.bind.annotation.PostMapping
import org.springframework.web.bind.annotation.RequestMapping
import org.springframework.web.bind.annotation.RequestParam
import org.springframework.web.bind.annotation.RequestPart
import org.springframework.web.bind.annotation.RestController
import org.springframework.web.multipart.MultipartFile
import java.sql.ResultSet
import java.time.LocalDateTime

data class ModelVersionDto(
    val id: Long,
    val version: String,
    val architecture: String,
    val runtime: String,
    val downloadUrl: String?,
    val sha256: String?,
    val notes: String?,
    val isActive: Boolean,
    val createdAt: LocalDateTime,
)

@Repository
class ModelRepository(
    private val jdbcClient: JdbcClient,
) {
    data class ModelRow(
        val id: Long,
        val version: String,
        val architecture: String,
        val runtime: String,
        val filePath: String?,
        val sha256: String?,
        val notes: String?,
        val isActive: Boolean,
        val createdAt: LocalDateTime,
    )

    fun findActive(): ModelRow? =
        jdbcClient.sql(
            """
            SELECT id, version, architecture, runtime, file_path, sha256, notes, is_active, created_at
            FROM model_versions
            WHERE is_active = TRUE
            ORDER BY id DESC
            LIMIT 1
            """.trimIndent()
        )
            .query { rs, _ -> mapRow(rs) }
            .optional()
            .orElse(null)

    fun findAll(): List<ModelRow> =
        jdbcClient.sql(
            """
            SELECT id, version, architecture, runtime, file_path, sha256, notes, is_active, created_at
            FROM model_versions
            ORDER BY created_at DESC, id DESC
            """.trimIndent()
        )
            .query { rs, _ -> mapRow(rs) }
            .list()

    fun findById(id: Long): ModelRow? =
        jdbcClient.sql(
            """
            SELECT id, version, architecture, runtime, file_path, sha256, notes, is_active, created_at
            FROM model_versions
            WHERE id = :id
            LIMIT 1
            """.trimIndent()
        )
            .param("id", id)
            .query { rs, _ -> mapRow(rs) }
            .optional()
            .orElse(null)

    fun findIdByVersion(version: String): Long? =
        jdbcClient.sql("SELECT id FROM model_versions WHERE version = :version LIMIT 1")
            .param("version", version)
            .query { rs, _ -> rs.getLong("id") }
            .optional()
            .orElse(null)

    fun deactivateAll() {
        jdbcClient.sql("UPDATE model_versions SET is_active = FALSE WHERE is_active = TRUE").update()
    }

    fun insert(
        version: String,
        architecture: String,
        runtime: String,
        filePath: String?,
        sha256: String?,
        notes: String?,
        isActive: Boolean,
    ): Long =
        jdbcClient.sql(
            """
            INSERT INTO model_versions (version, architecture, runtime, file_path, sha256, notes, is_active)
            VALUES (:version, :architecture, :runtime, :filePath, :sha256, :notes, :isActive)
            RETURNING id
            """.trimIndent()
        )
            .param("version", version)
            .param("architecture", architecture)
            .param("runtime", runtime)
            .param("filePath", filePath)
            .param("sha256", sha256)
            .param("notes", notes)
            .param("isActive", isActive)
            .query(Long::class.java)
            .single()

    private fun mapRow(rs: ResultSet): ModelRow = ModelRow(
        id = rs.getLong("id"),
        version = rs.getString("version"),
        architecture = rs.getString("architecture"),
        runtime = rs.getString("runtime"),
        filePath = rs.getString("file_path"),
        sha256 = rs.getString("sha256"),
        notes = rs.getString("notes"),
        isActive = rs.getBoolean("is_active"),
        createdAt = rs.getTimestamp("created_at").toLocalDateTime(),
    )
}

@Service
class ModelService(
    private val modelRepository: ModelRepository,
    private val storageService: StorageService,
) {

    fun getLatestActive(): ModelVersionDto =
        modelRepository.findActive()?.toDto()
            ?: throw ApiException(HttpStatus.NOT_FOUND, "MODEL_NOT_FOUND", "Chưa có phiên bản model nào được kích hoạt")

    fun listAll(): List<ModelVersionDto> = modelRepository.findAll().map { it.toDto() }

    @Transactional
    fun publishVersion(
        version: String,
        architecture: String,
        runtime: String,
        notes: String?,
        activate: Boolean,
        modelFile: MultipartFile?,
    ): ModelVersionDto {
        val cleanVersion = version.trim()
        if (cleanVersion.isEmpty() || cleanVersion.length > 50) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_VERSION", "version hợp lệ từ 1–50 ký tự")
        }
        if (modelRepository.findIdByVersion(cleanVersion) != null) {
            throw ApiException(HttpStatus.CONFLICT, "MODEL_VERSION_EXISTS", "Phiên bản model đã tồn tại")
        }

        val stored = modelFile?.takeIf { !it.isEmpty }?.let {
            storageService.saveModelFile(it, cleanVersion)
        }
        val registeredHook = stored?.let { storageService.deleteOnRollback(it.relativeKey) } ?: false

        return try {
            if (activate) {
                modelRepository.deactivateAll()
            }
            val id = try {
                modelRepository.insert(
                    version = cleanVersion,
                    architecture = architecture.trim().ifEmpty { "MobileNetV3" },
                    runtime = runtime.trim().ifEmpty { "MediaPipe" },
                    filePath = stored?.relativeKey,
                    sha256 = stored?.sha256,
                    notes = notes?.trim()?.takeIf { it.isNotEmpty() },
                    isActive = activate,
                )
            } catch (_: DuplicateKeyException) {
                throw ApiException(HttpStatus.CONFLICT, "MODEL_VERSION_EXISTS", "Phiên bản model đã tồn tại")
            }

            modelRepository.findById(id)?.toDto()
                ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không tải được phiên bản model vừa tạo")
        } catch (ex: Throwable) {
            if (!registeredHook) {
                storageService.deleteIfExists(stored?.relativeKey)
            }
            throw ex
        }
    }

    private fun ModelRepository.ModelRow.toDto(): ModelVersionDto = ModelVersionDto(
        id = id,
        version = version,
        architecture = architecture,
        runtime = runtime,
        downloadUrl = storageService.urlFor(filePath),
        sha256 = sha256,
        notes = notes,
        isActive = isActive,
        createdAt = createdAt,
    )
}

@RestController
@RequestMapping("/api/v1/models")
class ModelController(
    private val modelService: ModelService,
) {
    @GetMapping("/latest")
    fun latest(): ModelVersionDto = modelService.getLatestActive()
}

@RestController
@RequestMapping("/api/v1/admin/models")
class AdminModelController(
    private val modelService: ModelService,
) {
    @GetMapping
    fun list(): List<ModelVersionDto> = modelService.listAll()

    @PostMapping(consumes = [MediaType.MULTIPART_FORM_DATA_VALUE])
    fun publish(
        @RequestParam("version") version: String,
        @RequestParam("architecture", defaultValue = "MobileNetV3") architecture: String,
        @RequestParam("runtime", defaultValue = "MediaPipe") runtime: String,
        @RequestParam("notes", required = false) notes: String?,
        @RequestParam("activate", defaultValue = "true") activate: Boolean,
        @RequestPart("file", required = false) file: MultipartFile?,
    ): ResponseEntity<ModelVersionDto> =
        ResponseEntity.status(HttpStatus.CREATED)
            .body(modelService.publishVersion(version, architecture, runtime, notes, activate, file))
}
