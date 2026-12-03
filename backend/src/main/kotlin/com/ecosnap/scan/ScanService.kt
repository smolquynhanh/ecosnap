package com.ecosnap.scan

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.config.AppProperties
import com.ecosnap.storage.StorageService
import org.springframework.http.HttpStatus
import org.springframework.stereotype.Service
import org.springframework.transaction.annotation.Transactional
import org.springframework.web.multipart.MultipartFile
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeParseException

@Service
class ScanService(
    private val scanRepository: ScanRepository,
    private val categoryRepository: CategoryRepository,
    private val storageService: StorageService,
    private val properties: AppProperties,
) {

    @Transactional
    fun createScan(
        userId: Long,
        categoryCode: String,
        confidence: Double,
        modelVersion: String?,
        imageFile: MultipartFile,
    ): CreateScanResponse {
        val normalizedCode = categoryCode.trim()
        if (normalizedCode.isEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "MISSING_CATEGORY", "Thiếu category_code")
        }
        if (!confidence.isFinite() || confidence < 0.0 || confidence > 1.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONFIDENCE", "confidence phải là số từ 0 đến 1")
        }

        val category = categoryRepository.findIdAndNameByCode(normalizedCode)
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "category_code không tồn tại")

        val imagePath = storageService.saveScanImage(imageFile)
        val registeredHook = storageService.deleteOnRollback(imagePath)

        return try {
            scanRepository.lockCustomerPoints(userId)
                ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản người dùng mới có thể quét rác tích điểm")

            val todayCount = scanRepository.findTodayLimit(userId).scanCount
            val eligible = confidence >= properties.scan.minConfidence
            val underLimit = todayCount < properties.scan.dailyScanLimit
            val pointsEarned = if (eligible && underLimit) properties.scan.pointsPerScan else 0
            val dailyLimitReached = eligible && !underLimit

            val normalizedVersion = modelVersion?.trim()?.takeIf { it.isNotEmpty() }?.take(50)
            val scanId = scanRepository.insertScan(
                userId = userId,
                categoryId = category.id,
                confidence = confidence,
                modelVersion = normalizedVersion,
                imagePath = imagePath,
                pointsEarned = pointsEarned,
            )

            val saved = scanRepository.findScanWithUserPoints(scanId)
                ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không thể đọc lại bản ghi quét")

            CreateScanResponse(
                scan = saved.toDto(),
                totalPoints = saved.totalPoints ?: 0,
                lifetimePoints = saved.lifetimePoints ?: 0,
                dailyLimitReached = dailyLimitReached,
            )
        } catch (ex: Throwable) {
            if (!registeredHook) {
                storageService.deleteIfExists(imagePath)
            }
            throw ex
        }
    }

    fun listScans(
        userId: Long,
        page: Int,
        limit: Int,
        fromRaw: String?,
        toRaw: String?,
    ): PageResponse<ScanItemDto> {
        val safePage = page.coerceAtLeast(1)
        val safeLimit = limit.coerceIn(1, 100)
        val offset = (safePage - 1) * safeLimit
        val from = parseDateBoundary(fromRaw, isEndOfDay = false)
        val to = parseDateBoundary(toRaw, isEndOfDay = true)

        val total = scanRepository.countByUser(userId, from, to)
        val rows = scanRepository.listByUser(userId, safeLimit, offset, from, to)

        return PageResponse(
            page = safePage,
            limit = safeLimit,
            total = total,
            data = rows.map { it.toDto() },
        )
    }

    fun getScan(userId: Long, scanId: Long): ScanItemDto {
        val row = scanRepository.findByIdAndUserId(scanId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "SCAN_NOT_FOUND", "Không tìm thấy lần quét")
        return row.toDto()
    }

    @Transactional
    fun deleteScan(userId: Long, scanId: Long) {
        val customer = scanRepository.lockCustomerPoints(userId)
            ?: throw ApiException(HttpStatus.FORBIDDEN, "CUSTOMER_ONLY", "Chỉ tài khoản người dùng mới có thể thao tác lần quét")

        val existing = scanRepository.findByIdAndUserId(scanId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "SCAN_NOT_FOUND", "Không tìm thấy lần quét")

        if (existing.pointsEarned > 0 && customer.totalPoints < existing.pointsEarned) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "CANNOT_DELETE_SPENT_SCAN",
                "Không thể xóa lần quét vì số điểm nhận được từ lần quét này đã được dùng để đổi quà",
            )
        }

        val updated = scanRepository.softDelete(scanId, userId)
        if (updated == 0) {
            throw ApiException(HttpStatus.NOT_FOUND, "SCAN_NOT_FOUND", "Không tìm thấy lần quét")
        }
    }

    private fun parseDateBoundary(raw: String?, isEndOfDay: Boolean): LocalDateTime? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            LocalDateTime.parse(trimmed)
        } catch (_: DateTimeParseException) {
            try {
                val date = LocalDate.parse(trimmed)
                if (isEndOfDay) date.atTime(LocalTime.MAX) else date.atStartOfDay()
            } catch (_: DateTimeParseException) {
                throw ApiException(
                    HttpStatus.BAD_REQUEST,
                    "INVALID_DATE",
                    "Định dạng ngày phải là ISO-8601 (VD: 2026-12-03 hoặc 2026-12-03T10:15:30)",
                )
            }
        }
    }

    private fun ScanRepository.ScanRow.toDto(): ScanItemDto = ScanItemDto(
        id = id,
        category = ScanCategoryRef(code = categoryCode, name = categoryName),
        confidence = confidence,
        modelVersion = modelVersion,
        imageUrl = storageService.urlFor(imagePath),
        pointsEarned = pointsEarned,
        createdAt = createdAt,
    )
}
