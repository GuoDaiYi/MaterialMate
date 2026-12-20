package com.materialmate.app.ui.stats

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.ui.components.chartSelection
import com.materialmate.app.ui.components.niceScale
import kotlin.math.ceil
import kotlin.math.min
import kotlin.math.roundToInt

/* ══════════════════════════════════════════════════════════════════════════
 * 消耗总览的静态柱状图。
 *
 * 页面之间的切换统一由 ConsumptionOverviewCard 的 AnimatedContent 做常规横向滑动；
 * 这里仅负责把一个确定的「时间窗口 + 图表口径」绘制成一帧完整图表，不再维护旧帧 /
 * 新帧之间的柱条变形状态。同窗口的数据刷新仍由外层按 (range, metric) 匿名更新。
 * ══════════════════════════════════════════════════════════════════════════ */

/** 一帧（某个范围 + 某个口径）柱状图所需的全部纯数据。 */
internal data class TrendChartModel(
    val range: StatsRange,
    val metric: TrendMetric,
    /** 本窗口是否有任何 > 0 的桶；全 0 时只显示空态文案、不画坐标轴。 */
    val hasData: Boolean,
    val labels: List<String>,
    val values: List<Double>,
    val scaleMin: Double,
    val scaleMax: Double,
    val ticks: List<Double>,
    val tickLabels: List<String>,
    val totalLabels: List<String>,
    val average: Double?
)

/**
 * 把 [DataStats] 与口径 [metric] 转成画图用的模型（纯函数）：
 * - 用量：总用量 ≥ 1000 g 时按 kg 绘制，否则按 g；金额按「分」绘制；
 * - 刻度复用 `niceScale(0, max, 3)`，柱高按 `(value − scaleMin) / (scaleMax − scaleMin)`；
 * - 平均值 = 各桶算术平均，柱数 < 2 或为 0 时不画平均线。
 */
internal fun buildTrendChartModel(trend: DataStats, metric: TrendMetric): TrendChartModel {
    val useKg = metric == TrendMetric.USAGE && trend.totalUsageGrams >= 1000
    val values = when (metric) {
        TrendMetric.USAGE -> trend.buckets.map { bucket ->
            if (useKg) bucket.usageGrams / 1000.0 else bucket.usageGrams.toDouble()
        }
        TrendMetric.COST -> trend.buckets.map { bucket -> bucket.usageCostCents.toDouble() }
    }
    val axisText: (Double) -> String = when (metric) {
        TrendMetric.USAGE -> if (useKg) {
            { value -> kgAxis(value) }
        } else {
            { value -> "${value.roundToInt()} g" }
        }
        TrendMetric.COST -> { value -> moneyAxis(value) }
    }
    val totalText: (Double) -> String = when (metric) {
        TrendMetric.USAGE -> if (useKg) {
            { value -> barKgText(value) }
        } else {
            { value -> "${value.roundToInt()} g" }
        }
        TrendMetric.COST -> { value -> costTotalText(value) }
    }
    val maxValue = values.maxOrNull() ?: 0.0
    val hasData = maxValue > 0.0
    val scale = if (hasData) niceScale(min = 0.0, max = maxValue, targetTicks = 3) else null
    val ticks = scale?.ticks().orEmpty()
    val average = if (values.isEmpty()) 0.0 else values.average()
    return TrendChartModel(
        range = trend.range,
        metric = metric,
        hasData = hasData,
        labels = trend.buckets.map { it.label },
        values = values,
        scaleMin = scale?.min ?: 0.0,
        scaleMax = scale?.max ?: 1.0,
        ticks = ticks,
        tickLabels = ticks.map(axisText),
        totalLabels = values.map(totalText),
        average = average.takeIf { it > 0.0 && values.size >= 2 }
    )
}

/**
 * 消耗总览的柱状图：按当前 [trend] 与 [metric] 绘制一帧完整图表。
 * 窗口 / 口径切换的滑动由外层整页过渡负责，本函数不持有旧模型，也不启动额外动画。
 */
@Composable
internal fun ConsumptionTrendChart(
    trend: DataStats,
    metric: TrendMetric,
    palette: List<Color>,
    selectedIndex: Int?,
    onSelectBucket: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    val model = remember(trend, metric) { buildTrendChartModel(trend, metric) }
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val totalStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurface)
    val gridColor = scheme.outlineVariant
    val mutedColor = scheme.onSurfaceVariant
    val barColor = palette.firstOrNull() ?: scheme.primary

    val axisWidth = remember(model.tickLabels, axisStyle) {
        model.tickLabels.maxOfOrNull { measurer.measure(it, axisStyle).size.width } ?: 0
    }
    val selection = Modifier.chartSelection(
        count = model.labels.size,
        axisWidth = axisWidth,
        rightPadding = 4.dp,
        onSelect = onSelectBucket
    )

    Canvas(modifier = modifier.fillMaxWidth().height(164.dp).then(selection)) {
        drawTrendChart(
            model = model,
            measurer = measurer,
            axisStyle = axisStyle,
            totalStyle = totalStyle,
            gridColor = gridColor,
            mutedColor = mutedColor,
            barColor = barColor,
            primary = scheme.primary,
            surfaceColor = scheme.surface,
            selectedIndex = selectedIndex,
            emptyText = "暂无消耗"
        )
    }
}

