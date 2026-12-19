package com.mobile.ecosnap.ui.partner

import android.view.View
import com.journeyapps.barcodescanner.CaptureActivity
import com.journeyapps.barcodescanner.DecoratedBarcodeView
import com.mobile.ecosnap.R

class ScannerActivity : CaptureActivity() {
    override fun initializeContent(): DecoratedBarcodeView {
        setContentView(R.layout.activity_scanner)
        findViewById<View>(R.id.btnScannerBack).setOnClickListener { finish() }
        return findViewById(com.google.zxing.client.android.R.id.zxing_barcode_scanner)
    }
}
