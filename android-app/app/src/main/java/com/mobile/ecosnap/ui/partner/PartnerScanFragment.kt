package com.mobile.ecosnap.ui.partner

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import androidx.fragment.app.Fragment
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.data.QrCheckResponse
import com.mobile.ecosnap.core.ui.confirmLogout
import com.mobile.ecosnap.core.ui.hideKeyboard
import com.mobile.ecosnap.core.ui.launchApi
import com.mobile.ecosnap.core.ui.setDebouncedClickListener
import com.mobile.ecosnap.core.ui.showEcoSnackbar
import com.mobile.ecosnap.core.ui.visible
import com.mobile.ecosnap.core.util.FormatUtil
import com.mobile.ecosnap.core.util.PlantArtHelper
import com.mobile.ecosnap.core.util.QrCodeGenerator
import com.mobile.ecosnap.databinding.FragmentShopScanBinding
import android.widget.LinearLayout

/**
 * Tab "Quét mã" – luồng 2 bước chống khiếu nại:
 * 1. Quét/nhập mã QR `ECO-XXXX-XXXX` của khách -> kiểm tra hợp lệ.
 * 2. Quét/nhập Barcode dán trên chậu cây thực tế -> xác nhận giao -> phiếu + Hợp đồng PDF 2 bản.
 */
class PartnerScanFragment : Fragment() {
    private var _b: FragmentShopScanBinding? = null
    private val b get() = _b!!
    private val container by lazy { requireContext().appContainer }

    private var checked: QrCheckResponse? = null

    private val qrScanner = PartnerFlow.registerScanner(this) { raw ->
        val parsed = QrCodeGenerator.parsePayload(raw).orEmpty()
        _b?.etCode?.setText(parsed)
        checkCode(parsed)
    }
    private val potScanner = PartnerFlow.registerScanner(this) { barcode ->
        _b?.etPotBarcode?.setText(barcode.uppercase())
        confirmHandover()
    }

