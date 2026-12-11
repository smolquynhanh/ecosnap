package com.mobile.ecosnap.ui.admin

import android.content.Intent
import android.text.InputType
import android.widget.EditText
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.data.ScanFeedbackDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.DialogFeedbackReviewBinding
import com.mobile.ecosnap.databinding.ItemFeedbackBinding
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale

/**
 * Danh sách phản hồi "AI nhận diện sai" của người dùng. Admin xem ảnh, duyệt (đúng nhãn người dùng đề xuất
 * hoặc chọn nhãn khác) hoặc từ chối. Mẫu đã duyệt sẽ được đưa vào gói ZIP để train lại model.
 */
class AdminFeedbackFragment : BaseListFragment() {
    override val title = "Phản hồi AI"
    override val subtitle = "Chạm vào mẫu chờ duyệt để xem ảnh và quyết định nhãn đúng"

    private lateinit var adapter: SimpleBindingAdapter<ScanFeedbackDto, ItemFeedbackBinding>
    private var status: String? = "pending"

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemFeedbackBinding::inflate) { ib, f, _ -> bind(ib, f) }
        b.rv.adapter = adapter
        b.chips.setupFilterChips(
            listOf("pending" to "Chờ duyệt", "approved" to "Đã duyệt", "rejected" to "Từ chối", null to "Tất cả")
        ) {
            status = it
            adapter.submit(emptyList())
            load()
        }
        b.fab.visible(true)
        b.fab.text = "Xuất dataset (ZIP)"
        b.fab.setOnClickListener { exportDataset() }
    }

    private fun confidenceText(c: Double): String =
        String.format(Locale.US, "%.0f%%", if (c <= 1.0) c * 100 else c)

    private fun bind(ib: ItemFeedbackBinding, f: ScanFeedbackDto) {
        val url = container.sessionManager.resolveAssetUrl(f.imageUrl)
        if (url != null) Glide.with(ib.ivThumb).load(url).centerCrop().into(ib.ivThumb) else ib.ivThumb.setImageDrawable(null)
        ib.tvTitle.text = "${f.predictedCategory.name} → ${f.suggestedCategory.name}"
        ib.tvSub.text = "AI tin ${confidenceText(f.confidence)}" + (f.note?.takeIf { it.isNotBlank() }?.let { " · “$it”" } ?: "")
        val (label, color) = when (f.reviewStatus) {
            "approved" -> {
                val verified = f.verifiedCategory?.name ?: f.suggestedCategory.name
                val trained = f.trainedModelVersion?.let { " · đã train $it" } ?: " · chưa train"
                "Đã duyệt: $verified$trained" to R.color.eco_primary_dark
            }
            "rejected" -> "Đã từ chối" to R.color.eco_text_muted
            else -> "Chờ duyệt" to R.color.eco_warning
        }
        ib.tvStatus.text = label
        ib.tvStatus.setTextColor(requireContext().getColor(color))
        ib.root.setOnClickListener { if (f.reviewStatus == "pending") showReview(f) else showReadOnly(f) }
    }

    private fun photoDialogView(f: ScanFeedbackDto): DialogFeedbackReviewBinding {
        val d = DialogFeedbackReviewBinding.inflate(layoutInflater)
        container.sessionManager.resolveAssetUrl(f.imageUrl)?.let { Glide.with(d.ivPhoto).load(it).into(d.ivPhoto) }
        d.tvInfo.text = "AI dự đoán: ${f.predictedCategory.name} (${confidenceText(f.confidence)})\n" +
            "Người dùng báo đúng là: ${f.suggestedCategory.name}" +
            (f.note?.takeIf { it.isNotBlank() }?.let { "\nGhi chú: $it" } ?: "") +
            (f.modelVersion?.let { "\nModel: $it" } ?: "")
        return d
    }

    private fun showReadOnly(f: ScanFeedbackDto) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Phản hồi #${f.id}")
            .setView(photoDialogView(f).root)
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun showReview(f: ScanFeedbackDto) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Duyệt phản hồi #${f.id}")
            .setView(photoDialogView(f).root)
            .setPositiveButton("Duyệt: ${f.suggestedCategory.name}") { _, _ -> review(f, true, null) }
            .setNeutralButton("Chọn nhãn khác") { _, _ -> pickOtherLabel(f) }
            .setNegativeButton("Từ chối") { _, _ -> review(f, false, null) }
            .show()
    }

    private fun pickOtherLabel(f: ScanFeedbackDto) {
        val options = WasteCatalog.all
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhãn đúng của ảnh này là gì?")
            .setItems(options.map { it.name }.toTypedArray()) { _, i -> review(f, true, options[i].code) }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun review(f: ScanFeedbackDto, approve: Boolean, verifiedCode: String?) {
        launchApi({ container.ecoRepository.reviewAdminFeedback(f.id, approve, verifiedCode) }) {
            b.root.showEcoSnackbar(if (approve) "Đã duyệt mẫu #${f.id}" else "Đã từ chối mẫu #${f.id}")
            load()
        }
    }

    // ---------- Xuất dataset & đánh dấu đã train ----------

    private fun exportDataset() {
        b.fab.isEnabled = false
        b.fab.text = "Đang tạo gói dữ liệu…"
        viewLifecycleOwner.lifecycleScope.launch {
            val dest = File(requireContext().cacheDir, "exports/ecosnap-feedback-dataset.zip")
            val res = container.ecoRepository.downloadFeedbackDataset(dest, onlyUntrained = true)
            if (!hasView) return@launch
            b.fab.isEnabled = true
            b.fab.text = "Xuất dataset (ZIP)"
            when (res) {
                is ApiResult.Success -> {
                    val uri = FileProvider.getUriForFile(requireContext(), "${requireContext().packageName}.fileprovider", res.data)
                    val send = Intent(Intent.ACTION_SEND)
                        .setType("application/zip")
                        .putExtra(Intent.EXTRA_STREAM, uri)
                        .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    startActivity(Intent.createChooser(send, "Chuyển gói dataset sang máy train"))
                }
                is ApiResult.Error -> b.root.showEcoSnackbar(res.message, isError = true)
            }
        }
    }

    fun confirmMarkTrained() {
        val input = EditText(requireContext()).apply {
            hint = "VD: mobilenetv3_v1.1.0"
            inputType = InputType.TYPE_CLASS_TEXT
        }
        val pad = (24 * resources.displayMetrics.density).toInt()
        val wrap = android.widget.FrameLayout(requireContext()).apply {
            setPadding(pad, pad / 2, pad, 0)
            addView(input)
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Đánh dấu mẫu đã train")
            .setMessage(
                "Chỉ bấm sau khi bạn đã train xong và đăng model mới. Mọi mẫu đã duyệt mà chưa train sẽ được gắn với " +
                    "phiên bản dưới đây và không xuất hiện trong lần xuất dataset sau."
            )
            .setView(wrap)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Đánh dấu") { _, _ ->
                val version = input.text?.toString()?.trim().orEmpty()
                if (version.isEmpty()) {
                    b.root.showEcoSnackbar("Cần nhập phiên bản model", isError = true)
                } else {
                    markTrained(version)
                }
            }
            .show()
    }

    private fun markTrained(version: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            val ids = mutableListOf<Long>()
            var page = 1
            while (page <= 40) {
                val res = container.ecoRepository.listAdminFeedbacks("approved", onlyUntrained = true, page = page, limit = 100)
                if (res !is ApiResult.Success) {
                    if (hasView && res is ApiResult.Error) b.root.showEcoSnackbar(res.message, isError = true)
                    return@launch
                }
                ids += res.data.items.map { it.id }
                if (res.data.items.size < 100) break
                page++
            }
            if (!hasView) return@launch
            if (ids.isEmpty()) {
                b.root.showEcoSnackbar("Không có mẫu đã duyệt nào đang chờ train")
                return@launch
            }
            when (val r = container.ecoRepository.markFeedbackTrained(ids, version)) {
                is ApiResult.Success -> {
                    b.root.showEcoSnackbar("Đã gắn ${r.data.updatedCount} mẫu với $version")
                    load()
                }
                is ApiResult.Error -> b.root.showEcoSnackbar(r.message, isError = true)
            }
        }
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.listAdminFeedbacks(status) }, onError = { showError(it.message) }) { page ->
            showList(
                adapter, page.items,
                "Chưa có phản hồi",
                "Khi người dùng chọn lại nhãn khác với dự đoán của AI, mẫu sẽ hiện ở đây để bạn duyệt.",
                R.drawable.ic_photo_camera,
            )
        }
    }
}
