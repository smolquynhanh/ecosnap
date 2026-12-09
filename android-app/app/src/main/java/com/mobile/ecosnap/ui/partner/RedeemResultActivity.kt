package com.mobile.ecosnap.ui.partner

import android.content.res.ColorStateList
import android.os.Bundle
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.RedemptionContractDto
import com.mobile.ecosnap.core.ui.BaseActivity
import com.mobile.ecosnap.core.ui.toast
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.ContractPdfGenerator
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.ActivityRedeemResultBinding
import com.mobile.ecosnap.databinding.ItemDetailRowBinding

/**
 * Kết quả quét rõ ràng: THÀNH CÔNG (xanh, kèm Hợp đồng PDF 2 bản) hoặc THẤT BẠI (đỏ, KHÔNG giao cây).
 */
class RedeemResultActivity : BaseActivity<ActivityRedeemResultBinding>(
    bindingInflater = ActivityRedeemResultBinding::inflate,
    requireAuthentication = true,
) {
    override fun setupViews(savedInstanceState: Bundle?) {
        binding.toolbar.setNavigationOnClickListener { finish() }
        binding.btnSecondary.setOnClickListener { finish() }
        val contract = intent.getStringExtra(EXTRA_REDEMPTION)?.let {
            runCatching { container.gson.fromJson(it, RedemptionContractDto::class.java) }.getOrNull()
        }
        if (contract != null) renderSuccess(contract) else renderFailure()
    }

    private fun row(label: String, value: String?) {
        val rb = ItemDetailRowBinding.inflate(layoutInflater, binding.detailRows, true)
        rb.tvLabel.text = label
        rb.tvValue.text = value?.takeIf { it.isNotBlank() } ?: "—"
    }

    private fun renderSuccess(r: RedemptionContractDto) {
        tint(R.color.eco_primary_tint)
        binding.ivIcon.setImageResource(R.drawable.ic_check_circle)
        binding.ivIcon.setColorFilter(getColor(R.color.eco_primary))
        binding.tvTitle.text = "Quét thành công"
        binding.tvTitle.setTextColor(getColor(R.color.eco_primary_dark))
        binding.tvMessage.text = "Giao 1 chậu \"${r.plantName}\" cho khách"

        row("Mã QR", r.code)
        row("Số phiếu", r.receiptNo)
        row("Barcode chậu cây", r.plantBarcode)
        row("Khách hàng", r.customerName)
        row("Email", r.customerEmail)
        row("Cây", r.plantName)
        row("Điểm đã dùng", "${r.pointsSpent} điểm")
        row("Nhân sự giao", r.issuedByName)
        row("Thời gian", FormatUtil.dateTime(r.redeemedAt ?: r.createdAt))
        r.plantStockLeft?.let { row("Tồn kho còn", "$it chậu") }

        binding.btnPrimary.text = "Tạo hợp đồng PDF (2 bản)"
        binding.btnPrimary.setIconResource(R.drawable.ic_description)
        binding.btnPrimary.setOnClickListener { createPdf(r) }
    }

    private fun createPdf(r: RedemptionContractDto) {
        runCatching { ContractPdfGenerator.create(this, r) }
            .onSuccess { f ->
                binding.tvPdfStatus.visible(true)
                binding.tvPdfStatus.text = "Đã tạo ${f.name} · 2 trang: Bản lưu khách hàng + Bản lưu tiệm"
                binding.pdfActions.visible(true)
                binding.btnPrint.setOnClickListener { ContractPdfGenerator.print(this, f) }
                binding.btnShare.setOnClickListener { ContractPdfGenerator.share(this, f) }
                binding.btnOpen.setOnClickListener { ContractPdfGenerator.open(this, f) }
                binding.btnPrimary.text = "In hợp đồng"
                binding.btnPrimary.setIconResource(R.drawable.ic_print)
                binding.btnPrimary.setOnClickListener { ContractPdfGenerator.print(this, f) }
            }
            .onFailure { toast("Không tạo được PDF: ${it.message}") }
    }

    private fun renderFailure() {
        tint(R.color.eco_error_tint)
        binding.ivIcon.setImageResource(R.drawable.ic_error)
        binding.ivIcon.setColorFilter(getColor(R.color.eco_error))
        binding.tvTitle.text = failureTitle(intent.getStringExtra(EXTRA_ERROR_CODE))
        binding.tvTitle.setTextColor(getColor(R.color.eco_error))
        binding.tvMessage.text = intent.getStringExtra(EXTRA_ERROR) ?: "Mã không hợp lệ."
        row("Mã đã quét", intent.getStringExtra(EXTRA_CODE))
        row("Kết quả", "KHÔNG giao cây")
        binding.btnPrimary.text = "Quét lại"
        binding.btnPrimary.setIconResource(R.drawable.ic_qr_code_scanner)
        binding.btnPrimary.backgroundTintList = ColorStateList.valueOf(getColor(R.color.eco_error))
        binding.btnPrimary.setOnClickListener { finish() }
        binding.btnSecondary.text = "Đóng"
    }

    private fun tint(color: Int) {
        binding.root.setBackgroundColor(getColor(color))
    }

    companion object {
        const val EXTRA_CODE = "code"
        const val EXTRA_REDEMPTION = "redemption"
        const val EXTRA_ERROR = "error"
        const val EXTRA_ERROR_CODE = "error_code"

        /** Ánh xạ mã lỗi backend -> tiêu đề tiếng Việt (tách riêng để dễ unit test). */
        fun failureTitle(code: String?): String {
            val c = code?.uppercase().orEmpty()
            return when {
                c.contains("ALREADY") || c == "REDEEMED" -> "Mã đã được dùng"
                c.contains("EXPIRED") -> "Mã đã hết hạn"
                c.contains("CANCEL") -> "Mã đã bị huỷ"
                c.contains("NOT_FOUND") -> "Mã không tồn tại"
                c.contains("WRONG_PARTNER") || c.contains("WRONG_SHOP") -> "Sai cửa hàng"
                c.contains("BARCODE") || c.contains("ITEM") -> "Sai Barcode cây"
                c == "NETWORK_ERROR" || c == "TIMEOUT" -> "Mất kết nối máy chủ"
                else -> "Không hợp lệ"
            }
        }
    }
}
