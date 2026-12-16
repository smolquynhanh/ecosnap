package com.mobile.ecosnap.ui.admin

import android.text.InputType
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.AdminPartnerItemDto
import com.mobile.ecosnap.core.data.AdminPlantItemDto
import com.mobile.ecosnap.core.data.CreatePartnerRequest
import com.mobile.ecosnap.core.data.UpdatePartnerInfoRequest
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.databinding.DialogNumberBinding
import com.mobile.ecosnap.databinding.DialogShopBinding
import com.mobile.ecosnap.databinding.ViewChartCardBinding
import com.mobile.ecosnap.core.ui.EcoChartsHelper
import com.mobile.ecosnap.databinding.ItemShopBinding
import com.mobile.ecosnap.databinding.ItemStockBinding
import com.mobile.ecosnap.ui.partner.PlantEditActivity

/**
 * Tab "Danh mục": thống kê Cây xanh (số người đã đổi, tồn kho), duyệt loại cây do Quản lý tiệm đề xuất
 * và quản lý Cửa hàng đối tác
 * (cấp tài khoản Partner Manager). Nhấn vào cửa hàng để xem số cây từng loại; nhấn giữ để xoá / tạm ngưng.
 */
class AdminCatalogFragment : BaseListFragment() {
    override val title = "Tiệm & Cây xanh"
    override val subtitle = "Thống kê cây xanh · Admin cấp tài khoản Quản lý tiệm ở tab Cửa hàng"

    private lateinit var plantAdapter: SimpleBindingAdapter<AdminPlantItemDto, ItemStockBinding>
    private lateinit var shopAdapter: SimpleBindingAdapter<AdminPartnerItemDto, ItemShopBinding>
    private var tab = "plants"
    private var chartCard: ViewChartCardBinding? = null

    override fun onListReady() {
        chartCard = ViewChartCardBinding.inflate(layoutInflater, b.header, true)
        plantAdapter = SimpleBindingAdapter(ItemStockBinding::inflate) { ib, p, _ -> bindPlant(ib, p) }
        shopAdapter = SimpleBindingAdapter(ItemShopBinding::inflate) { ib, s, _ -> bindShop(ib, s) }
        b.chips.setupFilterChips(listOf("plants" to "Cây xanh", "shops" to "Cửa hàng đối tác")) {
            tab = it ?: "plants"
            load()
        }
        b.fab.setOnClickListener { showShopDialog(null) }
    }

    override fun onDestroyView() {
        chartCard = null
        super.onDestroyView()
    }

    override fun onResume() {
        super.onResume()
        if (hasView && !isHidden) load()
    }

    // ---------------- Cây xanh ----------------

    private fun bindPlant(ib: ItemStockBinding, p: AdminPlantItemDto) {
        PlantArtHelper.load(ib.ivPlant, p.imageUrl, p.code)
        ib.btnMinus.visible(false)
        ib.btnPlus.visible(false)
        ib.btnEdit.visible(false)
        ib.root.setOnLongClickListener(null)
        if (p.isPending) {
            ib.tvName.text = "${p.name} (chờ duyệt)"
            ib.tvSub.text = "${p.pointsRequired} điểm · đề xuất bởi ${p.proposedByPartnerName ?: "tiệm đối tác"}\n" +
                "Chạm để xem và duyệt"
            ib.tvStock.text = "–"
            ib.root.alpha = 1f
            ib.root.isClickable = true
            ib.root.setOnClickListener { showProposal(p) }
            return
        }
        ib.tvName.text = p.name + if (!p.isActive) " (đang ẩn)" else ""
        ib.tvSub.text = "${p.pointsRequired} điểm · ${p.redeemerCount} người đã đổi (${p.redeemedCount} chậu)\n" +
            "Đang sẵn có: ${p.totalAvailableStock} chậu"
        ib.tvStock.text = p.totalAvailableStock.toString()
        ib.root.alpha = if (p.isActive) 1f else 0.6f
        // Cây đã duyệt: Admin chỉ xem thống kê, không sửa, không thêm, không ẩn
        ib.root.setOnClickListener(null)
        ib.root.isClickable = false
    }

    private fun showProposal(p: AdminPlantItemDto) {
        val info = buildString {
            append("Tiệm đề xuất: ${p.proposedByPartnerName ?: "–"}\n")
            append("Điểm đổi: ${p.pointsRequired}\n\n")
            append("Đặc điểm: ${p.description?.ifBlank { null } ?: "Chưa có"}\n\n")
            append("Chăm sóc: ${p.careGuide?.ifBlank { null } ?: "Chưa có"}")
        }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Đề xuất: ${p.name}")
            .setMessage(info)
            .setNeutralButton("Đóng", null)
            .setNegativeButton("Từ chối") { _, _ -> rejectProposal(p) }
            .setPositiveButton("Duyệt") { _, _ ->
                launchApi({ container.ecoRepository.approveAdminPlant(p.id) }) { res ->
                    b.root.showEcoSnackbar(res.message)
                    load()
                }
            }
            .show()
    }

