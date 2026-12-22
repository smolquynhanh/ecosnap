package com.mobile.ecosnap.ui.user

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Bitmap
import android.graphics.Color
import android.os.Bundle
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier
import com.mobile.ecosnap.core.ai.TextileCondition
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.darkerColor
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.ImageHelper
import com.mobile.ecosnap.databinding.ActivityScanResultBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.util.Locale

class ScanResultActivity : BaseActivity<ActivityScanResultBinding>(
    bindingInflater = ActivityScanResultBinding::inflate,
    requireAuthentication = true,
) {
    private var bitmap: Bitmap? = null
    private var prediction: OnDeviceWasteClassifier.PredictionResult? = null
    private var selectedCode: String = "plastic"
    private var scanLineAnimator: ObjectAnimator? = null
    private var savedOk = false

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)

        binding.btnSecondary.setDebouncedClickListener {
            if (savedOk) {
                startActivity(
                    Intent(this, UserMainActivity::class.java)
                        .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                )
                finish()
            } else {
                retake()
            }
        }

        binding.btnPrimary.setDebouncedClickListener {
            if (savedOk) {
                retake()
            } else {
                saveClassifiedScan()
            }
        }

        val uri = intent.data
        lifecycleScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                uri?.let { ImageHelper.loadBitmap(this@ScanResultActivity, it) }
            }
            if (loaded == null) {
                showError("Không đọc được tệp ảnh. Bạn chụp lại hoặc chọn ảnh khác nhé.")
                return@launch
            }
            bitmap = loaded
            binding.ivPhoto.setImageBitmap(loaded)
            runClassificationWithLaser(loaded)
        }
    }

    private suspend fun runClassificationWithLaser(bmp: Bitmap) {
        binding.tvError.visible(false)
        binding.analyzing.visible(true)
        binding.result.visible(false)
        binding.scanLine.visible(true)

        binding.imageFrame.post {
            val travel = (binding.imageFrame.height - binding.scanLine.height).coerceAtLeast(10).toFloat()
            scanLineAnimator = ObjectAnimator.ofFloat(binding.scanLine, View.TRANSLATION_Y, 0f, travel).apply {
                duration = 900L
                repeatMode = ValueAnimator.REVERSE
                repeatCount = ValueAnimator.INFINITE
                start()
            }
        }

        val predResult = runCatching {
            coroutineScope {
                val syncCategoriesJob = async {
                    withTimeoutOrNull(1200L) {
                        container.ecoRepository.getCategories()
                    }
                }
                val classified = withContext(Dispatchers.Default) {
                    OnDeviceWasteClassifier.analyzeBitmap(applicationContext, bmp)
                }
                syncCategoriesJob.await()
                classified
            }
        }

        if (isFinishing) return

        predResult.onSuccess { pred ->
            renderPrediction(pred)
        }.onFailure { err ->
            scanLineAnimator?.cancel()
            binding.scanLine.visible(false)
            showError(err.message ?: "Không thể phân tích ảnh bằng mô hình AI trên thiết bị.")
        }
    }

    private fun renderPrediction(pred: OnDeviceWasteClassifier.PredictionResult) {
        scanLineAnimator?.cancel()
        binding.scanLine.visible(false)

        if (pred.isNotWaste) {
            // Không gán prediction nên không thể lưu; người dùng chỉ có thể chụp lại
            binding.analyzing.visible(false)
            binding.btnPrimary.visible(false)
            showNotWasteDialog()
            return
        }

        // Xét trước textile: đoán textile mà không chắc thì cũng là không nhận ra
        if (pred.isLowConfidence) {
            renderUnrecognized(pred)
            return
        }

        if (pred.isTextile) {
            renderTextile()
            return
        }

        prediction = pred
        selectedCode = pred.categoryCode
        binding.analyzing.visible(false)
        binding.result.visible(true)

        binding.tvConfidence.text = String.format(Locale.US, "%.0f%%", pred.confidencePct)
        binding.confidenceBar.setProgressCompat(pred.confidencePct.toInt().coerceIn(0, 100), true)
        binding.tvAlternatives.text = if (pred.alternatives.isEmpty()) {
            "Khả năng khác: Không có phương án gần kề đáng kể"
        } else {
            "Khả năng khác: " + pred.alternatives.joinToString(" · ") { (code, pct) ->
                "${WasteCatalog.of(code).name} ${String.format(Locale.US, "%.0f%%", pct)}"
            }
        }
        renderModelInfo(pred)
        renderClassChips(selectedCode)
        renderSelectedClass()
        binding.btnPrimary.isEnabled = true
    }

    /**
     * Model không đủ chắc: không hiện nhãn nó đoán, người dùng có thể tự chọn loại rác để lưu lịch sử.
     * Lượt này không cộng điểm, nếu không thì chụp bất cứ thứ gì rồi tự chọn loại cũng được điểm.
     */
    private fun renderUnrecognized(pred: OnDeviceWasteClassifier.PredictionResult) {
        prediction = pred
        binding.analyzing.visible(false)
        binding.result.visible(true)
        binding.cardPrediction.visible(false)
        binding.cardUnrecognized.visible(true)
        binding.cardGuidance.visible(false)
        binding.tvChooseClass.text = "Đúng là rác? Tự chọn loại"

        renderModelInfo(pred)
        renderClassChips(checkedCode = null)
        binding.btnPrimary.isEnabled = false
        binding.btnPrimary.text = "Chọn loại rác để lưu"
    }

    private fun renderModelInfo(pred: OnDeviceWasteClassifier.PredictionResult) {
        binding.tvModelInfo.text = String.format(
            Locale.US,
            "Mô hình on-device: %s · MediaPipe (%d ms)",
            pred.modelVersion,
            pred.inferenceMs,
        )
    }

    private fun renderClassChips(checkedCode: String?) {
        binding.chipsClass.removeAllViews()
        WasteCatalog.all.forEach { w ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = w.name
                isCheckable = true
                isChecked = w.code == checkedCode
                tag = w.code
                chipMinHeight = 46f * resources.displayMetrics.density
            }
            chip.setOnCheckedChangeListener { v, checked ->
                if (checked) {
                    selectedCode = v.tag as String
                    renderSelectedClass()
                }
            }
            binding.chipsClass.addView(chip)
        }
    }

    /**
     * Không gán prediction nên không thể lưu. Cũng không cho đổi sang loại rác khác: server không biết nhãn
     * `textile` nên sẽ cộng đủ điểm của loại được chọn.
     */
    private fun renderTextile() {
        binding.btnPrimary.visible(false)
        binding.analyzing.visible(false)
        binding.textile.visible(true)

        binding.chipsTextile.removeAllViews()
        TextileCondition.entries.forEach { condition ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = condition.label
                isCheckable = true
                chipMinHeight = 46f * resources.displayMetrics.density
            }
            chip.setOnCheckedChangeListener { _, checked ->
                if (checked) {
                    binding.tvTextileGuidance.text = condition.guidance
                    binding.cardTextileGuidance.visible(true)
                }
            }
            binding.chipsTextile.addView(chip)
        }
    }

    private fun renderSelectedClass() {
        val w = WasteCatalog.of(selectedCode)
        binding.tvGuidance.text = w.guidance

        if (prediction?.isLowConfidence == true) {
            binding.cardGuidance.visible(true)
            binding.btnPrimary.isEnabled = true
            binding.btnPrimary.text = "Lưu vào lịch sử (+0 điểm)"
            return
        }

        binding.tvClass.text = w.name
        binding.tvClass.setTextColor(darkerColor(w.color, 0.8f))
        binding.ivClassIcon.setImageResource(w.icon)
        binding.ivClassIcon.setColorFilter(w.color)
        binding.classIconWrap.backgroundTintList = ColorStateList.valueOf(
            Color.argb(36, Color.red(w.color), Color.green(w.color), Color.blue(w.color))
        )

        val pred = prediction
        val predCode = pred?.categoryCode
        val userCorrected = predCode != null && selectedCode != predCode

        binding.confidenceBar.setIndicatorColor(w.color)
        binding.tvConfidence.alpha = if (userCorrected) 0.45f else 1f

        when {
            userCorrected -> {
                val effectivePoints = minOf(w.points, WasteCatalog.of(predCode).points)
                binding.tvConfidenceNotice.visible(false)
                binding.tvPoints.text = "+$effectivePoints"
                binding.btnPrimary.text = "Lưu & nhận +$effectivePoints điểm"
            }
            pred != null && !pred.isRewardEligible -> {
                binding.tvConfidenceNotice.text =
                    "Độ tin cậy dưới ngưỡng thưởng 85% — lượt này chỉ lưu lịch sử (+0 điểm), hoặc chọn lại loại rác nếu AI đoán sai."
                binding.tvConfidenceNotice.visible(true)
                binding.tvPoints.text = "+0"
                binding.btnPrimary.text = "Lưu vào lịch sử (+0 điểm)"
            }
            else -> {
                binding.tvConfidenceNotice.visible(false)
                binding.tvPoints.text = "+${w.points}"
                binding.btnPrimary.text = "Lưu & nhận +${w.points} điểm"
            }
        }
    }

    private fun saveClassifiedScan() {
        val pred = prediction ?: return
        binding.tvError.visible(false)
        binding.btnPrimary.isEnabled = false
        binding.btnPrimary.text = "Đang lưu…"

        val userCorrected = selectedCode != pred.categoryCode

        lifecycleScope.launch {
            val res = container.ecoRepository.saveScan(
                jpegBytes = pred.jpegBytes,
                selectedCategoryCode = selectedCode,
                confidence01 = pred.confidenceToSave(selectedCode),
                predictedCategoryCode = pred.categoryCode.takeIf { userCorrected && it !in WasteCatalog.MODEL_ONLY_LABELS },
                modelVersion = pred.modelVersion,
            )
            when (res) {
                is ApiResult.Success -> {
                    val data = res.data
                    savedOk = true
                    binding.result.visible(false)
                    binding.saved.visible(true)
                    binding.tvSavedPoints.text = "+${data.scan.pointsEarned} điểm"
                    binding.tvSavedTotal.text =
                        "Tổng Điểm Xanh: ${FormatUtil.points(data.totalPoints)} · Hôm nay ${data.pointsToday}/${data.dailyPointsCap} điểm"
                    binding.tvSavedMsg.text = when {
                        data.dailyLimitReached && data.scan.pointsEarned == 0 ->
                            "Đã lưu lịch sử ${data.scan.category.name} (Hôm nay bạn đã đạt tối đa ${data.dailyPointsCap} điểm)."
                        data.scan.pointsEarned == 0 ->
                            "Đã lưu lịch sử ${data.scan.category.name} (Độ tin cậy dưới ngưỡng thưởng 85%)."
                        else ->
                            "Đã lưu vào lịch sử: ${data.scan.category.name}. Cảm ơn bạn đã phân loại rác đúng cách!"
                    }
                    binding.btnPrimary.isEnabled = true
                    binding.btnPrimary.text = "Quét tiếp"
                    binding.btnPrimary.setIconResource(R.drawable.ic_photo_camera)
                    binding.btnSecondary.text = "Trang chủ"
                    if (data.pointsForfeited > 0) showDailyCapDialog(data.dailyPointsCap)
                }
                is ApiResult.Error -> {
                    binding.btnPrimary.isEnabled = true
                    renderSelectedClass()
                    showError(res.message)
                }
            }
        }
    }

    private fun showNotWasteDialog() {
        MaterialAlertDialogBuilder(this)
            .setTitle("Đây không phải là rác")
            .setMessage("Bấm OK để quay lại chụp vật khác nhé.")
            .setCancelable(false)
            .setPositiveButton("OK") { _, _ -> retake() }
            .show()
    }

    /** ScanActivity đã tự đóng khi mở màn này nên phải mở lại, finish() thôi sẽ về trang chủ. */
    private fun retake() {
        startActivity(Intent(this, ScanActivity::class.java))
        finish()
    }

    private fun showDailyCapDialog(cap: Int) {
        if (isFinishing) return
        MaterialAlertDialogBuilder(this)
            .setTitle("Đã đạt giới hạn điểm trong ngày")
            .setMessage("Cộng tối đa 1 ngày $cap điểm nên số điểm còn dư sẽ bị xoá và không cộng dồn cho hôm sau.")
            .setCancelable(false)
            .setPositiveButton("OK", null)
            .show()
    }

    private fun showError(msg: String) {
        binding.tvError.text = msg
        binding.tvError.visible(true)
        binding.analyzing.visible(false)
    }

    override fun onDestroy() {
        scanLineAnimator?.cancel()
        super.onDestroy()
    }
}
