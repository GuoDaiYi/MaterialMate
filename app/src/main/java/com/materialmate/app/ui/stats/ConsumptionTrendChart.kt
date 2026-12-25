package com.materialmate.app.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.ui.components.chartSelection
import com.materialmate.app.ui.components.niceScale
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.appStrings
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
 * 消耗总览的柱状图：
 * - 时间窗口变化由外层 AnimatedContent 做短程视差切换；
 * - 同一窗口内切换「用量 ↔ 金额」时，原地平滑变形每根柱子的高度与平均线位置
 *   （单一 Animatable + onDrawBehind 延迟读取，零横移、零重组、零分配）。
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
    // 文本排版只在模型 / 主题变化时测量一次，动画期间每帧直接复用结果。
    val s = appStrings
    val text = remember(model, measurer, axisStyle, totalStyle, s.chartAvgLabel, s.noUsageData) {
        measureTrendChartText(model, measurer, axisStyle, totalStyle, s.chartAvgLabel, s.noUsageData)
    }

    // 归一化柱高快照（0..1），用于在同一窗口切换用量/金额时原地流畅 morph
    val targetFractions = remember(model) {
        val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
        FloatArray(model.values.size) { i ->
            ((model.values[i] - model.scaleMin) / span).toFloat().coerceIn(0f, 1f)
        }
    }
    val targetAvgFraction = remember(model) {
        val avg = model.average ?: return@remember null
        if (avg !in model.scaleMin..model.scaleMax) return@remember null
        val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
        ((avg - model.scaleMin) / span).toFloat().coerceIn(0f, 1f)
    }

    var previousFractions by remember(trend.range) { mutableStateOf(targetFractions) }
    var previousAvgFraction by remember(trend.range) { mutableStateOf(targetAvgFraction) }
    var lastAnimatedMetric by remember(trend.range) { mutableStateOf(metric) }
    val morph = remember(trend.range) { Animatable(1f) }

    LaunchedEffect(model, metric) {
        val shouldMorph = metric != lastAnimatedMetric && previousFractions.size == targetFractions.size
        if (shouldMorph) {
            morph.snapTo(0f)
            morph.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = MotionDurations.Medium + 40,
                    easing = MotionCurves.EmphasizedDecelerate
                )
            )
            previousFractions = targetFractions
            previousAvgFraction = targetAvgFraction
            lastAnimatedMetric = metric
        } else {
            previousFractions = targetFractions
            previousAvgFraction = targetAvgFraction
            lastAnimatedMetric = metric
            morph.snapTo(1f)
        }
    }

    val selection = Modifier.chartSelection(
        count = model.labels.size,
        axisWidth = text.axisWidth,
        rightPadding = 4.dp,
        onSelect = onSelectBucket
    )

    Canvas(modifier = modifier.fillMaxWidth().height(164.dp).then(selection)) {
        drawTrendChart(
            model = model,
            text = text,
            gridColor = gridColor,
            mutedColor = mutedColor,
            barColor = barColor,
            primary = scheme.primary,
            surfaceColor = scheme.surface,
            selectedIndex = selectedIndex,
            fromFractions = previousFractions,
            toFractions = targetFractions,
            fromAvgFraction = previousAvgFraction,
            toAvgFraction = targetAvgFraction,
            progress = morph.value
        )
    }
}

/* ───────────────────────────── 绘制实现 ───────────────────────────── */

private data class TrendChartTextLayouts(
    val tickLayouts: List<TextLayoutResult>,
    val totalLayouts: List<TextLayoutResult>,
    val xLabelLayouts: List<Pair<Int, TextLayoutResult>>,
    val averageLayout: TextLayoutResult?,
    val emptyLayout: TextLayoutResult?,
    val totalLabelHeight: Float,
    val axisLabelHeight: Float,
    val axisWidth: Int,
    val widestTotal: Float
)

