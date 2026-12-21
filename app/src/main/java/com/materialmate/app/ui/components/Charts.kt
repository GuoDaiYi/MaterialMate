package com.materialmate.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** 图表里的一条数据序列；缺失的月份用 null 表示（折线断开、柱状按 0 处理）。 */
data class ChartSeries(
    val name: String,
    val color: Color,
    val values: List<Double?>,
    /** 虚线序列用于预测，不参与实线数据点 */
    val dashed: Boolean = false,
    val showDots: Boolean = true
)

/** 环形图 / 占比条的一段。 */
data class DonutSlice(
    val name: String,
    val value: Double,
    val color: Color
)

/**
 * 图表配色：以品牌主色的色相为锚点，等距旋转色相得到 6 个可分辨的系列色，
 * 明度 / 饱和度跟随深浅主题，既能区分品类，又不会跑出整套色板的调性。
 */
@Composable
fun chartPalette(): List<Color> {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val anchor = scheme.primary
    return remember(anchor, isDark) {
        val hsv = FloatArray(3)
        android.graphics.Color.colorToHSV(anchor.toArgb(), hsv)
        val hue = hsv[0]
        val saturation = if (isDark) 0.47f else 0.52f
        val value = if (isDark) 0.72f else 0.52f
        // 0° 用主色相，其余按 +205°（暖赭）/ +55°（靛蓝）/ +285°（草绿）/ +155°（玫红）…
        // 依次旋转，保证前几个系列两两相隔 50° 以上
        listOf(0f, 205f, 55f, 285f, 155f, 320f, 120f, 250f).map { offset ->
            Color(
                android.graphics.Color.HSVToColor(
                    floatArrayOf((hue + offset) % 360f, saturation, value)
                )
            )
        }
    }
}

/**
 * 堆叠柱状图：每根柱子按 [series] 顺序自下而上堆叠，柱顶标注合计。
 */
