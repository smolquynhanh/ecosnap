package com.mobile.ecosnap.ui.partner

import android.os.Handler
import android.os.Looper
import androidx.core.widget.doAfterTextChanged
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.PartnerRedemptionItemDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.RedemptionStatusStyler
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.ContractPdfGenerator
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.ItemCodeBinding
import com.mobile.ecosnap.databinding.ViewSearchHeaderBinding

/**
 * Tab "Lịch sử đổi": các mã đổi cây của trạm, lọc theo trạng thái; mã đã giao có nút xuất lại Hợp đồng PDF.
 */
class PartnerHistoryFragment : BaseListFragment() {
    override val title = "Lịch sử đổi cây"
    override val subtitle = "Mã đã giao có thể xuất lại Hợp đồng PDF bất cứ lúc nào"

    private lateinit var adapter: SimpleBindingAdapter<PartnerRedemptionItemDto, ItemCodeBinding>
    private var status: String? = "redeemed"
    private var query = ""
    private val handler = Handler(Looper.getMainLooper())

    override fun onListReady() {
        val search = ViewSearchHeaderBinding.inflate(layoutInflater, b.header, true)
        search.tilSearch.hint = "Tìm theo tên khách, tên cây, mã QR hoặc barcode"
        search.etSearch.doAfterTextChanged {
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                val q = it?.toString()?.trim().orEmpty()
                if (q != query) {
                    query = q
                    load()
                }
            }, 350L)
        }
        adapter = SimpleBindingAdapter(ItemCodeBinding::inflate) { ib, r, _ -> bind(ib, r) }
        b.rv.adapter = adapter
        b.chips.setupFilterChips(
            listOf("redeemed" to "Đã giao", "pending" to "Chờ nhận", "expired" to "Hết hạn", null to "Tất cả")
        ) {
            status = it
            adapter.submit(emptyList())
            load()
        }
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    private fun bind(ib: ItemCodeBinding, r: PartnerRedemptionItemDto) {
        PlantArtHelper.load(ib.ivPlant, null, r.plantName)
        ib.tvTitle.text = "${r.plantName} · ${r.customerName}"
        ib.tvCode.text = r.qrToken + (r.plantBarcode?.let { "  ·  🌱 $it" } ?: "")
        ib.tvSub.text = when (r.status) {
            "redeemed" -> "Giao lúc ${FormatUtil.dateTime(r.redeemedAt)}" + (r.receiptNo?.let { " · Phiếu $it" } ?: "")
            else -> "Tạo ${FormatUtil.date(r.createdAt)} · HSD ${FormatUtil.date(r.expiresAt)}"
        }
        RedemptionStatusStyler.styleStatusBadge(ib, r.status)
        val canPdf = r.status == "redeemed"
        ib.btnAction.visible(canPdf)
        ib.btnAction.text = "Hợp đồng PDF"
        ib.btnAction.setOnClickListener { exportPdf(r.qrToken) }
    }

    private fun exportPdf(code: String) {
        launchApi({ container.ecoRepository.getRedemptionByCode(code) }) { contract ->
            runCatching { ContractPdfGenerator.create(requireContext(), contract) }
                .onSuccess { ContractPdfGenerator.share(requireContext(), it) }
        }
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.listPartnerRedemptions(status, query) }, onError = { showError(it.message) }) { list ->
            if (query.isNotEmpty()) {
                showList(adapter, list, "Không tìm thấy", "Không có lượt đổi nào khớp \"$query\". Thử đổi bộ lọc trạng thái hoặc từ khóa.", R.drawable.ic_history)
            } else {
                showList(adapter, list, "Chưa có lượt đổi", "Khi khách đến nhận cây, lịch sử sẽ hiện ở đây.", R.drawable.ic_history)
            }
        }
    }
}
