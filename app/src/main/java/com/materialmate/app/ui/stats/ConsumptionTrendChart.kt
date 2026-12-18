package com.materialmate.app.ui.stats

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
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

private const val MORPH_DURATION_MS = 460

/* ══════════════════════════════════════════════════════════════════════════
 * v5.2 后续修订：消耗总览柱状图「柱条级」morph（无缝变形）
 *
 * 不再用 AnimatedContent 把新旧两张整图左右推入，而是同一块 Canvas 上让每一根柱条
 * 自己从旧几何连续过渡到新几何：
 *  - 两窗口都有的柱：按「右对齐」映射（旧 j ↦ 新 j + (新数 − 旧数)），
 *    柱心、柱宽、柱高（像素）同时插值：7 天 ↔ 30 天时最近 7 根真实柱向外铺开/收拢，
 *    旧窗口里多出的 23 根较老柱条原地缩回基线并淡出，扩窗口时较老的 23 根从基线长出；
 *  - 消失的旧柱：柱心/柱宽保持原位，高度 × (1−p) 并淡出；
 *  - 新出现的柱：在目标槽位从基线高度 0 长到目标高度；
 *  - 纵轴网格/刻度、横轴标签、柱顶数值、平均虚线交叉淡变；选中柱高亮跟随目标槽位；
 *  - 空数据（窗口内全为 0）与有数据之间同样走这套几何：旧柱缩没、空格提示淡入。
 * 量化验证在 `ChartMorphGeometryTest`（右对齐映射、7↔30 柱心/柱宽/柱高插值、空↔有）。
 * ══════════════════════════════════════════════════════════════════════════ */

/** 一帧柱状图的单根柱条几何（像素；单序列，堆叠逻辑不再需要）。 */
internal data class ChartBarGeometry(
    val centerX: Float,
    val width: Float,
    val height: Float
)

/**
 * morph 中的一根柱条。
 * - [fromIndex] / [toIndex] 分别指向源帧 / 目标帧的桶下标；
 * - [emerging] 为新窗口才有的柱（源无对应槽位，从基线长出）；
 * - [vanishing] 为旧窗口多出的老柱（目标无对应槽位，原地收缩淡出）。
 */
internal data class MorphBarGeometry(
    val centerX: Float,
    val width: Float,
    val height: Float,
    val alpha: Float,
    val fromIndex: Int?,
    val toIndex: Int?,
    val emerging: Boolean = false,
    val vanishing: Boolean = false
)

/**
 * 把源柱条几何 [from] 与目标柱条几何 [to] 按 [progress]（0→1）合成当前帧柱条。
 *
 * 约定：`from` / `to` 只包含「该帧有数据时」的桶条（含数值为 0 的桶，以保证槽位对齐）；
 * 整帧无数据时传空 List，从而自然得到「有→空 = 全部收缩」/「空→有 = 全部长出」。
 * 返回顺序：先画消失的旧柱（最底层），再按目标窗口从左到右画共享柱 / 新柱。
 */
internal fun morphBarGeometries(
    from: List<ChartBarGeometry>,
    to: List<ChartBarGeometry>,
    progress: Float
): List<MorphBarGeometry> {
    val fraction = progress.coerceIn(0f, 1f)
    val result = ArrayList<MorphBarGeometry>(from.size.coerceAtLeast(to.size) + to.size)
    val offset = to.size - from.size

    // 旧窗口中落在目标窗口之外的老柱：原地缩回基线并淡出（不参与共享槽位）。
    from.indices.forEach { oldIndex ->
        val targetIndex = oldIndex + offset
        if (targetIndex !in to.indices) {
            val start = from[oldIndex]
            result += MorphBarGeometry(
                centerX = start.centerX,
                width = start.width,
                height = start.height * (1f - fraction),
                alpha = 1f - fraction,
                fromIndex = oldIndex,
                toIndex = null,
                vanishing = true
            )
        }
    }

    // 右对齐映射：目标最右（最新）k 个桶对应源最右 k 个桶，柱心 / 柱宽 / 柱高同时插值；
    // 其余目标桶为新增的较老时段，从基线长到目标高度。
    to.forEachIndexed { newIndex, end ->
        val sourceIndex = newIndex - offset
        if (sourceIndex in from.indices) {
            val start = from[sourceIndex]
            result += MorphBarGeometry(
                centerX = start.centerX + (end.centerX - start.centerX) * fraction,
                width = start.width + (end.width - start.width) * fraction,
                height = start.height + (end.height - start.height) * fraction,
                alpha = 1f,
                fromIndex = sourceIndex,
                toIndex = newIndex
            )
        } else {
            result += MorphBarGeometry(
                centerX = end.centerX,
                width = end.width,
                height = end.height * fraction,
                alpha = 1f,
                fromIndex = null,
                toIndex = newIndex,
                emerging = true
            )
        }
    }
    return result
}

