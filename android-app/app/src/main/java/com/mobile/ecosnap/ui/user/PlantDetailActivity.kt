package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.PlantDetailResponse
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.util.EcoNotifier
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.ActivityPlantDetailBinding
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class PlantDetailActivity : BaseActivity<ActivityPlantDetailBinding>(
    bindingInflater = ActivityPlantDetailBinding::inflate,
    requireAuthentication = true,
) {
    private lateinit var state: StateViewHelper
    private var detail: PlantDetailResponse? = null

    override fun setupViews(savedInstanceState: Bundle?) {
        state = StateViewHelper(binding.state, binding.content)
        binding.btnBack.setOnClickListener { finish() }
        binding.btnRedeem.setDebouncedClickListener { confirmRedemption() }
        loadPlantDetail()
    }

    private fun loadPlantDetail() {
        state.loading("Đang tải thông tin cây…")
        binding.btnRedeem.isEnabled = false
        val plantId = intent.getLongExtra(EXTRA_PLANT_ID, 0L)
        lifecycleScope.launch {
            when (val res = container.ecoRepository.getPlantDetail(plantId)) {
                is ApiResult.Success -> {
                    detail = res.data
                    state.hide()
                    renderDetail(res.data)
                }
                is ApiResult.Error -> state.error(res.message) { loadPlantDetail() }
            }
        }
    }

    private fun renderDetail(p: PlantDetailResponse) {
        val myPoints = p.userTotalPoints
        PlantArtHelper.load(binding.ivPlant, p.imageUrl, p.code)
        binding.tvName.text = p.name
        val primaryStation = p.partners.firstOrNull { it.availableStock > 0 } ?: p.partners.firstOrNull()
        binding.tvShop.text = if (primaryStation != null) {
            "${primaryStation.name} · ${primaryStation.address}"
        } else {
            "Vườn Xanh Sài Gòn · TP. Thủ Đức, TP.HCM"
        }

        binding.tvCost.text = FormatUtil.points(p.pointsRequired)
        binding.tvStock.text = p.availableStock.toString()
        val low = p.availableStock in 1L..2L
        binding.stockBox.setBackgroundResource(
            when {
                p.availableStock <= 0L -> R.drawable.bg_error_box
                low -> R.drawable.bg_warning_box
                else -> R.drawable.bg_info_box
            }
        )
        binding.tvStock.setTextColor(
            getColor(
                when {
                    p.availableStock <= 0L -> R.color.eco_error
                    low -> R.color.eco_warning
                    else -> R.color.eco_primary_dark
                }
            )
        )
        binding.tvStockLabel.text = if (p.availableStock <= 0L) "đã hết hàng" else "cây còn lại"
        binding.tvCharacteristics.text = p.characteristics
        binding.tvBenefits.text = p.benefits
        binding.tvCare.text = p.care

        val missing = p.pointsRequired - myPoints
        binding.tvMyPoints.text = if (missing > 0) {
            "Bạn có ${FormatUtil.points(myPoints)} điểm – cần thêm $missing điểm nữa. Quét thêm rác nhé!"
        } else {
            "Bạn có ${FormatUtil.points(myPoints)} điểm · sau khi đổi còn ${FormatUtil.points(myPoints - p.pointsRequired)} điểm"
        }
        binding.tvMyPoints.setTextColor(getColor(if (missing > 0) R.color.eco_warning else R.color.eco_text_muted))

        when {
            p.availableStock <= 0L -> {
                binding.btnRedeem.isEnabled = false
                binding.btnRedeem.text = "Tạm hết hàng"
            }
            missing > 0 -> {
                binding.btnRedeem.isEnabled = false
                binding.btnRedeem.text = "Chưa đủ điểm (thiếu $missing)"
            }
            else -> {
                binding.btnRedeem.isEnabled = true
                binding.btnRedeem.text = "Đổi cây · ${FormatUtil.points(p.pointsRequired)} điểm"
            }
        }
    }

    private fun confirmRedemption() {
        val p = detail ?: return
        val stationsWithStock = p.partners.filter { it.availableStock > 0 }
        if (stationsWithStock.size <= 1) {
            val chosenPartner = stationsWithStock.firstOrNull()
            showFinalConfirmDialog(p, chosenPartner?.id, chosenPartner?.name ?: "Vườn Xanh Sài Gòn")
            return
        }

        val labels = stationsWithStock.map { "${it.name} (còn ${it.availableStock} cây)\n${it.address}" }.toTypedArray()
        var idx = 0
        MaterialAlertDialogBuilder(this)
            .setTitle("Chọn trạm đối tác nhận cây")
            .setSingleChoiceItems(labels, 0) { _, which -> idx = which }
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Tiếp tục") { _, _ ->
                val chosen = stationsWithStock[idx]
                showFinalConfirmDialog(p, chosen.id, chosen.name)
            }
            .show()
    }

    private fun showFinalConfirmDialog(p: PlantDetailResponse, partnerId: Long?, partnerName: String) {
        val expiry = SimpleDateFormat("dd/MM/yyyy", Locale("vi", "VN"))
            .format(Date(System.currentTimeMillis() + 30L * 86_400_000L))
        MaterialAlertDialogBuilder(this)
            .setTitle("Đổi \"${p.name}\"?")
            .setMessage(
                "• Trừ ${p.pointsRequired} điểm (còn lại ${p.userTotalPoints - p.pointsRequired} điểm).\n" +
                    "• Bạn nhận mã QR + mã chữ-số dự phòng hiệu lực 30 ngày (đến $expiry) và thông báo qua Email.\n" +
                    "• Mang mã đến $partnerName để quét đối chiếu với Barcode chậu cây.\n" +
                    "• Quá hạn 30 ngày mã sẽ hết hiệu lực và không hoàn điểm."
            )
            .setNegativeButton("Để sau", null)
            .setPositiveButton("Xác nhận đổi") { _, _ -> executeRedemption(p, partnerId) }
            .show()
    }

    private fun executeRedemption(p: PlantDetailResponse, partnerId: Long?) {
        binding.btnRedeem.isEnabled = false
        binding.btnRedeem.text = "Đang tạo mã…"
        lifecycleScope.launch {
            when (val res = container.ecoRepository.createRedemption(p.id, partnerId)) {
                is ApiResult.Success -> {
                    val rd = res.data.redemption
                    EcoNotifier.notifyRedemptionCreated(
                        context = this@PlantDetailActivity,
                        code = rd.qrToken,
                        plantName = rd.plant.name,
                        expiryDate = FormatUtil.date(rd.expiresAt),
                    )
                    MaterialAlertDialogBuilder(this@PlantDetailActivity)
                        .setTitle("Đổi cây thành công!")
                        .setMessage(
                            "Mã ${rd.qrToken} có hiệu lực 30 ngày (đến ${FormatUtil.date(rd.expiresAt)}) và đã được gửi thông báo về Email.\n\n" +
                                "Bạn có thể mở lại mã bất cứ lúc nào trong Cá nhân → \"Mã đổi cây của tôi\"."
                        )
                        .setCancelable(false)
                        .setPositiveButton("Xem mã QR") { _, _ ->
                            startActivity(
                                Intent(this@PlantDetailActivity, QrActivity::class.java)
                                    .putExtra(QrActivity.EXTRA_CODE, rd.qrToken)
                            )
                            finish()
                        }
                        .show()
                }
                is ApiResult.Error -> {
                    renderDetail(p)
                    MaterialAlertDialogBuilder(this@PlantDetailActivity)
                        .setTitle("Chưa đổi được")
                        .setMessage(res.message)
                        .setPositiveButton("Đóng", null)
                        .show()
                }
            }
        }
    }

    companion object {
        const val EXTRA_PLANT_ID = "extra_plant_id"
    }
}
