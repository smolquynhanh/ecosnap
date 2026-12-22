package com.mobile.ecosnap.ui.admin

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Handler
import android.os.Looper
import android.view.ViewGroup
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.chip.ChipGroup
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.EmailLogItemDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.snack
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.ItemEmailBinding
import com.mobile.ecosnap.databinding.ViewSearchHeaderBinding
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

class AdminEmailFragment : BaseListFragment() {
    override val title = "Email log"
    override val subtitle = "Email hệ thống gửi trong 30 ngày gần nhất · nhấn giữ để sao chép"

    private enum class Status(val label: String) {
        ACTIVE("Còn hiệu lực"),
        USED("Đã dùng"),
        EXPIRED("Hết hạn"),
        LOCKED("Đã khóa (sai 5 lần)"),
        CANCELLED("Đã hủy mã"),
    }

    private lateinit var adapter: SimpleBindingAdapter<EmailLogItemDto, ItemEmailBinding>
    private lateinit var tvSummary: TextView
    private val handler = Handler(Looper.getMainLooper())
    private var all: List<EmailLogItemDto> = emptyList()
    private var shown: List<EmailLogItemDto> = emptyList()
    private var query = ""
    private var purposeFilter: String? = null
    private var statusFilter: String? = null

    override fun onListReady() {
        val ctx = requireContext()
        val padH = resources.getDimensionPixelSize(R.dimen.sp_4)
        val padTop = resources.getDimensionPixelSize(R.dimen.sp_2)

        val header = LinearLayout(ctx).apply { orientation = LinearLayout.VERTICAL }
        b.header.addView(header)

        val search = ViewSearchHeaderBinding.inflate(layoutInflater, header, true)
        search.tilSearch.hint = "Tìm theo email"
        search.etSearch.doAfterTextChanged {
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                query = it?.toString()?.trim()?.lowercase().orEmpty()
                applyFilters()
            }, 250L)
        }

        fun addChipRow(): ChipGroup {
            val group = ChipGroup(ctx).apply {
                isSingleSelection = true
                isSelectionRequired = true
                isSingleLine = true
                setPadding(padH, padTop, padH, 0)
            }
            header.addView(HorizontalScrollView(ctx).apply {
                isHorizontalScrollBarEnabled = false
                addView(group)
            })
            return group
        }

        addChipRow().setupFilterChips(
            listOf(
                null to "Mọi loại",
                "confirm" to purposeLabel("confirm"),
                "reset" to purposeLabel("reset"),
                "redemption" to purposeLabel("redemption"),
                "account" to purposeLabel("account"),
            )
        ) { purposeFilter = it; applyFilters() }

        addChipRow().setupFilterChips(
            listOf(null to "Mọi trạng thái") + listOf(Status.ACTIVE, Status.USED, Status.EXPIRED).map { it.name to it.label }
        ) { statusFilter = it; applyFilters() }

        tvSummary = TextView(ctx, null, 0, R.style.Eco_Text_Caption).apply {
            setPadding(padH, padTop, padH, 0)
        }
        header.addView(tvSummary, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        adapter = SimpleBindingAdapter(ItemEmailBinding::inflate) { ib, e, pos -> bind(ib, e, pos) }
        b.rv.adapter = adapter
    }

    private fun statusOf(e: EmailLogItemDto): Status {
        val expired = (FormatUtil.parseServerTime(e.expiresAt)?.time ?: Long.MAX_VALUE) < System.currentTimeMillis()
        return when {
            e.code == "LOCKED" -> Status.LOCKED
            e.code == "CANCELLED" -> Status.CANCELLED
            e.code == "EXPIRED" -> Status.EXPIRED
            e.used -> Status.USED
            expired -> Status.EXPIRED
            else -> Status.ACTIVE
        }
    }

    private fun matchesStatus(s: Status): Boolean = when (statusFilter) {
        null -> true
        Status.USED.name -> s == Status.USED
        Status.ACTIVE.name -> s == Status.ACTIVE
        else -> s != Status.ACTIVE && s != Status.USED
    }

    private fun applyFilters() {
        if (!hasView) return
        shown = all.filter { e ->
            (purposeFilter == null || e.purpose == purposeFilter) &&
                (query.isEmpty() || e.email.lowercase().contains(query)) &&
                matchesStatus(statusOf(e))
        }
        val today = dayKey(Date())
        val todayCount = all.count { FormatUtil.parseServerTime(it.createdAt)?.let(::dayKey) == today }
        val activeCount = all.count { statusOf(it) == Status.ACTIVE }
        val filtered = purposeFilter != null || statusFilter != null || query.isNotEmpty()
        tvSummary.text = buildString {
            append("Hôm nay: $todayCount · Còn hiệu lực: $activeCount · Tổng: ${all.size}")
            if (filtered) append(" · Đang hiển thị: ${shown.size}")
        }
        tvSummary.visible(all.isNotEmpty())
        if (filtered) {
            showList(adapter, shown, "Không có email phù hợp", "Thử đổi bộ lọc hoặc từ khoá tìm kiếm.", R.drawable.ic_email)
        } else {
            showList(adapter, shown, "Chưa có email nào", "Khi ai đó đăng ký, quên mật khẩu hoặc đổi cây, email sẽ hiện ở đây (lưu 30 ngày).", R.drawable.ic_email)
        }
    }

    private fun bind(ib: ItemEmailBinding, e: EmailLogItemDto, pos: Int) {
        val day = FormatUtil.parseServerTime(e.createdAt)?.let(::dayKey)
        val prevDay = shown.getOrNull(pos - 1)?.let { FormatUtil.parseServerTime(it.createdAt)?.let(::dayKey) }
        ib.tvDay.visible(day != null && day != prevDay)
        if (day != null) ib.tvDay.text = dayLabel(day)

        ib.tvPurpose.text = purposeLabel(e.purpose)
        ib.tvTime.text = FormatUtil.dateTime(e.createdAt)
        ib.tvEmail.text = e.email
        ib.tvSubject.text = e.subject
        ib.tvCode.text = e.code
        val status = statusOf(e)
        ib.tvUsed.text = status.label
        ib.tvCode.alpha = if (status == Status.ACTIVE) 1f else 0.45f
        ib.card.setOnClickListener {
            MaterialAlertDialogBuilder(requireContext())
                .setTitle(e.subject)
                .setMessage(e.body)
                .setPositiveButton("Đóng", null)
                .show()
        }
        ib.card.setOnLongClickListener { showCopyMenu(e); true }
    }

    private fun showCopyMenu(e: EmailLogItemDto) {
        val copyableCode = e.code.takeIf { it.any(Char::isLetterOrDigit) && it.uppercase() !in NON_CODES }
        val options = mutableListOf("Sao chép email" to e.email)
        copyableCode?.let { options += "Sao chép mã" to it }
        options += "Sao chép nội dung" to e.body
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(e.email)
            .setItems(options.map { it.first }.toTypedArray()) { _, which ->
                val (label, value) = options[which]
                val cm = requireContext().getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                cm.setPrimaryClip(ClipData.newPlainText(label, value))
                b.root.snack("Đã ${label.lowercase()}")
            }
            .show()
    }

    private fun dayKey(d: Date): String = DAY_KEY.format(d)

    private fun dayLabel(key: String): String {
        val cal = Calendar.getInstance()
        val today = dayKey(cal.time)
        cal.add(Calendar.DAY_OF_YEAR, -1)
        val yesterday = dayKey(cal.time)
        return when (key) {
            today -> "HÔM NAY"
            yesterday -> "HÔM QUA"
            else -> key.split("-").let { (y, m, d) -> "$d/$m/$y" }
        }
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.getAdminEmailLog() }, onError = { showError(it.message) }) { list ->
            all = list
            applyFilters()
        }
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }

    companion object {
        private val NON_CODES = setOf("LOCKED", "CANCELLED", "EXPIRED")
        private val DAY_KEY = SimpleDateFormat("yyyy-MM-dd", Locale.US)

        fun purposeLabel(purpose: String): String = when (purpose) {
            "confirm" -> "Xác nhận email"
            "reset" -> "Đặt lại mật khẩu"
            "redemption" -> "Mã đổi cây"
            "account" -> "Cấp tài khoản"
            else -> purpose
        }
    }
}
