package com.mobile.ecosnap.ui.partner

import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.data.PartnerStatsDto
import com.mobile.ecosnap.core.ui.EcoChartsHelper
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.FragmentPartnerStatsBinding
import com.mobile.ecosnap.databinding.ItemKpiBinding

/** Tab "Thống kê" (chỉ Quản lý tiệm): đơn đã giao theo ngày, loại cây được đổi nhiều, tồn kho theo loại cây. */
class PartnerStatsFragment : Fragment() {
    private var _b: FragmentPartnerStatsBinding? = null
    private val b get() = _b!!
    private lateinit var state: StateViewHelper
    private val container by lazy { requireContext().appContainer }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentPartnerStatsBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        state = StateViewHelper(b.state, b.content)
        b.swipe.setColorSchemeResources(R.color.eco_primary)
        b.swipe.setOnRefreshListener { load() }
        state.loading("Đang tải thống kê…")
        load()
    }

    override fun onResume() {
        super.onResume()
        if (_b != null && !isHidden && ::state.isInitialized) load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden && _b != null) load()
    }

    private fun load() {
        if (_b == null) return
        launchApi(
            call = { container.ecoRepository.getPartnerStats() },
            onError = { b.swipe.isRefreshing = false; state.error(it.message) { state.loading(); load() } },
        ) { s ->
            b.swipe.isRefreshing = false
            state.hide()
            render(s)
        }
    }

    private fun kpi(k: ItemKpiBinding, icon: Int, value: String, label: String) {
        k.ivIcon.setImageResource(icon)
        k.tvValue.text = value
        k.tvLabel.text = label
    }

    private fun render(s: PartnerStatsDto) {
        b.tvStationName.text = container.sessionManager.currentUser.value?.partnerName.orEmpty()
        kpi(b.kpiToday, R.drawable.ic_local_florist, s.redeemedToday.toString(), "cây giao hôm nay · ${s.redeemedWeek} trong tuần")
        kpi(b.kpiTotal, R.drawable.ic_group, s.totalRedeemed.toString(), "cây đã giao · ${s.uniqueCustomers} khách · ${s.redeemedMonth} trong 30 ngày")
        kpi(b.kpiPending, R.drawable.ic_history, s.pendingRedemptions.toString(), "mã đang chờ khách nhận")
        kpi(b.kpiStock, R.drawable.ic_inventory_2, s.availablePlants.toString(), "chậu sẵn có · ${s.damagedPlants} hỏng")

        EcoChartsHelper.bindBar(
            b.dailyChart,
            s.daily.map { FormatUtil.dayShort(it.date) },
            s.daily.map { it.redeemed.toFloat() },
            "Cây đã giao",
        )

        val byRedeemed = s.byPlant.sortedByDescending { it.redeemed }
        EcoChartsHelper.bindHorizontalBars(
            b.plantChart,
            byRedeemed.map { it.name },
            byRedeemed.map { it.redeemed.toFloat() },
            emptyText = "Chưa giao cây nào",
        )

        // Tồn kho: đỏ khi hết, vàng khi sắp hết (≤ 2 chậu), xanh khi còn đủ
        val stock = s.byPlant.sortedBy { it.available }
        val low = stock.count { it.available <= 2 }
        b.tvStockNote.text = if (low > 0) "$low loại cây sắp hết hoặc đã hết (≤ 2 chậu)" else "Tất cả loại cây còn đủ chậu"
        EcoChartsHelper.bindHorizontalBars(
            b.stockChart,
            stock.map { it.name },
            stock.map { it.available.toFloat() },
            colors = stock.map {
                Color.parseColor(
                    when {
                        it.available == 0L -> "#C62828"
                        it.available <= 2L -> "#B26A00"
                        else -> "#2E7D32"
                    }
                )
            },
            emptyText = "Chưa có chậu nào trong kho",
        )
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
