package com.materialmate.app.ui.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorStock
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.PriceAxis
import com.materialmate.app.domain.PricePurchase
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.StackedBarChart
import com.materialmate.app.ui.components.chartPalette
import com.materialmate.app.ui.components.filamentDisplayColor
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = chartPalette()

    LaunchedEffect(Unit) { viewModel.refreshDate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        val trend = state.trend
        if (trend == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }
            return@Column
        }

        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item { TodayCard(state.todayGrams, state.todayCostCents) }
            item {
                ColorStockCard(stocks = trend.colorStocks)
            }
            item {
                ConsumptionTrendCard(
                    range = state.trendRange,
                    trend = trend,
                    palette = palette,
                    onRangeChange = viewModel::onTrendRangeChange
                )
            }
            item { PriceCarouselHeader() }
            item {
                PriceCarousel(
                    specs = trend.priceSpecs,
                    palette = palette
                )
            }
        }
    }
}

/* ────────────────────────── 今日消耗 ────────────────────────── */

@Composable
private fun TodayCard(grams: Long, costCents: Long) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "今日消耗",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$grams g",
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "折合",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = Formatters.centsToYuanWithSymbol(costCents),
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}

/* ────────────────────────── 消耗趋势 ────────────────────────── */

/* ────────────────────────── 颜色库存 ────────────────────────── */

private const val COLOR_STOCK_COLUMNS = 5
// v3.11 起竖条整体缩到原来的一半，看板更轻、行距更紧凑
private val COLOR_STOCK_BAR_HEIGHT = 28.dp
private val COLOR_STOCK_BAR_WIDTH = 8.dp

/**
 * 颜色库存看板：每个颜色一个竖条，一行 5 个，颜色多时自动换行。
 *
 * 竖条高度以**库存最多的颜色为 100%**（其余颜色按剩余克数与它相除），
 * 竖条用该颜色自己的 HEX 填充，浅色（白）与深色（黑）在轨道描边下都能看清。
 * 只统计单色卷，包含 2 种及以上颜色的多色卷不计入颜色库存。
 */
