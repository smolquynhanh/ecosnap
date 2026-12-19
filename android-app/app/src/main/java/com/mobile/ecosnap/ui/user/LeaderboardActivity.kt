package com.mobile.ecosnap.ui.user

import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.LayoutInflater
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.button.MaterialButtonToggleGroup
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.LeaderEntryDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.ActivityListBinding
import com.mobile.ecosnap.databinding.ItemLeaderBinding
import com.mobile.ecosnap.databinding.ViewLeaderHeaderBinding
import kotlinx.coroutines.launch

class LeaderboardActivity : BaseActivity<ActivityListBinding>(
    bindingInflater = ActivityListBinding::inflate,
    requireAuthentication = true,
) {
    private lateinit var header: ViewLeaderHeaderBinding
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<LeaderEntryDto, ItemLeaderBinding>
    private var period = "month"

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar, "Bảng xếp hạng")
        header = ViewLeaderHeaderBinding.inflate(LayoutInflater.from(this), binding.header, true)
        state = StateViewHelper(binding.state, binding.swipe)

        adapter = SimpleBindingAdapter(ItemLeaderBinding::inflate) { ib, e, _ ->
            val medalColor = when (e.rank) {
                1 -> 0xFFF9A825.toInt()
                2 -> 0xFF90A4AE.toInt()
                3 -> 0xFFB87333.toInt()
                else -> 0
            }
            if (medalColor != 0) {
                ib.tvRank.text = e.rank.toString()
                ib.tvRank.setTextColor(0xFFFFFFFF.toInt())
                ib.tvRank.background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(medalColor)
                }
            } else {
                ib.tvRank.text = "#${e.rank}"
                ib.tvRank.setTextColor(themeColor(R.attr.ecoTextMuted))
                ib.tvRank.background = null
            }
            ib.tvName.text = if (e.isMe) "${e.name} (bạn)" else e.name
            ib.tvScore.text = FormatUtil.points(e.score)
            ib.root.setBackgroundResource(if (e.isMe) R.drawable.bg_info_box else R.drawable.bg_card)
            ib.tvName.setTypeface(null, if (e.isMe) Typeface.BOLD else Typeface.NORMAL)
        }
        binding.rv.layoutManager = LinearLayoutManager(this)
        binding.rv.adapter = adapter

        header.toggle.addOnButtonCheckedListener(
            MaterialButtonToggleGroup.OnButtonCheckedListener { _, id, checked ->
                if (checked) {
                    period = if (id == R.id.btnAll) "all" else "month"
                    loadLeaderboard()
                }
            }
        )
        binding.swipe.setColorSchemeColors(themeColor(R.attr.ecoPrimary))
        binding.swipe.setOnRefreshListener { loadLeaderboard() }

        loadLeaderboard()
    }

    private fun loadLeaderboard() {
        if (adapter.itemCount == 0) state.loading()
        lifecycleScope.launch {
            val res = container.ecoRepository.getLeaderboard(period)
            binding.swipe.isRefreshing = false
            when (res) {
                is ApiResult.Success -> {
                    val lb = res.data
                    header.tvMyRank.text = lb.me?.let { "#${it.rank}" } ?: "—"
                    header.tvMyScore.text = lb.me?.let {
                        "${FormatUtil.points(it.score)} điểm ${if (period == "month") "tháng này" else "tích luỹ"}"
                    } ?: "Quét rác để có tên trên bảng nhé!"
                    adapter.submit(lb.entries)
                    if (lb.entries.isEmpty()) {
                        state.empty("Bảng còn trống", "Hãy là người đầu tiên tích Điểm Xanh tháng này!", R.drawable.ic_emoji_events)
                    } else {
                        state.hide()
                    }
                }
                is ApiResult.Error -> state.error(res.message) { loadLeaderboard() }
            }
        }
    }
}
