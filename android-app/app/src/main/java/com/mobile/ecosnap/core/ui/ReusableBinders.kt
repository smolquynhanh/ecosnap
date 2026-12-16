package com.mobile.ecosnap.core.ui

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.net.Uri
import android.view.LayoutInflater
import android.view.View
import androidx.appcompat.app.AppCompatActivity
import androidx.lifecycle.lifecycleScope
import com.google.android.material.chip.Chip
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.databinding.DialogServerBinding
import com.mobile.ecosnap.databinding.ItemCodeBinding
import com.mobile.ecosnap.databinding.ItemPointBinding
import kotlinx.coroutines.launch
import java.util.Locale

/**
 * Thiết lập nhóm chip lọc chọn 1 (Single-Selection Filter Chips) tái sử dụng trên Bản đồ, Mã đổi cây, Lịch sử tiệm và Admin.
 */
fun ChipGroup.setupFilterChips(
    options: List<Pair<String?, String>>,
    selectedIndex: Int = 0,
    onSelect: (String?) -> Unit,
) {
    removeAllViews()
    options.forEachIndexed { idx, (value, label) ->
        val chip = LayoutInflater.from(context).inflate(R.layout.item_filter_chip, this, false) as Chip
        chip.id = View.generateViewId()
        chip.text = label
        chip.tag = value
        addView(chip)
        if (idx == selectedIndex) chip.isChecked = true
    }
    setOnCheckedStateChangeListener { group, ids ->
        val chip = ids.firstOrNull()?.let { group.findViewById<Chip>(it) } ?: return@setOnCheckedStateChangeListener
        onSelect(chip.tag as String?)
    }
}

/**
 * Tạo badge chip màu sắc + biểu tượng theo mã nhóm rác (`plastic`, `paper`, `metal`, ...).
 */
fun Chip.bindWasteBadge(code: String) {
    val w = WasteCatalog.of(code)
    text = w.name
    isCheckable = false
    isClickable = false
    chipBackgroundColor = ColorStateList.valueOf(
        Color.argb(32, Color.red(w.color), Color.green(w.color), Color.blue(w.color))
    )
    setTextColor(darkerColor(w.color))
    chipStrokeWidth = 0f
    chipIcon = context.getDrawable(w.icon)
    chipIconTint = ColorStateList.valueOf(darkerColor(w.color))
    isChipIconVisible = true
    chipMinHeight = 32f * resources.displayMetrics.density
    textSize = 13f
}

/**
 * Gắn giao diện Thẻ điểm thu gom rác dùng chung cho cả Bản đồ Người dùng và Duyệt điểm của Admin.
 */
object CollectionPointCardBinder {
    fun bind(
        ib: ItemPointBinding,
        name: String,
        address: String?,
        lat: Double,
        lng: Double,
        hours: String?,
        distanceKm: Double?,
        categoryCodes: List<String>,
        description: String? = null,
    ) {
        ib.tvName.text = name
        ib.tvAddress.text = address ?: String.format(Locale.US, "%.5f, %.5f", lat, lng)
        val cleanDesc = description?.trim()?.takeIf { it.isNotEmpty() }
        ib.tvDescription.visible(cleanDesc != null)
        if (cleanDesc != null) {
            ib.tvDescription.text = cleanDesc
        }
        ib.tvHours.text = hours ?: "07:00 – 19:00 (T2–CN)"

        if (distanceKm != null) {
            ib.tvDistance.visible(true)
            ib.tvDistance.text = if (distanceKm < 1.0) {
                "${(distanceKm * 1000).toInt()} m"
            } else {
                String.format(Locale.US, "%.1f km", distanceKm)
            }
        } else {
            ib.tvDistance.visible(false)
        }

        ib.chipsTypes.removeAllViews()
        categoryCodes.forEach { code ->
            ib.chipsTypes.addView(Chip(ib.root.context).apply { bindWasteBadge(code) })
        }

        ib.btnDirections.setOnClickListener {
            val uri = Uri.parse("geo:$lat,$lng?q=$lat,$lng(${Uri.encode(name)})")
            runCatching {
                ib.root.context.startActivity(Intent(Intent.ACTION_VIEW, uri))
            }.onFailure {
                ib.root.snack("Thiết bị chưa cài ứng dụng Bản đồ")
            }
        }
    }
}

