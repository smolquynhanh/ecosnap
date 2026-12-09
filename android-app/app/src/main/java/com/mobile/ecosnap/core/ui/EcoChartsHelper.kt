package com.mobile.ecosnap.core.ui

import android.graphics.Color
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.charts.PieChart
import com.github.mikephil.charting.components.Legend
import com.github.mikephil.charting.components.XAxis
import com.github.mikephil.charting.data.BarData
import com.github.mikephil.charting.data.BarDataSet
import com.github.mikephil.charting.data.BarEntry
import com.github.mikephil.charting.data.PieData
import com.github.mikephil.charting.data.PieDataSet
import com.github.mikephil.charting.data.PieEntry
import com.github.mikephil.charting.formatter.IndexAxisValueFormatter
import com.github.mikephil.charting.formatter.PercentFormatter
import com.github.mikephil.charting.formatter.ValueFormatter
import com.mobile.ecosnap.core.data.ClassChartStatDto

/**
 * Cấu hình biểu đồ Cột (`BarChart`) và Tròn (`PieChart`) đồng bộ phong cách EcoSnap cho cả User History và Admin Dashboard.
 */
object EcoChartsHelper {
    private val muted = Color.parseColor("#5F6B66")
    private val grid = Color.parseColor("#E3E8E5")
    private val green = Color.parseColor("#2E7D32")

    fun bindBar(chart: BarChart, labels: List<String>, values: List<Float>, seriesLabel: String) {
        val entries = values.mapIndexed { idx, v -> BarEntry(idx.toFloat(), v) }
        val dataSet = BarDataSet(entries, seriesLabel).apply {
            color = green
            valueTextColor = muted
            valueTextSize = 10f
            setDrawValues(values.size <= 10)
            valueFormatter = object : ValueFormatter() {
                override fun getFormattedValue(value: Float): String =
                    if (value == 0f) "" else value.toInt().toString()
            }
            highLightAlpha = 40
        }
        chart.data = BarData(dataSet).apply { barWidth = 0.6f }
        chart.description.isEnabled = false
        chart.legend.isEnabled = false
        chart.setScaleEnabled(false)
        chart.setNoDataText("Chưa có dữ liệu")
        chart.axisRight.isEnabled = false
        chart.axisLeft.apply {
            axisMinimum = 0f
            textColor = muted
            gridColor = grid
            setDrawAxisLine(false)
            granularity = 1f
        }
        chart.xAxis.apply {
            position = XAxis.XAxisPosition.BOTTOM
            setDrawGridLines(false)
            textColor = muted
            granularity = 1f
            valueFormatter = IndexAxisValueFormatter(labels)
            labelCount = minOf(labels.size, 7)
        }
        chart.setExtraOffsets(0f, 8f, 0f, 4f)
        chart.animateY(450)
        chart.invalidate()
    }

    fun bindPie(chart: PieChart, stats: List<ClassChartStatDto>, centerText: String) {
        val nonZero = stats.filter { it.scans > 0 }
        if (nonZero.isEmpty()) {
            chart.clear()
            chart.setNoDataText("Chưa có lượt quét nào")
            chart.invalidate()
            return
        }
        val dataSet = PieDataSet(nonZero.map { PieEntry(it.scans.toFloat(), it.className) }, "").apply {
            colors = nonZero.map { runCatching { Color.parseColor(it.color) }.getOrDefault(green) }
            sliceSpace = 2f
            valueTextColor = Color.WHITE
            valueTextSize = 12f
            valueFormatter = PercentFormatter(chart)
        }
        chart.data = PieData(dataSet)
        chart.setUsePercentValues(true)
        chart.description.isEnabled = false
        chart.setDrawEntryLabels(false)
        chart.holeRadius = 58f
        chart.transparentCircleRadius = 62f
        chart.centerText = centerText
        chart.setCenterTextSize(15f)
        chart.setCenterTextColor(Color.parseColor("#1C2420"))
        chart.legend.apply {
            isWordWrapEnabled = true
            textSize = 12.5f
            textColor = muted
            verticalAlignment = Legend.LegendVerticalAlignment.BOTTOM
            horizontalAlignment = Legend.LegendHorizontalAlignment.CENTER
            form = Legend.LegendForm.CIRCLE
        }
        chart.animateY(500)
        chart.invalidate()
    }
}
