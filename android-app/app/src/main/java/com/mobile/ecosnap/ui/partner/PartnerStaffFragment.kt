package com.mobile.ecosnap.ui.partner

import android.text.InputType
import android.view.ViewGroup
import android.widget.LinearLayout
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.textfield.TextInputEditText
import com.google.android.material.textfield.TextInputLayout
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.CreatePartnerStaffRequest
import com.mobile.ecosnap.core.data.PartnerStaffDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.initialOf
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.databinding.ItemUserBinding

/**
 * Tab "Nhân sự" (chỉ Quản lý tiệm): cấp tài khoản Nhân viên tiệm và khoá / mở khoá.
 */
class PartnerStaffFragment : BaseListFragment() {
    override val title = "Nhân sự trạm"
    override val subtitle = "Cấp tài khoản cho nhân viên. Chạm vào một người để khoá / mở khoá."

    private lateinit var adapter: SimpleBindingAdapter<PartnerStaffDto, ItemUserBinding>
    private val myId get() = container.sessionManager.currentUser.value?.id

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemUserBinding::inflate) { ib, s, _ -> bind(ib, s) }
        b.rv.adapter = adapter
        b.fab.visible(true)
        b.fab.text = "Cấp TK nhân viên"
        b.fab.setOnClickListener { showCreateDialog() }
    }

    private fun bind(ib: ItemUserBinding, s: PartnerStaffDto) {
        val name = s.fullName?.takeIf { it.isNotBlank() } ?: s.username
        ib.tvInitial.text = initialOf(name)
        ib.tvName.text = name + if (s.userId == myId) " (bạn)" else ""
        ib.tvEmail.text = "@${s.username} · ${s.email}"
        ib.tvRole.text = if (s.staffRole == "manager") "Quản lý tiệm" else "Nhân viên tiệm"
        ib.tvLocked.visible(!s.isActive)
        ib.tvUnconfirmed.visible(false)
        ib.tvPoints.text = s.staffCode ?: "—"
        ib.root.alpha = if (s.isActive) 1f else 0.6f
        ib.root.setOnClickListener { toggle(s) }
    }

    private fun toggle(s: PartnerStaffDto) {
        if (s.userId == myId || s.staffRole == "manager") {
            b.root.showEcoSnackbar("Không thể khoá tài khoản Quản lý tại đây.")
            return
        }
        val lock = s.isActive
        confirmDialog(
            title = if (lock) "Khoá tài khoản?" else "Mở khoá tài khoản?",
            message = if (lock) "${s.username} sẽ không đăng nhập được nữa." else "${s.username} có thể đăng nhập lại.",
            positive = if (lock) "Khoá" else "Mở khoá",
        ) {
            launchApi({ container.ecoRepository.updatePartnerStaffStatus(s.userId, !lock) }) { updated ->
                adapter.submit(adapter.items.map { if (it.userId == updated.userId) updated else it })
                b.root.showEcoSnackbar(if (lock) "Đã khoá ${s.username}" else "Đã mở khoá ${s.username}")
            }
        }
    }

    /** Tạo nhanh 1 ô nhập Material trong form động. */
    private fun field(parent: LinearLayout, hint: String, type: Int): TextInputLayout {
        val til = TextInputLayout(requireContext()).apply {
            this.hint = hint
            if (type and InputType.TYPE_TEXT_VARIATION_PASSWORD != 0) {
                endIconMode = TextInputLayout.END_ICON_PASSWORD_TOGGLE
            }
        }
        val et = TextInputEditText(til.context).apply { inputType = type }
        til.addView(et)
        parent.addView(
            til,
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = resources.getDimensionPixelSize(R.dimen.sp_2) },
        )
        return til
    }

    private val TextInputLayout.value: String get() = editText?.text?.toString()?.trim().orEmpty()

    private fun showCreateDialog() {
        val pad = resources.getDimensionPixelSize(R.dimen.sp_4)
        val form = LinearLayout(requireContext()).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, 0, pad, 0)
        }
        val etUser = field(form, "Username *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS)
        val etEmail = field(form, "Email *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_EMAIL_ADDRESS)
        val etName = field(form, "Họ tên", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PERSON_NAME)
        val etCode = field(form, "Mã nhân viên (VD: NV-02)", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS)
        val etPass = field(form, "Mật khẩu khởi tạo (≥ 6 ký tự) *", InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD)

        val dlg = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Cấp tài khoản Nhân viên tiệm")
            .setView(form)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Cấp tài khoản", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val username = etUser.value
                val email = etEmail.value
                val pass = etPass.value
                val errUser = Validators.validateUsernameForRegister(username)
                val errEmail = Validators.validateEmail(email)
                val errPass = Validators.validatePasswordForRegister(pass)
                etUser.error = errUser
                etEmail.error = errEmail
                etPass.error = errPass
                if (errUser != null || errEmail != null || errPass != null) return@setOnClickListener

                val req = CreatePartnerStaffRequest(
                    username = username,
                    email = email.lowercase(),
                    password = pass,
                    fullName = etName.value.ifEmpty { null },
                    staffCode = etCode.value.ifEmpty { null },
                    staffRole = "staff",
                )
                launchApi(
                    call = { container.ecoRepository.createPartnerStaff(req) },
                    onError = { etUser.error = it.message },
                ) { created ->
                    dlg.dismiss()
                    b.root.showEcoSnackbar("Đã cấp tài khoản @${created.username}. Thông tin đăng nhập đã gửi tới ${created.email}")
                    load()
                }
            }
        }
        dlg.show()
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.listPartnerStaff() }, onError = { showError(it.message) }) { list ->
            showList(adapter, list, "Chưa có nhân viên", "Bấm \"Cấp TK nhân viên\" để thêm người.", R.drawable.ic_group)
        }
    }
}
