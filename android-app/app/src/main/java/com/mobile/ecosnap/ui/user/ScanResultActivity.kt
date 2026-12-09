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
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.OnDeviceWasteClassifier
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
                startActivity(Intent(this, ScanActivity::class.java))
                finish()
            }
        }

        binding.btnPrimary.setDebouncedClickListener {
            if (savedOk) {
                startActivity(Intent(this, ScanActivity::class.java))
                finish()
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

        container.ecoRepository.getCategories()
        val pred = withContext(Dispatchers.Default) {
            OnDeviceWasteClassifier.analyzeBitmap(bmp)
        }
        delay(1100L)
        if (!isFinishing) {
            renderPrediction(pred)
        }
    }

    private fun renderPrediction(pred: OnDeviceWasteClassifier.PredictionResult) {
        scanLineAnimator?.cancel()
        binding.scanLine.visible(false)

        prediction = pred
        selectedCode = pred.categoryCode
        binding.analyzing.visible(false)
        binding.result.visible(true)

        binding.tvConfidence.text = String.format(Locale.US, "%.0f%%", pred.confidencePct)
        binding.confidenceBar.setProgressCompat(pred.confidencePct.toInt(), true)
        binding.tvAlternatives.text = "Khả năng khác: " + pred.alternatives.joinToString(" · ") { (code, pct) ->
            "${WasteCatalog.of(code).name} ${String.format(Locale.US, "%.0f%%", pct)}"
        }

        binding.chipsClass.removeAllViews()
        WasteCatalog.all.forEach { w ->
            val chip = Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                id = View.generateViewId()
                text = w.name
                isCheckable = true
                isChecked = w.code == selectedCode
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
        renderSelectedClass()
        binding.btnPrimary.isEnabled = true
    }

    private fun renderSelectedClass() {
        val w = WasteCatalog.of(selectedCode)
        binding.tvClass.text = w.name
        binding.tvClass.setTextColor(darkerColor(w.color, 0.8f))
        binding.ivClassIcon.setImageResource(w.icon)
        binding.ivClassIcon.setColorFilter(w.color)
        binding.classIconWrap.backgroundTintList = ColorStateList.valueOf(
            Color.argb(36, Color.red(w.color), Color.green(w.color), Color.blue(w.color))
        )
        val predCode = prediction?.categoryCode
        val userCorrected = predCode != null && selectedCode != predCode
        val effectivePoints = if (userCorrected) {
            minOf(w.points, WasteCatalog.of(predCode).points)
        } else {
            w.points
        }
        binding.tvPoints.text = "+$effectivePoints"
        binding.tvGuidance.text = w.guidance
        binding.confidenceBar.setIndicatorColor(w.color)
        binding.tvConfidence.alpha = if (userCorrected) 0.45f else 1f
        binding.btnPrimary.text = "Lưu & nhận +$effectivePoints điểm"
    }

    private fun saveClassifiedScan() {
        val pred = prediction ?: return
        binding.tvError.visible(false)
        binding.btnPrimary.isEnabled = false
        binding.btnPrimary.text = "Đang lưu…"

        val userCorrected = selectedCode != pred.categoryCode
        val effectiveConfidence01 = if (userCorrected) 1.0 else pred.confidence01

        lifecycleScope.launch {
            val res = container.ecoRepository.saveScan(
                jpegBytes = pred.jpegBytes,
                selectedCategoryCode = selectedCode,
                confidence01 = effectiveConfidence01,
                predictedCategoryCode = if (userCorrected) pred.categoryCode else null,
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
                        "Tổng Điểm Xanh: ${FormatUtil.points(data.totalPoints)} · Hôm nay ${data.scansToday}/${data.dailyLimit} lượt"
                    binding.tvSavedMsg.text = if (data.dailyLimitReached && data.scan.pointsEarned == 0) {
                        "Đã lưu lịch sử ${data.scan.category.name} (Đã đạt hạn mức lượt thưởng trong ngày)."
                    } else {
                        "Đã lưu vào lịch sử: ${data.scan.category.name}. Cảm ơn bạn đã phân loại rác đúng cách!"
                    }
                    binding.btnPrimary.isEnabled = true
                    binding.btnPrimary.text = "Quét tiếp"
                    binding.btnPrimary.setIconResource(R.drawable.ic_photo_camera)
                    binding.btnSecondary.text = "Trang chủ"
                }
                is ApiResult.Error -> {
                    binding.btnPrimary.isEnabled = true
                    renderSelectedClass()
                    showError(res.message)
                }
            }
        }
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
