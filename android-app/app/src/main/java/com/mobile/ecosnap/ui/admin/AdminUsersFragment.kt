package com.mobile.ecosnap.ui.admin

import android.os.Handler
import android.os.Looper
import androidx.core.widget.doAfterTextChanged
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.AdminUserFullUpdateRequest
import com.mobile.ecosnap.core.data.AdminUserItemDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.initialOf
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.databinding.DialogNumberBinding
import com.mobile.ecosnap.databinding.ItemUserBinding
import com.mobile.ecosnap.databinding.ViewSearchHeaderBinding

/**
 * Tab "Tài khoản": tìm kiếm & phân loại người dùng theo vai trò / trạng thái,
 * đổi vai trò (`user`, `partner` [`manager`/`staff`], `admin`), khoá / mở khoá tài khoản, và điều chỉnh Điểm Xanh.
 */
class AdminUsersFragment : BaseListFragment() {
    override val title = "Tài khoản"
    override val subtitle = "Chạm vào một tài khoản để đổi vai trò, gán trạm, khoá hoặc chỉnh điểm"

    private lateinit var adapter: SimpleBindingAdapter<AdminUserItemDto, ItemUserBinding>
    private val handler = Handler(Looper.getMainLooper())
    private var query = ""
    private var categoryFilter: String? = null
    private val myId get() = container.sessionManager.currentUser.value?.id

    override fun onListReady() {
        val search = ViewSearchHeaderBinding.inflate(layoutInflater, b.header, true)
        search.etSearch.doAfterTextChanged {
            handler.removeCallbacksAndMessages(null)
            handler.postDelayed({
                val q = it?.toString()?.trim().orEmpty()
                if (q != query) {
                    query = q
                    load()
                }
            }, 350L)
        }

        val padH = resources.getDimensionPixelSize(R.dimen.sp_4)
        val padTop = resources.getDimensionPixelSize(R.dimen.sp_2)
        b.chips.setPadding(padH, padTop, padH, 0)
        b.chips.setupFilterChips(
            listOf(
                null to "Tất cả",
                "user" to "Người dùng",
                "partner_manager" to "Quản lý tiệm",
                "partner_staff" to "Nhân viên tiệm",
                "locked" to "Đã khoá",
            )
        ) { selected ->
            categoryFilter = selected
            adapter.submit(emptyList())
            load()
        }

        adapter = SimpleBindingAdapter(ItemUserBinding::inflate) { ib, u, _ -> bind(ib, u) }
        b.rv.adapter = adapter
    }

    private fun bind(ib: ItemUserBinding, u: AdminUserItemDto) {
        val ctx = ib.root.context
        val name = u.fullName?.takeIf { it.isNotBlank() } ?: u.username
        ib.tvInitial.text = initialOf(name)
        ib.tvName.text = name + if (u.id == myId) " (bạn)" else ""
        val stationInfo = u.partnerName?.let { " · $it" } ?: ""
        ib.tvEmail.text = "@${u.username} · ${u.email}$stationInfo"
        ib.tvRole.text = FormatUtil.roleLabel(u.role, u.staffRole)
        when (u.role) {
            "partner", "shop" -> {
                ib.tvRole.setBackgroundResource(R.drawable.bg_info_box)
                ib.tvRole.setTextColor(ctx.getColor(R.color.eco_info))
            }
            "admin" -> {
                ib.tvRole.setBackgroundResource(R.drawable.bg_warning_box)
                ib.tvRole.setTextColor(ctx.getColor(R.color.eco_warning))
            }
            else -> {
                ib.tvRole.setBackgroundResource(R.drawable.bg_pill_tint)
                ib.tvRole.setTextColor(ctx.getColor(R.color.eco_primary_dark))
            }
        }
        ib.tvLocked.visible(!u.isActive)
        ib.tvUnconfirmed.visible(false)
        ib.tvPoints.text = FormatUtil.points(u.totalPoints ?: 0)
        ib.root.alpha = if (u.isActive) 1f else 0.65f
        ib.root.setOnClickListener { showActions(u) }
    }

