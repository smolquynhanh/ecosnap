package com.mobile.ecosnap.ui.user

import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.WindowManager
import androidx.lifecycle.lifecycleScope
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.RedemptionContractDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.ContractPdfGenerator
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.core.util.QrCodeGenerator
import com.mobile.ecosnap.databinding.ActivityQrBinding
import kotlinx.coroutines.launch

class QrActivity : BaseActivity<ActivityQrBinding>(
    bindingInflater = ActivityQrBinding::inflate,
    requireAuthentication = true,
) {
    private lateinit var state: StateViewHelper
    private val handler = Handler(Looper.getMainLooper())
    private var expiresAtMs = 0L
    private var currentStatus = "pending"
    private var contractDto: RedemptionContractDto? = null

    private val countdownRunnable = object : Runnable {
        override fun run() {
            val left = expiresAtMs - System.currentTimeMillis()
            if (currentStatus in setOf("pending", "active")) {
                binding.tvCountdown.text = FormatUtil.countdown(left)
                if (left <= 0L) {
                    currentStatus = "expired"
                    applyStatusStyle(contractDto)
                } else {
                    handler.postDelayed(this, 1000L)
                }
            }
        }
    }

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        state = StateViewHelper(binding.state, binding.content)
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        loadCodeDetail()
    }

    private fun loadCodeDetail() {
        val code = intent.getStringExtra(EXTRA_CODE) ?: return finish()
        state.loading("Đang mở mã…")
        lifecycleScope.launch {
            when (val res = container.ecoRepository.getRedemptionByCode(code)) {
                is ApiResult.Success -> {
                    contractDto = res.data
                    state.hide()
                    renderVoucher(res.data)
                }
                is ApiResult.Error -> state.error(res.message) { loadCodeDetail() }
            }
        }
    }

    private fun renderVoucher(r: RedemptionContractDto) {
        binding.ivQr.setImageBitmap(QrCodeGenerator.generate(QrCodeGenerator.buildPayload(r.code), 800))
        binding.tvCode.text = r.code
        binding.tvPlant.text = r.plantName
        binding.tvMeta.text = getString(R.string.qr_created, r.pointsSpent, FormatUtil.dateTime(r.createdAt))
        PlantArtHelper.load(binding.ivPlant, r.plantImageUrl, r.plantName)
        binding.tvExpiry.text = getString(R.string.qr_expires, FormatUtil.dateTime(r.expiresAt))
        expiresAtMs = FormatUtil.parseServerTime(r.expiresAt)?.time ?: 0L
        currentStatus = r.status

        val stationInfo = r.shopName?.let { "$it – ${r.shopAddress.orEmpty()}" } ?: "bất kỳ trạm đối tác nào còn loại cây này"
        binding.tvNotice.text = when (r.status) {
            "cancelled" -> "Phiếu đã hủy và hoàn điểm."
            "expired" -> "Phiếu đã hết hạn và không được hoàn điểm."
            "redeemed" -> "Đã nhận chậu cây (Barcode: ${r.plantBarcode ?: "đã đối chiếu"}) tại $stationInfo. Chạm vào thẻ cây bên trên để mở Hợp đồng PDF 2 bản."
            else -> "Mã QR có hiệu lực đến ${FormatUtil.date(r.expiresAt)}. Mang mã này đến $stationInfo để quét đối chiếu Barcode chậu cây. Quá hạn sẽ không hoàn điểm."
        }

        if (r.status == "redeemed") {
            binding.ivPlant.rootView.findViewById<android.view.View>(R.id.tvPlant)?.setOnClickListener {
                runCatching { ContractPdfGenerator.create(this, r) }
                    .onSuccess { ContractPdfGenerator.open(this, it) }
                    .onFailure { binding.root.snack("Không mở được PDF: ${it.message}") }
            }
        }
        applyStatusStyle(r)
    }

    private fun applyStatusStyle(r: RedemptionContractDto?) {
        handler.removeCallbacks(countdownRunnable)
        binding.tvStatus.text = FormatUtil.statusLabel(currentStatus)
        when (currentStatus) {
            "pending", "active" -> {
                binding.tvStatus.setBackgroundResource(R.drawable.bg_pill_tint)
                binding.tvStatus.setTextColor(themeColor(R.attr.ecoPrimaryDark))
                binding.tvOverlay.visible(false)
                binding.tvCountdown.setTextColor(themeColor(R.attr.ecoPrimaryDark))
                handler.post(countdownRunnable)
            }
            "redeemed" -> {
                binding.tvStatus.setBackgroundResource(R.drawable.bg_info_box)
                binding.tvStatus.setTextColor(getColor(R.color.eco_info))
                binding.tvOverlay.visible(true)
                binding.tvOverlay.text = getString(R.string.qr_received)
                binding.tvOverlay.setTextColor(getColor(R.color.eco_info))
                binding.tvCountdown.text = getString(R.string.plant_barcode, r?.plantBarcode ?: getString(R.string.plant_delivered))
                binding.tvCountdown.setTextColor(getColor(R.color.eco_info))
                r?.redeemedAt?.let { binding.tvExpiry.text = getString(R.string.qr_received_at, FormatUtil.dateTime(it)) }
            }
            else -> {
                binding.tvStatus.setBackgroundResource(R.drawable.bg_error_box)
                binding.tvStatus.setTextColor(getColor(R.color.eco_error))
                binding.tvOverlay.visible(true)
                binding.tvOverlay.text = if (currentStatus == "cancelled") "ĐÃ HUỶ" else "ĐÃ HẾT HẠN"
                binding.tvOverlay.setTextColor(getColor(R.color.eco_error))
                binding.tvCountdown.text = FormatUtil.statusLabel(currentStatus)
                binding.tvCountdown.setTextColor(getColor(R.color.eco_error))
            }
        }
    }

    override fun onDestroy() {
        handler.removeCallbacks(countdownRunnable)
        super.onDestroy()
    }

    companion object {
        const val EXTRA_CODE = "extra_code"
    }
}
