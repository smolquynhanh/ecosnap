package com.mobile.ecosnap.ui.user

import android.Manifest
import android.annotation.SuppressLint
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.result.contract.ActivityResultContracts
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import com.mobile.ecosnap.core.ui.snack
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.PlantDetailResponse
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.visible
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

    private val locationPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) findNearest() else binding.root.snack("Bạn vẫn có thể chọn trạm thủ công.")
    }

    @SuppressLint("MissingPermission")
    private fun findNearest() {
        val plant = detail ?: return
        val permission = Manifest.permission.ACCESS_COARSE_LOCATION
        if (checkSelfPermission(permission) != PackageManager.PERMISSION_GRANTED) {
            locationPermission.launch(permission)
            return
        }
        binding.btnNearest.isEnabled = false
        binding.btnRedeem.isEnabled = false
        val token = CancellationTokenSource()
        val timeout = Runnable { token.cancel() }
        binding.root.postDelayed(timeout, 8000L)
        LocationServices.getFusedLocationProviderClient(this)
            .getCurrentLocation(Priority.PRIORITY_BALANCED_POWER_ACCURACY, token.token)
            .addOnCompleteListener { task ->
                binding.root.removeCallbacks(timeout)
                if (isDestroyed || isFinishing) return@addOnCompleteListener
                val loc = if (task.isSuccessful) task.result else null
                if (loc == null) {
                    binding.btnNearest.isEnabled = true
                    renderDetail(plant)
                    binding.root.snack("Không lấy được vị trí. Bạn có thể chọn trạm thủ công.")
                    return@addOnCompleteListener
                }
                lifecycleScope.launch {
                    val result = container.ecoRepository.nearbyPartners(plant.id, loc.latitude, loc.longitude)
                    binding.btnNearest.isEnabled = true
                    when (result) {
                        is ApiResult.Error -> {
                            renderDetail(plant)
                            binding.root.snack(result.message)
                        }
                        is ApiResult.Success -> {
                            val sorted = plant.copy(partners = result.data)
                            detail = sorted
                            renderDetail(sorted)
                            if (sorted.partners.isEmpty()) binding.root.snack("Chưa có trạm còn cây.")
                        }
                    }
                }
            }
    }

    override fun setupViews(savedInstanceState: Bundle?) {
        state = StateViewHelper(binding.state, binding.content)
        binding.btnNearest.setDebouncedClickListener { findNearest() }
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
        binding.btnNearest.visible(p.availableStock > 0)
        binding.tvShop.text = if (primaryStation != null) {
            (primaryStation.distanceKm?.let { "$it km · " } ?: "") + "${primaryStation.name} · ${primaryStation.address}"
        } else {
            "Chưa có trạm còn cây"
        }

        binding.tvCost.text = FormatUtil.points(p.pointsRequired)
        val inStock = p.availableStock > 0L && primaryStation != null
        binding.tvStock.visible(false)
        binding.stockBox.setBackgroundResource(if (inStock) R.drawable.bg_pill_tint else R.drawable.bg_error_box)
        binding.tvStockLabel.text = getString(if (inStock) R.string.plant_in_stock else R.string.plant_out_of_stock)
        binding.tvStockLabel.setTextColor(if (inStock) themeColor(R.attr.ecoPrimaryDark) else getColor(R.color.eco_error))
        binding.tvCharacteristics.text = p.characteristics
        binding.tvBenefits.text = p.benefits
        binding.tvCare.text = p.care

        val missing = p.pointsRequired - myPoints
        binding.tvMyPoints.text = if (missing > 0) {
            "Bạn có ${FormatUtil.points(myPoints)} điểm – cần thêm $missing điểm nữa. Quét thêm rác nhé!"
        } else {
            "Bạn có ${FormatUtil.points(myPoints)} điểm · sau khi đổi còn ${FormatUtil.points(myPoints - p.pointsRequired)} điểm"
        }
        binding.tvMyPoints.setTextColor(if (missing > 0) getColor(R.color.eco_warning) else themeColor(R.attr.ecoTextMuted))

        when {
            !inStock -> {
                binding.btnRedeem.isEnabled = false
                binding.btnRedeem.text = getString(R.string.plant_out_of_stock)
            }
            missing > 0 -> {
                binding.btnRedeem.isEnabled = false
                binding.btnRedeem.text = getString(R.string.plant_missing_points, missing)
            }
            else -> {
                binding.btnRedeem.isEnabled = true
                binding.btnRedeem.text = getString(R.string.plant_redeem_cost, FormatUtil.points(p.pointsRequired))
            }
        }
    }

    private fun confirmRedemption() {
        val p = detail ?: return
        val stationsWithStock = p.partners.filter { it.availableStock > 0 }
        if (stationsWithStock.isEmpty()) return
        if (stationsWithStock.size == 1) {
            val chosenPartner = stationsWithStock.single()
            showFinalConfirmDialog(p, chosenPartner.id, chosenPartner.name)
            return
        }

        val labels = stationsWithStock.map {
            (it.distanceKm?.let { km -> "$km km · " } ?: "") + "${it.name}\n${it.address}"
        }.toTypedArray()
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
        val expiry = SimpleDateFormat("dd/MM/yyyy", Locale.forLanguageTag("vi-VN"))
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
        binding.btnNearest.isEnabled = false
        binding.btnRedeem.text = getString(R.string.plant_creating_code)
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
                    binding.btnNearest.isEnabled = true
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