@Composable
fun StackedBarChart(
    labels: List<String>,
    series: List<ChartSeries>,
    axisText: (Double) -> String,
    totalText: (Double) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 176.dp,
    emptyText: String = "暂无数据",
    /** 可选平均值虚线，用于消耗走势的日均 / 月均 */
    average: Double? = null,
    averageLabel: String? = null,
    selectedIndex: Int? = null,
    onSelect: ((Int) -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val totalStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurface)
    val gridColor = scheme.outlineVariant

    val totals = labels.indices.map { index ->
        series.sumOf { it.values.getOrNull(index) ?: 0.0 }
    }
    val maxValue = totals.maxOrNull() ?: 0.0
    val scale = niceScale(min = 0.0, max = maxValue, targetTicks = 3)
    val ticks = scale.ticks()
    val axisWidth = ticks.maxOf { measurer.measure(axisText(it), axisStyle).size.width }
    val selection = Modifier.chartSelection(labels.size, axisWidth, 4.dp, onSelect)

    Canvas(modifier = modifier.fillMaxWidth().height(height).then(selection)) {
        if (labels.isEmpty() || maxValue <= 0.0) {
            drawEmptyText(measurer, emptyText, axisStyle)
            return@Canvas
        }

        // 纵轴上下限取整到「好看」的刻度，柱顶数字不会被裁掉
        val yLabelWidth = axisWidth
        val labelGap = 6.dp.toPx()
        val totalLabelHeight = measurer.measure("0", totalStyle).size.height
        val axisLabelHeight = measurer.measure("0", axisStyle).size.height

        val plotLeft = yLabelWidth + labelGap
        val plotRight = size.width - 4.dp.toPx()
        val plotTop = totalLabelHeight + 8.dp.toPx()
        val plotBottom = size.height - axisLabelHeight - 6.dp.toPx()
        val plotHeight = plotBottom - plotTop
        val slot = (plotRight - plotLeft) / labels.size
        val barWidth = min(slot * 0.56f, 26.dp.toPx()).coerceAtLeast(3.dp.toPx())
        val corner = CornerRadius(4.dp.toPx())

        // 横向网格线 + 纵轴刻度
        ticks.forEach { value ->
            val y = plotBottom - ((value - scale.min) / scale.span).toFloat() * plotHeight
            drawLine(
                color = gridColor,
                start = Offset(plotLeft, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx()
            )
            val layout = measurer.measure(axisText(value), axisStyle)
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = plotLeft - labelGap - layout.size.width,
                    y = y - layout.size.height / 2f
                )
            )
        }

        val labelEvery = ceil(labels.size / 6.0).toInt().coerceAtLeast(1)
        // 月份很多时柱顶数字会互相压住，宽度不够就整列不显示（精确数值在下方表格里）
        val widestTotal = totals.maxOf { measurer.measure(totalText(it), totalStyle).size.width }
        val showTotals = slot >= widestTotal + 6.dp.toPx()

        labels.indices.forEach { index ->
            if (index == selectedIndex) {
                drawRect(scheme.primary.copy(alpha = 0.12f), Offset(plotLeft + index * slot, plotTop), Size(slot, plotHeight))
            }
            val left = plotLeft + slot * index + (slot - barWidth) / 2f
            val totalValue = totals[index]
            if (totalValue > 0.0) {
                // 整根柱子先裁成圆角，再逐段填充，避免中间分段出现圆角缺口
                val barPath = Path().apply {
                    addRoundRect(
                        RoundRect(
                            rect = Rect(left, plotTop, left + barWidth, plotBottom),
                            cornerRadius = corner
                        )
                    )
                }
                clipPath(barPath) {
                    var cursor = plotBottom
                    series.forEach { entry ->
                        val value = entry.values.getOrNull(index) ?: 0.0
                        if (value <= 0.0) return@forEach
                        val segmentHeight = (value / scale.span).toFloat() * plotHeight
                        drawRect(
                            color = entry.color,
                            topLeft = Offset(left, cursor - segmentHeight),
                            size = Size(barWidth, segmentHeight)
                        )
                        cursor -= segmentHeight
                    }
                }
                if (showTotals) {
                    val totalLayout = measurer.measure(totalText(totalValue), totalStyle)
                    drawText(
                        textLayoutResult = totalLayout,
                        topLeft = Offset(
                            x = left + barWidth / 2f - totalLayout.size.width / 2f,
                            y = plotTop - totalLayout.size.height - 2.dp.toPx()
                        )
                    )
                }
            }

            if (index % labelEvery == 0) {
                val layout = measurer.measure(labels[index], axisStyle)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = left + barWidth / 2f - layout.size.width / 2f,
                        y = plotBottom + 4.dp.toPx()
                    )
                )
            }
        }

        // 平均值虚线：消耗走势里用来标出日均 / 月均
        if (average != null && average > 0.0 && average in scale.min..scale.max) {
            val y = plotBottom - ((average - scale.min) / scale.span).toFloat() * plotHeight
            drawLine(
                color = scheme.onSurfaceVariant,
                start = Offset(plotLeft, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx(),
                pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f))
            )
            averageLabel?.let { text ->
                val layout = measurer.measure(text, axisStyle)
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = plotRight - layout.size.width,
                        y = y - layout.size.height - 1.dp.toPx()
                    )
                )
            }
        }
    }
}

/**
 * 多序列折线图：纵轴按当前数据的极值自适应，缺失月份断开不连线。
 */
