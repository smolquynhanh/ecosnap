package com.mobile.ecosnap.ui.user

import android.content.Intent
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.core.ui.renderPage
import com.mobile.ecosnap.databinding.ViewPagerControlsBinding
import kotlinx.coroutines.Job
import android.os.Bundle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.RedemptionListItemDto
import com.mobile.ecosnap.core.model.ApiResult
import com.mobile.ecosnap.core.theme.themeColor
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.RedemptionStatusStyler
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.StateViewHelper
import com.mobile.ecosnap.core.ui.setupToolbar
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.ContractPdfGenerator
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.ActivityListBinding
import com.mobile.ecosnap.databinding.ItemCodeBinding
import kotlinx.coroutines.launch

class MyCodesActivity : BaseActivity<ActivityListBinding>(
    bindingInflater = ActivityListBinding::inflate,
    requireAuthentication = true,
) {
    private var page = 1
    private var loading: Job? = null
    private lateinit var pages: ViewPagerControlsBinding
    private lateinit var state: StateViewHelper
    private lateinit var adapter: SimpleBindingAdapter<RedemptionListItemDto, ItemCodeBinding>

    override fun setupViews(savedInstanceState: Bundle?) {
        setupToolbar(binding.toolbar, "Mã đổi cây của tôi")
        pages = ViewPagerControlsBinding.inflate(layoutInflater, binding.header, true)
        state = StateViewHelper(binding.state, binding.swipe)

        adapter = SimpleBindingAdapter(ItemCodeBinding::inflate) { ib, r, _ -> bindCodeRow(ib, r) }
        binding.rv.layoutManager = LinearLayoutManager(this)
        binding.rv.adapter = adapter
        binding.swipe.setColorSchemeColors(themeColor(R.attr.ecoPrimary))
        binding.swipe.setOnRefreshListener { loadMyCodes() }
    }

    override fun onResume() {
        super.onResume()
        loadMyCodes()
    }

    private fun bindCodeRow(ib: ItemCodeBinding, r: RedemptionListItemDto) {
        PlantArtHelper.load(ib.ivPlant, r.plantImageUrl, r.plantCode)
        ib.tvTitle.text = r.plantName
        ib.tvCode.text = r.qrToken
        val leftMs = (FormatUtil.parseServerTime(r.expiresAt)?.time ?: 0L) - System.currentTimeMillis()
        val effectiveStatus = if (r.status == "pending" && leftMs <= 0L) "expired" else r.status

        ib.tvSub.text = when (effectiveStatus) {
            "pending" -> "Hạn ${FormatUtil.date(r.expiresAt)} · ${FormatUtil.countdown(leftMs).replace("Còn ", "còn ")}"
            "redeemed" -> "Đã nhận ${FormatUtil.dateTime(r.redeemedAt)} · Barcode: ${r.plantBarcode ?: "—"}"
            "cancelled" -> "Đã hủy phiếu & hoàn điểm"
            else -> "Quá hạn ${FormatUtil.date(r.expiresAt)} · không hoàn điểm"
        }
        RedemptionStatusStyler.styleStatusBadge(ib, effectiveStatus)

        ib.btnAction.visible(effectiveStatus == "redeemed" || effectiveStatus == "pending")
        ib.btnAction.text = if (effectiveStatus == "pending") getString(R.string.cancel_code) else "Hợp đồng PDF"
        ib.btnAction.setOnClickListener {
            if (effectiveStatus == "pending") confirmCancel(r) else openContractPdfForCode(r.qrToken)
        }

        ib.root.setOnClickListener {
            startActivity(
                Intent(this, QrActivity::class.java).putExtra(QrActivity.EXTRA_CODE, r.qrToken)
            )
        }
    }

    private fun confirmCancel(r: RedemptionListItemDto) {
        MaterialAlertDialogBuilder(this)
            .setTitle("Hủy phiếu đổi " + r.plantName + "?")
            .setMessage("Mã QR sẽ mất hiệu lực và bạn được hoàn " + r.pointsSpent + " điểm.")
            .setNegativeButton("Giữ phiếu", null)
            .setPositiveButton(R.string.cancel_code) { _, _ ->
                lifecycleScope.launch {
                    when (val result = container.ecoRepository.cancelRedemption(r.id)) {
                        is ApiResult.Success -> binding.root.snack("Đã hoàn " + result.data.refundedPoints + " điểm.")
                        is ApiResult.Error -> binding.root.snack(result.message)
                    }
                    loadMyCodes()
                }
            }.show()
    }

    private fun openContractPdfForCode(code: String) {
        lifecycleScope.launch {
            when (val res = container.ecoRepository.getRedemptionByCode(code)) {
                is ApiResult.Success -> {
                    runCatching { ContractPdfGenerator.create(this@MyCodesActivity, res.data) }
                        .onSuccess { ContractPdfGenerator.open(this@MyCodesActivity, it) }
                        .onFailure { binding.root.snack("Không tạo được PDF: ${it.message}") }
                }
                is ApiResult.Error -> binding.root.snack(res.message)
            }
        }
    }

    private fun loadMyCodes() {
        if (adapter.itemCount == 0) state.loading()
        loading?.cancel()
        loading = lifecycleScope.launch {
            val res = container.ecoRepository.listMyRedemptions(page)
            binding.swipe.isRefreshing = false
            when (res) {
                is ApiResult.Success -> {
                    pages.renderPage(res.data) {
                        page = it
                        binding.rv.scrollToPosition(0)
                        loadMyCodes()
                    }
                    val sorted = res.data.items.sortedBy {
                        when (it.status) {
                            "pending" -> 0
                            "redeemed" -> 1
                            else -> 2
                        }
                    }
                    adapter.submit(sorted)
                    if (sorted.isEmpty()) {
                        state.empty(
                            title = "Chưa có mã nào",
                            message = "Tích đủ điểm rồi vào tab Đổi cây để nhận cây xanh đầu tiên nhé!",
                            icon = R.drawable.ic_qr_code,
                        )
                    } else {
                        state.hide()
                    }
                }
                is ApiResult.Error -> state.error(res.message) { loadMyCodes() }
            }
        }
    }
}
