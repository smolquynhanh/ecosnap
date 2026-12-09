package com.mobile.ecosnap.ui.admin

import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.EmailLogItemDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.ItemEmailBinding

/** Tab Email log: mã OTP xác nhận / đặt lại mật khẩu, mã đổi cây và thông báo cấp tài khoản. */
class AdminEmailFragment : BaseListFragment() {
    override val title = "Email log"
    override val subtitle = "Mọi email hệ thống gửi đi (kể cả khi chưa cấu hình SMTP) được ghi lại ở đây"

    private lateinit var adapter: SimpleBindingAdapter<EmailLogItemDto, ItemEmailBinding>

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemEmailBinding::inflate) { ib, e, _ -> bind(ib, e) }
        b.rv.adapter = adapter
    }

    private fun bind(ib: ItemEmailBinding, e: EmailLogItemDto) {
        ib.tvPurpose.text = purposeLabel(e.purpose)
        ib.tvTime.text = FormatUtil.dateTime(e.createdAt)
        ib.tvEmail.text = e.email
        ib.tvSubject.text = e.subject
        ib.tvCode.text = e.code
        val expired = (FormatUtil.parseServerTime(e.expiresAt)?.time ?: Long.MAX_VALUE) < System.currentTimeMillis()
        ib.tvUsed.text = when {
            e.code == "LOCKED" -> "Đã khóa (sai 5 lần)"
            e.code == "CANCELLED" -> "Đã hủy mã"
            e.code == "EXPIRED" -> "Đã hết hạn"
            e.used -> "Đã dùng"
            expired -> "Hết hạn"
            else -> "Còn hiệu lực"
        }
        ib.tvCode.alpha = if (e.used || expired) 0.45f else 1f
        ib.root.setOnClickListener {
            com.google.android.material.dialog.MaterialAlertDialogBuilder(requireContext())
                .setTitle(e.subject)
                .setMessage(e.body)
                .setPositiveButton("Đóng", null)
                .show()
        }
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.getAdminEmailLog() }, onError = { showError(it.message) }) { list ->
            showList(adapter, list, "Chưa có email nào", "Khi ai đó đăng ký, quên mật khẩu hoặc đổi cây, email sẽ hiện ở đây.", R.drawable.ic_email)
        }
    }

    companion object {
        fun purposeLabel(purpose: String): String = when (purpose) {
            "confirm" -> "Xác nhận email"
            "reset" -> "Đặt lại mật khẩu"
            "redemption" -> "Mã đổi cây"
            "account" -> "Cấp tài khoản"
            else -> purpose
        }
    }
}
