package com.mobile.ecosnap.ui.partner

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.CreatePlantRequest
import com.mobile.ecosnap.core.data.ProposePlantRequest
import com.mobile.ecosnap.core.data.UpsertPlantCatalogRequest
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.ActivityPlantEditBinding
import kotlinx.coroutines.launch
import java.text.Normalizer

/**
 * Thêm / sửa thông tin cây – dùng chung cho Admin (thêm + sửa) và Quản lý tiệm
 * (sửa, hoặc đề xuất loại cây mới: cây bị ẩn cho tới khi Admin duyệt).
 * Số chậu tồn kho được quản lý theo Barcode ở tab Kho cây nên ô "Tồn kho" chỉ để xem.
 */
class PlantEditActivity : BaseActivity<ActivityPlantEditBinding>(
    bindingInflater = ActivityPlantEditBinding::inflate,
    requireAuthentication = true,
) {
    /** Tham số màn hình (truyền qua Intent dạng JSON). */
    data class Args(
        val id: Long = 0L,
        val name: String = "",
        val pointsCost: Int = 0,
        val stock: Long = 0L,
        val characteristics: String = "",
        val benefits: String = "",
        val care: String = "",
        val imageUrl: String? = null,
        val active: Boolean = true,
        val asAdmin: Boolean = false,
        /** Cây là đề xuất của tiệm đang chờ Admin duyệt. */
        val pending: Boolean = false,
    ) {
        val isNew get() = id <= 0L

        /** Quản lý tiệm tạo cây mới = gửi đề xuất. */
        val isProposal get() = isNew && !asAdmin
    }

    private lateinit var args: Args
    private var image = "sen_da.png"

    override fun setupViews(savedInstanceState: Bundle?) {
        args = intent.getStringExtra(EXTRA_ARGS)?.let {
            runCatching { container.gson.fromJson(it, Args::class.java) }.getOrNull()
        } ?: Args(asAdmin = true)

        setupToolbar(
            binding.toolbar,
            when {
                args.isProposal -> "Đề xuất loại cây mới"
                args.pending -> "Sửa đề xuất (chờ duyệt)"
                args.isNew -> "Thêm cây mới"
                else -> "Sửa thông tin cây"
            },
        )
        // Cây chưa được duyệt không tự bật hiển thị được: Admin duyệt thì cây tự hiện
        binding.swActive.visible(!args.isProposal && !args.pending)
        if (!args.isNew) {
            binding.etName.setText(args.name)
            binding.etCost.setText(args.pointsCost.toString())
            binding.etCharacteristics.setText(args.characteristics)
            binding.etBenefits.setText(args.benefits)
            binding.etCare.setText(args.care)
            binding.swActive.isChecked = args.active
            args.imageUrl?.substringAfterLast('/')?.takeIf { it.isNotBlank() }?.let { image = it }
        }
        binding.etStock.setText(args.stock.toString())
        binding.etStock.isEnabled = false
        binding.tilStock.hint = "Chậu sẵn có"
        binding.tilStock.helperText = "Quản lý theo Barcode"

        IMAGES.forEach { (file, label) ->
            val chip = LayoutInflater.from(this).inflate(R.layout.item_filter_chip, binding.chipsImage, false) as Chip
            chip.id = View.generateViewId()
            chip.text = label
            chip.tag = file
            binding.chipsImage.addView(chip)
            if (file == image) chip.isChecked = true
        }
        binding.chipsImage.setOnCheckedStateChangeListener { g, ids ->
            ids.firstOrNull()?.let {
                image = g.findViewById<Chip>(it).tag as String
                preview()
            }
        }
        preview()
        binding.btnSave.setDebouncedClickListener { save() }
    }

    private fun preview() = binding.ivPreview.setImageResource(PlantArtHelper.localRes(image))

    private fun save() {
        binding.tilName.error = null
        binding.tilCost.error = null
        binding.tvError.visible(false)
        val name = binding.etName.text?.toString()?.trim().orEmpty()
        val cost = binding.etCost.text?.toString()?.toIntOrNull()
        var ok = true
        if (name.length < 2) { binding.tilName.error = "Nhập tên cây"; ok = false }
        if (cost == null || cost <= 0) { binding.tilCost.error = "Điểm phải > 0"; ok = false }
        if (!ok || cost == null) return

        val detail = UpsertPlantCatalogRequest(
            name = name,
            pointsCost = cost,
            characteristics = binding.etCharacteristics.text?.toString()?.trim(),
            benefits = binding.etBenefits.text?.toString()?.trim(),
            care = binding.etCare.text?.toString()?.trim(),
            imageUrl = "/static/plants/$image",
            active = if (args.isProposal || args.pending) null else binding.swActive.isChecked,
        )
        val repo = container.ecoRepository
        binding.btnSave.isEnabled = false
        binding.btnSave.text = "Đang lưu…"

        lifecycleScope.launch {
            val res: ApiResult<*> = when {
                args.isProposal -> repo.proposePartnerPlant(
                    ProposePlantRequest(
                        name = name,
                        pointsCost = cost,
                        characteristics = detail.characteristics,
                        benefits = detail.benefits,
                        care = detail.care,
                        imageUrl = detail.imageUrl,
                    )
                )
                args.isNew -> {
                    when (val created = repo.createAdminPlant(
                        CreatePlantRequest(slugOf(name), name, detail.characteristics, detail.care, cost)
                    )) {
                        is ApiResult.Success -> repo.updateAdminPlant(created.data.id, detail)
                        is ApiResult.Error -> created
                    }
                }
                args.asAdmin -> repo.updateAdminPlant(args.id, detail)
                else -> repo.updatePartnerPlant(args.id, detail)
            }
            when (res) {
                is ApiResult.Success -> {
                    toast(
                        when {
                            args.isProposal -> "Đã gửi đề xuất \"$name\" – chờ Admin duyệt"
                            args.isNew -> "Đã thêm \"$name\""
                            else -> "Đã lưu thay đổi"
                        }
                    )
                    finish()
                }
                is ApiResult.Error -> {
                    binding.btnSave.isEnabled = true
                    binding.btnSave.text = "Lưu"
                    binding.tvError.visible(true)
                    binding.tvError.text = res.message
                }
            }
        }
    }

    companion object {
        private const val EXTRA_ARGS = "plant_edit_args"

        val IMAGES = listOf(
            "sen_da.png" to "Sen đá", "xuong_rong.png" to "Xương rồng", "luoi_ho.png" to "Lưỡi hổ",
            "trau_ba.png" to "Trầu bà", "kim_tien.png" to "Kim tiền", "lan_y.png" to "Lan ý",
            "phat_tai.png" to "Phát tài", "cau_tieu_tram.png" to "Cau tiểu trâm",
        )

        fun start(context: Context, args: Args, gson: com.google.gson.Gson) {
            context.startActivity(
                Intent(context, PlantEditActivity::class.java).putExtra(EXTRA_ARGS, gson.toJson(args))
            )
        }

        /** "Cây Lưỡi Hổ" -> "cay_luoi_ho" (khớp ràng buộc `^[a-zA-Z0-9_]{2,50}$` của backend). */
        fun slugOf(name: String): String {
            val noAccent = Normalizer.normalize(name.replace('đ', 'd').replace('Đ', 'D'), Normalizer.Form.NFD)
                .replace(Regex("\\p{Mn}+"), "")
            val slug = noAccent.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_')
            val base = slug.ifEmpty { "plant" }.take(40)
            return "${base}_${System.currentTimeMillis() % 10000}"
        }
    }
}
