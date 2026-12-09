package com.mobile.ecosnap.ui.admin

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.data.AdminDashboardStatsDto
import com.mobile.ecosnap.core.ui.EcoChartsHelper
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.confirmLogout
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.FragmentAdminDashboardBinding
import com.mobile.ecosnap.databinding.ItemKpiBinding

/** Tab Tổng quan: banner đề xuất chờ duyệt, 4 KPI, biểu đồ 7 ngày & cơ cấu nhóm rác. */
class AdminDashboardFragment : Fragment() {
    private var _b: FragmentAdminDashboardBinding? = null
    private val b get() = _b!!
    private lateinit var state: StateViewHelper
    private val container by lazy { requireContext().appContainer }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentAdminDashboardBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        state = StateViewHelper(b.state, b.content)
        b.tvHello.text = "Xin chào, ${container.sessionManager.currentUser.value?.displayName ?: "Quản trị viên"}"
        b.swipe.setColorSchemeResources(R.color.eco_primary)
        b.swipe.setOnRefreshListener { load() }
        b.cardPending.setOnClickListener { (activity as? AdminMainActivity)?.openPoints() }
        b.btnLogout.setOnClickListener { confirmLogout() }
        state.loading("Đang tải số liệu…")
        load()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) load()
    }

    private fun load() {
        if (_b == null) return
        launchApi(
            call = { container.ecoRepository.getAdminStats() },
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

    private fun render(s: AdminDashboardStatsDto) {
        val pending = s.pendingPoints
        b.tvPendingCount.text = pending.toString()
        b.tvPendingTitle.text = if (pending > 0) "$pending điểm thu gom chờ duyệt" else "Không có đề xuất chờ duyệt"
        b.cardPending.setCardBackgroundColor(
            requireContext().getColor(if (pending > 0) R.color.eco_warning_tint else R.color.eco_primary_tint)
        )
        (activity as? AdminMainActivity)?.setPendingBadge(pending)
        kpi(b.kpiUsers, R.drawable.ic_group, FormatUtil.points(s.totalUsers), "người dùng · +${s.newUsersWeek} tuần này")
        kpi(b.kpiScans, R.drawable.ic_photo_camera, FormatUtil.points(s.scansToday), "lượt quét hôm nay · ${s.scansWeek} tuần")
        kpi(b.kpiPoints, R.drawable.ic_eco, FormatUtil.points(s.pointsAwarded), "điểm xanh đã cộng")
        kpi(b.kpiRedeem, R.drawable.ic_local_florist, "${s.redemptionsRedeemed}/${s.redemptionsTotal}", "cây đã giao / mã đã tạo")
        EcoChartsHelper.bindBar(
            b.barChart,
            s.daily.map { FormatUtil.dayShort(it.date) },
            s.daily.map { it.scans.toFloat() },
            "Lượt quét",
        )
        EcoChartsHelper.bindPie(b.pieChart, s.byClass, "${s.byClass.sumOf { it.scans }}\nlượt quét")
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
