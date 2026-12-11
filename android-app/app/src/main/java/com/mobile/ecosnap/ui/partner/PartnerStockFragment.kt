package com.mobile.ecosnap.ui.partner

import android.text.InputType
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.PartnerPlantStockSummaryDto
import com.mobile.ecosnap.core.data.PlantInventoryItemDto
import com.mobile.ecosnap.core.ui.BaseListFragment
import com.mobile.ecosnap.core.ui.SimpleBindingAdapter
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.databinding.DialogNumberBinding
import com.mobile.ecosnap.databinding.DialogPlantInfoBinding
import com.mobile.ecosnap.databinding.ItemStockBinding

/**
 * Tab "Kho cây": mỗi loại cây có nhiều chậu, mỗi chậu mang 1 Barcode riêng (`plant_items.barcode`).
 * - Nhân viên: CHỈ XEM thông tin loại cây và số lượng (tự trừ khi xuất hợp đồng giao cây).
 * - Quản lý: xem từng chậu, đánh dấu hỏng / sẵn có, nhập chậu mới bằng Barcode (số lượng tự cập nhật), sửa thông tin cây.
 */
class PartnerStockFragment : BaseListFragment() {
    override val title = "Kho cây"
    override val subtitle get() = if (isManager) "Chạm vào cây để xem thông tin và từng chậu theo Barcode" else "Chạm vào cây để xem thông tin chi tiết"

    private lateinit var adapter: SimpleBindingAdapter<PartnerPlantStockSummaryDto, ItemStockBinding>
    private val isManager get() = container.sessionManager.currentUser.value?.isPartnerManager == true

    /** Ô nhập Barcode đang mở (để nhận kết quả từ camera). */
    private var pendingBarcodeInput: DialogNumberBinding? = null
    private val barcodeScanner = PartnerFlow.registerScanner(this) { code ->
        pendingBarcodeInput?.et?.let { et ->
            val cur = et.text?.toString().orEmpty().trim()
            et.setText(if (cur.isEmpty()) code.uppercase() else "$cur\n${code.uppercase()}")
            et.setSelection(et.text?.length ?: 0)
        }
    }

    override fun onListReady() {
        adapter = SimpleBindingAdapter(ItemStockBinding::inflate) { ib, p, _ -> bind(ib, p) }
        b.rv.adapter = adapter
        b.fab.visible(isManager)
        b.fab.text = "Nhập chậu bằng Barcode"
        b.fab.setOnClickListener { pickPlantThenAdd() }
    }

    override fun onResume() {
        super.onResume()
        if (hasView && !isHidden) load()
    }

    private fun bind(ib: ItemStockBinding, p: PartnerPlantStockSummaryDto) {
        PlantArtHelper.load(ib.ivPlant, p.imageUrl, p.code)
        ib.tvName.text = p.name + if (!p.active) " (đang ẩn)" else ""
        ib.tvSub.text = "${p.pointsCost} điểm · đổi được ${p.available} · hỏng ${p.damagedCount} · đã giao ${p.redeemedCount}"
        ib.tvStock.text = p.stock.toString()
        ib.tvStock.setTextColor(requireContext().getColor(if (p.stock <= 2) R.color.eco_warning else R.color.eco_text))
        ib.root.alpha = if (p.active) 1f else 0.6f
        ib.btnPlus.visible(isManager)
        ib.btnEdit.visible(isManager)
        ib.btnPlus.setOnClickListener { showAddBarcodes(p.id, p.name) }
        ib.btnMinus.visible(isManager)
        ib.btnMinus.setOnClickListener { showPots(p, onlyAvailable = true) }
        ib.btnEdit.setOnClickListener {
            PlantEditActivity.start(
                requireContext(),
                PlantEditActivity.Args(
                    id = p.id, name = p.name, pointsCost = p.pointsCost, stock = p.stock,
                    characteristics = p.characteristics, benefits = p.benefits, care = p.care,
                    imageUrl = p.imageUrl, active = p.active, asAdmin = false,
                ),
                container.gson,
            )
        }
        ib.root.setOnClickListener { showPlantInfo(p) }
    }

    override fun load() {
        if (!hasView) return
        showLoadingIfEmpty(adapter)
        launchApi({ container.ecoRepository.getPartnerPlantsSummary() }, onError = { showError(it.message) }) { list ->
            showList(adapter, list, "Kho đang trống", "Chưa có loại cây nào trong danh mục.", R.drawable.ic_inventory_2)
        }
    }

    // ---------- Thông tin cây (cả Nhân viên & Quản lý) ----------

