package com.mobile.ecosnap.ui.partner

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

/**
 * Tab "Lịch sử đổi": các mã đổi cây của trạm, lọc theo trạng thái; mã đã giao có nút xuất lại Hợp đồng PDF.
 */
class PartnerHistoryFragment : BaseListFragment() {
    override val title = "Lịch sử đổi cây"
    override val subtitle = "Mã đã giao có thể xuất lại Hợp đồng PDF bất cứ lúc nào"

    private lateinit var adapter: SimpleBindingAdapter<PartnerRedemptionItemDto, ItemCodeBinding>
    private var status: String? = "redeemed"

    override fun onListReady() {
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
        launchApi({ container.ecoRepository.listPartnerRedemptions(status) }, onError = { showError(it.message) }) { list ->
            showList(adapter, list, "Chưa có lượt đổi", "Khi khách đến nhận cây, lịch sử sẽ hiện ở đây.", R.drawable.ic_history)
        }
    }
}