/** 一帧（某个范围 + 某个口径）柱状图所需的全部纯数据，供 morph 的源/目标共用。 */
internal data class TrendChartModel(
    val range: StatsRange,
    val metric: TrendMetric,
    /** 本窗口是否有任何 > 0 的桶；全 0 时按旧图表行为只显示空态文案、不画坐标轴。 */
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
 * - 平均值 = 各桶算术平均（与旧图相同），柱数 < 2 或为 0 时不画平均线。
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
 * 消耗总览的柱状图：同一块 Canvas 上按窗口（和用量/金额口径）做「柱条级」morph。
 *
 * 动画触发条件：`range` 或 `metric` 改变（两者都编码在 model 中）。
 * 同一范围 / 口径下的数据刷新（例如删除消耗后重新加载）不重播动画，直接落到新数值；
 * 动画进行中再次切换时会从上一个完整目标帧重新起跑，不累积跳变。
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

    val targetAxisWidth = remember(model.tickLabels, axisStyle) {
        model.tickLabels.maxOfOrNull { measurer.measure(it, axisStyle).size.width } ?: 0
    }
    val selection = Modifier.chartSelection(
        count = model.labels.size,
        axisWidth = targetAxisWidth,
        rightPadding = 4.dp,
        onSelect = onSelectBucket
    )

    // lastModel = 上一次完整显示的目标帧；fromModel = 正在进行的 morph 的源帧。
    val lastModel = remember { mutableStateOf(model) }
    val fromModel = remember { mutableStateOf<TrendChartModel?>(null) }
    val progress = remember { Animatable(1f) }

    LaunchedEffect(model) {
        val previous = lastModel.value
        val sameView = previous.range == model.range && previous.metric == model.metric
        lastModel.value = model
        if (sameView) {
            // 同一窗口 / 口径的数据刷新：不重播转场，直接显示新数值。
            fromModel.value = null
            progress.snapTo(1f)
        } else {
            fromModel.value = previous
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = MORPH_DURATION_MS, easing = FastOutSlowInEasing)
            )
            fromModel.value = null
        }
    }

    val animatingFrom = fromModel.value
    val viewChangedBeforeEffect = animatingFrom == null &&
        (lastModel.value.range != model.range || lastModel.value.metric != model.metric)
    // LaunchedEffect 在组合提交后才启动：在新目标到达但 fromModel 还没写入的那一帧，
    // 先把旧帧按进度 0 画出来，避免闪现一帧新图。
    val displayedFrom = animatingFrom ?: if (viewChangedBeforeEffect) lastModel.value else null
    val beforeEffect = animatingFrom == null && displayedFrom != null

    Canvas(modifier = modifier.fillMaxWidth().height(164.dp).then(selection)) {
        val fraction = when {
            displayedFrom == null -> 1f
            beforeEffect -> 0f
            else -> progress.value.coerceIn(0f, 1f)
        }
        drawTrendMorph(
            from = displayedFrom,
            to = model,
            progress = fraction,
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

private fun DrawScope.barGeometries(
    model: TrendChartModel,
    layout: TrendPlotLayout
): List<ChartBarGeometry> {
    if (!model.hasData) return emptyList()
    val plotHeight = layout.plotBottom - layout.plotTop
    val span = (model.scaleMax - model.scaleMin).coerceAtLeast(0.0001)
    return model.values.mapIndexed { index, value ->
        ChartBarGeometry(
            centerX = layout.plotLeft + layout.slot * (index + 0.5f),
            width = layout.barWidth,
            height = ((value - model.scaleMin) / span).toFloat().coerceAtLeast(0f) * plotHeight
        )
    }
}

private fun DrawScope.drawTrendMorph(
    from: TrendChartModel?,
    to: TrendChartModel,
    progress: Float,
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
    val p = progress.coerceIn(0f, 1f)
    val toLayout = trendPlotLayout(to, measurer, axisStyle, totalStyle)
    val fromLayout = from?.let { trendPlotLayout(it, measurer, axisStyle, totalStyle) }

    // 纵轴网格 + 刻度：若两帧的「好看刻度」完全一致（7↔30 天常见）就直接稳定按住不抖；
    // 否则旧刻度快退、新刻度快进（立方缓动），避免两套刻度文字在中间帧重影。
    val sameTicks = from != null && fromLayout != null &&
        from.tickLabels == to.tickLabels && from.scaleMin == to.scaleMin && from.scaleMax == to.scaleMax
    if (from != null && fromLayout != null && !sameTicks && p < 1f) {
        val fade = (1f - p) * (1f - p) * (1f - p)
        drawYAxis(from, fromLayout, measurer, axisStyle, gridColor, fade)
    }
    if (p > 0f || sameTicks) {
        drawYAxis(to, toLayout, measurer, axisStyle, gridColor, if (sameTicks) 1f else p * p * p)
    }

    // 选中柱的浅色背景：只在目标帧有数据时画，位于柱条下面。
    if (to.hasData && selectedIndex != null && selectedIndex in to.values.indices) {
        drawRect(
            color = primary.copy(alpha = 0.12f),
            topLeft = Offset(toLayout.plotLeft + toLayout.slot * selectedIndex, toLayout.plotTop),
            size = Size(toLayout.slot, toLayout.plotBottom - toLayout.plotTop)
        )
    }

    // 柱条：同一 Canvas 上按 morph 几何逐根绘制（旧窗口多出的老柱已排在最底层）。
    val fromBars = if (from != null && fromLayout != null) barGeometries(from, fromLayout) else emptyList()
    val toBars = barGeometries(to, toLayout)
    val corner = CornerRadius(4.dp.toPx())
    morphBarGeometries(fromBars, toBars, p).forEach { bar ->
        if (bar.alpha <= 0.001f || bar.height <= 0.5f || bar.width <= 0.5f) return@forEach
        drawMorphBar(bar, toLayout.plotBottom, barColor, corner)
    }

    // 柱顶数值：旧帧早退场、新帧晚进场（立方缓动），避免两套数字在中间帧重影。
    if (from != null && fromLayout != null && p < 1f) {
        val fade = (1f - p) * (1f - p) * (1f - p)
        drawTotalLabels(from, fromLayout, measurer, totalStyle, fade)
    }
    if (p > 0f) {
        drawTotalLabels(to, toLayout, measurer, totalStyle, p * p * p)
    }

    // 横轴标签：旧帧 / 新帧各自按自己的抽稀步长（ceil(n / 6)）交叉淡变；
    // 用立方权重让旧标签尽早退、新标签晚些进，中间帧不会出现两排数字并排重叠。
    if (from != null && fromLayout != null && p < 1f) {
        drawXAxisLabels(from, fromLayout, measurer, axisStyle, (1f - p) * (1f - p) * (1f - p))
    }
    if (p > 0f) {
        drawXAxisLabels(to, toLayout, measurer, axisStyle, p * p * p)
    }

    // 平均虚线：两帧都有平均线时只画「一条」并让它的 y 连续滑向新位置（不再叠出两条）；
    // 仅一帧有平均线时淡出 / 淡入。
    val fromAverageY = from?.average?.let { avg ->
        fromLayout?.let { averageY(avg, from, it) }
    }
    val toAverageY = to.average?.let { avg -> averageY(avg, to, toLayout) }
    when {
        fromAverageY != null && toAverageY != null ->
            drawAverageAtY(fromAverageY + (toAverageY - fromAverageY) * p, toLayout, measurer, axisStyle, mutedColor, surfaceColor, 1f)
        fromAverageY != null && p < 1f ->
            drawAverageAtY(fromAverageY, toLayout, measurer, axisStyle, mutedColor, surfaceColor, 1f - p)
        toAverageY != null && p > 0f ->
            drawAverageAtY(toAverageY, toLayout, measurer, axisStyle, mutedColor, surfaceColor, p)
    }

    // 空态：有 → 全 0 时旧柱收缩淡出、空态文字淡入；全 0 → 有数据时相反。
    if (from != null && !from.hasData && p < 1f) {
        drawCenteredOverlayText(emptyText, measurer, axisStyle, 1f - p)
    }
    if (!to.hasData && p > 0f) {
        drawCenteredOverlayText(emptyText, measurer, axisStyle, p)
    }
}

private fun DrawScope.drawMorphBar(
    bar: MorphBarGeometry,
    baseline: Float,
    color: Color,
    corner: CornerRadius
) {
    val left = bar.centerX - bar.width / 2f
    val top = baseline - bar.height
    val rect = Rect(left, top, left + bar.width, baseline)
    val path = Path().apply { addRoundRect(RoundRect(rect, corner)) }
    clipPath(path) {
        drawRect(
            color = color.copy(alpha = color.alpha * bar.alpha),
            topLeft = Offset(left, top),
            size = Size(bar.width, bar.height)
        )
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

/** 平均线在当前帧绘图区里的 y 像素（超出刻度范围时返回 null，不画）。 */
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
 * 衬底保证标签即使经过高柱条也不会与柱体文字打架。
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
        pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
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