private fun measureTrendChartText(
    model: TrendChartModel,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    totalStyle: TextStyle,
    avgLabel: String,
    emptyLabel: String
): TrendChartTextLayouts {
    val tickLayouts = model.tickLabels.map { measurer.measure(it, axisStyle) }
    val totalLayouts = model.totalLabels.map { measurer.measure(it, totalStyle) }
    val every = ceil(model.labels.size / 6.0).toInt().coerceAtLeast(1)
    val xLabelLayouts = buildList {
        model.labels.forEachIndexed { index, label ->
            if (index % every == 0) add(index to measurer.measure(label, axisStyle))
        }
    }
    val axisWidth = tickLayouts.maxOfOrNull { it.size.width } ?: 0
    val widestTotal = totalLayouts.maxOfOrNull { it.size.width.toFloat() } ?: 0f
    return TrendChartTextLayouts(
        tickLayouts = tickLayouts,
        totalLayouts = totalLayouts,
        xLabelLayouts = xLabelLayouts,
        averageLayout = if (model.average != null) measurer.measure(avgLabel, axisStyle) else null,
        emptyLayout = if (model.hasData) null else measurer.measure(emptyLabel, axisStyle),
        totalLabelHeight = measurer.measure("0", totalStyle).size.height.toFloat(),
        axisLabelHeight = measurer.measure("0", axisStyle).size.height.toFloat(),
        axisWidth = axisWidth,
        widestTotal = widestTotal
    )
}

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
    text: TrendChartTextLayouts
): TrendPlotLayout {
    val labelGap = 12.dp.toPx()
    val plotLeft = text.axisWidth.toFloat() + labelGap
    val plotRight = size.width - 4.dp.toPx()
    val plotTop = text.totalLabelHeight + 8.dp.toPx()
    val plotBottom = size.height - text.axisLabelHeight - 6.dp.toPx()
    val slot = (plotRight - plotLeft) / model.values.size.coerceAtLeast(1)
    val barWidth = min(slot * 0.56f, 26.dp.toPx()).coerceAtLeast(3.dp.toPx())
    val showTotals = model.hasData && slot >= text.widestTotal + 6.dp.toPx()
    return TrendPlotLayout(
        plotLeft = plotLeft,
        plotRight = plotRight,
        plotTop = plotTop,
        plotBottom = plotBottom,
        slot = slot,
        barWidth = barWidth,
        showTotals = showTotals,
        totalLabelHeight = text.totalLabelHeight
    )
}

private fun DrawScope.drawTrendChart(
    model: TrendChartModel,
    text: TrendChartTextLayouts,
    gridColor: Color,
    mutedColor: Color,
    barColor: Color,
    primary: Color,
    surfaceColor: Color,
    selectedIndex: Int?,
    fromFractions: FloatArray,
    toFractions: FloatArray,
    fromAvgFraction: Float?,
    toAvgFraction: Float?,
    progress: Float
) {
    val layout = trendPlotLayout(model, text)
    if (!model.hasData) {
        text.emptyLayout?.let { layoutResult ->
            drawText(
                textLayoutResult = layoutResult,
                topLeft = Offset(
                    x = (size.width - layoutResult.size.width) / 2f,
                    y = (size.height - layoutResult.size.height) / 2f
                )
            )
        }
        return
    }

    val p = progress.coerceIn(0f, 1f)
    val labelAlpha = ((p - 0.15f) / 0.85f).coerceIn(0f, 1f)
    drawYAxis(model, layout, text.tickLayouts, gridColor, labelAlpha)

    // 选中柱的浅色背景：位于柱条下面。
    if (selectedIndex != null && selectedIndex in model.values.indices) {
        drawRect(
            color = primary.copy(alpha = 0.12f),
            topLeft = Offset(layout.plotLeft + layout.slot * selectedIndex, layout.plotTop),
            size = Size(layout.slot, layout.plotBottom - layout.plotTop)
        )
    }

    val corner = CornerRadius(5.dp.toPx())
    val plotHeight = layout.plotBottom - layout.plotTop
    for (index in toFractions.indices) {
        val fromF = if (index < fromFractions.size) fromFractions[index] else toFractions[index]
        val frac = fromF + (toFractions[index] - fromF) * p
        val height = frac.coerceAtLeast(0f) * plotHeight
        if (height <= 0.5f) continue
        val centerX = layout.plotLeft + layout.slot * (index + 0.5f)
        val width = layout.barWidth
        if (width <= 0.5f) continue
        drawRoundRect(
            color = barColor,
            topLeft = Offset(centerX - width / 2f, layout.plotBottom - height),
            size = Size(width, height),
            cornerRadius = corner
        )
    }

    drawTotalLabels(model, layout, text.totalLayouts, labelAlpha)
    drawXAxisLabels(layout, text.xLabelLayouts)

    val interpAvg = when {
        fromAvgFraction != null && toAvgFraction != null -> fromAvgFraction + (toAvgFraction - fromAvgFraction) * p
        toAvgFraction != null -> toAvgFraction
        else -> null
    }
    if (interpAvg != null) {
        val y = layout.plotBottom - interpAvg * plotHeight
        text.averageLayout?.let { averageLayout ->
            drawAverageAtY(y, layout, averageLayout, mutedColor, surfaceColor)
        }
    }
}

