package com.mobile.ecosnap.ui.admin

import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.AdminCollectionPointDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.CollectionPointCardBinder
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ItemPointBinding

/** Tab Điểm gom: duyệt / từ chối điểm thu gom người dùng đề xuất, xoá điểm đã có. */
class AdminPointsFragment : BaseListFragment() {
    override val title = "Điểm thu gom"
    override val subtitle = "Đề xuất của người dùng chỉ hiện trên bản đồ sau khi được duyệt"

    private lateinit var adapter: SimpleBindingAdapter<AdminCollectionPointDto, ItemPointBinding>
    private var status: String? = "pending"

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemPointBinding::inflate) { ib, p, _ -> bind(ib, p) }
        b.rv.adapter = adapter
        b.chips.setupFilterChips(
            listOf("pending" to "Chờ duyệt", "approved" to "Đã duyệt", "rejected" to "Đã từ chối")
        ) {
            status = it
            adapter.submit(emptyList())
            load()
        }
    }

    private fun bind(ib: ItemPointBinding, p: AdminCollectionPointDto) {
        CollectionPointCardBinder.bind(
            ib, p.name, p.address, p.latitude, p.longitude, p.openHours, null, p.categories.map { it.code }, p.description,
        )
        ib.tvDistance.visible(p.status == "pending")
        ib.tvDistance.text = p.suggestedByUsername?.let { "Đề xuất bởi @$it" } ?: "Chờ duyệt"
        ib.adminActions.visible(true)
        if (p.status == "pending") {
            ib.btnApprove.visible(true)
            ib.btnReject.text = "Từ chối"
            ib.btnApprove.setOnClickListener { review(p, "approved") }
            ib.btnReject.setOnClickListener { review(p, "rejected") }
        } else {
            ib.btnApprove.visible(false)
            ib.btnReject.text = "Xoá điểm"
            ib.btnReject.setOnClickListener {
                confirmDialog("Xoá \"${p.name}\"?", "Điểm này sẽ biến mất khỏi bản đồ.", "Xoá") {
                    launchApi({ container.ecoRepository.deleteAdminCollectionPoint(p.id) }) { removed(p, "Đã xoá điểm") }
                }
            }
        }
    }

    private fun review(p: AdminCollectionPointDto, decision: String) {
        launchApi({ container.ecoRepository.reviewAdminCollectionPoint(p.id, decision) }) {
            removed(p, if (decision == "approved") "Đã duyệt – điểm đã hiện trên bản đồ" else "Đã từ chối đề xuất")
        }
    }

    private fun removed(p: AdminCollectionPointDto, msg: String) {
        val list = adapter.items.filter { it.id != p.id }
        showList(adapter, list, emptyTitle(), emptyMessage(), emptyIcon())
        b.root.showEcoSnackbar(msg)
        (activity as? AdminMainActivity)?.refreshBadge()
    }

    private fun emptyTitle() = if (status == "pending") "Không có đề xuất chờ duyệt" else "Danh sách trống"
    private fun emptyMessage() =
        if (status == "pending") "Tuyệt! Mọi đề xuất đã được xử lý." else "Chưa có điểm nào ở trạng thái này."
    private fun emptyIcon() = if (status == "pending") R.drawable.ic_verified else R.drawable.ic_place

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.listAdminCollectionPoints(status) }, onError = { showError(it.message) }) { list ->
            showList(adapter, list, emptyTitle(), emptyMessage(), emptyIcon())
            if (status == "pending") (activity as? AdminMainActivity)?.setPendingBadge(list.size)
        }
    }
}
