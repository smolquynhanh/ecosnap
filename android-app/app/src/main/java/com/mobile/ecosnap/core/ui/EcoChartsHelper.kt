package com.mobile.ecosnap.core.ui

import android.graphics.Color
import com.github.mikephil.charting.charts.BarChart
import com.github.mikephil.charting.charts.HorizontalBarChart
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
import com.mobile.ecosnap.R
import com.mobile.ecosnap.core.data.ClassChartStatDto
import com.mobile.ecosnap.core.theme.themeColor

object EcoChartsHelper {

    fun bindBar(chart: BarChart, labels: List<String>, values: List<Float>, seriesLabel: String) {
        val ctx = chart.context
        val primary = ctx.themeColor(R.attr.ecoPrimary)
        val muted = ctx.themeColor(R.attr.ecoTextMuted)
        val grid = ctx.themeColor(R.attr.ecoDivider)

        val entries = values.mapIndexed { idx, v -> BarEntry(idx.toFloat(), v) }
        val dataSet = BarDataSet(entries, seriesLabel).apply {
            color = primary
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
        val ctx = chart.context
        val primary = ctx.themeColor(R.attr.ecoPrimary)
        val text = ctx.themeColor(R.attr.ecoText)
        val muted = ctx.themeColor(R.attr.ecoTextMuted)

        val nonZero = stats.filter { it.scans > 0 }
        if (nonZero.isEmpty()) {
            chart.clear()
            chart.setNoDataText("Chưa có lượt quét nào")
            chart.invalidate()
            return
        }
        val dataSet = PieDataSet(nonZero.map { PieEntry(it.scans.toFloat(), it.className) }, "").apply {
            colors = nonZero.map { runCatching { Color.parseColor(it.color) }.getOrDefault(primary) }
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
        chart.setCenterTextColor(text)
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

    /** [colors] null thì dùng màu chủ đạo. [percent] = true thì trục 0–100 và gắn đuôi %. */
    fun bindHorizontalBars(
        chart: HorizontalBarChart,
        labels: List<String>,
        values: List<Float>,
        colors: List<Int>? = null,
        percent: Boolean = false,
        emptyText: String = "Chưa có dữ liệu",
    ) {
        val ctx = chart.context
        val primary = ctx.themeColor(R.attr.ecoPrimary)
        val text = ctx.themeColor(R.attr.ecoText)
        val muted = ctx.themeColor(R.attr.ecoTextMuted)
        val grid = ctx.themeColor(R.attr.ecoDivider)

        if (values.isEmpty()) {
            chart.clear()
            chart.setNoDataText(emptyText)
            chart.invalidate()
            return
        }
        // HorizontalBarChart vẽ mục đầu ở dưới cùng nên đảo thứ tự để mục đầu nằm trên cùng
        val ls = labels.reversed()
        val vs = values.reversed()
        val cs = colors?.reversed()
        val entries = vs.mapIndexed { i, v -> BarEntry(i.toFloat(), v) }
        val dataSet = BarDataSet(entries, "").apply {
            this.colors = cs ?: listOf(primary)
            valueTextColor = text
            valueTextSize = 11f
            valueFormatter = object : ValueFormatter() {
                override fun getFormattedValue(value: Float): String =
                    if (percent) "${value.toInt()}%" else value.toInt().toString()
            }
            highLightAlpha = 0
        }
        chart.data = BarData(dataSet).apply { barWidth = 0.6f }
        chart.description.isEnabled = false
        chart.legend.isEnabled = false
        chart.setScaleEnabled(false)
        chart.setTouchEnabled(false)
        chart.setNoDataText(emptyText)
        chart.axisRight.isEnabled = false
        chart.axisLeft.apply {
            axisMinimum = 0f
            if (percent) axisMaximum = 100f
            textColor = muted
            gridColor = grid
            setDrawAxisLine(false)
            setDrawLabels(false)
        }
        chart.xAxis.apply {
            position = XAxis.XAxisPosition.BOTTOM
            setDrawGridLines(false)
            setDrawAxisLine(false)
            textColor = muted
            textSize = 11f
            granularity = 1f
            valueFormatter = IndexAxisValueFormatter(ls)
            labelCount = ls.size
        }
        chart.setExtraOffsets(4f, 4f, 24f, 4f)
        chart.animateY(450)
        chart.invalidate()
    }
}
