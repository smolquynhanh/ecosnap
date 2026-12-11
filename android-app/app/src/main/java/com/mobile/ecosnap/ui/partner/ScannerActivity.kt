package com.mobile.ecosnap.ui.partner

import android.view.View
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.mobile.ecosnap.R

/**
 * Màn quét QR/Barcode có nút Quay lại ở góc trên trái, để nhân viên thoát khi lỡ bấm nhầm.
 * Dùng chung layout ZXing nhưng thêm nút back; kết quả trả về y hệt [CaptureActivity].
 */
class ScannerActivity : CaptureActivity() {
    override fun initializeContent(): DecoratedBarcodeView {
        setContentView(R.layout.activity_scanner)
        findViewById<View>(R.id.btnScannerBack).setOnClickListener { finish() }
        return findViewById(com.google.zxing.client.android.R.id.zxing_barcode_scanner)
    }
}
