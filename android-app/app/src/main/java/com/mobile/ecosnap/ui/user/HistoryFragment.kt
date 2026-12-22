package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.renderPage
import com.mobile.ecosnap.core.ui.snack
import kotlinx.coroutines.Job
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.bumptech.glide.Glide
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.data.ScanItemDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.EcoChartsHelper
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.FragmentHistoryBinding
import com.mobile.ecosnap.databinding.ItemScanBinding
import kotlinx.coroutines.launch

class HistoryFragment : Fragment() {
    private var _b: FragmentHistoryBinding? = null
    private val b get() = _b!!

    private val container by lazy { requireContext().appContainer }
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<ScanItemDto, ItemScanBinding>
    private var range = "week"
    private var page = 1
    private var loading: Job? = null

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentHistoryBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        state = StateViewHelper(b.state, b.content)
        adapter = SimpleBindingAdapter(ItemScanBinding::inflate) { ib, s, _ ->
            ib.root.setOnClickListener { scanActions(s) }
            val w = WasteCatalog.of(s.category.code)
            val pct = (s.confidence * 100).toInt()
            ib.tvClass.text = getString(R.string.scan_label, s.category.name, pct)
            ib.tvTime.text = FormatUtil.dateTime(s.createdAt)
            ib.tvPoints.text = getString(R.string.scan_points, s.pointsEarned)
            ib.iconWrap.backgroundTintList = ColorStateList.valueOf(
                Color.argb(36, Color.red(w.color), Color.green(w.color), Color.blue(w.color))
            )
            val resolvedUrl = container.sessionManager.resolveAssetUrl(s.imageUrl)
            ib.ivThumb.visible(resolvedUrl != null)
            ib.ivIcon.visible(resolvedUrl == null)
            if (resolvedUrl != null) {
                Glide.with(ib.ivThumb).load(resolvedUrl).circleCrop().into(ib.ivThumb)
            } else {
                ib.ivIcon.setImageResource(w.icon)
                ib.ivIcon.setColorFilter(w.color)
            }
        }
        b.rvScans.layoutManager = LinearLayoutManager(requireContext())
        b.rvScans.adapter = adapter

        b.toggleRange.addOnButtonCheckedListener { _, id, checked ->
            if (checked) {
                range = if (id == R.id.btnMonth) "month" else "week"
                loadHistoryAndStats()
            }
        }
        b.swipe.setColorSchemeColors(requireContext().themeColor(R.attr.ecoPrimary))
        b.swipe.setOnRefreshListener { loadHistoryAndStats() }
    }

    override fun onResume() {
        super.onResume()
        loadHistoryAndStats()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) loadHistoryAndStats()
    }

    private fun loadHistoryAndStats() {
        if (_b == null) return
        if (adapter.itemCount == 0) state.loading("Đang tải lịch sử…")

        loading?.cancel()
        loading = viewLifecycleOwner.lifecycleScope.launch {
            val statsRes = container.ecoRepository.getScanStats(range)
            val scansRes = container.ecoRepository.listScans(page)
            _b?.swipe?.isRefreshing = false
            if (_b == null) return@launch

            when {
                statsRes is ApiResult.Success && scansRes is ApiResult.Success -> {
                    val st = statsRes.data
                    b.tvTotalPoints.text = FormatUtil.points(st.totalPoints)
                    b.tvTotalScans.text = FormatUtil.points(st.totalScans)
                    b.tvBarTitle.text = if (range == "week") {
                        "Điểm theo ngày · 7 ngày qua"
                    } else {
                        "Điểm theo ngày · 30 ngày qua"
                    }
                    EcoChartsHelper.bindBar(
                        chart = b.barChart,
                        labels = st.daily.map { FormatUtil.dayShort(it.date) },
                        values = st.daily.map { it.points.toFloat() },
                        seriesLabel = "Điểm",
                    )
                    EcoChartsHelper.bindPie(
                        chart = b.pieChart,
                        stats = st.byClass,
                        centerText = "${st.totalScans}\nlượt quét",
                    )
                    val list = scansRes.data.items
                    if (page > 1 && list.isEmpty()) {
                        page = 1
                        loadHistoryAndStats()
                        return@launch
                    }
                    b.pages.renderPage(scansRes.data) {
                        page = it
                        loadHistoryAndStats()
                    }
                    adapter.submit(list)
                    if (list.isEmpty()) {
                        state.empty(
                            title = "Chưa có lần quét nào",
                            message = "Chụp món rác đầu tiên để bắt đầu tích Điểm Xanh nhé!",
                            icon = R.drawable.ic_photo_camera,
                            action = "Quét ngay",
                        ) {
                            startActivity(Intent(requireContext(), ScanActivity::class.java))
                        }
                    } else {
                        state.hide()
                    }
                }
                statsRes is ApiResult.Error -> state.error(statsRes.message) { loadHistoryAndStats() }
                scansRes is ApiResult.Error -> state.error(scansRes.message) { loadHistoryAndStats() }
            }
        }
    }

    private fun scanActions(scan: ScanItemDto) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(scan.category.name)
            .setItems(arrayOf("Báo nhận diện sai", "Xóa lần quét")) { _, choice ->
                if (choice == 0) {
                    val options = WasteCatalog.all.filter { it.code != scan.category.code }
                    MaterialAlertDialogBuilder(requireContext())
                        .setTitle("Chọn nhóm rác đúng")
                        .setItems(options.map { it.name }.toTypedArray()) { _, index ->
                            launchApi({ container.ecoRepository.submitFeedback(scan.id, options[index].code) }) {
                                b.root.snack("Đã gửi phản hồi để quản trị viên duyệt.")
                            }
                        }.setNegativeButton("Đóng", null).show()
                } else {
                    confirmDialog("Xóa lần quét?", "Bạn sẽ bị thu hồi " + scan.pointsEarned +
                        " điểm. Hạn mức trong ngày không được khôi phục.", "Xóa") {
                        launchApi({ container.ecoRepository.deleteScan(scan.id) }) {
                            loadHistoryAndStats()
                            launchApi({ container.ecoRepository.refreshMe() }) { }
                        }
                    }
                }
            }.setNegativeButton("Đóng", null).show()
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
