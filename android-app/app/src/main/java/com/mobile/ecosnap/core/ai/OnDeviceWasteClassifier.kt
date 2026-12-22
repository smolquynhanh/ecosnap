package com.mobile.ecosnap.core.ai

import android.content.Context
import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.google.mediapipe.framework.image.BitmapImageBuilder
import com.google.mediapipe.tasks.core.BaseOptions
import com.google.mediapipe.tasks.vision.core.RunningMode
import com.google.mediapipe.tasks.vision.imageclassifier.ImageClassifier
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.nio.MappedByteBuffer
import java.nio.channels.FileChannel
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round

/** Ưu tiên model OTA đã xác thực SHA-256 trong `filesDir/models`, không có thì dùng model trong assets. */
object OnDeviceWasteClassifier {

    private const val TAG = "OnDeviceWasteClassifier"

    const val DEFAULT_MODEL_VERSION = "mobilenetv3_v1.0.0"
    const val ASSET_MODEL_PATH = "waste_classifier.tflite"
    const val OTA_MODEL_DIR = "models"

    const val MAX_RESULTS = 3
    /** Dưới ngưỡng này thì coi như không nhận ra rác: không hiện nhãn model đoán. */
    const val LOW_CONFIDENCE_THRESHOLD = 0.55
    const val MIN_REWARD_CONFIDENCE = 0.85

    class ClassifierUnavailableException(
        message: String,
        cause: Throwable? = null,
    ) : IllegalStateException(message, cause)

    data class RawCategoryScore(
        val categoryName: String?,
        val displayName: String?,
        val index: Int,
        val score: Float,
    )

    data class PredictionResult(
        val categoryCode: String,
        val confidence01: Double,
        val confidencePct: Float,
        val alternatives: List<Pair<String, Float>>,
        val modelVersion: String,
        val inferenceMs: Long,
        val jpegBytes: ByteArray,
    ) {
        /** Model cho rằng ảnh không chứa rác: không được lưu hay cộng điểm. */
        val isNotWaste: Boolean
            get() = categoryCode == WasteCatalog.NOT_WASTE

        /** Quần áo, giày dép: chỉ hướng dẫn xử lý, không được lưu hay cộng điểm. */
        val isTextile: Boolean
            get() = categoryCode == WasteCatalog.TEXTILE

        val isLowConfidence: Boolean
            get() = confidence01 < LOW_CONFIDENCE_THRESHOLD

        val isRewardEligible: Boolean
            get() = confidence01 >= MIN_REWARD_CONFIDENCE

        /**
         * Độ tin cậy gửi server: người dùng sửa nhãn thì tính là chắc chắn. Riêng lượt model không nhận ra thì
         * giữ nguyên giá trị thật (dưới ngưỡng thưởng) để server không cộng điểm.
         */
        fun confidenceToSave(selectedCode: String): Double =
            if (selectedCode != categoryCode && !isLowConfidence) 1.0 else confidence01
    }

    private data class CachedClassifier(
        val sourceSignature: String,
        val modelVersion: String,
        val classifier: ImageClassifier,
    )

    private val lock = Any()
    private var cached: CachedClassifier? = null

    fun analyzeBitmap(context: Context, source: Bitmap): PredictionResult {
        val appContext = context.applicationContext
        val scaled = scaleDown(source, maxDimension = 1080)
        val jpegBytes = ByteArrayOutputStream().use { out ->
            scaled.compress(Bitmap.CompressFormat.JPEG, 88, out)
            out.toByteArray()
        }

        // Chỉ model nhận ảnh cắt vuông; ảnh lưu và gửi server vẫn là toàn khung
        val argbBitmap = ensureArgb8888(centerSquare(scaled))
        val mpImage = BitmapImageBuilder(argbBitmap).build()

        val (rawScores, activeVersion, elapsedMs) = synchronized(lock) {
            val active = getOrCreateClassifierLocked(appContext)
            val startMs = SystemClock.elapsedRealtime()
            val result = try {
                active.classifier.classify(mpImage)
            } catch (e: Exception) {
                throw ClassifierUnavailableException(
                    "Lỗi khi chạy suy luận MediaPipe ImageClassifier: ${e.message}",
                    e,
                )
            }
            val durationMs = (SystemClock.elapsedRealtime() - startMs).coerceAtLeast(1L)
            val categories = result.classificationResult()
                .classifications()
                .firstOrNull()
                ?.categories()
                .orEmpty()
                .map { cat ->
                    RawCategoryScore(
                        categoryName = cat.categoryName(),
                        displayName = cat.displayName(),
                        index = cat.index(),
                        score = cat.score(),
                    )
                }
            Triple(categories, active.modelVersion, durationMs)
        }

        return buildPredictionFromRawScores(
            rawScores = rawScores,
            modelVersion = activeVersion,
            inferenceMs = elapsedMs,
            jpegBytes = jpegBytes,
        )
    }

