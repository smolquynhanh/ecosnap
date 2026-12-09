package com.mobile.ecosnap.ui.admin

import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.AdminPartnerItemDto
import com.mobile.ecosnap.core.data.AdminPlantItemDto
import com.mobile.ecosnap.core.data.CreatePartnerRequest
import com.mobile.ecosnap.core.data.UpdatePartnerInfoRequest
import com.mobile.ecosnap.core.data.UpsertPlantCatalogRequest
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.confirmDialog
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setupFilterChips
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.core.util.Validators
import com.mobile.ecosnap.databinding.DialogShopBinding
import com.mobile.ecosnap.databinding.ItemShopBinding
import com.mobile.ecosnap.databinding.ItemStockBinding
import com.mobile.ecosnap.ui.partner.PlantEditActivity

/**
 * Tab "Danh mục": quản lý Cây xanh đổi thưởng & Cửa hàng đối tác (kèm cấp tài khoản Partner Manager).
 * Nhấn giữ một mục để xoá / tạm ngưng.
 */
class AdminCatalogFragment : BaseListFragment() {
    override val title = "Tiệm & Cây xanh"
    override val subtitle = "Admin cấp tài khoản Quản lý tiệm tại đây · Nhấn giữ mục để xoá"

    private lateinit var plantAdapter: SimpleBindingAdapter<AdminPlantItemDto, ItemStockBinding>
    private lateinit var shopAdapter: SimpleBindingAdapter<AdminPartnerItemDto, ItemShopBinding>
    private var tab = "plants"

    override fun onListReady() {
        plantAdapter = SimpleBindingAdapter(ItemStockBinding::inflate) { ib, p, _ -> bindPlant(ib, p) }
        shopAdapter = SimpleBindingAdapter(ItemShopBinding::inflate) { ib, s, _ -> bindShop(ib, s) }
        b.chips.setupFilterChips(listOf("plants" to "Cây xanh", "shops" to "Cửa hàng đối tác")) {
            tab = it ?: "plants"
            load()
        }
        b.fab.visible(true)
        b.fab.setOnClickListener {
            if (tab == "plants") {
                PlantEditActivity.start(requireContext(), PlantEditActivity.Args(asAdmin = true), container.gson)
            } else {
                showShopDialog(null)
            }
        }
    }

    override fun onResume() {
        super.onResume()
        if (hasView && !isHidden) load()
    }

    // ---------------- Cây xanh ----------------

    private fun bindPlant(ib: ItemStockBinding, p: AdminPlantItemDto) {
        PlantArtHelper.load(ib.ivPlant, p.imageUrl, p.code)
        ib.tvName.text = p.name + if (!p.isActive) " (đang ẩn)" else ""
        ib.tvSub.text = "${p.pointsRequired} điểm · Tổng sẵn có: ${p.totalAvailableStock} chậu"
        ib.tvStock.text = p.totalAvailableStock.toString()
        ib.root.alpha = if (p.isActive) 1f else 0.6f
        ib.btnMinus.visible(false)
        ib.btnPlus.visible(false)
        val openEdit = {
            PlantEditActivity.start(
                requireContext(),
                PlantEditActivity.Args(
                    id = p.id,
                    name = p.name,
                    pointsCost = p.pointsRequired,
                    stock = p.totalAvailableStock,
                    characteristics = p.description.orEmpty(),
                    benefits = "",
                    care = p.careGuide.orEmpty(),
                    imageUrl = p.imageUrl,
                    active = p.isActive,
                    asAdmin = true,
                ),
                container.gson,
            )
        }
        ib.btnEdit.setOnClickListener { openEdit() }
        ib.root.setOnClickListener { openEdit() }
        ib.root.setOnLongClickListener {
            if (p.isActive) {
                confirmDialog(
                    "Ẩn cây \"${p.name}\"?",
                    "Cây sẽ ẩn khỏi danh mục đổi mới. Các mã đã tạo trước đó vẫn giữ nguyên.",
                    "Ẩn cây",
                ) {
                    launchApi({ container.ecoRepository.deleteAdminPlant(p.id) }) {
                        b.root.showEcoSnackbar("Đã ẩn \"${p.name}\"")
                        load()
                    }
                }
            } else {
                confirmDialog("Hiện lại cây \"${p.name}\"?", "Khách hàng có thể đổi lại loại cây này.", "Hiện lại") {
                    launchApi({
                        container.ecoRepository.updateAdminPlant(p.id, UpsertPlantCatalogRequest(active = true))
                    }) {
                        b.root.showEcoSnackbar("Đã mở lại \"${p.name}\"")
                        load()
                    }
                }
            }
            true
        }
    }

    // ---------------- Cửa hàng đối tác + Cấp TK Partner Manager ----------------

    private fun bindShop(ib: ItemShopBinding, s: AdminPartnerItemDto) {
        ib.tvName.text = s.name + if (!s.isActive) " (tạm ngưng)" else ""
        ib.tvAddress.text = "${s.code} · ${s.address}"
        ib.tvMeta.text = "${s.availablePlants} chậu sẵn có · ${s.staffCount} nhân sự" +
            (s.phone?.let { " · $it" } ?: "")
        ib.root.alpha = if (s.isActive) 1f else 0.6f
        ib.btnEdit.setOnClickListener { showShopDialog(s) }
        ib.root.setOnClickListener { showShopDialog(s) }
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

    override fun load() {
        if (!hasView) return
        b.fab.text = if (tab == "plants") "Thêm cây" else "Thêm cửa hàng"
        if (tab == "plants") {
            showLoadingIfEmpty(plantAdapter)
            launchApi({ container.ecoRepository.listAdminPlants() }, onError = { showError(it.message) }) { list ->
                showList(plantAdapter, list, "Chưa có cây nào", "Thêm cây xanh để người dùng đổi điểm.", R.drawable.ic_local_florist)
            }
        } else {
            showLoadingIfEmpty(shopAdapter)
            launchApi({ container.ecoRepository.listAdminPartners() }, onError = { showError(it.message) }) { list ->
                showList(shopAdapter, list, "Chưa có cửa hàng", "Thêm cửa hàng đối tác đầu tiên và cấp TK Quản lý.", R.drawable.ic_store)
            }
        }
    }

    companion object {
        fun autoStationCode(name: String): String =
            PlantEditActivity.slugOf(name).uppercase().take(28)
    }
}