@Composable
fun MultiLineChart(
    labels: List<String>,
    series: List<ChartSeries>,
    axisText: (Double) -> String,
    modifier: Modifier = Modifier,
    height: Dp = 176.dp,
    emptyText: String = "暂无数据",
    /** 库存走势等非负数据从 0 开始画，避免纵轴出现负刻度 */
    includeZero: Boolean = false,
    selectedIndex: Int? = null,
    onSelect: ((Int) -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    val measurer = rememberTextMeasurer()
    val axisStyle = MaterialTheme.typography.labelSmall.copy(color = scheme.onSurfaceVariant)
    val gridColor = scheme.outlineVariant

    val data = remember(labels, series, includeZero) { buildLineChartData(labels, series, includeZero) }
    val text = remember(data, labels, axisStyle, axisText, measurer, emptyText) {
        measureLineChartText(data, labels, axisText, measurer, axisStyle, emptyText)
    }
    val selection = Modifier.chartSelection(labels.size, text.axisWidth, 6.dp, onSelect)

    Canvas(modifier = modifier.fillMaxWidth().height(height).then(selection)) {
        if (labels.isEmpty() || !data.hasValues) {
            text.emptyLayout?.let { layout ->
                drawText(
                    textLayoutResult = layout,
                    topLeft = Offset(
                        x = (size.width - layout.size.width) / 2f,
                        y = (size.height - layout.size.height) / 2f
                    )
                )
            }
            return@Canvas
        }

        val yLabelWidth = text.axisWidth
        val labelGap = 6.dp.toPx()
        val axisLabelHeight = text.axisLabelHeight

        val plotLeft = yLabelWidth + labelGap
        val plotRight = size.width - 6.dp.toPx()
        val plotTop = 10.dp.toPx()
        val plotBottom = size.height - axisLabelHeight - 6.dp.toPx()
        val plotHeight = plotBottom - plotTop
        val slot = (plotRight - plotLeft) / labels.size
        if (selectedIndex != null && selectedIndex in labels.indices) {
            drawRect(scheme.primary.copy(alpha = 0.12f), Offset(plotLeft + selectedIndex * slot, plotTop), Size(slot, plotHeight))
        }

        data.ticks.forEachIndexed { index, value ->
            val y = plotBottom - ((value - data.scale.min) / data.scale.span).toFloat() * plotHeight
            drawLine(
                color = gridColor,
                start = Offset(plotLeft, y),
                end = Offset(plotRight, y),
                strokeWidth = 1.dp.toPx()
            )
            val layout = text.tickLayouts[index]
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = plotLeft - labelGap - layout.size.width,
                    y = y - layout.size.height / 2f
                )
            )
        }

        series.forEach { entry ->
            // 有点的月份才画点；相邻两点之间直接连线，跨过没有采购的月份时也保持连续
            val path = Path()
            var started = false
            entry.values.forEachIndexed { index, value ->
                if (value == null) return@forEachIndexed
                val x = plotLeft + slot * (index + 0.5f)
                val y = plotBottom - ((value - data.scale.min) / data.scale.span).toFloat() * plotHeight
                if (started) {
                    path.lineTo(x, y)
                } else {
                    path.moveTo(x, y)
                    started = true
                }
            }
            if (!path.isEmpty) {
                drawPath(
                    path = path,
                    color = entry.color,
                    style = Stroke(
                        width = 2.dp.toPx(),
                        cap = StrokeCap.Round,
                        pathEffect = if (entry.dashed) {
                            PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        } else {
                            null
                        }
                    )
                )
            }
            if (entry.showDots) {
                entry.values.forEachIndexed { index, value ->
                    if (value == null) return@forEachIndexed
                    val x = plotLeft + slot * (index + 0.5f)
                    val y = plotBottom - ((value - data.scale.min) / data.scale.span).toFloat() * plotHeight
                    drawCircle(color = entry.color, radius = 3.dp.toPx(), center = Offset(x, y))
                    drawCircle(
                        color = scheme.surface,
                        radius = 1.2.dp.toPx(),
                        center = Offset(x, y)
                    )
                }
            }
        }

        text.xLabelLayouts.forEach { (index, layout) ->
            drawText(
                textLayoutResult = layout,
                topLeft = Offset(
                    x = plotLeft + slot * (index + 0.5f) - layout.size.width / 2f,
                    y = plotBottom + 4.dp.toPx()
                )
            )
        }
    }
}

