package com.mobile.ecosnap.ui.user

import android.content.Intent
import android.os.Bundle
import android.view.View
import androidx.core.widget.doAfterTextChanged
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.google.android.material.chip.Chip
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.WasteItemGuideDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.bindWasteBadge
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.databinding.ActivityLookupBinding
import com.mobile.ecosnap.databinding.ItemLookupBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class LookupActivity : BaseActivity<ActivityLookupBinding>(
    bindingInflater = ActivityLookupBinding::inflate,
    requireAuthentication = true,
) {
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<WasteItemGuideDto, ItemLookupBinding>
    private var searchJob: Job? = null
    private var expandedId = -1L

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar)
        state = StateViewHelper(binding.state, binding.rv)

        adapter = SimpleBindingAdapter(ItemLookupBinding::inflate) { ib, item, _ ->
            ib.tvName.text = item.name
            ib.tvPoints.text = "+${item.category.rewardPoints} điểm (khi quét)"
            ib.chipClass.bindWasteBadge(item.category.code)
            ib.tvNote.text = item.note ?: "Phân loại đúng nhóm ${item.category.name}"
            ib.tvGuidance.text = item.category.disposalGuide ?: ""
            ib.tvGuidance.visible(expandedId == item.id)
            ib.root.setOnClickListener {
                expandedId = if (expandedId == item.id) -1L else item.id
                adapter.notifyDataSetChanged()
            }
        }
        binding.rv.layoutManager = LinearLayoutManager(this)
        binding.rv.adapter = adapter

        listOf("hộp sữa giấy", "pin AA", "chai nhựa", "lon bia", "vỏ trái cây", "túi nilon").forEach { kw ->
            binding.chipsSuggest.addView(
                Chip(this, null, com.google.android.material.R.attr.chipStyle).apply {
                    id = View.generateViewId()
                    text = kw
                    isCheckable = false
                    setOnClickListener {
                        binding.etSearch.setText(kw)
                        binding.etSearch.setSelection(kw.length)
                    }
                }
            )
        }

        binding.etSearch.doAfterTextChanged { editable ->
            searchJob?.cancel()
            val q = editable?.toString()?.trim().orEmpty()
            searchJob = lifecycleScope.launch {
                delay(280L)
                performLookup(q)
            }
        }

        binding.etSearch.requestFocus()
        performLookup("")
    }

    private fun performLookup(query: String) {
        state.loading("Đang tra cứu…")
        lifecycleScope.launch {
            when (val res = container.ecoRepository.searchItems(query.takeIf { it.isNotEmpty() })) {
                is ApiResult.Success -> {
                    val list = res.data
                    expandedId = if (list.size == 1) list[0].id else -1L
                    adapter.submit(list)
                    if (list.isEmpty()) {
                        state.empty(
                            title = "Chưa tìm thấy \"$query\"",
                            message = "Thử gõ từ khóa khác không dấu (vd: hop sua giay) hoặc chụp ảnh để AI nhận diện.",
                            icon = R.drawable.ic_search,
                            action = "Quét bằng camera",
                        ) {
                            startActivity(Intent(this@LookupActivity, ScanActivity::class.java))
                        }
                    } else {
                        state.hide()
                    }
                }
                is ApiResult.Error -> state.error(res.message) { performLookup(query) }
            }
        }
    }

    override fun onDestroy() {
        searchJob?.cancel()
        super.onDestroy()
    }
}
