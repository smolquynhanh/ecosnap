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
import com.mobile.ecosnap.core.util.ContractPdfGenerator
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.core.util.PlantLabelPdfGenerator
import com.mobile.ecosnap.databinding.DialogNumberBinding
import com.mobile.ecosnap.databinding.DialogPlantInfoBinding
import com.mobile.ecosnap.databinding.ItemStockBinding

/**
 * Tab "Kho cây": mỗi loại cây có nhiều chậu, mỗi chậu mang 1 Barcode riêng (`plant_items.barcode`).
 * - Nhân viên: CHỈ XEM thông tin loại cây và số lượng (tự trừ khi xuất hợp đồng giao cây).
 * - Quản lý: xem từng chậu, đánh dấu hỏng / sẵn có, nhập chậu mới (hệ thống tự sinh Barcode và in nhãn,
 *   hoặc nhập/quét nhãn có sẵn), in lại nhãn, sửa thông tin cây, đề xuất loại cây mới (chờ Admin duyệt).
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
        b.fab.text = "Nhập chậu mới"
        b.fab.setOnClickListener { pickPlantThenAdd() }
    }

    override fun onResume() {
        super.onResume()
        if (hasView && !isHidden) load()
    }

    private fun bind(ib: ItemStockBinding, p: PartnerPlantStockSummaryDto) {
        PlantArtHelper.load(ib.ivPlant, p.imageUrl, p.code)
        ib.tvName.text = p.name + when {
            p.isPending -> " (chờ Admin duyệt)"
            !p.active -> " (đang ẩn)"
            else -> ""
        }
        ib.tvSub.text = if (p.isPending) {
            "${p.pointsCost} điểm · đề xuất của tiệm, sẽ nhập chậu được sau khi Admin duyệt"
        } else {
            "${p.pointsCost} điểm · đổi được ${p.available} · hỏng ${p.damagedCount} · đã giao ${p.redeemedCount}"
        }
        ib.tvStock.text = p.stock.toString()
        ib.tvStock.setTextColor(requireContext().getColor(if (p.stock <= 2) R.color.eco_warning else R.color.eco_text))
        ib.root.alpha = if (p.active) 1f else 0.6f
        // Cây chờ duyệt chưa nhập chậu được (backend cũng chặn), chỉ sửa được nội dung đề xuất
        ib.btnPlus.visible(isManager && !p.isPending)
        ib.btnEdit.visible(isManager)
        ib.btnPlus.setOnClickListener { showAddPots(p.id, p.name) }
        ib.btnMinus.visible(isManager && !p.isPending)
        ib.btnMinus.setOnClickListener { showPots(p, onlyAvailable = true) }
        ib.btnEdit.setOnClickListener {
            PlantEditActivity.start(
                requireContext(),
                PlantEditActivity.Args(
                    id = p.id, name = p.name, pointsCost = p.pointsCost, stock = p.stock,
                    characteristics = p.characteristics, benefits = p.benefits, care = p.care,
                    imageUrl = p.imageUrl, active = p.active, asAdmin = false, pending = p.isPending,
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
                if (isManager && !p.isPending) {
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
                    if (isManager) "Chưa có chậu nào. Bấm + để nhập chậu." else "Chưa có chậu nào trong kho."
                )
                return@launchApi
            }
            val labels = pots.map { "${it.barcode}  ·  ${potStatusLabel(it.status)}" }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("${p.name} – ${pots.size} chậu")
                .setItems(labels) { _, i -> onPotSelected(pots[i]) }
                .setNegativeButton("Đóng", null)
                .apply {
                    if (isManager) {
                        setPositiveButton("Nhập thêm") { _, _ -> showAddPots(p.id, p.name) }
                        val printable = pots.filter { it.status != "redeemed" }.map { it.barcode }
                        if (printable.isNotEmpty()) {
                            setNeutralButton("In nhãn") { _, _ ->
                                showPrintLabels("In nhãn \"${p.name}\"", p.name, null, printable)
                            }
                        }
                    }
                }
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
            .apply {
                if (isManager) {
                    setNeutralButton("In lại nhãn") { _, _ ->
                        showPrintLabels("In lại nhãn chậu ${pot.barcode}", pot.plantName, null, listOf(pot.barcode))
                    }
                }
            }
            .setPositiveButton(action) { _, _ ->
                launchApi({ container.ecoRepository.markPlantItemStatus(pot.id, next) }) {
                    b.root.showEcoSnackbar("Đã cập nhật chậu ${pot.barcode}: ${potStatusLabel(next)}")
                    load()
                }
            }
            .show()
    }

    // ---------- Nhập chậu mới (Manager) ----------

    private fun pickPlantThenAdd() {
        // Chỉ cây đã duyệt và đang hiển thị mới nhập chậu được; mục cuối để đề xuất loại cây chưa có
        val plants = adapter.items.filter { it.active && !it.isPending }
        val labels = plants.map { it.name } + "+ Đề xuất loại cây mới…"
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhập chậu cho loại cây nào?")
            .setItems(labels.toTypedArray()) { _, i ->
                if (i < plants.size) showAddPots(plants[i].id, plants[i].name) else proposeNewPlant()
            }
            .show()
    }

    /** Loại cây chưa có trong danh mục: gửi đề xuất, Admin duyệt xong mới nhập chậu được. */
    private fun proposeNewPlant() {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Đề xuất loại cây mới")
            .setMessage(
                "Danh mục cây dùng chung cho mọi tiệm nên cây mới cần Admin duyệt.\n\n" +
                    "Sau khi gửi, cây hiện trong Kho với nhãn \"chờ Admin duyệt\". " +
                    "Khi được duyệt, bạn nhập chậu như bình thường."
            )
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Tiếp tục") { _, _ ->
                PlantEditActivity.start(requireContext(), PlantEditActivity.Args(asAdmin = false), container.gson)
            }
            .show()
    }

    /** Chọn cách nhập: hệ thống tự sinh mã (mặc định) hoặc dùng nhãn có sẵn trên chậu. */
    private fun showAddPots(plantId: Long, plantName: String) {
        MaterialAlertDialogBuilder(requireContext())
            .setTitle("Nhập chậu \"$plantName\"")
            .setItems(
                arrayOf(
                    "Tạo mã tự động & in nhãn dán chậu",
                    "Nhập / quét mã có sẵn trên chậu",
                ),
            ) { _, i ->
                if (i == 0) showGenerateBarcodes(plantId, plantName) else showAddBarcodes(plantId, plantName)
            }
            .setNegativeButton("Huỷ", null)
            .show()
    }

    private fun showGenerateBarcodes(plantId: Long, plantName: String) {
        val d = DialogNumberBinding.inflate(layoutInflater)
        d.til.hint = "Số chậu (1–$MAX_GENERATE)"
        d.til.helperText = "Mỗi chậu được cấp 1 Barcode riêng, in ra để dán lên chậu"
        d.et.inputType = InputType.TYPE_CLASS_NUMBER
        val dlg = MaterialAlertDialogBuilder(requireContext())
            .setTitle("Tạo mã cho \"$plantName\"")
            .setView(d.root)
            .setNegativeButton("Huỷ", null)
            .setPositiveButton("Tạo mã", null)
            .create()
        dlg.setOnShowListener {
            dlg.getButton(android.app.AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val qty = d.et.text?.toString()?.trim()?.toIntOrNull()
                if (qty == null || qty !in 1..MAX_GENERATE) {
                    d.til.error = "Nhập số chậu từ 1 đến $MAX_GENERATE"
                    return@setOnClickListener
                }
                it.isEnabled = false
                launchApi(
                    call = { container.ecoRepository.generatePartnerPlantItems(plantId, qty) },
                    onError = { err ->
                        it.isEnabled = true
                        d.til.error = err.message
                    },
                ) { res ->
                    dlg.dismiss()
                    load()
                    showPrintLabels(
                        title = "Đã nhập ${res.items.size} chậu \"${res.plantName}\"",
                        plantName = res.plantName,
                        partnerName = res.partnerName,
                        barcodes = res.items.map { item -> item.barcode },
                    )
                }
            }
        }
        dlg.show()
    }

    /** Xuất tờ nhãn Code 128 (A4, 24 nhãn/trang) rồi cho In hoặc Chia sẻ PDF. */
    private fun showPrintLabels(title: String, plantName: String, partnerName: String?, barcodes: List<String>) {
        if (barcodes.isEmpty()) return
        val file = runCatching {
            PlantLabelPdfGenerator.create(requireContext(), plantName, partnerName, barcodes)
        }.getOrElse {
            b.root.showEcoSnackbar("Không tạo được tờ nhãn: ${it.message}")
            return
        }
        val pages = PlantLabelPdfGenerator.pageCount(barcodes.size)
        val preview = barcodes.take(5).joinToString("\n") + if (barcodes.size > 5) "\n… và ${barcodes.size - 5} mã khác" else ""
        MaterialAlertDialogBuilder(requireContext())
            .setTitle(title)
            .setMessage("${barcodes.size} nhãn · $pages trang A4\n\n$preview")
            .setPositiveButton("In nhãn") { _, _ -> ContractPdfGenerator.print(requireContext(), file, pages) }
            .setNeutralButton("Chia sẻ PDF") { _, _ ->
                ContractPdfGenerator.share(requireContext(), file, "Lưu / chia sẻ tờ nhãn PDF")
            }
            .setNegativeButton("Để sau", null)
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
        /** Khớp giới hạn `MAX_GENERATED_ITEMS` của backend. */
        const val MAX_GENERATE = 100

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
