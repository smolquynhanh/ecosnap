package com.mobile.ecosnap.ui.user

import android.os.Bundle
import androidx.activity.viewModels
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewModelScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.EcoSnapRepository
import com.mobile.ecosnap.core.data.PointTransactionDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.model.PageResponse
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.renderPage
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.viewModelFactory
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.ActivityListBinding
import com.mobile.ecosnap.databinding.ItemScanBinding
import com.mobile.ecosnap.databinding.ViewPagerControlsBinding
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch

class PointHistoryViewModel(private val repository: EcoSnapRepository) : ViewModel() {
    private val result = MutableStateFlow<ApiResult<PageResponse<PointTransactionDto>>?>(null)
    val state = result.asStateFlow()
    private var pending: Job? = null
    private var page = 1

    init { load() }

    fun load(target: Int = page) {
        pending?.cancel()
        result.value = null
        page = target
        pending = viewModelScope.launch { result.value = repository.pointHistory(target) }
    }
}

class PointHistoryActivity : BaseActivity<ActivityListBinding>(ActivityListBinding::inflate) {
    private val model by viewModels<PointHistoryViewModel> {
        viewModelFactory { PointHistoryViewModel(container.ecoRepository) }
    }

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar, getString(R.string.point_history))
        val pages = ViewPagerControlsBinding.inflate(layoutInflater, binding.header, true)
        val state = StateViewHelper(binding.state, binding.swipe)
        val adapter = SimpleBindingAdapter<PointTransactionDto, ItemScanBinding>(ItemScanBinding::inflate) { row, tx, _ ->
            row.iconWrap.visible(false)
            row.tvClass.text = tx.note ?: tx.reason
            row.tvTime.text = getString(R.string.transaction_time, FormatUtil.dateTime(tx.createdAt), FormatUtil.points(tx.balanceAfter))
            row.tvPoints.text = getString(R.string.point_change, if (tx.delta > 0) "+" else "", FormatUtil.points(tx.delta))
        }
        binding.rv.layoutManager = LinearLayoutManager(this)
        binding.rv.adapter = adapter
        binding.swipe.setOnRefreshListener { model.load(1) }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                model.state.collect { response ->
                    binding.swipe.isRefreshing = false
                    when (response) {
                        null -> state.loading()
                        is ApiResult.Error -> state.error(response.message) { model.load() }
                        is ApiResult.Success -> {
                            pages.renderPage(response.data) { model.load(it) }
                            adapter.submit(response.data.items)
                            binding.rv.scrollToPosition(0)
                            if (adapter.itemCount == 0) {
                                state.empty("Chưa có giao dịch", "Điểm nhận và sử dụng sẽ xuất hiện tại đây.", R.drawable.ic_history)
                            } else state.hide()
                        }
                    }
                }
            }
        }
    }
}