    private fun rejectProposal(p: AdminPlantItemDto) {
        val d = DialogNumberBinding.inflate(layoutInflater)
        d.til.hint = "Lý do từ chối (không bắt buộc)"
        d.til.helperText = "Đề xuất sẽ bị xóa; tiệm có thể gửi lại đề xuất khác"
        d.et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Từ chối \"${p.name}\"?")
            .setView(d.root)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Từ chối") { _, _ ->
                val note = d.et.text?.toString()?.trim()?.takeIf { it.isNotEmpty() }
                launchApi({ container.ecoRepository.rejectAdminPlant(p.id, note) }) { res ->
                    b.root.showEcoSnackbar(res.message)
                    load()
                }
            }
            .show()
    }

    // ---------------- Cửa hàng đối tác + Cấp TK Partner Manager ----------------

    private fun bindShop(ib: ItemShopBinding, s: AdminPartnerItemDto) {
        ib.tvName.text = s.name + if (!s.isActive) " (tạm ngưng)" else ""
        ib.tvAddress.text = "${s.code} · ${s.address}"
        ib.tvMeta.text = "${s.availablePlants} chậu sẵn có · ${s.staffCount} nhân sự" +
            (s.phone?.let { " · $it" } ?: "")
        ib.root.alpha = if (s.isActive) 1f else 0.6f
        ib.btnEdit.setOnClickListener { showShopDialog(s) }
        ib.root.setOnClickListener { showShopInventory(s) }
        ib.root.setOnLongClickListener {
            confirmDialog(
                "Xoá / tạm ngưng \"${s.name}\"?",
                "Nếu trạm đã có lịch sử đổi cây, hệ thống sẽ chuyển sang trạng thái tạm ngưng để bảo toàn đối soát.",
                "Đồng ý",
            ) {
                launchApi({ container.ecoRepository.deleteAdminPartner(s.id) }) { res ->
                    b.root.showEcoSnackbar(res.message)
                    load()
                }
            }
            true
        }
    }

    /** Số cây từng loại đang có tại cửa hàng (sẵn có / đã đổi / hỏng) */
    private fun showShopInventory(s: AdminPartnerItemDto) {
        launchApi({ container.ecoRepository.getAdminPartnerInventory(s.id) }) { rows ->
            val body = if (rows.isEmpty()) "Chưa có dữ liệu cây." else rows.joinToString("\n\n") { r ->
                "${r.plantName}\n   Sẵn có: ${r.available} · Đã đổi: ${r.redeemed}" +
                    (if (r.damaged > 0) " · Hỏng: ${r.damaged}" else "")
            }
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("${s.name} · ${s.availablePlants} chậu sẵn có")
                .setMessage(body)
                .setPositiveButton("Đóng", null)
                .show()
        }
    }

    private fun showShopDialog(existing: AdminPartnerItemDto?) {
        val d = DialogShopBinding.inflate(layoutInflater)
        if (existing != null) {
            d.etCode.setText(existing.code)
            d.etCode.isEnabled = false
            d.etName.setText(existing.name)
            d.etAddress.setText(existing.address)
            d.etPhone.setText(existing.phone.orEmpty())
        }

        val dlg = MaterialAlertDialogBuilder(requireContext())
            .setTitle(if (existing == null) "Thêm cửa hàng & Cấp TK Quản lý" else "Sửa cửa hàng / Cấp thêm Quản lý")
            .setView(d.root)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Lưu", null)
            .create()

        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val rawCode = d.etCode.text?.toString()?.trim()?.uppercase().orEmpty()
                val name = d.etName.text?.toString()?.trim().orEmpty()
                val address = d.etAddress.text?.toString()?.trim().orEmpty()
                val phone = d.etPhone.text?.toString()?.trim()?.ifEmpty { null }

                val mgrUser = d.etMgrUsername.text?.toString()?.trim()?.ifEmpty { null }
                val mgrEmail = d.etOwner.text?.toString()?.trim()?.lowercase()?.ifEmpty { null }
                val mgrName = d.etMgrName.text?.toString()?.trim()?.ifEmpty { null }
                val mgrPass = d.etMgrPassword.text?.toString()?.ifEmpty { null }

                if (name.length < 2 || address.length < 5) {
                    b.root.showEcoSnackbar("Vui lòng nhập tên trạm và địa chỉ đầy đủ", isError = true)
                    return@setOnClickListener
                }
                val code = if (existing != null) existing.code else {
                    rawCode.ifEmpty { autoStationCode(name) }
                }
                if (!code.matches(Regex("^[A-Z0-9_]{3,30}$"))) {
                    d.tilCode.error = "Mã trạm gồm 3–30 ký tự chữ không dấu, số hoặc _"
                    return@setOnClickListener
                }
                d.tilCode.error = null

                val wantsManager = mgrUser != null || mgrEmail != null || mgrPass != null
                if (wantsManager) {
                    val uErr = Validators.validateUsernameForRegister(mgrUser.orEmpty())
                    val eErr = Validators.validateEmail(mgrEmail.orEmpty())
                    val pErr = Validators.validatePasswordForRegister(mgrPass.orEmpty())
                    if (uErr != null || eErr != null || pErr != null) {
                        b.root.showEcoSnackbar(uErr ?: eErr ?: pErr ?: "Thông tin Quản lý chưa hợp lệ", isError = true)
                        return@setOnClickListener
                    }
                }

                if (existing == null) {
                    val req = CreatePartnerRequest(
                        code = code,
                        name = name,
                        address = address,
                        phone = phone,
                        managerUsername = mgrUser,
                        managerEmail = mgrEmail,
                        managerPassword = mgrPass,
                        managerFullName = mgrName,
                    )
                    launchApi({ container.ecoRepository.createAdminPartner(req) }) {
                        dlg.dismiss()
                        b.root.showEcoSnackbar(
                            if (wantsManager) "Đã tạo trạm \"$name\" và cấp tài khoản Quản lý @$mgrUser"
                            else "Đã thêm cửa hàng \"$name\""
                        )
                        load()
                    }
                } else {
                    val req = UpdatePartnerInfoRequest(
                        name = name,
                        address = address,
                        phone = phone ?: "",
                        isActive = true,
                        managerUsername = mgrUser,
                        managerEmail = mgrEmail,
                        managerPassword = mgrPass,
                        managerFullName = mgrName,
                    )
                    launchApi({ container.ecoRepository.updateAdminPartner(existing.id, req) }) {
                        dlg.dismiss()
                        b.root.showEcoSnackbar(
                            if (wantsManager) "Đã cập nhật trạm & cấp tài khoản Quản lý @$mgrUser"
                            else "Đã lưu thông tin cửa hàng"
                        )
                        load()
                    }
                }
            }
        }
        dlg.show()
    }

    private fun sizeChart(rows: Int) {
        val c = chartCard ?: return
        val dp = resources.displayMetrics.density
        c.chart.layoutParams = c.chart.layoutParams.apply { height = (maxOf(rows, 2) * 38 * dp).toInt() }
    }

    /** Biểu đồ: số người đã đổi theo từng loại cây (xếp nhiều nhất lên đầu) */
    private fun renderPlantChart(list: List<AdminPlantItemDto>) {
        val c = chartCard ?: return
        c.root.visible(list.isNotEmpty())
        c.tvChartTitle.text = "Số người đã đổi theo loại cây"
        c.tvChartNote.text = "Chỉ tính đơn đã nhận cây"
        val sorted = list.sortedByDescending { it.redeemerCount }
        sizeChart(sorted.size)
        EcoChartsHelper.bindHorizontalBars(
            c.chart,
            sorted.map { it.name },
            sorted.map { it.redeemerCount.toFloat() },
            emptyText = "Chưa có ai đổi cây",
        )
    }

    /** Biểu đồ: số chậu đang sẵn có tại từng cửa hàng */
    private fun renderShopChart(list: List<AdminPartnerItemDto>) {
        val c = chartCard ?: return
        c.root.visible(list.isNotEmpty())
        c.tvChartTitle.text = "Số chậu sẵn có theo cửa hàng"
        c.tvChartNote.text = "Bấm vào cửa hàng bên dưới để xem chi tiết từng loại cây"
        val sorted = list.sortedByDescending { it.availablePlants }
        sizeChart(sorted.size)
        EcoChartsHelper.bindHorizontalBars(
            c.chart,
            sorted.map { it.name },
            sorted.map { it.availablePlants.toFloat() },
        )
    }

    override fun load() {
        if (!hasView) return
        // Tab cây xanh chỉ xem thống kê nên ẩn nút thêm; nút chỉ dùng để thêm cửa hàng
        b.fab.text = "Thêm cửa hàng"
        b.fab.visible(tab != "plants")
        if (tab == "plants") {
            showLoadingIfEmpty(plantAdapter)
            launchApi({ container.ecoRepository.listAdminPlants() }, onError = { showError(it.message) }) { list ->
                showList(plantAdapter, list, "Chưa có cây nào", "Chưa có loại cây nào trong danh mục.", R.drawable.ic_local_florist)
                renderPlantChart(list.filterNot { it.isPending })
            }
        } else {
            showLoadingIfEmpty(shopAdapter)
            launchApi({ container.ecoRepository.listAdminPartners() }, onError = { showError(it.message) }) { list ->
                showList(shopAdapter, list, "Chưa có cửa hàng", "Thêm cửa hàng đối tác đầu tiên và cấp TK Quản lý.", R.drawable.ic_store)
                renderShopChart(list)
            }
        }
    }

    companion object {
        fun autoStationCode(name: String): String =
            PlantEditActivity.slugOf(name).uppercase().take(28)
    }
}
