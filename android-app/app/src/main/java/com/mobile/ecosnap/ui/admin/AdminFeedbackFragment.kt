package com.mobile.ecosnap.ui.admin

import android.content.Intent
import androidx.activity.result.contract.ActivityResultContracts
import com.mobile.ecosnap.core.data.MarkTrainedRequest
import com.mobile.ecosnap.core.ui.renderPage
import com.mobile.ecosnap.databinding.ViewPagerControlsBinding
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.bumptech.glide.Glide
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.data.ScanFeedbackDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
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

class AdminFeedbackFragment : BaseListFragment() {
    override val title = "Phản hồi AI"
    override val subtitle = "Chạm vào mẫu chờ duyệt để xem ảnh và quyết định nhãn đúng"

    private lateinit var adapter: SimpleBindingAdapter<ScanFeedbackDto, ItemFeedbackBinding>
    private lateinit var pages: ViewPagerControlsBinding
    private var currentPage = 1
    private var status: String? = "pending"

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemFeedbackBinding::inflate) { ib, f, _ -> bind(ib, f) }
        b.rv.adapter = adapter
        pages = ViewPagerControlsBinding.inflate(layoutInflater, b.header, true)
        b.chips.setupFilterChips(
            listOf("pending" to "Chờ duyệt", "approved" to "Đã duyệt", "rejected" to "Từ chối", null to "Tất cả")
        ) {
            currentPage = 1
            status = it
            adapter.submit(emptyList())
            load()
        }
        b.fab.visible(true)
        b.fab.text = getString(R.string.export_dataset)
        b.fab.setOnClickListener { exportDataset() }
    }

    private fun confidenceText(c: Double): String =
        String.format(Locale.US, "%.0f%%", if (c <= 1.0) c * 100 else c)

    private fun bind(ib: ItemFeedbackBinding, f: ScanFeedbackDto) {
        val url = container.sessionManager.resolveAssetUrl(f.imageUrl)
        if (url != null) Glide.with(ib.ivThumb).load(url).centerCrop().into(ib.ivThumb) else ib.ivThumb.setImageDrawable(null)
        ib.tvTitle.text = getString(R.string.feedback_classes, f.predictedCategory.name, f.suggestedCategory.name)
        ib.tvSub.text = "AI tin ${confidenceText(f.confidence)}" + (f.note?.takeIf { it.isNotBlank() }?.let { " · “$it”" } ?: "")
        val (label, resolvedColor) = when (f.reviewStatus) {
            "approved" -> {
                val verified = f.verifiedCategory?.name ?: f.suggestedCategory.name
                val trained = f.trainedModelVersion?.let { " · đã train $it" } ?: f.holdoutModelVersion?.let { " · đánh giá $it" } ?: " · chưa train"
                "Đã duyệt: $verified$trained" to requireContext().themeColor(R.attr.ecoPrimaryDark)
            }
            "rejected" -> "Đã từ chối" to requireContext().themeColor(R.attr.ecoTextMuted)
            else -> "Chờ duyệt" to requireContext().getColor(R.color.eco_warning)
        }
        ib.tvStatus.text = label
        ib.tvStatus.setTextColor(resolvedColor)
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

    private fun exportDataset() {
        b.fab.isEnabled = false
        b.fab.text = getString(R.string.preparing_dataset)
        viewLifecycleOwner.lifecycleScope.launch {
            val dest = File(requireContext().cacheDir, "exports/ecosnap-feedback-dataset.zip")
            val res = container.ecoRepository.downloadFeedbackDataset(dest, onlyUntrained = true)
            if (!hasView) return@launch
            b.fab.isEnabled = true
            b.fab.text = getString(R.string.export_dataset)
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

    private val openReport = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri == null || !hasView) return@registerForActivityResult
        val resolver = requireContext().contentResolver
        val gson = container.gson
        viewLifecycleOwner.lifecycleScope.launch {
            val report = withContext(Dispatchers.IO) {
                runCatching {
                    resolver.openInputStream(uri)!!.bufferedReader().use {
                        gson.fromJson(it, MarkTrainedRequest::class.java).apply { validate() }
                    }
                }.getOrNull()
            }
            if (report == null) {
                b.root.showEcoSnackbar("Tệp không hợp lệ. Chọn feedback_usage.json do script huấn luyện tạo.", isError = true)
                return@launch
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Xác nhận phiên bản " + report.modelVersion)
                .setMessage("Ghi nhận " + report.feedbackIds.size + " mẫu huấn luyện và " +
                    report.holdoutIds.size + " mẫu đánh giá theo báo cáo này?")
                .setNegativeButton("Hủy", null)
                .setPositiveButton("Xác nhận") { _, _ ->
                    launchApi({ container.ecoRepository.markFeedbackTrained(report) }) {
                        b.root.showEcoSnackbar("Huấn luyện " + it.updatedCount + " · Đánh giá " +
                            it.holdoutCount + " · Bỏ qua " + it.skippedCount)
                        load()
                    }
                }.show()
        }
    }

    fun confirmMarkTrained() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhập báo cáo huấn luyện")
            .setMessage("Sau khi đăng model, chọn tệp feedback_usage.json từ đúng lần huấn luyện.")
            .setNegativeButton("Hủy", null)
            .setPositiveButton("Chọn tệp") { _, _ -> openReport.launch(arrayOf("application/json", "text/plain")) }
            .show()
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        val selected = status
        val target = currentPage
        launchApi({ container.ecoRepository.listAdminFeedbacks(selected, page = target) }, onError = { showError(it.message) }) { page ->
            if (selected != status || target != currentPage) return@launchApi
            if (page.items.isEmpty() && currentPage > 1) {
                currentPage--
                load()
                return@launchApi
            }
            pages.renderPage(page) {
                currentPage = it
                b.rv.scrollToPosition(0)
                load()
            }
            showList(
                adapter, page.items,
                "Chưa có phản hồi",
                "Khi người dùng chọn lại nhãn khác với dự đoán của AI, mẫu sẽ hiện ở đây để bạn duyệt.",
                R.drawable.ic_photo_camera,
            )
        }
    }
}