private data class LineChartData(
    val scale: AxisScale,
    val ticks: List<Double>,
    val hasValues: Boolean
)

private data class LineChartTextLayouts(
    val tickLayouts: List<TextLayoutResult>,
    val xLabelLayouts: List<Pair<Int, TextLayoutResult>>,
    val emptyLayout: TextLayoutResult?,
    val axisWidth: Int,
    val axisLabelHeight: Int
)

private fun buildLineChartData(
    labels: List<String>,
    series: List<ChartSeries>,
    includeZero: Boolean
): LineChartData {
    val allValues = series.flatMap { entry -> entry.values.filterNotNull() }
    val rawMin = (allValues.minOrNull() ?: 0.0).let { if (includeZero) minOf(0.0, it) else it }
    val rawMax = allValues.maxOrNull() ?: 0.0
    val padding = if (rawMax > rawMin) (rawMax - rawMin) * 0.12 else 1.0
    val scale = niceScale(
        // includeZero 的图表（库存走势）纵轴从 0 起，不能在 0 以下留出负刻度
        min = if (includeZero) 0.0 else if (rawMax > rawMin) rawMin - padding else rawMin * 0.9,
        max = if (rawMax > rawMin) rawMax + padding else rawMax * 1.1 + 1.0,
        targetTicks = 3
    )
    return LineChartData(scale = scale, ticks = scale.ticks(), hasValues = labels.isNotEmpty() && allValues.isNotEmpty())
}

private fun measureLineChartText(
    data: LineChartData,
    labels: List<String>,
    axisText: (Double) -> String,
    measurer: TextMeasurer,
    axisStyle: TextStyle,
    emptyText: String
): LineChartTextLayouts {
    val tickLayouts = data.ticks.map { measurer.measure(axisText(it), axisStyle) }
    val every = ceil(labels.size / 6.0).toInt().coerceAtLeast(1)
    val xLabelLayouts = buildList {
        labels.forEachIndexed { index, label ->
            if (index % every == 0) add(index to measurer.measure(label, axisStyle))
        }
    }
    return LineChartTextLayouts(
        tickLayouts = tickLayouts,
        xLabelLayouts = xLabelLayouts,
        emptyLayout = if (data.hasValues) null else measurer.measure(emptyText, axisStyle),
        axisWidth = tickLayouts.maxOfOrNull { it.size.width } ?: 0,
        axisLabelHeight = measurer.measure("0", axisStyle).size.height
    )
}

internal fun Modifier.chartSelection(
    count: Int,
    axisWidth: Int,
    rightPadding: Dp,
    onSelect: ((Int) -> Unit)?
): Modifier = if (onSelect == null || count == 0) this else pointerInput(count, axisWidth, rightPadding, onSelect) {
    detectTapGestures { tap ->
        val left = axisWidth + 6.dp.toPx()
        val width = size.width - rightPadding.toPx() - left
        if (width > 0 && tap.x >= left && tap.x < left + width) {
            onSelect(((tap.x - left) / width * count).toInt().coerceIn(0, count - 1))
        }
    }
}