/**
 * Tô màu nhãn trạng thái cho Phiếu đổi cây dùng chung ở cả Người dùng và Đối tác.
 */
object RedemptionStatusStyler {
    fun styleStatusBadge(ib: ItemCodeBinding, status: String) {
        val ctx = ib.root.context
        ib.tvStatus.text = FormatUtil.statusLabel(status)
        when (status) {
            "pending", "active" -> {
                ib.tvStatus.setBackgroundResource(R.drawable.bg_pill_tint)
                ib.tvStatus.setTextColor(ctx.getColor(R.color.eco_primary_dark))
            }
            "redeemed" -> {
                ib.tvStatus.setBackgroundResource(R.drawable.bg_info_box)
                ib.tvStatus.setTextColor(ctx.getColor(R.color.eco_info))
            }
            else -> {
                ib.tvStatus.setBackgroundResource(R.drawable.bg_error_box)
                ib.tvStatus.setTextColor(ctx.getColor(R.color.eco_error))
            }
        }
    }
}

/**
 * Hộp thoại cấu hình Máy chủ API kèm nút "Kiểm tra" (`/api/v1/health`) dùng chung ở Login và Cá nhân.
 */
object ServerSettingsDialog {
    fun show(activity: AppCompatActivity, onSaved: () -> Unit = {}) {
        val container = activity.appContainer
        val b = DialogServerBinding.inflate(activity.layoutInflater)
        b.etUrl.setText(
            if (container.sessionManager.hasCustomApiBaseUrl() || !com.mobile.ecosnap.core.config.AppConfig.isDefaultBaseLocal()) {
                container.sessionManager.getServerOrigin()
            } else {
                "http://127.0.0.1:3000"
            }
        )

        val dlg = MaterialAlertDialogBuilder(activity)
            .setTitle("Cài đặt máy chủ")
            .setView(b.root)
            .setNeutralButton("Kiểm tra", null)
            .setNegativeButton("Mặc định Auto") { _, _ ->
                container.sessionManager.setApiBaseUrl(null)
                onSaved()
            }
            .setPositiveButton("Lưu", null)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                val raw = b.etUrl.text?.toString()?.trim().orEmpty()
                val err = Validators.validateServerUrl(raw)
                if (err != null) {
                    b.tilUrl.error = err
                    return@setOnClickListener
                }
                b.tilUrl.error = null
                val previous = if (container.sessionManager.hasCustomApiBaseUrl()) {
                    container.sessionManager.getApiBaseUrl()
                } else {
                    null
                }
                container.sessionManager.setApiBaseUrl(raw)
                b.tvStatus.text = "Đang kiểm tra kết nối tới ${container.sessionManager.getApiBaseUrl()} …"

                activity.lifecycleScope.launch {
                    when (val res = container.ecoRepository.checkHealth()) {
                        is ApiResult.Success -> {
                            b.tvStatus.text = "✓ Kết nối thành công (${res.data.status ?: "ok"})! Bấm Lưu để áp dụng."
                        }
                        is ApiResult.Error -> {
                            b.tvStatus.text = "✗ ${res.message}"
                        }
                    }
                    container.sessionManager.setApiBaseUrl(previous)
                }
            }

            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val raw = b.etUrl.text?.toString()?.trim().orEmpty()
                if (raw.isEmpty()) {
                    container.sessionManager.setApiBaseUrl(null)
                    onSaved()
                    dlg.dismiss()
                    return@setOnClickListener
                }
                val err = Validators.validateServerUrl(raw)
                if (err != null) {
                    b.tilUrl.error = err
                } else {
                    container.sessionManager.setApiBaseUrl(raw)
                    onSaved()
                    dlg.dismiss()
                }
            }
        }
        dlg.show()
    }
}
