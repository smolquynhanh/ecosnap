package com.ecosnap.scan

import com.ecosnap.catalog.CategoryRepository
import com.ecosnap.common.ApiException
import com.ecosnap.common.PageResponse
import com.ecosnap.config.AppProperties
import com.ecosnap.ledger.PointLedgerService
import com.ecosnap.model.ModelRepository
import com.ecosnap.storage.StorageService
import org.springframework.dao.DuplicateKeyException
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
    private val modelRepository: ModelRepository,
    private val pointLedgerService: PointLedgerService,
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
        confirmed: Boolean = true,
    ): CreateScanResponse = createScanWithPrediction(
        userId = userId,
        categoryCode = categoryCode,
        confidence = confidence,
        modelVersion = modelVersion,
        imageFile = imageFile,
        confirmed = confirmed,
        predictedCategoryCode = null,
    )

    @Transactional
    fun createScanWithPrediction(
        userId: Long,
        categoryCode: String,
        confidence: Double,
        modelVersion: String?,
        imageFile: MultipartFile,
        confirmed: Boolean = true,
        predictedCategoryCode: String? = null,
    ): CreateScanResponse {
        val normalizedCode = categoryCode.trim()
        if (normalizedCode.isEmpty()) {
            throw ApiException(HttpStatus.BAD_REQUEST, "MISSING_CATEGORY", "Thiếu category_code")
        }
        val normalizedConfidence = confidence
        if (!normalizedConfidence.isFinite() || normalizedConfidence < 0.0 || normalizedConfidence > 1.0) {
            throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_CONFIDENCE", "confidence phải là số từ 0 đến 1")
        }

        // Kiểm tra ảnh trước khi khóa (không chạm DB) để không giữ khóa dòng trong lúc đọc byte ảnh
        val preparedImage = storageService.prepareScanImage(imageFile)

        // BẮT BUỘC khóa dòng customers (FOR UPDATE) TRƯỚC khi đọc daily_scan_limits / scans.
        // Ở mức cô lập READ COMMITTED mặc định của PostgreSQL, các request song song của cùng một khách
        // phải chờ khóa này rồi mới đọc dữ liệu mới nhất đã commit, đảm bảo không vượt hạn mức ngày.
        val currentBalance = pointLedgerService.lockBalanceOrThrow(
            userId = userId,
            forbiddenMessage = "Chỉ tài khoản người dùng mới có thể quét rác tích điểm",
        )

        val category = categoryRepository.findIdAndNameByCode(normalizedCode)
            ?: throw ApiException(HttpStatus.BAD_REQUEST, "INVALID_CATEGORY", "category_code không tồn tại")

        val todayLimit = scanRepository.findTodayLimit(userId)
        if (todayLimit.scanCount >= properties.scan.dailyUploadLimit) {
            throw ApiException(
                HttpStatus.TOO_MANY_REQUESTS,
                "DAILY_UPLOAD_LIMIT_REACHED",
                "Bạn đã đạt giới hạn tối đa ${properties.scan.dailyUploadLimit} lần tải ảnh trong ngày",
            )
        }

        if (scanRepository.existsByImageSha256(preparedImage.sha256)) {
            throw ApiException(
                HttpStatus.CONFLICT,
                "DUPLICATE_IMAGE",
                "Ảnh này đã được sử dụng để quét trước đó, vui lòng chụp ảnh mới",
            )
        }

        val predCode = predictedCategoryCode?.trim()?.takeIf { it.isNotEmpty() && it != normalizedCode }
        val predCat = predCode?.let { categoryRepository.findIdAndNameByCode(it) }
        val predictedCategoryId = predCat?.id ?: category.id

        // Chống cày điểm khi khách tự đổi chip sang nhóm điểm cao (VD: Pin 20đ): chặn trần theo min(điểm_nhãn_AI, điểm_nhãn_chọn)
        val selectedPts = category.rewardPoints.takeIf { it > 0 } ?: properties.scan.pointsPerScan
        val rewardForCategory = if (predCat != null && predCat.id != category.id) {
            val aiPts = predCat.rewardPoints.takeIf { it > 0 } ?: properties.scan.pointsPerScan
            minOf(selectedPts, aiPts)
        } else {
            selectedPts
        }
        val eligible = confirmed && normalizedConfidence >= properties.scan.minConfidence
        val underLimit = todayLimit.rewardedCount < properties.scan.dailyScanLimit
        val pointsEarned = if (eligible && underLimit) rewardForCategory else 0
        val dailyLimitReached = eligible && !underLimit

        val imagePath = storageService.savePreparedScanImage(preparedImage)
        val registeredHook = storageService.deleteOnRollback(imagePath)

        return try {
            val normalizedVersion = modelVersion?.trim()?.takeIf { it.isNotEmpty() }?.take(50)
            val modelVersionId = normalizedVersion?.let { modelRepository.findIdByVersion(it) }

            val scanId = try {
                scanRepository.insertScan(
                    userId = userId,
                    categoryId = category.id,
                    confidence = normalizedConfidence,
                    modelVersionId = modelVersionId,
                    imagePath = imagePath,
                    imageSha256 = preparedImage.sha256,
                    pointsEarned = pointsEarned,
                    predictedCategoryId = predictedCategoryId,
                )
            } catch (_: DuplicateKeyException) {
                throw ApiException(
                    HttpStatus.CONFLICT,
                    "DUPLICATE_IMAGE",
                    "Ảnh này đã được sử dụng để quét trước đó, vui lòng chụp ảnh mới",
                )
            }

            // Nếu người dùng chạm chip chọn lại loại rác khác với dự đoán AI ban đầu -> lưu vào scan_feedbacks (khớp khóa ngoại 3 cột)
            if (predCat != null && predCat.id != category.id) {
                scanRepository.insertAutoFeedbackIfCorrected(scanId, userId, predCat.id, category.id)
            }

            scanRepository.recordDailyScanUsage(userId, pointsEarned)

            val finalBalance = if (pointsEarned > 0) {
                pointLedgerService.apply(
                    userId = userId,
                    delta = pointsEarned,
                    reason = "scan_reward",
                    refTable = "scans",
                    refId = scanId,
                    note = "Quét rác: ${category.name}",
                    affectLifetime = true,
                )
            } else {
                currentBalance
            }

            val saved = scanRepository.findById(scanId)
                ?: throw ApiException(HttpStatus.INTERNAL_SERVER_ERROR, "INTERNAL_ERROR", "Không thể đọc lại bản ghi quét")

            val newScansToday = todayLimit.rewardedCount + (if (pointsEarned > 0) 1 else 0)
            CreateScanResponse(
                scan = saved.toDto(),
                totalPoints = finalBalance.totalPoints,
                lifetimePoints = finalBalance.lifetimePoints,
                dailyLimitReached = dailyLimitReached,
                scansToday = newScansToday,
                dailyLimit = properties.scan.dailyScanLimit,
            )
        } catch (ex: Throwable) {
            if (!registeredHook) {
                storageService.deleteIfExists(imagePath)
            }
            throw ex
        }
    }

    @Transactional(readOnly = true)
    fun getScanStats(userId: Long, range: String = "week"): ScanStatsResponse {
        val safeRange = if (range == "month") "month" else "week"
        val days = if (safeRange == "month") 30 else 7
        val categories = scanRepository.findConfirmedCategoryStats(userId)
        val todayLimit = scanRepository.findTodayLimit(userId)
        val daily = scanRepository.findDailySeries(userId, days)
        val byClass = scanRepository.findClassBreakdownInDays(userId, days)

        return ScanStatsResponse(
            range = safeRange,
            totalPoints = daily.sumOf { it.points },
            totalScans = daily.sumOf { it.scans },
            totalConfirmedScans = categories.sumOf { it.confirmedCount },
            todayRewardedScans = todayLimit.rewardedCount,
            dailyScanLimit = properties.scan.dailyScanLimit,
            categories = categories,
            daily = daily,
            byClass = byClass,
        )
    }

    @Transactional(readOnly = true)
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

    @Transactional(readOnly = true)
    fun getScan(userId: Long, scanId: Long): ScanItemDto {
        val row = scanRepository.findByIdAndUserId(scanId, userId)
            ?: throw ApiException(HttpStatus.NOT_FOUND, "SCAN_NOT_FOUND", "Không tìm thấy lần quét")
        return row.toDto()
    }

    @Transactional
    fun deleteScan(userId: Long, scanId: Long) {
        val customer = pointLedgerService.lockBalanceOrThrow(
            userId = userId,
            forbiddenMessage = "Chỉ tài khoản người dùng mới có thể thao tác lần quét",
        )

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

        if (existing.pointsEarned > 0) {
            pointLedgerService.apply(
                userId = userId,
                delta = -existing.pointsEarned,
                reason = "scan_revert",
                refTable = "scans",
                refId = scanId,
                note = "Thu hồi điểm do xóa lần quét #$scanId",
                affectLifetime = true,
            )
        }

        // Giữ lại tệp ảnh trên đĩa nếu lần quét đang gắn với phản hồi Active Learning (scan_feedbacks)
        if (!scanRepository.hasFeedback(scanId)) {
            storageService.deleteIfExists(existing.imagePath)
        }
    }

    private fun parseDateBoundary(raw: String?, isEndOfDay: Boolean): LocalDateTime? {
        val trimmed = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            if (trimmed.length == 10) {
                val date = LocalDate.parse(trimmed)
                if (isEndOfDay) date.atTime(LocalTime.MAX) else date.atStartOfDay()
            } else {
                LocalDateTime.parse(trimmed)
            }
        } catch (_: DateTimeParseException) {
            throw ApiException(
                HttpStatus.BAD_REQUEST,
                "INVALID_DATE",
                "Định dạng ngày không hợp lệ (hỗ trợ YYYY-MM-DD hoặc ISO-8601)",
            )
        }
    }

    private fun ScanRepository.ScanRow.toDto(): ScanItemDto = ScanItemDto(
        id = id,
        category = ScanCategoryRef(categoryCode, categoryName, colorHex),
        confidence = confidence,
        modelVersion = modelVersion,
        imageUrl = storageService.urlFor(imagePath),
        pointsEarned = pointsEarned,
        createdAt = createdAt,
    )
}