/** 环形占比图，中间显示总量文案。 */
@Composable
fun ShareDonut(
    slices: List<DonutSlice>,
    centerTitle: String,
    centerValue: String,
    modifier: Modifier = Modifier,
    size: Dp = 132.dp
) {
    val scheme = MaterialTheme.colorScheme
    val total = slices.sumOf { it.value }
    Box(modifier = modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(size)) {
            val strokeWidth = this.size.minDimension * 0.19f
            val radius = (this.size.minDimension - strokeWidth) / 2f
            val center = Offset(this.size.width / 2f, this.size.height / 2f)
            if (total <= 0.0) {
                drawCircle(
                    color = scheme.surfaceVariant,
                    radius = radius,
                    center = center,
                    style = Stroke(width = strokeWidth)
                )
                return@Canvas
            }
            var startAngle = -90f
            slices.forEach { slice ->
                val sweep = (slice.value / total).toFloat() * 360f
                // 段与段之间留 1.5° 空隙，深色主题下也能看出分界
                val gap = if (sweep > 4f) 1.5f else 0f
                drawArc(
                    color = slice.color,
                    startAngle = startAngle + gap / 2f,
                    sweepAngle = (sweep - gap).coerceAtLeast(0.5f),
                    useCenter = false,
                    topLeft = Offset(center.x - radius, center.y - radius),
                    size = Size(radius * 2, radius * 2),
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Butt)
                )
                startAngle += sweep
            }
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = centerValue,
                style = MaterialTheme.typography.titleMedium,
                color = MaterialTheme.colorScheme.onSurface
            )
            Text(
                text = centerTitle,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 单行堆叠占比条（用于库存结构），各段按比例分配宽度。 */
@Composable
fun StackedShareBar(
    segments: List<DonutSlice>,
    modifier: Modifier = Modifier,
    height: Dp = 10.dp
) {
    val scheme = MaterialTheme.colorScheme
    val total = segments.sumOf { it.value }
    Canvas(modifier = modifier.fillMaxWidth().height(height)) {
        val corner = CornerRadius(height.toPx() / 2f)
        val track = Path().apply {
            addRoundRect(RoundRect(rect = Rect(Offset.Zero, size), cornerRadius = corner))
        }
        if (total <= 0.0) {
            drawPath(track, color = scheme.surfaceVariant)
            return@Canvas
        }
        clipPath(track) {
            var cursor = 0f
            segments.forEach { segment ->
                val width = (segment.value / total).toFloat() * size.width
                if (width > 0f) {
                    drawRect(
                        color = segment.color,
                        topLeft = Offset(cursor, 0f),
                        size = Size(width, size.height)
                    )
                }
                cursor += width
            }
        }
    }
}

/** 图表图例：色点 + 名称，超过一行自动换行。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChartLegend(
    items: List<DonutSlice>,
    modifier: Modifier = Modifier
) {
    FlowRow(
        modifier = modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items.forEach { item ->
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .background(item.color, CircleShape)
                )
                Spacer(Modifier.width(5.dp))
                Text(
                    text = item.name,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

private fun DrawScope.drawEmptyText(
    measurer: TextMeasurer,
    text: String,
    style: TextStyle
) {
    val layout = measurer.measure(text, style)
    drawText(
        textLayoutResult = layout,
        topLeft = Offset(
            x = (size.width - layout.size.width) / 2f,
            y = (size.height - layout.size.height) / 2f
        )
    )
}

/** 纵轴刻度：上下限与步长都取整到 1 / 2 / 5 这类「好看」的数值。 */
internal data class AxisScale(val min: Double, val max: Double, val step: Double) {
    val span: Double get() = (max - min).coerceAtLeast(0.0001)

    fun ticks(): List<Double> {
        val count = ((max - min) / step).roundToInt().coerceIn(1, 8)
        return (0..count).map { min + it * step }
    }
}

internal fun niceScale(min: Double, max: Double, targetTicks: Int): AxisScale {
    val safeMin = if (min.isFinite()) min else 0.0
    val safeMax = if (max.isFinite() && max > safeMin) max else safeMin + 1.0
    val step = niceStep((safeMax - safeMin) / targetTicks.coerceAtLeast(1))
    val niceMin = floor(safeMin / step) * step
    val niceMax = ceil(safeMax / step) * step
    return AxisScale(niceMin, if (niceMax > niceMin) niceMax else niceMin + step, step)
}

private fun niceStep(rough: Double): Double {
    if (rough <= 0.0 || !rough.isFinite()) return 1.0
    val magnitude = 10.0.pow(floor(log10(rough)))
    val normalized = rough / magnitude
    val nice = when {
        normalized <= 1.0 -> 1.0
        normalized <= 2.0 -> 2.0
        normalized <= 5.0 -> 5.0
        else -> 10.0
    }
    return nice * magnitude
}
