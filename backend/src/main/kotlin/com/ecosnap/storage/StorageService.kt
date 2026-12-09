package com.ecosnap.storage

import com.ecosnap.common.ApiException
import com.ecosnap.config.AppProperties
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.support.TransactionSynchronization
import org.springframework.transaction.support.TransactionSynchronizationManager
import org.springframework.web.multipart.MultipartFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.UUID

interface StorageService {
    fun prepareScanImage(file: MultipartFile): PreparedScanImage
    fun savePreparedScanImage(prepared: PreparedScanImage): String
    fun saveScanImage(file: MultipartFile): String = savePreparedScanImage(prepareScanImage(file))
    fun saveAvatarImage(file: MultipartFile): String = savePreparedScanImage(prepareScanImage(file))
    fun saveModelFile(file: MultipartFile, version: String): StoredModelFile
    fun readBytes(relativeKey: String): ByteArray?
    fun deleteIfExists(relativeKey: String?)
    fun urlFor(relativeKey: String?): String?

    /**
     * Đăng ký xóa file đã lưu nếu transaction hiện tại bị rollback.
     * Trả về false nếu không có Spring transaction synchronization đang hoạt động.
     */
    fun deleteOnRollback(relativeKey: String): Boolean {
        if (!TransactionSynchronizationManager.isSynchronizationActive()) return false
        TransactionSynchronizationManager.registerSynchronization(
            object : TransactionSynchronization {
                override fun afterCompletion(status: Int) {
                    if (status != TransactionSynchronization.STATUS_COMMITTED) {
                        deleteIfExists(relativeKey)
                    }
                }
            }
        )
        return true
    }

    data class PreparedScanImage(
        val bytes: ByteArray,
        val extension: String,
        val sha256: String,
    )

    data class StoredModelFile(
        val relativeKey: String,
        val sha256: String,
    )
}

@Service
class LocalStorageService(
    private val properties: AppProperties,
) : StorageService {

    private val rootDir: Path by lazy {
        Paths.get(properties.uploadDir).toAbsolutePath().normalize()
    }

    override fun prepareScanImage(file: MultipartFile): StorageService.PreparedScanImage {
        if (file.isEmpty) {
            throw ApiException(HttpStatus.BAD_REQUEST, "IMAGE_REQUIRED", "Thiếu file ảnh (field \"image\")")
        }

        val maxBytes = properties.scan.maxImageMb.toLong() * 1024L * 1024L
        if (file.size > maxBytes) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "UPLOAD_ERROR",
                "Ảnh quá lớn (tối đa ${properties.scan.maxImageMb} MB)",
            )
        }

        val bytes = file.bytes
        val ext = resolveImageExtension(file.contentType, bytes)
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_FILE_TYPE", "Chỉ chấp nhận ảnh JPEG hoặc PNG")

        return StorageService.PreparedScanImage(
            bytes = bytes,
            extension = ext,
            sha256 = sha256Hex(bytes),
        )
    }

    override fun savePreparedScanImage(prepared: StorageService.PreparedScanImage): String {
        val scansDir = rootDir.resolve("scans").normalize()
        Files.createDirectories(scansDir)

        val filename = "${UUID.randomUUID()}${prepared.extension}"
        Files.write(scansDir.resolve(filename), prepared.bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        return "scans/$filename"
    }

    override fun saveAvatarImage(file: MultipartFile): String {
        val prepared = prepareScanImage(file)
        val avatarsDir = rootDir.resolve("avatars").normalize()
        Files.createDirectories(avatarsDir)

        val filename = "${UUID.randomUUID()}${prepared.extension}"
        Files.write(avatarsDir.resolve(filename), prepared.bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)
        return "avatars/$filename"
    }

    override fun saveModelFile(file: MultipartFile, version: String): StorageService.StoredModelFile {
        if (file.isEmpty) {
            throw ApiException(HttpStatus.BAD_REQUEST, "MODEL_FILE_REQUIRED", "Thiếu file .tflite")
        }
        val originalName = file.originalFilename ?: ""
        if (!originalName.lowercase().endsWith(".tflite")) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_MODEL_FILE", "Chỉ chấp nhận file định dạng .tflite")
        }

        val safeVersion = version.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "model" }
        val modelsDir = rootDir.resolve("models").normalize()
        Files.createDirectories(modelsDir)

        val bytes = file.bytes
        val filename = "${safeVersion}_${UUID.randomUUID()}.tflite"
        Files.write(modelsDir.resolve(filename), bytes, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)

        return StorageService.StoredModelFile(
            relativeKey = "models/$filename",
            sha256 = sha256Hex(bytes),
        )
    }

    override fun readBytes(relativeKey: String): ByteArray? {
        val target = resolveSafe(relativeKey)
        return if (Files.isRegularFile(target)) Files.readAllBytes(target) else null
    }

    override fun deleteIfExists(relativeKey: String?) {
        if (relativeKey.isNullOrBlank()) return
        runCatching {
            val target = resolveSafe(relativeKey)
            Files.deleteIfExists(target)
        }
    }

    override fun urlFor(relativeKey: String?): String? =
        relativeKey?.takeIf { it.isNotBlank() }?.let { "${properties.normalizedBaseUrl()}/uploads/$it" }

    private fun resolveSafe(relativeKey: String): Path {
        val resolved = rootDir.resolve(relativeKey).normalize()
        if (!resolved.startsWith(rootDir)) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_PATH", "Đường dẫn tệp không hợp lệ")
        }
        return resolved
    }

    private fun resolveImageExtension(contentType: String?, bytes: ByteArray): String? {
        val allowedMime = contentType == "image/jpeg" || contentType == "image/png"
        if (!allowedMime) return null
        return when {
            isJpeg(bytes) && contentType == "image/jpeg" -> ".jpg"
            isPng(bytes) && contentType == "image/png" -> ".png"
            else -> null
        }
    }

    private fun isJpeg(b: ByteArray): Boolean =
        b.size >= 3 && b[0] == 0xFF.toByte() && b[1] == 0xD8.toByte() && b[2] == 0xFF.toByte()

    private fun isPng(b: ByteArray): Boolean =
        b.size >= 8 &&
            b[0] == 0x89.toByte() &&
            b[1] == 0x50.toByte() &&
            b[2] == 0x4E.toByte() &&
            b[3] == 0x47.toByte() &&
            b[4] == 0x0D.toByte() &&
            b[5] == 0x0A.toByte() &&
            b[6] == 0x1A.toByte() &&
            b[7] == 0x0A.toByte()

    private fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256")
            .digest(bytes)
            .joinToString("") { "%02x".format(it) }
}
