package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.content.res.ColorStateList
import android.graphics.Color
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.ai.WasteCatalog
import com.mobile.ecosnap.core.ai.WasteClassUiInfo
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.FragmentHomeBinding
import com.mobile.ecosnap.databinding.ItemWasteClassBinding
import kotlinx.coroutines.launch
import java.util.Calendar

class HomeFragment : Fragment() {
    private var _b: FragmentHomeBinding? = null
    private val b get() = _b!!

    private val container by lazy { requireContext().appContainer }
    private lateinit var classesAdapter: SimpleBindingAdapter<WasteClassUiInfo, ItemWasteClassBinding>
    private var confirmedCounts: Map<String, Long> = emptyMap()

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentHomeBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val hour = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
        b.tvGreeting.text = when (hour) {
            in 5..10 -> "Chào buổi sáng,"
            in 11..13 -> "Chào buổi trưa,"
            in 14..17 -> "Chào buổi chiều,"
            else -> "Chào buổi tối,"
        }

        b.btnScan.setDebouncedClickListener {
            startActivity(Intent(requireContext(), ScanActivity::class.java))
        }
        b.searchBar.setDebouncedClickListener {
            startActivity(Intent(requireContext(), LookupActivity::class.java))
        }
        b.cardPlants.setDebouncedClickListener {
            (activity as? UserMainActivity)?.selectTab(R.id.nav_plants)
        }
        b.cardLeaderboard.setDebouncedClickListener {
            startActivity(Intent(requireContext(), LeaderboardActivity::class.java))
        }

        b.swipe.setColorSchemeResources(R.color.eco_primary)
        b.swipe.setOnRefreshListener { loadHomeData() }

        classesAdapter = SimpleBindingAdapter(ItemWasteClassBinding::inflate) { ib, w, _ ->
            ib.tvName.text = w.name
            val cnt = confirmedCounts[w.code] ?: 0L
            ib.tvPoints.text = if (cnt > 0L) "+${w.points}đ · Đã quét $cnt" else "+${w.points} điểm"
            ib.ivIcon.setImageResource(w.icon)
            ib.ivIcon.setColorFilter(w.color)
            ib.iconWrap.backgroundTintList = ColorStateList.valueOf(
                Color.argb(36, Color.red(w.color), Color.green(w.color), Color.blue(w.color))
            )
            ib.root.setOnClickListener {
                val countText = if (cnt > 0L) "\n\nBạn đã phân loại đúng nhóm này $cnt lần." else ""
                MaterialAlertDialogBuilder(requireContext())
                    .setTitle("${w.name} · +${w.points} điểm")
                    .setMessage(w.guidance + countText)
                    .setPositiveButton("Đã hiểu", null)
                    .show()
            }
        }
        b.rvClasses.layoutManager = LinearLayoutManager(requireContext(), LinearLayoutManager.HORIZONTAL, false)
        b.rvClasses.adapter = classesAdapter
        classesAdapter.submit(WasteCatalog.all)

        renderSessionUser()
    }

    override fun onResume() {
        super.onResume()
        loadHomeData()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) loadHomeData()
    }

    private fun renderSessionUser() {
        val u = container.sessionManager.currentUser.value ?: return
        b.tvName.text = u.displayName
        b.tvPoints.text = FormatUtil.points(u.points)
        b.tvScansToday.text = "Hôm nay: ${u.scansToday ?: 0}/${u.dailyLimit ?: 20} lượt quét"
    }

    private fun loadHomeData() {
        if (_b == null) return
        viewLifecycleOwner.lifecycleScope.launch {
            container.ecoRepository.getCategories()
            when (val meRes = container.ecoRepository.refreshMe()) {
                is ApiResult.Success -> {
                    _b?.let { renderSessionUser() }
                }
                is ApiResult.Error -> _b?.root?.snack(meRes.message)
            }

            (container.ecoRepository.getScanStats("week") as? ApiResult.Success)?.let { st ->
                confirmedCounts = st.data.categories.associate { it.code to it.confirmedCount }
            }
            _b?.let { classesAdapter.submit(WasteCatalog.all) }

            (container.ecoRepository.getLeaderboard("month") as? ApiResult.Success)?.let { lb ->
                _b?.tvRank?.text = lb.data.me?.let { "Bạn đang hạng #${it.rank} tháng này" }
                    ?: "Quét rác để lên bảng nhé"
            }
            _b?.swipe?.isRefreshing = false
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