private fun DrawScope.drawYAxis(
    model: TrendChartModel,
    layout: TrendPlotLayout,
    tickLayouts: List<TextLayoutResult>,
    gridColor: Color,
    labelAlpha: Float
) {
    val plotHeight = layout.plotBottom - layout.plotTop
    val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
    model.ticks.forEachIndexed { index, value ->
        val y = layout.plotBottom - ((value - model.scaleMin) / span).toFloat() * plotHeight
        drawLine(
            color = gridColor.copy(alpha = 0.55f),
            start = Offset(layout.plotLeft, y),
            end = Offset(layout.plotRight, y),
            strokeWidth = 0.75.dp.toPx()
        )
        if (labelAlpha > 0.02f) {
            val text = tickLayouts[index]
            drawText(
                textLayoutResult = text,
                topLeft = Offset(
                    x = layout.plotLeft - 6.dp.toPx() - text.size.width,
                    y = y - text.size.height / 2f
                ),
                alpha = labelAlpha
            )
        }
    }
}

private fun DrawScope.drawXAxisLabels(
    layout: TrendPlotLayout,
    xLabelLayouts: List<Pair<Int, TextLayoutResult>>
) {
    xLabelLayouts.forEach { (index, text) ->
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
    totalLayouts: List<TextLayoutResult>,
    labelAlpha: Float
) {
    if (!layout.showTotals || labelAlpha <= 0.02f) return
    model.values.forEachIndexed { index, value ->
        if (value <= 0.0) return@forEachIndexed
        val text = totalLayouts[index]
        val centerX = layout.plotLeft + layout.slot * (index + 0.5f)
        drawText(
            textLayoutResult = text,
            topLeft = Offset(
                x = centerX - text.size.width / 2f,
                y = layout.plotTop - layout.totalLabelHeight - 2.dp.toPx()
            ),
            alpha = labelAlpha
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
    averageLayout: TextLayoutResult,
    mutedColor: Color,
    surfaceColor: Color
) {
    drawLine(
        color = mutedColor.copy(alpha = 0.65f),
        start = Offset(layout.plotLeft, y),
        end = Offset(layout.plotRight, y),
        strokeWidth = 1.dp.toPx(),
        pathEffect = androidx.compose.ui.graphics.PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
    )
    val padH = 5.dp.toPx()
    val padV = 1.5.dp.toPx()
    val pillW = averageLayout.size.width + padH * 2f
    val pillH = averageLayout.size.height + padV * 2f
    val pillX = (layout.plotRight - pillW).coerceAtLeast(layout.plotLeft)
    val pillY = (y - pillH - 2.dp.toPx()).coerceAtLeast(layout.plotTop)
    drawRoundRect(
        color = surfaceColor,
        topLeft = Offset(pillX, pillY),
        size = Size(pillW, pillH),
        cornerRadius = CornerRadius(999f, 999f)
    )
    drawText(
        textLayoutResult = averageLayout,
        topLeft = Offset(x = pillX + padH, y = pillY + padV)
    )
}
