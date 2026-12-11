package com.mobile.ecosnap.ui.partner

import android.content.Context
import android.content.Intent
import androidx.activity.result.ActivityResultCaller
import androidx.activity.result.ActivityResultLauncher
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.mobile.ecosnap.appContainer
import com.mobile.ecosnap.core.data.ReceiptDto
import com.mobile.ecosnap.core.data.RedemptionContractDto

/**
 * Tiện ích dùng chung cho luồng Đối tác: mở camera quét QR/Barcode và điều hướng tới [RedeemResultActivity].
 */
object PartnerFlow {

    /** Đăng ký trình quét mã (QR khách hoặc Barcode chậu cây) – gọi trong onCreate/onViewCreated. */
    fun registerScanner(caller: ActivityResultCaller, onCode: (String) -> Unit): ActivityResultLauncher<ScanOptions> =
        caller.registerForActivityResult(ScanContract()) { result ->
            result.contents?.trim()?.takeIf { it.isNotEmpty() }?.let(onCode)
        }

    fun qrOptions(): ScanOptions = ScanOptions()
        .setDesiredBarcodeFormats(ScanOptions.QR_CODE)
        .setPrompt("Đưa mã QR đổi cây của khách vào khung")
        .setCaptureActivity(ScannerActivity::class.java)
        .setBeepEnabled(true)
        .setOrientationLocked(false)

    fun potBarcodeOptions(): ScanOptions = ScanOptions()
        .setDesiredBarcodeFormats(ScanOptions.ALL_CODE_TYPES)
        .setPrompt("Quét Barcode dán trên chậu cây")
        .setCaptureActivity(ScannerActivity::class.java)
        .setBeepEnabled(true)
        .setOrientationLocked(false)

    fun openSuccess(context: Context, contract: RedemptionContractDto) {
        val json = context.appContainer.gson.toJson(contract)
        context.startActivity(
            Intent(context, RedeemResultActivity::class.java)
                .putExtra(RedeemResultActivity.EXTRA_REDEMPTION, json)
        )
    }

    fun openFailure(context: Context, code: String, errorCode: String?, message: String) {
        context.startActivity(
            Intent(context, RedeemResultActivity::class.java)
                .putExtra(RedeemResultActivity.EXTRA_CODE, code)
                .putExtra(RedeemResultActivity.EXTRA_ERROR_CODE, errorCode)
                .putExtra(RedeemResultActivity.EXTRA_ERROR, message)
        )
    }

    /** Dựng hợp đồng tối thiểu từ phiếu giao cây khi không tải được bản đầy đủ. */
    fun contractFromReceipt(qrCode: String, r: ReceiptDto, plantId: Long = 0L): RedemptionContractDto =
        RedemptionContractDto(
            id = r.redemptionId,
            code = qrCode,
            userId = 0L,
            customerName = r.customerName,
            customerEmail = "—",
            plantId = plantId,
            plantName = r.plantName,
            plantImageUrl = null,
            partnerId = null,
            shopName = r.partnerName,
            shopAddress = r.partnerAddress,
            pointsSpent = r.pointsSpent,
            status = "redeemed",
            createdAt = r.issuedAt,
            expiresAt = r.issuedAt,
            redeemedAt = r.issuedAt,
            receiptNo = r.receiptNo,
            plantBarcode = r.plantBarcode,
            issuedByName = r.issuedByName,
        )
}