    /** Gọi sau khi `ModelManager` cập nhật model OTA. */
    fun invalidate() {
        synchronized(lock) {
            runCatching { cached?.classifier?.close() }
            cached = null
        }
    }

    internal fun buildPredictionFromRawScores(
        rawScores: List<RawCategoryScore>,
        modelVersion: String,
        inferenceMs: Long,
        jpegBytes: ByteArray,
    ): PredictionResult {
        if (rawScores.isEmpty()) {
            throw ClassifierUnavailableException(
                "Mô hình không trả về kết quả phân loại nào. Kiểm tra lại TFLite Metadata của tệp .tflite."
            )
        }

        val bestByCode = linkedMapOf<String, Double>()
        for (item in rawScores) {
            val rawLabel = item.categoryName?.takeIf { it.isNotBlank() } ?: item.displayName
            val normalized = WasteCatalog.normalizeCategoryCode(rawLabel, item.index) ?: continue
            val prob = if (item.score.isFinite()) item.score.toDouble().coerceIn(0.0, 1.0) else 0.0
            val existing = bestByCode[normalized]
            if (existing == null || prob > existing) {
                bestByCode[normalized] = prob
            }
        }

        if (bestByCode.isEmpty()) {
            throw ClassifierUnavailableException(
                "Nhãn đầu ra của mô hình không khớp các nhãn chuẩn của EcoSnap."
            )
        }

        val ranked = bestByCode.entries.sortedByDescending { it.value }
        val top = ranked.first()
        val confidence01 = round(top.value * 10_000.0) / 10_000.0
        val confidencePct = (top.value * 100.0).toFloat()

        val alternatives = ranked
            .drop(1)
            .filter { it.key !in WasteCatalog.MODEL_ONLY_LABELS }
            .take(MAX_RESULTS - 1)
            .filter { it.value >= 0.005 }
            .map { entry -> entry.key to (entry.value * 100.0).toFloat() }

        return PredictionResult(
            categoryCode = top.key,
            confidence01 = confidence01,
            confidencePct = confidencePct,
            alternatives = alternatives,
            modelVersion = modelVersion,
            inferenceMs = inferenceMs,
            jpegBytes = jpegBytes,
        )
    }