    private fun showActions(u: AdminUserItemDto) {
        if (u.id == myId) {
            b.root.showEcoSnackbar("Không thể tự thay đổi tài khoản quản trị đang đăng nhập.")
            return
        }
        val titleName = u.fullName?.takeIf { it.isNotBlank() } ?: "@${u.username}"
        val items = arrayOf(
            "Đổi vai trò / Gán trạm",
            if (u.isActive) "Khoá tài khoản" else "Mở khoá tài khoản",
            "Chỉnh Điểm Xanh",
        )
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(titleName)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> pickRole(u)
                    1 -> confirmLock(u)
                    2 -> editPoints(u)
                }
            }
            .show()
    }

    private fun pickRole(u: AdminUserItemDto) {
        val roleSpecs = listOf(
            Triple("user", null, "Người dùng (Khách hàng)"),
            Triple("partner", "manager", "Quản lý tiệm (Partner Manager)"),
            Triple("partner", "staff", "Nhân viên tiệm (Partner Staff)"),
            Triple("admin", null, "Quản trị viên (Admin)"),
        )
        var chosen = roleSpecs.indexOfFirst { (r, sr, _) ->
            r == u.role && (r != "partner" || sr == (u.staffRole ?: "manager"))
        }.coerceAtLeast(0)

        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Vai trò của @${u.username}")
            .setSingleChoiceItems(roleSpecs.map { it.third }.toTypedArray(), chosen) { _, i -> chosen = i }
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Tiếp tục") { _, _ ->
                val (role, staffRole, label) = roleSpecs[chosen]
                if (role == "partner") {
                    pickPartnerStation(u, staffRole ?: "manager", label)
                } else {
                    applyUpdate(u, AdminUserFullUpdateRequest(role = role), "Đã đổi vai trò thành $label")
                }
            }
            .show()
    }

    private fun pickPartnerStation(u: AdminUserItemDto, staffRole: String, roleLabel: String) {
        launchApi({ container.ecoRepository.listAdminPartners() }) { stations ->
            val active = stations.filter { it.isActive }.ifEmpty { stations }
            if (active.isEmpty()) {
                b.root.showEcoSnackbar("Chưa có cửa hàng đối tác nào – hãy tạo cửa hàng ở tab Danh mục trước.", isError = true)
                return@launchApi
            }
            if (active.size == 1) {
                val st = active[0]
                applyUpdate(
                    u,
                    AdminUserFullUpdateRequest(role = "partner", partnerId = st.id, staffRole = staffRole),
                    "Đã gán $roleLabel tại ${st.name}",
                )
                return@launchApi
            }
            val names = active.map { "${it.name} (${it.code})" }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Chọn trạm đối tác cho @${u.username}")
                .setItems(names) { _, idx ->
                    val st = active[idx]
                    applyUpdate(
                        u,
                        AdminUserFullUpdateRequest(role = "partner", partnerId = st.id, staffRole = staffRole),
                        "Đã gán $roleLabel tại ${st.name}",
                    )
                }
                .show()
        }
    }

    private fun confirmLock(u: AdminUserItemDto) {
        val lock = u.isActive
        confirmDialog(
            title = if (lock) "Khoá tài khoản?" else "Mở khoá tài khoản?",
            message = if (lock) "@${u.username} sẽ không đăng nhập được cho đến khi được mở khoá."
            else "@${u.username} có thể đăng nhập lại bình thường.",
            positive = if (lock) "Khoá" else "Mở khoá",
        ) {
            applyUpdate(
                u,
                AdminUserFullUpdateRequest(isLocked = lock),
                if (lock) "Đã khoá tài khoản @${u.username}" else "Đã mở khoá @${u.username}",
            )
        }
    }

    private fun editPoints(u: AdminUserItemDto) {
        val d = DialogNumberBinding.inflate(layoutInflater)
        d.til.hint = "Điểm Xanh hiện có"
        d.et.setText((u.totalPoints ?: 0).toString())
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Điểm Xanh của @${u.username}")
            .setView(d.root)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Lưu") { _, _ ->
                val pts = d.et.text?.toString()?.toIntOrNull()
                if (pts == null || pts < 0) {
                    b.root.showEcoSnackbar("Số điểm không hợp lệ", isError = true)
                } else {
                    applyUpdate(u, AdminUserFullUpdateRequest(points = pts), "Đã cập nhật Điểm Xanh")
                }
            }
            .show()
    }

    private fun applyUpdate(u: AdminUserItemDto, req: AdminUserFullUpdateRequest, okMsg: String) {
        launchApi({ container.ecoRepository.adminUpdateUser(u.id, req) }) {
            b.root.showEcoSnackbar(okMsg)
            load()
        }
    }

    private fun backendRoleParam(): String? = when (categoryFilter) {
        "user" -> "user"
        "partner_manager", "partner_staff" -> "partner"
        else -> null
    }

    private fun filterClientSide(items: List<AdminUserItemDto>): List<AdminUserItemDto> = when (categoryFilter) {
        "user" -> items.filter { it.role == "user" }
        "partner_manager" -> items.filter { it.role == "partner" && it.staffRole != "staff" }
        "partner_staff" -> items.filter { it.role == "partner" && it.staffRole == "staff" }
        "locked" -> items.filter { !it.isActive }
        else -> items
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        val apiRole = backendRoleParam()
        launchApi({ container.ecoRepository.listAdminUsers(query, apiRole) }, onError = { showError(it.message) }) { list ->
            val filtered = filterClientSide(list)
            val emptySubtitle = if (query.isNotEmpty() || categoryFilter != null) {
                "Thử chọn nhóm tài khoản khác hoặc đổi từ khoá tìm kiếm."
            } else {
                "Chưa có tài khoản nào trong hệ thống."
            }
            showList(adapter, filtered, "Không có tài khoản phù hợp", emptySubtitle, R.drawable.ic_group)
        }
    }

    override fun onDestroyView() {
        handler.removeCallbacksAndMessages(null)
        super.onDestroyView()
    }
}