/* ───────────────────────────── 绘制实现 ───────────────────────────── */

private data class TrendPlotLayout(
    val plotLeft: Float,
    val plotRight: Float,
    val plotTop: Float,
    val plotBottom: Float,
    val slot: Float,
    val barWidth: Float,
    val showTotals: Boolean,
    val totalLabelHeight: Float
)

private fun DrawScope.trendPlotLayout(
    model: TrendChartModel,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    totalStyle: TextStyle
): TrendPlotLayout {
    val axisWidth = model.tickLabels.maxOfOrNull { measurer.measure(it, axisStyle).size.width }
        ?.toFloat() ?: 0f
    val labelGap = 6.dp.toPx()
    val totalLabelHeight = measurer.measure("0", totalStyle).size.height.toFloat()
    val axisLabelHeight = measurer.measure("0", axisStyle).size.height.toFloat()
    val plotLeft = axisWidth + labelGap
    val plotRight = size.width - 4.dp.toPx()
    val plotTop = totalLabelHeight + 8.dp.toPx()
    val plotBottom = size.height - axisLabelHeight - 6.dp.toPx()
    val slot = (plotRight - plotLeft) / model.values.size.coerceAtLeast(1)
    val barWidth = min(slot * 0.56f, 26.dp.toPx()).coerceAtLeast(3.dp.toPx())
    val widestTotal = model.totalLabels.maxOfOrNull { measurer.measure(it, totalStyle).size.width }
        ?.toFloat() ?: 0f
    val showTotals = model.hasData && slot >= widestTotal + 6.dp.toPx()
    return TrendPlotLayout(
        plotLeft = plotLeft,
        plotRight = plotRight,
        plotTop = plotTop,
        plotBottom = plotBottom,
        slot = slot,
        barWidth = barWidth,
        showTotals = showTotals,
        totalLabelHeight = totalLabelHeight
    )
}

private fun DrawScope.drawTrendChart(
    model: TrendChartModel,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    totalStyle: TextStyle,
    gridColor: Color,
    mutedColor: Color,
    barColor: Color,
    primary: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    emptyText: String
) {
    val layout = trendPlotLayout(model, measurer, axisStyle, totalStyle)
    if (!model.hasData) {
        drawCenteredOverlayText(emptyText, measurer, axisStyle, 1f)
        return
    }

    drawYAxis(model, layout, measurer, axisStyle, gridColor, 1f)

    // 选中柱的浅色背景：位于柱条下面。
    if (selectedIndex != null && selectedIndex in model.values.indices) {
        drawRect(
            color = primary.copy(alpha = 0.12f),
            topLeft = Offset(layout.plotLeft + layout.slot * selectedIndex, layout.plotTop),
            size = Size(layout.slot, layout.plotBottom - layout.plotTop)
        )
    }

    val corner = CornerRadius(4.dp.toPx())
    val plotHeight = layout.plotBottom - layout.plotTop
    val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
    model.values.forEachIndexed { index, value ->
        val height = ((value - model.scaleMin) / span).toFloat().coerceAtLeast(0f) * plotHeight
        if (height <= 0.5f) return@forEachIndexed
        val centerX = layout.plotLeft + layout.slot * (index + 0.5f)
        val width = layout.barWidth
        if (width <= 0.5f) return@forEachIndexed
        drawRoundRect(
            color = barColor,
            topLeft = Offset(centerX - width / 2f, layout.plotBottom - height),
            size = Size(width, height),
            cornerRadius = corner
        )
    }

    drawTotalLabels(model, layout, measurer, totalStyle, 1f)
    drawXAxisLabels(model, layout, measurer, axisStyle, 1f)

    model.average?.let { average ->
        averageY(average, model, layout)?.let { y ->
            drawAverageAtY(y, layout, measurer, axisStyle, mutedColor, surfaceColor, 1f)
        }
    }
}

