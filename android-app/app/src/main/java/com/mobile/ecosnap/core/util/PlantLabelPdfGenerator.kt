package com.mobile.ecosnap.core.util

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.google.zxing.oned.Code128Writer
import java.io.File
import java.io.FileOutputStream

/**
 * Tờ nhãn barcode dán chậu cây: lưới 3 × 8 nhãn trên khổ A4, mỗi nhãn gồm tên cây,
 * mã vạch Code 128 (vẽ vector để in sắc nét) và mã dạng chữ để gõ tay khi máy quét hỏng.
 */
object PlantLabelPdfGenerator {
    private const val PAGE_W = 595 // A4 @ 72dpi
    private const val PAGE_H = 842
    private const val MARGIN = 24f
    private const val COLS = 3
    private const val ROWS = 8
    const val LABELS_PER_PAGE = COLS * ROWS

    private const val BAR_HEIGHT = 40f
    private const val MAX_MODULE_W = 1.2f

    fun pageCount(labelCount: Int): Int = maxOf(1, (labelCount + LABELS_PER_PAGE - 1) / LABELS_PER_PAGE)

    fun create(context: Context, plantName: String, partnerName: String?, barcodes: List<String>): File {
        require(barcodes.isNotEmpty()) { "Cần ít nhất 1 barcode để in nhãn" }
        val doc = PdfDocument()
        barcodes.chunked(LABELS_PER_PAGE).forEachIndexed { pageIdx, chunk ->
            val page = doc.startPage(PdfDocument.PageInfo.Builder(PAGE_W, PAGE_H, pageIdx + 1).create())
            chunk.forEachIndexed { i, code ->
                drawLabel(page.canvas, i % COLS, i / COLS, plantName, partnerName, code)
            }
            doc.finishPage(page)
        }
        val dir = File(context.cacheDir, "labels").apply { mkdirs() }
        val safeName = barcodes.first().replace(Regex("[^A-Za-z0-9_-]"), "_")
        val file = File(dir, "NhanChau_${safeName}_x${barcodes.size}.pdf")
        FileOutputStream(file).use { doc.writeTo(it) }
        doc.close()
        return file
    }

    private fun drawLabel(c: Canvas, col: Int, row: Int, plantName: String, partnerName: String?, code: String) {
        val cellW = (PAGE_W - 2 * MARGIN) / COLS
        val cellH = (PAGE_H - 2 * MARGIN) / ROWS
        val left = MARGIN + col * cellW
        val top = MARGIN + row * cellH
        val pad = 10f

        // Viền cắt nét đứt
        c.drawRect(
            left, top, left + cellW, top + cellH,
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                color = Color.LTGRAY
                strokeWidth = 0.6f
                pathEffect = DashPathEffect(floatArrayOf(3f, 3f), 0f)
            },
        )

        val titlePaint = textPaint(9f, bold = true)
        val title = listOfNotNull(plantName, partnerName).joinToString(" · ")
        c.drawText(ellipsize(title, titlePaint, cellW - 2 * pad), left + pad, top + pad + 8f, titlePaint)

        // Code 128 – mỗi module là 1 vạch; gom các module đen liền nhau thành 1 hình chữ nhật
        val modules = Code128Writer().encode(code)
        val moduleW = minOf((cellW - 2 * pad) / modules.size, MAX_MODULE_W)
        val barsW = moduleW * modules.size
        val barsLeft = left + (cellW - barsW) / 2f
        val barsTop = top + pad + 16f
        val black = Paint().apply { color = Color.BLACK }
        var i = 0
        while (i < modules.size) {
            if (!modules[i]) { i++; continue }
            val start = i
            while (i < modules.size && modules[i]) i++
            c.drawRect(barsLeft + start * moduleW, barsTop, barsLeft + i * moduleW, barsTop + BAR_HEIGHT, black)
        }

        val codePaint = textPaint(10f, bold = true, mono = true)
        c.drawText(code, left + (cellW - codePaint.measureText(code)) / 2f, barsTop + BAR_HEIGHT + 13f, codePaint)
    }

    private fun textPaint(size: Float, bold: Boolean = false, mono: Boolean = false) =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = Color.BLACK
            typeface = Typeface.create(
                if (mono) Typeface.MONOSPACE else Typeface.SANS_SERIF,
                if (bold) Typeface.BOLD else Typeface.NORMAL,
            )
        }

    private fun ellipsize(text: String, paint: Paint, maxW: Float): String {
        if (paint.measureText(text) <= maxW) return text
        var end = text.length
        while (end > 0 && paint.measureText(text.substring(0, end) + "…") > maxW) end--
        return text.substring(0, end) + "…"
    }
}