    override fun onCreateView(inflater: LayoutInflater, parent: ViewGroup?, s: Bundle?): View {
        _b = FragmentShopScanBinding.inflate(inflater, parent, false)
        return b.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        b.btnLogout.setOnClickListener { confirmLogout() }
        b.cardScan.setDebouncedClickListener { qrScanner.launch(PartnerFlow.qrOptions()) }
        // Căn nút Kiểm tra & nút Quét cây khít đúng khung viền của ô nhập (tính cả khoảng chừa nhãn nổi của inputFrame)
        alignButtonToInputBox(b.rowManualCode, b.etCode, b.btnCheck)
        alignButtonToInputBox(b.rowPotBarcode, b.etPotBarcode, b.btnScanPotBarcode)
        b.btnCheck.setDebouncedClickListener { checkCode(b.etCode.text?.toString().orEmpty()) }
        b.etCode.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_GO) {
                checkCode(b.etCode.text?.toString().orEmpty()); true
            } else false
        }
        b.btnScanPotBarcode.setDebouncedClickListener { potScanner.launch(PartnerFlow.potBarcodeOptions()) }
        b.btnPickAvailablePot.setDebouncedClickListener { pickAvailablePot() }
        b.btnConfirmHandover.setDebouncedClickListener { confirmHandover() }
        renderHeaderFromSession()
        setStep2Enabled(false)
    }

    /** Bước 2 luôn hiển thị; chỉ cho thao tác sau khi QR của khách hợp lệ. */
    private fun setStep2Enabled(enabled: Boolean) {
        _b?.let {
            it.tilPotBarcode.isEnabled = enabled
            it.etPotBarcode.isEnabled = enabled
            it.btnScanPotBarcode.isEnabled = enabled
            it.btnPickAvailablePot.isEnabled = enabled
            it.btnConfirmHandover.isEnabled = enabled
            it.cardBarcodeStep.alpha = if (enabled) 1f else 0.6f
        }
    }

    override fun onResume() {
        super.onResume()
        // Quay lại từ màn kết quả -> reset để quét khách tiếp theo.
        resetFlow()
        loadSummary()
    }

    override fun onHiddenChanged(hidden: Boolean) {
        if (!hidden) loadSummary()
    }

    private fun renderHeaderFromSession() {
        val u = container.sessionManager.currentUser.value ?: return
        b.tvShopName.text = u.partnerName ?: "Trạm đối tác"
        b.tvShopAddress.text = "${u.roleLabelVi} · ${u.displayName}"
    }

    private fun loadSummary() {
        launchApi({ container.ecoRepository.getPartnerSummary() }, onError = { }) { s ->
            val role = if (s.staffRole == "manager") "Quản lý" else "Nhân viên"
            b.tvShopName.text = s.name
            b.tvShopAddress.text = "$role · ${s.address}"
            b.tvToday.text = FormatUtil.points(s.redeemedToday)
            b.tvTotal.text = FormatUtil.points(s.totalRedeemed)
            b.tvLow.text = FormatUtil.points(s.lowStock)
        }
    }

    private fun resetFlow() {
        checked = null
        _b?.let {
            it.layoutPlantInfo.visible(false)
            it.tvCheckedSummary.text = "Bước 2: Đối chiếu Barcode chậu cây"
            it.tvCheckedMeta.text = "Hãy quét mã QR của khách ở bước 1 trước. Sau đó quét Barcode dán trên đúng chậu cây sẽ giao."
            it.etCode.setText("")
            it.etPotBarcode.setText("")
            it.tilCode.error = null
            it.tilPotBarcode.error = null
        }
        setStep2Enabled(false)
    }

    // ---------------- BƯỚC 1: kiểm tra QR ----------------

    private fun checkCode(raw: String) {
        val code = QrCodeGenerator.parsePayload(raw).orEmpty()
        if (code.length < 6) {
            b.tilCode.error = "Nhập mã dạng ECO-XXXX-XXXX"
            return
        }
        b.tilCode.error = null
        requireActivity().hideKeyboard()
        b.btnCheck.isEnabled = false
        launchApi(
            call = { container.ecoRepository.checkPartnerQr(code) },
            onError = { err ->
                b.btnCheck.isEnabled = true
                PartnerFlow.openFailure(requireContext(), code, err.code, err.message)
            },
        ) { res ->
            b.btnCheck.isEnabled = true
            if (!res.isValid) {
                PartnerFlow.openFailure(
                    requireContext(), code, res.status.uppercase(),
                    res.reason ?: "Mã không còn hiệu lực để giao cây.",
                )
                return@launchApi
            }
            checked = res
            setStep2Enabled(true)
            b.tvCheckedSummary.text = "✓ Khách hợp lệ: ${res.customerName}"
            b.tvCheckedMeta.text = "Mã ${res.qrToken} · ${res.pointsSpent} điểm · HSD ${FormatUtil.date(res.expiresAt)}\n" +
                "Quét hoặc nhập Barcode dán trên chậu \"${res.plant.name}\" để xác nhận đúng cây."
            showPlantInfo(res)
            b.etPotBarcode.requestFocus()
        }
    }

    // ---------------- Thông tin cây cần giao ----------------

    private fun showPlantInfo(res: QrCheckResponse) {
        b.layoutPlantInfo.visible(true)
        PlantArtHelper.load(b.ivCheckedPlant, res.plant.imageUrl, res.plant.code)
        b.tvPlantHead.text = "Cây cần giao: ${res.plant.name}"
        b.tvPlantDetail.text = "Đang tải thông tin cây…"
        launchApi({ container.ecoRepository.getPartnerPlantsSummary() }, onError = { _b?.tvPlantDetail?.text = "" }) { list ->
            val p = list.firstOrNull { it.id == res.plant.id } ?: return@launchApi
            _b?.let {
                it.tvPlantHead.text = "Cây cần giao: ${p.name}\n${p.pointsCost} điểm · còn ${p.available} chậu sẵn có"
                it.tvPlantDetail.text = "Đặc điểm: ${p.characteristics}\nLợi ích: ${p.benefits}\nChăm sóc: ${p.care}"
            }
        }
    }

    // ---------------- BƯỚC 2: đối chiếu Barcode chậu cây ----------------

    private fun pickAvailablePot() {
        val c = checked ?: return
        launchApi({ container.ecoRepository.listPartnerInventory("available", c.plant.id) }) { items ->
            if (items.isEmpty()) {
                b.root.showEcoSnackbar("Trạm đã hết chậu \"${c.plant.name}\" sẵn có trong kho.", isError = true)
                return@launchApi
            }
            val labels = items.map { it.barcode }.toTypedArray()
            MaterialAlertDialogBuilder(requireContext())
                .setTitle("Chậu \"${c.plant.name}\" sẵn có (${items.size})")
                .setItems(labels) { _, i -> b.etPotBarcode.setText(labels[i]) }
                .setNegativeButton("Đóng", null)
                .show()
        }
    }

    private fun confirmHandover() {
        val c = checked ?: run {
            b.root.showEcoSnackbar("Hãy kiểm tra mã QR của khách trước.", isError = true)
            return
        }
        val barcode = b.etPotBarcode.text?.toString()?.trim()?.uppercase().orEmpty()
        if (barcode.isEmpty()) {
            b.tilPotBarcode.error = "Quét hoặc nhập Barcode chậu cây"
            return
        }
        b.tilPotBarcode.error = null
        requireActivity().hideKeyboard()
        b.btnConfirmHandover.isEnabled = false
        b.btnConfirmHandover.text = "Đang xác nhận…"
        launchApi(
            call = { container.ecoRepository.verifyPartnerRedemption(c.qrToken, barcode) },
            onError = { err ->
                restoreConfirmButton()
                if (err.code.contains("BARCODE") || err.code.contains("ITEM") || err.code.contains("PLANT")) {
                    // Sai barcode: giữ nguyên bước 2 để nhân viên quét lại đúng chậu.
                    b.tilPotBarcode.error = err.message
                } else {
                    PartnerFlow.openFailure(requireContext(), c.qrToken, err.code, err.message)
                }
            },
        ) { verified ->
            launchApi(
                call = { container.ecoRepository.getRedemptionByCode(c.qrToken) },
                onError = {
                    restoreConfirmButton()
                    PartnerFlow.openSuccess(
                        requireContext(),
                        PartnerFlow.contractFromReceipt(c.qrToken, verified.receipt, c.plant.id),
                    )
                },
            ) { contract ->
                restoreConfirmButton()
                PartnerFlow.openSuccess(requireContext(), contract)
            }
        }
    }

    private fun alignButtonToInputBox(row: LinearLayout, editText: View, button: View) {
        row.viewTreeObserver.addOnPreDrawListener {
            if (_b == null || !row.isAttachedToWindow) return@addOnPreDrawListener true
            val boxHeight = editText.height
            if (boxHeight > 0) {
                var topInRow = 0
                var cur: View? = editText
                while (cur != null && cur !== row) {
                    topInRow += cur.top
                    cur = cur.parent as? View
                }
                val lp = button.layoutParams as LinearLayout.LayoutParams
                if (lp.height != boxHeight || lp.topMargin != topInRow) {
                    lp.height = boxHeight
                    lp.topMargin = topInRow
                    button.layoutParams = lp
                    return@addOnPreDrawListener false
                }
            }
            true
        }
    }

    private fun restoreConfirmButton() {
        _b?.btnConfirmHandover?.isEnabled = true
        _b?.btnConfirmHandover?.text = "Xác nhận giao cây & Xuất hợp đồng"
    }

    override fun onDestroyView() {
        super.onDestroyView()
        _b = null
    }
}