    private fun showPlantInfo(p: PartnerPlantStockSummaryDto) {
        val d = DialogPlantInfoBinding.inflate(layoutInflater)
        PlantArtHelper.load(d.ivPlant, p.imageUrl, p.code)
        d.tvMeta.text = "${p.pointsCost} điểm · đổi được ${p.available} · hỏng ${p.damagedCount} · đã giao ${p.redeemedCount}"
        d.tvCharacteristics.text = p.characteristics.ifBlank { "Chưa có thông tin" }
        d.tvBenefits.text = p.benefits.ifBlank { "Chưa có thông tin" }
        d.tvCare.text = p.care.ifBlank { "Chưa có thông tin" }
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(p.name)
            .setView(d.root)
            .apply {
                if (isManager) {
                    setNegativeButton("Đóng", null)
                    setPositiveButton("Xem các chậu") { _, _ -> showPots(p, onlyAvailable = false) }
                } else {
                    setPositiveButton("Đóng", null)
                }
            }
            .show()
    }

    // ---------- Danh sách chậu theo Barcode ----------

    private fun showPots(p: PartnerPlantStockSummaryDto, onlyAvailable: Boolean) {
        val status = if (onlyAvailable) "available" else null
        launchApi({ container.ecoRepository.listPartnerInventory(status, p.id) }) { items ->
            val pots = items.filter { it.status != "redeemed" || !onlyAvailable }
            if (pots.isEmpty()) {
                b.root.showEcoSnackbar(
                    if (isManager) "Chưa có chậu nào. Bấm + để nhập Barcode." else "Chưa có chậu nào trong kho."
                )
                return@launchApi
            }
            val labels = pots.map { "${it.barcode}  ·  ${potStatusLabel(it.status)}" }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("${p.name} – ${pots.size} chậu")
                .setItems(labels) { _, i -> onPotSelected(pots[i]) }
                .setNegativeButton("Đóng", null)
                .apply { if (isManager) setPositiveButton("Nhập thêm") { _, _ -> showAddBarcodes(p.id, p.name) } }
                .show()
        }
    }

    private fun onPotSelected(pot: PlantInventoryItemDto) {
        val next = when (pot.status) {
            "available" -> "damaged"
            "damaged" -> "available"
            else -> {
                b.root.showEcoSnackbar("Chậu ${pot.barcode} đã giao cho khách – không thể thay đổi.")
                return
            }
        }
        val action = if (next == "damaged") "Đánh dấu HỎNG" else "Đánh dấu SẴN CÓ"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Chậu ${pot.barcode}")
            .setMessage("Trạng thái hiện tại: ${potStatusLabel(pot.status)}")
            .setNegativeButton("Huỷ", null)
            .setPositiveButton(action) { _, _ ->
                launchApi({ container.ecoRepository.markPlantItemStatus(pot.id, next) }) {
                    b.root.showEcoSnackbar("Đã cập nhật chậu ${pot.barcode}: ${potStatusLabel(next)}")
                    load()
                }
            }
            .show()
    }

    // ---------- Nhập chậu mới bằng Barcode (Manager) ----------

    private fun pickPlantThenAdd() {
        val plants = adapter.items
        if (plants.isEmpty()) return
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhập chậu cho loại cây nào?")
            .setItems(plants.map { it.name }.toTypedArray()) { _, i -> showAddBarcodes(plants[i].id, plants[i].name) }
            .show()
    }

    private fun showAddBarcodes(plantId: Long, plantName: String) {
        val d = DialogNumberBinding.inflate(layoutInflater)
        d.til.hint = "Barcode chậu (mỗi dòng 1 mã)"
        d.et.inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_MULTI_LINE or
            InputType.TYPE_TEXT_FLAG_CAP_CHARACTERS
        d.et.minLines = 3
        pendingBarcodeInput = d
        val dlg = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhập chậu \"$plantName\"")
            .setView(d.root)
            .setNeutralButton("Quét Barcode", null)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Lưu", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                barcodeScanner.launch(PartnerFlow.potBarcodeOptions())
            }
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val codes = parseBarcodes(d.et.text?.toString().orEmpty())
                if (codes.isEmpty()) {
                    d.til.error = "Nhập ít nhất 1 Barcode"
                    return@setOnClickListener
                }
                launchApi(
                    call = { container.ecoRepository.addPartnerPlantItems(plantId, codes) },
                    onError = { d.til.error = it.message },
                ) { res ->
                    dlg.dismiss()
                    b.root.showEcoSnackbar("Đã nhập ${res.items.size} chậu \"${res.plantName}\" vào kho")
                    load()
                }
            }
        }
        dlg.setOnDismissListener { pendingBarcodeInput = null }
        dlg.show()
    }

    companion object {
        fun parseBarcodes(raw: String): List<String> =
            raw.split('\n', ',', ';', ' ')
                .map { it.trim().uppercase() }
                .filter { it.isNotEmpty() }
                .distinct()

        fun potStatusLabel(status: String): String = when (status) {
            "available" -> "Sẵn có"
            "damaged" -> "Hỏng"
            "redeemed" -> "Đã giao"
            "reserved" -> "Đã giữ chỗ"
            else -> status
        }
    }
}