@Composable
private fun ColorStockCard(stocks: List<ColorStock>) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "颜色库存",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = if (stocks.isEmpty()) "暂无库存" else "${stocks.size} 种颜色",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (stocks.isEmpty()) {
                Spacer(Modifier.height(8.dp))
                Text(
                    text = "还没有带余量的耗材，入库后这里会按颜色显示库存。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                return@Column
            }
            val maxGrams = stocks.maxOf { it.remainingGrams }.coerceAtLeast(1L)
            Spacer(Modifier.height(12.dp))
            // 网格与「选择耗材颜色」弹层一致：一行 5 个、列间距 4dp、行间距 8dp
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                stocks.chunked(COLOR_STOCK_COLUMNS).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.forEach { stock ->
                            ColorStockColumn(
                                stock = stock,
                                fraction = (stock.remainingGrams.toFloat() / maxGrams).coerceIn(0f, 1f),
                                modifier = Modifier.weight(1f)
                            )
                        }
                        // 最后一行不足 5 个时补空位，保持列宽与上一行一致
                        repeat(COLOR_STOCK_COLUMNS - row.size) {
                            Spacer(Modifier.weight(1f))
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text(
                text = "竖条以库存最多的颜色为 100%",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = "多色卷不计入颜色库存",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

/** 网格里的一个颜色：竖条 + 颜色名 + 卷数 + 剩余克数。 */
@Composable
private fun ColorStockColumn(
    stock: ColorStock,
    fraction: Float,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier.padding(vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        val scheme = MaterialTheme.colorScheme
        val barColor = filamentDisplayColor(
            hex = stock.hex,
            isDark = scheme.surface.luminance() < 0.5f,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
        Box(
            modifier = Modifier
                .width(COLOR_STOCK_BAR_WIDTH)
                .height(COLOR_STOCK_BAR_HEIGHT)
                .clip(RoundedCornerShape(3.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .border(
                    width = 1.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                    shape = RoundedCornerShape(3.dp)
                ),
            contentAlignment = Alignment.BottomCenter
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .fillMaxHeight(fraction)
                    .clip(RoundedCornerShape(2.dp))
                    .background(barColor)
                    // 白 / 黑等极端明度的线材靠一圈细描边与轨道区分
                    .border(
                        width = 1.dp,
                        color = MaterialTheme.colorScheme.outline.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(2.dp)
                    )
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = stock.name,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "${stock.rolls} 卷",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Text(
            text = Formatters.gramsToKgWithUnit(stock.remainingGrams),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ConsumptionTrendCard(
    range: StatsRange,
    trend: DataStats,
    palette: List<Color>,
    onRangeChange: (StatsRange) -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "消耗趋势",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                AnimatedContent(
                    targetState = trend,
                    transitionSpec = { trendTotalTransition() },
                    contentKey = { it.range },
                    modifier = Modifier.clipToBounds(),
                    contentAlignment = Alignment.CenterEnd,
                    label = "trendTotal"
                ) { animatedTrend ->
                    Text(
                        text = Formatters.gramsToKgWithUnit(animatedTrend.totalUsageGrams),
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                StatsRange.consumptionTrendRanges.forEach { option ->
                    FilterChip(
                        selected = option == range,
                        onClick = { onRangeChange(option) },
                        label = { Text(option.label, maxLines = 1) }
                    )
                }
            }
            Spacer(Modifier.height(6.dp))

            AnimatedContent(
                targetState = trend,
                transitionSpec = { trendChartTransition() },
                contentKey = { it.range },
                modifier = Modifier.fillMaxWidth().clipToBounds(),
                label = "trendChart"
            ) { animatedTrend ->
                val useKg = animatedTrend.totalUsageGrams >= 1000
                val values = animatedTrend.buckets.map {
                    if (useKg) it.usageGrams / 1000.0 else it.usageGrams.toDouble()
                }
                val average = values.average()
                StackedBarChart(
                    labels = animatedTrend.buckets.map { it.label },
                    series = listOf(
                        ChartSeries(
                            name = "消耗",
                            color = palette.first(),
                            values = values
                        )
                    ),
                    axisText = { value -> if (useKg) kgAxis(value) else "${value.roundToInt()} g" },
                    totalText = { value -> if (useKg) barKgText(value) else "${value.roundToInt()} g" },
                    height = 164.dp,
                    emptyText = "暂无消耗",
                    average = average.takeIf { it > 0 && values.size >= 2 },
                    averageLabel = "平均"
                )
            }
        }
    }
}

/**
 * 总消耗数字的无缝衔接动画：等行高纵向滚轮，新旧数字上下首尾相接。
 * 范围变大时新数字自下而上滚入、旧数字向上滚出；变小时方向相反。
 */
private fun AnimatedContentTransitionScope<DataStats>.trendTotalTransition(): ContentTransform {
    val direction = if (targetState.range.ordinal >= initialState.range.ordinal) 1 else -1
    val roll = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    return slideInVertically(animationSpec = roll) { height -> direction * height } togetherWith
        slideOutVertically(animationSpec = roll) { height -> -direction * height }
}

/**
 * 柱状图的无缝衔接动画：新旧图表等宽，首尾相接整幅等速横移，不做淡入淡出。
 * 范围变大时新图表从右侧滑入、旧图表向左滑出；变小时方向相反。
 * 两个内容使用相同 300ms + FastOutSlowInEasing 同步位移，中间不出现空白或重影。
 */
private fun AnimatedContentTransitionScope<DataStats>.trendChartTransition(): ContentTransform {
    val direction = if (targetState.range.ordinal >= initialState.range.ordinal) 1 else -1
    val slide = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    return slideInHorizontally(animationSpec = slide) { width -> direction * width } togetherWith
        slideOutHorizontally(animationSpec = slide) { width -> -direction * width }
}

/* ────────────────────────── 价格走势 ────────────────────────── */

@Composable
private fun PriceCarouselHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 2.dp, end = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "价格走势",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "元/kg",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun PriceCarousel(specs: List<SpecPrice>, palette: List<Color>) {
    if (specs.isEmpty()) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            color = MaterialTheme.colorScheme.surface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
        ) {
            Text(
                text = "暂无采购价格记录",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(18.dp)
            )
        }
        return
    }

    val listState = rememberLazyListState()
    val flingBehavior = rememberSnapFlingBehavior(lazyListState = listState)
    LazyRow(
        state = listState,
        flingBehavior = flingBehavior,
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        items(specs, key = { it.displayName }) { spec ->
            PriceSpecCard(
                spec = spec,
                axis = remember(spec) { spec.axis() },
                color = palette[(spec.displayName.hashCode() and Int.MAX_VALUE) % palette.size],
                // 每张卡固定同宽（父宽 90%），不随采购跨度伸缩
                modifier = Modifier.fillParentMaxWidth(0.9f)
            )
        }
    }
}

@Composable
private fun PriceSpecCard(
    spec: SpecPrice,
    axis: PriceAxis,
    color: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(14.dp)) {
            Text(
                text = spec.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${money(spec.latestCentsPerKg)}/kg",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.width(8.dp))
                PriceChangeLabel(
                    changePercent = spec.changePercent,
                    hasChange = spec.points.size >= 2
                )
            }
            Text(
                text = "均价 ${money(spec.averageCentsPerKg)}/kg · ${spec.purchaseRolls} 卷",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            if (axis.labels.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                MultiLineChart(
                    labels = axis.labels,
                    series = listOf(
                        ChartSeries(
                            name = "元/kg",
                            color = color,
                            values = axis.values.map { it?.toDouble() }
                        )
                    ),
                    axisText = ::moneyAxis,
                    height = 132.dp
                )
            }

            if (spec.purchases.isNotEmpty()) {
                Spacer(Modifier.height(10.dp))
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "采购记录",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f)
                    )
                    Text(
                        text = "${spec.purchases.size} 笔",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Spacer(Modifier.height(4.dp))
                spec.purchases.forEach { purchase ->
                    PricePurchaseRow(purchase)
                }
            }
        }
    }
}

@Composable
private fun PricePurchaseRow(purchase: PricePurchase) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = purchaseDateLabel(purchase),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.weight(1f)
        )
        Text(
            text = "${money(purchase.centsPerKg)}/kg",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

private fun purchaseDateLabel(purchase: PricePurchase): String {
    val date = purchase.date
    val month = date.monthValue.toString().padStart(2, '0')
    val day = date.dayOfMonth.toString().padStart(2, '0')
    val dateText = "${date.year}-$month-$day"
    return if (purchase.rolls > 1) "$dateText · ${purchase.rolls} 卷" else dateText
}

@Composable
private fun PriceChangeLabel(changePercent: Int, hasChange: Boolean) {
    if (!hasChange) {
        Text(
            text = "首次",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        return
    }
    val color = when {
        changePercent > 0 -> MaterialTheme.colorScheme.error
        changePercent < 0 -> MaterialTheme.colorScheme.primary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            imageVector = when {
                changePercent > 0 -> Icons.AutoMirrored.Outlined.TrendingUp
                changePercent < 0 -> Icons.AutoMirrored.Outlined.TrendingDown
                else -> Icons.AutoMirrored.Outlined.TrendingFlat
            },
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(14.dp)
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = if (changePercent == 0) "持平" else "${abs(changePercent)}%",
            style = MaterialTheme.typography.labelSmall,
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/* ────────────────────────── 格式化 ────────────────────────── */

private fun money(cents: Long): String = Formatters.centsToYuanWithSymbol(cents)

private fun kgAxis(value: Double): String =
    if (value >= 10.0) {
        "${value.roundToInt()} kg"
    } else {
        "${(Math.round(value * 10) / 10.0)} kg"
    }

private fun barKgText(value: Double): String {
    val grams = (value * 1000).roundToInt()
    return if (grams < 1000) {
        "$grams g"
    } else {
        "${(grams / 100).toDouble() / 10} kg"
    }
}

private fun moneyAxis(cents: Double): String {
    val value = cents.roundToLong()
    return if (value % 100 == 0L) "¥${value / 100}" else money(value)
}
