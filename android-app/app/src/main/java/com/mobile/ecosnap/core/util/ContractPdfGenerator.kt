package com.mobile.ecosnap.core.util

import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import androidx.core.content.FileProvider
import com.mobile.ecosnap.core.data.RedemptionContractDto
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream

/**
 * Hợp đồng đổi cây xanh chuẩn 2 trang A4 (`BẢN LƯU KHÁCH HÀNG` + `BẢN LƯU TIỆM`),
 * ghi rõ cả Mã QR đổi cây lẫn Barcode chậu cây thực tế để chống khiếu nại.
 */
object ContractPdfGenerator {
    private const val PAGE_W = 595 // A4 @ 72dpi
    private const val PAGE_H = 842
    private val green = Color.parseColor("#55663A")
    private val muted = Color.parseColor("#566044")

    fun create(context: Context, r: RedemptionContractDto): File {
        val doc = PdfDocument()
        listOf("BẢN LƯU KHÁCH HÀNG", "BẢN LƯU TIỆM").forEachIndexed { idx, copyLabel ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, idx + 1).create())
            drawContractPage(page.canvas, r, copyLabel, idx + 1)
            doc.finishPage(page)
        }
        val dir = File(context.cacheDir, "contracts").apply { mkdirs() }
        val safeCode = r.code.replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "HopDong_$safeCode.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun paint(size: Float, color: Int = Color.BLACK, bold: Boolean = false) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            this.color = color
            typeface = Typeface.create(Typeface.SANS_SERIF, if (bold) Typeface.BOLD else Typeface.NORMAL)
        }

    private fun drawContractPage(c: Canvas, r: RedemptionContractDto, copyLabel: String, pageNo: Int) {
        val m = 48f
        c.drawRect(0f, 0f, PAGE_W.toFloat(), 8f, Paint().apply { color = green })
        c.drawText("EcoSnap × ${r.shopName ?: "Vườn Xanh Sài Gòn"}", m, 52f, paint(12f, muted))

        val tagPaint = paint(11f, Color.WHITE, true)
        val tagW = tagPaint.measureText(copyLabel) + 24f
        c.drawRoundRect(
            RectF(PAGE_W - m - tagW, 36f, PAGE_W - m, 60f),
            12f,
            12f,
            Paint(Paint.ANTI_ALIAS_FLAG).apply { color = green },
        )
        c.drawText(copyLabel, PAGE_W - m - tagW + 12f, 52f, tagPaint)

        val nation = "CỘNG HOÀ XÃ HỘI CHỦ NGHĨA VIỆT NAM"
        c.drawText(nation, PAGE_W / 2f - paint(12f, bold = true).measureText(nation) / 2f, 94f, paint(12f, bold = true))
        val motto = "Độc lập – Tự do – Hạnh phúc"
        c.drawText(motto, PAGE_W / 2f - paint(12f).measureText(motto) / 2f, 112f, paint(12f))

        val title = "HỢP ĐỒNG ĐỔI CÂY XANH"
        val titlePaint = paint(22f, green, true)
        c.drawText(title, PAGE_W / 2f - titlePaint.measureText(title) / 2f, 154f, titlePaint)
        val sub = "Số phiếu: ${r.receiptNo ?: r.code} · Mã QR: ${r.code}"
        c.drawText(sub, PAGE_W / 2f - paint(11.5f, muted).measureText(sub) / 2f, 174f, paint(11.5f, muted))

        var y = 212f
        fun section(t: String) {
            c.drawText(t, m, y, paint(13f, green, true))
            y += 20f
        }
        fun row(label: String, value: String) {
            c.drawText(label, m, y, paint(11.5f, muted))
            val vp = paint(12f, Color.BLACK, true)
            val maxW = PAGE_W - m - 205f
            var line = ""
            var yy = y
            for (word in value.split(" ")) {
                val test = if (line.isEmpty()) word else "$line $word"
                if (vp.measureText(test) > maxW && line.isNotEmpty()) {
                    c.drawText(line, 205f, yy, vp)
                    line = word
                    yy += 16f
                } else {
                    line = test
                }
            }
            c.drawText(line, 205f, yy, vp)
            y = yy + 20f
        }

        section("BÊN A – CỬA HÀNG ĐỐI TÁC")
        row("Tên trạm đối tác:", r.shopName ?: "Vườn Xanh Sài Gòn")
        row("Địa chỉ:", r.shopAddress ?: "TP. Hồ Chí Minh")
        if (!r.issuedByName.isNullOrBlank()) {
            row("Nhân sự đối chiếu:", r.issuedByName)
        }
        y += 4f

        section("BÊN B – KHÁCH HÀNG NHẬN CÂY")
        row("Họ và tên:", r.customerName)
        row("Email tài khoản:", r.customerEmail)
        y += 4f

        section("NỘI DUNG BÀN GIAO & ĐỐI CHIẾU BARCODE")
        row("Mã QR check-in:", r.code)
        row("Cây xanh bàn giao:", r.plantName)
        row("Barcode chậu cây:", r.plantBarcode ?: "Đã đối chiếu tại quầy")
        row("Điểm Xanh quy đổi:", "${r.pointsSpent} điểm")
        row("Thời gian tạo mã:", FormatUtil.dateTime(r.createdAt))
        row("Thời gian giao cây:", FormatUtil.dateTime(r.redeemedAt ?: r.createdAt))
        y += 6f

        section("ĐIỀU KHOẢN XÁC NHẬN")
        val terms = listOf(
            "1. Bên B dùng Điểm Xanh tích luỹ trên EcoSnap để đổi lấy 01 chậu cây nêu trên.",
            "2. Bên A đã đối chiếu khớp mã QR của Bên B và mã Barcode dán trên chậu cây thực tế.",
            "3. Bên B đã kiểm tra tình trạng cây khỏe mạnh, đúng chủng loại và đồng ý nhận bàn giao.",
            "4. Hợp đồng lập thành 02 bản có giá trị pháp lý như nhau, mỗi bên giữ 01 bản.",
        )
        terms.forEach {
            c.drawText(it, m, y, paint(11f))
            y += 17f
        }

        y = maxOf(y + 28f, 650f)
        val colA = m + 36f
        val colB = PAGE_W - m - 180f
        c.drawText("ĐẠI DIỆN TIỆM (BÊN A)", colA, y, paint(12f, bold = true))
        c.drawText("KHÁCH HÀNG (BÊN B)", colB, y, paint(12f, bold = true))
        c.drawText("(Ký, ghi rõ họ tên)", colA + 12f, y + 16f, paint(10.5f, muted))
        c.drawText("(Ký, ghi rõ họ tên)", colB + 10f, y + 16f, paint(10.5f, muted))

        val linePaint = Paint().apply { color = muted; strokeWidth = 0.8f }
        c.drawLine(colA, y + 86f, colA + 160f, y + 86f, linePaint)
        c.drawLine(colB, y + 86f, colB + 160f, y + 86f, linePaint)
        r.issuedByName?.let { c.drawText(it, colA, y + 102f, paint(11f)) }
        c.drawText(r.customerName, colB, y + 102f, paint(11f))

        c.drawText(
            "Trang $pageNo/2 · $copyLabel · Tạo bởi ứng dụng EcoSnap",
            m,
            PAGE_H - 28f,
            paint(9.5f, muted),
        )
    }

    fun share(context: Context, file: File, chooserTitle: String = "Lưu / chia sẻ hợp đồng PDF") {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val send = Intent(Intent.ACTION_SEND)
            .setType("application/pdf")
            .putExtra(Intent.EXTRA_STREAM, uri)
            .putExtra(Intent.EXTRA_SUBJECT, file.nameWithoutExtension)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        context.startActivity(Intent.createChooser(send, chooserTitle))
    }

    fun open(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        val view = Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/pdf")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        runCatching { context.startActivity(view) }.onFailure { share(context, file) }
    }

    fun print(context: Context, file: File, pageCount: Int = 2) {
        val pm = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
        pm.print(
            file.nameWithoutExtension,
            object : PrintDocumentAdapter() {
                override fun onLayout(
                    oldAttributes: PrintAttributes?,
                    newAttributes: PrintAttributes?,
                    cancellationSignal: CancellationSignal?,
                    callback: LayoutResultCallback,
                    extras: Bundle?,
                ) {
                    if (cancellationSignal?.isCanceled == true) {
                        callback.onLayoutCancelled()
                        return
                    }
                    val info = PrintDocumentInfo.Builder(file.name)
                        .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
                        .setPageCount(pageCount)
                        .build()
                    callback.onLayoutFinished(info, true)
                }

                override fun onWrite(
                    pages: Array<out PageRange>?,
                    destination: ParcelFileDescriptor,
                    cancellationSignal: CancellationSignal?,
                    callback: WriteResultCallback,
                ) {
                    runCatching {
                        FileInputStream(file).use { input ->
                            FileOutputStream(destination.fileDescriptor).use { out -> input.copyTo(out) }
                        }
                    }.onSuccess {
                        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
                    }.onFailure {
                        callback.onWriteFailed(it.message)
                    }
                }
            },
            PrintAttributes.Builder().setMediaSize(PrintAttributes.MediaSize.ISO_A4).build(),
        )
    }
}