private fun DrawScope.drawYAxis(
    model: TrendChartModel,
    layout: TrendPlotLayout,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    gridColor: Color,
    alpha: Float
) {
    if (!model.hasData || alpha <= 0f) return
    val plotHeight = layout.plotBottom - layout.plotTop
    val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
    val textStyle = axisStyle.copy(color = axisStyle.color.copy(alpha = alpha))
    model.ticks.forEachIndexed { index, value ->
        val y = layout.plotBottom - ((value - model.scaleMin) / span).toFloat() * plotHeight
        drawLine(
            color = gridColor.copy(alpha = alpha),
            start = Offset(layout.plotLeft, y),
            end = Offset(layout.plotRight, y),
            strokeWidth = 1.dp.toPx()
        )
        val text = measurer.measure(model.tickLabels[index], textStyle)
        drawText(
            textLayoutResult = text,
            topLeft = Offset(
                x = layout.plotLeft - 6.dp.toPx() - text.size.width,
                y = y - text.size.height / 2f
            )
        )
    }
}

private fun DrawScope.drawXAxisLabels(
    model: TrendChartModel,
    layout: TrendPlotLayout,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    alpha: Float
) {
    if (!model.hasData || alpha <= 0f) return
    val textStyle = axisStyle.copy(color = axisStyle.color.copy(alpha = alpha))
    val every = ceil(model.labels.size / 6.0).toInt().coerceAtLeast(1)
    model.labels.forEachIndexed { index, label ->
        if (index % every != 0) return@forEachIndexed
        val text = measurer.measure(label, textStyle)
        val centerX = layout.plotLeft + layout.slot * (index + 0.5f)
        drawText(
            textLayoutResult = text,
            topLeft = Offset(
                x = centerX - text.size.width / 2f,
                y = layout.plotBottom + 4.dp.toPx()
            )
        )
    }
}

private fun DrawScope.drawTotalLabels(
    model: TrendChartModel,
    layout: TrendPlotLayout,
    measurer: TextMeasurer,
    totalStyle: TextStyle,
    alpha: Float
) {
    if (!model.hasData || !layout.showTotals || alpha <= 0f) return
    val textStyle = totalStyle.copy(color = totalStyle.color.copy(alpha = alpha))
    model.values.forEachIndexed { index, value ->
        if (value <= 0.0) return@forEachIndexed
        val text = measurer.measure(model.totalLabels[index], textStyle)
        val centerX = layout.plotLeft + layout.slot * (index + 0.5f)
        drawText(
            textLayoutResult = text,
            topLeft = Offset(
                x = centerX - text.size.width / 2f,
                y = layout.plotTop - layout.totalLabelHeight - 2.dp.toPx()
            )
        )
    }
}

/** 平均线在当前绘图区里的 y 像素（超出刻度范围时返回 null，不画）。 */
private fun DrawScope.averageY(
    average: Double,
    model: TrendChartModel,
    layout: TrendPlotLayout
): Float? {
    if (average !in model.scaleMin..model.scaleMax) return null
    val plotHeight = layout.plotBottom - layout.plotTop
    val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
    return layout.plotBottom - ((average - model.scaleMin) / span).toFloat() * plotHeight
}

/**
 * 在给定的 y（像素）画平均虚线 + 带浅底胶囊衬底的「平均」标签；
 * 衬底保证标签经过高柱条时也不会与柱体文字打架。
 */
private fun DrawScope.drawAverageAtY(
    y: Float,
    layout: TrendPlotLayout,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    mutedColor: Color,
    surfaceColor: Color,
    alpha: Float
) {
    if (alpha <= 0f) return
    drawLine(
        color = mutedColor.copy(alpha = alpha),
        start = Offset(layout.plotLeft, y),
        end = Offset(layout.plotRight, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    )
    val text = measurer.measure("平均", axisStyle.copy(color = axisStyle.color.copy(alpha = alpha)))
    val padH = 4.dp.toPx()
    val padV = 1.5.dp.toPx()
    val pillW = text.size.width + padH * 2f
    val pillH = text.size.height + padV * 2f
    val pillX = (layout.plotRight - pillW).coerceAtLeast(layout.plotLeft)
    val pillY = (y - pillH - 2.dp.toPx()).coerceAtLeast(layout.plotTop)
    drawRoundRect(
        color = surfaceColor.copy(alpha = 0.92f * alpha),
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(4.dp.toPx(), 4.dp.toPx())
    )
    drawText(
        textLayoutResult = text,
        topLeft = Offset(x = pillX + padH, y = pillY + padV)
    )
}

private fun DrawScope.drawCenteredOverlayText(
    text: String,
    measurer: TextMeasurer,
    style: TextStyle,
    alpha: Float
) {
    if (alpha <= 0f) return
    val layout = measurer.measure(text, style.copy(color = style.color.copy(alpha = alpha)))
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            x = (size.width - layout.size.width) / 2f,
            y = (size.height - layout.size.height) / 2f
        )
    )
}
