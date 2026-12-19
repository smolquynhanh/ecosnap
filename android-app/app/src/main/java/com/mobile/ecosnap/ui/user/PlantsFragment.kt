package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.fragment.app.Fragment
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.GridLayoutManager
import com.mobile.ecosnap.R
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.data.PlantCatalogItemDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.FragmentPlantsBinding
import com.mobile.ecosnap.databinding.ItemPlantBinding
import kotlinx.coroutines.launch

class PlantsFragment : Fragment() {
    private var _b: FragmentPlantsBinding? = null
    private val b get() = _b!!

    private val container by lazy { requireContext().appContainer }
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<PlantCatalogItemDto, ItemPlantBinding>

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentPlantsBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        state = StateViewHelper(b.state, b.rvPlants)
        adapter = SimpleBindingAdapter(ItemPlantBinding::inflate) { ib, p, _ -> bindPlantCard(ib, p) }
        b.rvPlants.layoutManager = GridLayoutManager(requireContext(), 2)
        b.rvPlants.adapter = adapter

        b.swipe.setColorSchemeColors(requireContext().themeColor(R.attr.ecoPrimary))
        b.swipe.setOnRefreshListener { loadPlants() }
    }

    private fun bindPlantCard(ib: ItemPlantBinding, p: PlantCatalogItemDto) {
        val myPoints = container.sessionManager.currentUser.value?.points ?: 0
        PlantArtHelper.load(ib.ivPlant, p.imageUrl, p.code)
        ib.tvName.text = p.name
        ib.tvCost.text = FormatUtil.points(p.pointsRequired)
        val ctx = ib.root.context
        if (p.availableStock <= 0L) {
            ib.tvBadge.text = "Tạm hết hàng"
            ib.tvBadge.setBackgroundResource(R.drawable.bg_error_box)
            ib.tvBadge.setTextColor(ctx.getColor(R.color.eco_error))
        } else {
            ib.tvBadge.text = "Sẵn sàng đổi"
            ib.tvBadge.setBackgroundResource(R.drawable.bg_pill_tint)
            ib.tvBadge.setTextColor(ctx.themeColor(R.attr.ecoPrimaryDark))
        }
        ib.root.alpha = if (p.availableStock <= 0L) 0.6f else 1f
        ib.tvCost.setTextColor(
            if (myPoints >= p.pointsRequired) ctx.themeColor(R.attr.ecoPrimaryDark) else ctx.themeColor(R.attr.ecoTextMuted)
        )
        ib.root.setOnClickListener {
            startActivity(
                Intent(ctx, PlantDetailActivity::class.java)
                    .putExtra(PlantDetailActivity.EXTRA_PLANT_ID, p.id)
            )
        }
    }

    override fun onResume() {
        super.onResume()
        loadPlants()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) loadPlants()
    }

    private fun loadPlants() {
        if (_b == null) return
        b.tvMyPoints.text = "${FormatUtil.points(container.sessionManager.currentUser.value?.points ?: 0)} điểm"
        if (adapter.itemCount == 0) state.loading("Đang tải vườn cây…")

        viewLifecycleOwner.lifecycleScope.launch {
            val res = container.ecoRepository.getRewardPlants()
            _b?.swipe?.isRefreshing = false
            if (_b == null) return@launch
            when (res) {
                is ApiResult.Success -> {
                    b.tvMyPoints.text = "${FormatUtil.points(res.data.userTotalPoints)} điểm"
                    adapter.submit(res.data.plants)
                    if (res.data.plants.isEmpty()) {
                        state.empty("Vườn đang trống", "Trạm đối tác chưa có cây để đổi. Quay lại sau nhé!")
                    } else {
                        state.hide()
                    }
                }
                is ApiResult.Error -> state.error(res.message) { loadPlants() }
            }
        }
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
