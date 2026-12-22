package com.mobile.ecosnap.ui.admin

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import android.content.res.ColorStateList
import android.graphics.Color
import com.mobile.ecosnap.core.data.AdminDashboardStatsDto
import com.mobile.ecosnap.core.data.ModelQualityDto
import com.mobile.ecosnap.core.theme.SeasonalThemeManager
import com.mobile.ecosnap.core.theme.showThemePickerDialog
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.EcoChartsHelper
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.confirmLogout
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.FragmentAdminDashboardBinding
import com.mobile.ecosnap.databinding.ItemKpiBinding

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
        val hello = "Xin chào, ${container.sessionManager.currentUser.value?.displayName ?: "Quản trị viên"}"
        val isChristmas = SeasonalThemeManager.isChristmasActive(requireContext())
        b.tvHello.text = if (isChristmas) "Giáng sinh an lành · $hello" else hello
        if (isChristmas) applyChristmasHeader()
        b.swipe.setColorSchemeColors(requireContext().themeColor(R.attr.ecoPrimary))
        b.swipe.setOnRefreshListener { load() }
        b.cardPending.setOnClickListener { (activity as? AdminMainActivity)?.openPoints() }
        b.cardFeedback.setOnClickListener { startActivity(Intent(requireContext(), AdminFeedbackActivity::class.java)) }
        b.btnTheme.setOnClickListener { showThemePickerDialog() }
        b.btnLogout.setOnClickListener { confirmLogout() }
        state.loading("Đang tải số liệu…")
        load()
    }

    private fun applyChristmasHeader() {
        val ctx = requireContext()
        val onHero = ctx.themeColor(R.attr.ecoOnHero)
        val pad = resources.getDimensionPixelSize(R.dimen.sp_3)
        b.header.setBackgroundResource(R.drawable.bg_hero_christmas)
        (b.header.layoutParams as ViewGroup.MarginLayoutParams).bottomMargin = resources.getDimensionPixelSize(R.dimen.sp_2)
        b.headerRow.setPadding(pad, pad, resources.getDimensionPixelSize(R.dimen.sp_1), pad)
        b.headerSnowfall.visible(true)
        b.ivXmasTree.visible(true)
        b.ivXmasTree.imageTintList = ColorStateList.valueOf(onHero)
        b.tvTitle.setTextColor(onHero)
        b.tvHello.setTextColor(ctx.themeColor(R.attr.ecoOnHeroMuted))
        b.btnTheme.imageTintList = ColorStateList.valueOf(onHero)
        b.btnLogout.imageTintList = ColorStateList.valueOf(onHero)
    }

    override fun onResume() {
        super.onResume()
        // Quay lại từ màn duyệt phản hồi AI -> cập nhật lại số chờ duyệt
        if (_b != null && !isHidden && ::state.isInitialized) load()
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
            if (pending > 0) requireContext().getColor(R.color.eco_warning_tint)
            else requireContext().themeColor(R.attr.ecoPrimaryTint)
        )
        b.tvFeedbackCount.text = s.pendingFeedbacks.toString()
        b.tvFeedbackTitle.text =
            if (s.pendingFeedbacks > 0) "${s.pendingFeedbacks} phản hồi AI chờ duyệt" else "Phản hồi AI & dữ liệu train"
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
        renderModel(s.model)
    }

    private fun rateColor(rate: Double): Int = Color.parseColor(
        when {
            rate >= 0.90 -> "#55663A"
            rate >= 0.75 -> "#B26A00"
            else -> "#C62828"
        }
    )

    /** Chất lượng AI ước tính từ việc người dùng có sửa nhãn hay không (không phải độ chính xác lúc train) */
    private fun renderModel(m: ModelQualityDto?) {
        if (m == null) {
            b.cardModel.visibility = View.GONE
            return
        }
        b.cardModel.visibility = View.VISIBLE
        val rate = m.agreementRate
        if (rate == null) {
            b.tvModelRate.text = "—"
            b.tvModelRate.setTextColor(Color.parseColor("#566044"))
            b.tvModelSub.text = "Chưa có lượt quét trong ${m.windowDays} ngày qua · Model: ${m.activeVersion ?: "chưa kích hoạt"}"
        } else {
            b.tvModelRate.text = String.format(java.util.Locale.US, "%.1f%%", rate * 100)
            b.tvModelRate.setTextColor(rateColor(rate))
            b.tvModelSub.text = "Người dùng đồng ý với AI · ${m.scans} lượt quét, ${m.corrected} lượt bị sửa nhãn " +
                "(${m.windowDays} ngày) · Model: ${m.activeVersion ?: "chưa kích hoạt"}\n" +
                "Đây là số ước tính từ hành vi người dùng, thường cao hơn độ chính xác thật."
        }
        val withData = m.byClass.filter { it.scans > 0 && it.agreementRate != null }
        EcoChartsHelper.bindHorizontalBars(
            b.modelChart,
            withData.map { it.className },
            withData.map { (it.agreementRate!! * 100).toFloat() },
            colors = withData.map { rateColor(it.agreementRate!!) },
            percent = true,
            emptyText = "Chưa có dữ liệu theo nhóm",
        )
        val versionLines = m.versions.filter { it.scans > 0 }.joinToString("\n") { v ->
            val r = v.agreementRate?.let { String.format(java.util.Locale.US, "%.1f%%", it * 100) } ?: "—"
            "${if (v.isActive) "● " else "○ "}${v.version}: $r (${v.scans} lượt)"
        }
        b.tvModelVersions.text = buildString {
            if (versionLines.isNotEmpty()) append("So sánh các phiên bản:\n").append(versionLines).append("\n")
            append("Dữ liệu train: ${m.feedbackApprovedUntrained} mẫu đã duyệt chờ train · ${m.feedbackPending} phản hồi chờ duyệt")
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