    private fun getOrCreateClassifierLocked(appContext: Context): CachedClassifier {
        val installed = ModelManager.current(appContext)
        if (installed != null) {
            val otaModelFile = installed.file
            val otaVersion = installed.version
            val otaSignature = "ota:" + installed.sha256
            cached?.let { cur ->
                if (cur.sourceSignature == otaSignature) return cur
            }
            val loadedOta = runCatching {
                check(ModelManager.digest(otaModelFile) == installed.sha256)
                val buffer = mapReadOnlyFile(otaModelFile)
                val baseOptions = BaseOptions.builder()
                    .setModelAssetBuffer(buffer)
                    .build()
                createClassifier(appContext, baseOptions)
            }.onFailure { err ->
                Log.w(TAG, "Không nạp được model OTA (${otaModelFile.name}), rơi về model trong assets/: ${err.message}")
                runCatching { otaModelFile.delete() }
            }.getOrNull()

            if (loadedOta != null) {
                runCatching { cached?.classifier?.close() }
                return CachedClassifier(
                    sourceSignature = otaSignature,
                    modelVersion = otaVersion,
                    classifier = loadedOta,
                ).also { cached = it }
            }
        }

        val assetSignature = "asset:$ASSET_MODEL_PATH:$DEFAULT_MODEL_VERSION"
        cached?.let { cur ->
            if (cur.sourceSignature == assetSignature) return cur
        }

        if (!hasBundledAsset(appContext, ASSET_MODEL_PATH)) {
            throw ClassifierUnavailableException(
                "Chưa có tệp mô hình assets/$ASSET_MODEL_PATH. Hãy chạy ml/train_mobilenetv3.py để xuất model MobileNetV3 có TFLite Metadata vào thư mục assets/."
            )
        }

        val assetClassifier = try {
            val baseOptions = BaseOptions.builder()
                .setModelAssetPath(ASSET_MODEL_PATH)
                .build()
            createClassifier(appContext, baseOptions)
        } catch (e: Exception) {
            throw ClassifierUnavailableException(
                "Không thể khởi tạo MediaPipe ImageClassifier từ assets/$ASSET_MODEL_PATH (kiểm tra TFLite Metadata): ${e.message}",
                e,
            )
        }

        runCatching { cached?.classifier?.close() }
        return CachedClassifier(
            sourceSignature = assetSignature,
            modelVersion = DEFAULT_MODEL_VERSION,
            classifier = assetClassifier,
        ).also { cached = it }
    }

    internal fun validateModel(context: Context, file: File) {
        val options = BaseOptions.builder().setModelAssetBuffer(mapReadOnlyFile(file)).build()
        val classifier = createClassifier(context, options)
        val image = BitmapImageBuilder(Bitmap.createBitmap(224, 224, Bitmap.Config.ARGB_8888)).build()
        try {
            val result = classifier.classify(image).classificationResult().classifications().single()
            check(result.categories().isNotEmpty() && result.categories().all {
                WasteCatalog.MODEL_LABELS.getOrNull(it.index()) == it.categoryName() && it.score().isFinite()
            })
        } finally {
            image.close()
            classifier.close()
        }
    }

    private fun createClassifier(appContext: Context, baseOptions: BaseOptions): ImageClassifier {
        val options = ImageClassifier.ImageClassifierOptions.builder()
            .setBaseOptions(baseOptions)
            .setRunningMode(RunningMode.IMAGE)
            .setMaxResults(MAX_RESULTS)
            .build()
        return ImageClassifier.createFromOptions(appContext, options)
    }

    private fun hasBundledAsset(context: Context, assetName: String): Boolean =
        runCatching {
            context.assets.openFd(assetName).use { it.length > 0L }
        }.recoverCatching {
            context.assets.open(assetName).use { stream -> stream.read() != -1 }
        }.getOrDefault(false)

    private fun mapReadOnlyFile(file: File): MappedByteBuffer =
        FileInputStream(file).use { fis ->
            fis.channel.use { channel ->
                channel.map(FileChannel.MapMode.READ_ONLY, 0L, channel.size())
            }
        }

    private fun ensureArgb8888(bitmap: Bitmap): Bitmap =
        if (bitmap.config == Bitmap.Config.ARGB_8888) {
            bitmap
        } else {
            bitmap.copy(Bitmap.Config.ARGB_8888, false)
                ?: throw ClassifierUnavailableException("Không thể chuyển đổi ảnh sang định dạng ARGB_8888 cho MediaPipe.")
        }

    /** Lấy hình vuông giữa ảnh (khớp khung ngắm): bỏ rìa và dải đen, tránh bị ép méo về 224x224. */
    internal fun centerSquare(bitmap: Bitmap): Bitmap {
        val side = min(bitmap.width, bitmap.height)
        if (bitmap.width == bitmap.height) return bitmap
        return Bitmap.createBitmap(bitmap, (bitmap.width - side) / 2, (bitmap.height - side) / 2, side, side)
    }

    private fun scaleDown(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val newW = max(1, (w * ratio).toInt())
        val newH = max(1, (h * ratio).toInt())
        return Bitmap.createScaledBitmap(bitmap, min(w, newW), min(h, newH), true)
    }
}
