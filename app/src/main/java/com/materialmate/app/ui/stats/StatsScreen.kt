package com.materialmate.app.ui.stats

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.BucketUsageDetail
import com.materialmate.app.domain.ColorStock
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.ColorStockRoll
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.PriceAxis
import com.materialmate.app.domain.PriceAxisUnit
import com.materialmate.app.domain.PricePurchase
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageDetail
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.StackedBarChart
import com.materialmate.app.ui.components.chartPalette
import com.materialmate.app.ui.components.filamentDisplayColor
import com.materialmate.app.ui.consume.formatConsumeTime
import com.materialmate.app.ui.inventory.shortRollNumber
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 数据页内部的页面：主列表或两个二级详情入口。 */
private sealed interface StatsRoute {
    val key: String
    data object Home : StatsRoute {
        override val key: String = "home"
    }
    data class Price(val specKey: SpecKey, val spec: SpecPrice?) : StatsRoute {
        override val key: String get() = "price:${specKey.displayName}"
    }
    data class Color(val name: String, val detail: ColorStockDetail?) : StatsRoute {
        override val key: String get() = "color:$name"
    }
}

@Composable
fun StatsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = chartPalette()
    val homeListState = rememberLazyListState()

    LaunchedEffect(Unit) { viewModel.refreshDate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .filterNotNull()
            .collect { message ->
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(message)
            }
    }

    // 二级详情打开时，系统返回键先回到数据页主列表；主列表时交回全局返回约定。
    BackHandler(enabled = state.detailOpen) { viewModel.closeDetail() }

    Box(modifier = Modifier.fillMaxSize()) {
        val trend = state.trend
        if (trend == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val error = state.error
                if (error == null) {
                    CircularProgressIndicator()
                } else {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = error,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(onClick = viewModel::retry) { Text("重试") }
                    }
                }
            }
            return@Box
        }

        val priceKey = state.priceDetailKey
        val colorName = state.colorDetailName
        val route: StatsRoute = when {
            priceKey != null -> StatsRoute.Price(priceKey, state.priceDetail)
            colorName != null -> StatsRoute.Color(colorName, state.colorDetail)
            else -> StatsRoute.Home
        }

        AnimatedContent(
            targetState = route,
            transitionSpec = { statsRouteTransition() },
            // 同一入口内数据实时刷新时只更新内容，不重新播放入场动画。
            contentKey = { it.key },
            modifier = Modifier.fillMaxSize().clipToBounds(),
            label = "statsRoute"
        ) { target ->
            when (target) {
                StatsRoute.Home -> StatsHome(
                    state = state,
                    trend = trend,
                    palette = palette,
                    listState = homeListState,
                    onRangeChange = viewModel::onTrendRangeChange,
                    onSelectBucket = viewModel::openBucketDetail,
                    onColorClick = viewModel::openColorDetail,
                    onOpenPurchases = { spec -> viewModel.openPriceDetail(spec.key) }
                )
                is StatsRoute.Price -> PriceDetailPage(
                    route = target,
                    palette = palette,
                    onBack = viewModel::closeDetail
                )
                is StatsRoute.Color -> ColorDetailPage(
                    route = target,
                    onBack = viewModel::closeDetail
                )
            }
        }
    }

    state.bucketDetail?.let { detail ->
        BucketUsageSheet(detail = detail, onDismiss = viewModel::closeBucketDetail)
    }
}

/** 主列表 → 二级详情的推进 / 返回转场：整页横向滑动并轻微淡入淡出。 */
private fun AnimatedContentTransitionScope<StatsRoute>.statsRouteTransition(): ContentTransform {
    val opening = targetState !is StatsRoute.Home && initialState is StatsRoute.Home
    val closing = targetState is StatsRoute.Home && initialState !is StatsRoute.Home
    val slide = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    val fade = tween<Float>(durationMillis = 220, easing = FastOutSlowInEasing)
    return when {
        opening ->
            (slideInHorizontally(animationSpec = slide) { width -> width } + fadeIn(animationSpec = fade)) togetherWith
                (slideOutHorizontally(animationSpec = slide) { width -> -width / 4 } + fadeOut(animationSpec = fade))
        closing ->
            (slideInHorizontally(animationSpec = slide) { width -> -width / 4 } + fadeIn(animationSpec = fade)) togetherWith
                (slideOutHorizontally(animationSpec = slide) { width -> width } + fadeOut(animationSpec = fade))
        else -> fadeIn(animationSpec = fade) togetherWith fadeOut(animationSpec = fade)
    }
}

@Composable
private fun StatsHome(
    state: StatsUiState,
    trend: DataStats,
    palette: List<Color>,
    listState: LazyListState,
    onRangeChange: (StatsRange) -> Unit,
    onSelectBucket: (Int) -> Unit,
    onColorClick: (String) -> Unit,
    onOpenPurchases: (SpecPrice) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { TodayCard(state.todayGrams, state.todayCostCents) }
        item { ColorStockCard(stocks = trend.colorStocks, onColorClick = onColorClick) }
        item {
            ConsumptionTrendCard(
                range = state.trendRange,
                trend = trend,
                palette = palette,
                selectedIndex = state.selectedBucketIndex,
                onRangeChange = onRangeChange,
                onSelectBucket = onSelectBucket
            )
        }
        item { PriceCarouselHeader() }
        item {
            PriceCarousel(
                specs = trend.priceSpecs,
                palette = palette,
                onOpenPurchases = onOpenPurchases
            )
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
 * 每个颜色单元可点击，进入该颜色的库存详情（v4.4）。
 */
@Composable
private fun ColorStockCard(stocks: List<ColorStock>, onColorClick: (String) -> Unit) {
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
            Spacer(Modifier.height(10.dp))
            // 网格与「选择耗材颜色」弹层一致：一行 5 个、列间距 4dp、行间距 8dp
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                stocks.chunked(COLOR_STOCK_COLUMNS).forEach { row ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        row.forEach { stock ->
                            ColorStockColumn(
                                stock = stock,
                                fraction = (stock.remainingGrams.toFloat() / maxGrams).coerceIn(0f, 1f),
                                onClick = { onColorClick(stock.name) },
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
            Spacer(Modifier.height(8.dp))
            Text(
                text = "竖条以库存最多的颜色为 100% · 点按颜色查看详情",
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

/** 网格里的一个颜色：竖条 + 颜色名 + 卷数 + 剩余克数；整格可点击进入颜色详情。 */
@Composable
private fun ColorStockColumn(
    stock: ColorStock,
    fraction: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(12.dp)
    Column(
        modifier = modifier
            .clip(shape)
            .clickable(onClick = onClick)
            .semantics {
                contentDescription =
                    "${stock.name}色，${stock.rolls} 卷，剩余 ${Formatters.gramsToKgWithUnit(stock.remainingGrams)}，点击查看颜色库存详情"
            }
            .padding(vertical = 6.dp),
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

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ConsumptionTrendCard(
    range: StatsRange,
    trend: DataStats,
    palette: List<Color>,
    selectedIndex: Int?,
    onRangeChange: (StatsRange) -> Unit,
    onSelectBucket: (Int) -> Unit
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
                    averageLabel = "平均",
                    selectedIndex = selectedIndex,
                    onSelect = onSelectBucket
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = if (trend.bucketDaily) "点按柱条查看当日消耗明细" else "点按柱条查看当月消耗明细",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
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
private fun PriceCarousel(
    specs: List<SpecPrice>,
    palette: List<Color>,
    onOpenPurchases: (SpecPrice) -> Unit
) {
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
                onOpenPurchases = { onOpenPurchases(spec) },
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
    onOpenPurchases: () -> Unit,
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
                // v4.4：卡片内不再逐条铺开采购记录，改为一个进入二级采购记录页的按钮。
                Surface(
                    onClick = onOpenPurchases,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(44.dp)
                        .semantics {
                            contentDescription =
                                "查看 ${spec.displayName} 的采购记录，共 ${spec.purchases.size} 笔"
                        },
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "采购记录",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            text = "${spec.purchases.size} 笔",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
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

/* ────────────────────────── 二级详情：共用骨架 ────────────────────────── */

@Composable
private fun DetailHeader(
    title: String,
    subtitle: String?,
    onBack: () -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 4.dp, end = 16.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                contentDescription = "返回数据统计"
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) { content() }
    }
}

@Composable
private fun DetailMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailFootnote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

/* ────────────────────────── 二级详情：规格采购记录 ────────────────────────── */

@Composable
private fun PriceDetailPage(
    route: StatsRoute.Price,
    palette: List<Color>,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        DetailHeader(
            title = "采购记录",
            subtitle = route.spec?.displayName ?: route.specKey.displayName,
            onBack = onBack
        )
        val spec = route.spec
        if (spec == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "该规格暂无采购记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }
        val axis = remember(spec) { spec.axis() }
        val color = palette[(spec.displayName.hashCode() and Int.MAX_VALUE) % palette.size]
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "price-summary") { PriceDetailSummary(spec) }
            item(key = "price-chart") { PriceDetailChart(spec, axis, color) }
            item(key = "price-purchases") { PurchaseHistoryCard(spec) }
            item(key = "price-note") {
                DetailFootnote("采购价格按每笔采购的实付金额 ÷ 克重计算；同一规格合并不同颜色，多卷采购按整批登记。")
            }
        }
    }
}

@Composable
private fun PriceDetailSummary(spec: SpecPrice) {
    DetailCard {
        Text(
            text = "最新采购价",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${money(spec.latestCentsPerKg)}/kg",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            Spacer(Modifier.width(10.dp))
            PriceChangeLabel(
                changePercent = spec.changePercent,
                hasChange = spec.points.size >= 2
            )
        }
        Spacer(Modifier.height(10.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DetailMetric(
                label = "加权均价",
                value = "${money(spec.averageCentsPerKg)}/kg",
                modifier = Modifier.weight(1f)
            )
            DetailMetric(
                label = "首次采购",
                value = "${money(spec.firstCentsPerKg)}/kg",
                modifier = Modifier.weight(1f)
            )
        }
        Spacer(Modifier.height(10.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            DetailMetric(
                label = "累计采购",
                value = "${spec.purchases.size} 笔 · ${spec.purchaseRolls} 卷",
                modifier = Modifier.weight(1f)
            )
            DetailMetric(
                label = "累计金额",
                value = money(spec.purchaseAmountCents),
                modifier = Modifier.weight(1f)
            )
        }
        if (spec.purchaseGrams > 0) {
            Spacer(Modifier.height(10.dp))
            Text(
                text = "累计重量 ${Formatters.gramsToKgWithUnit(spec.purchaseGrams)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PriceDetailChart(spec: SpecPrice, axis: PriceAxis, color: Color) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "价格折线",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = when (axis.unit) {
                    PriceAxisUnit.DAY -> "按天 · 跨度 ≤ 45 天"
                    PriceAxisUnit.MONTH -> "按月 · 跨度 > 45 天"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        if (axis.labels.isEmpty()) {
            Text(
                text = "暂无价格点",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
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
                height = 192.dp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "没有采购的${if (axis.unit == PriceAxisUnit.DAY) "日期" else "月份"}留空，折线跨过空位相连",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PurchaseHistoryCard(spec: SpecPrice) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "采购记录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "共 ${spec.purchases.size} 笔 · ${spec.purchaseRolls} 卷",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        if (spec.purchases.isEmpty()) {
            Text(
                text = "暂无采购记录",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            spec.purchases.forEachIndexed { index, purchase ->
                if (index > 0) {
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                }
                PurchaseDetailRow(purchase)
            }
        }
    }
}

@Composable
private fun PurchaseDetailRow(purchase: PricePurchase) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = formatPriceDate(purchase.date),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            val parts = listOfNotNull(
                purchase.colorName.takeIf { it.isNotBlank() },
                "${purchase.rolls} 卷",
                purchase.grams.takeIf { it > 0 }?.let { Formatters.gramsToKgWithUnit(it) }
            )
            Text(
                text = parts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${money(purchase.centsPerKg)}/kg",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (purchase.amountCents > 0) {
                Text(
                    text = "合计 ${money(purchase.amountCents)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/* ────────────────────────── 二级详情：颜色库存 ────────────────────────── */

@Composable
private fun ColorDetailPage(
    route: StatsRoute.Color,
    onBack: () -> Unit
) {
    Column(modifier = Modifier.fillMaxSize()) {
        DetailHeader(
            title = "颜色库存详情",
            subtitle = route.name,
            onBack = onBack
        )
        val detail = route.detail
        if (detail == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(20.dp),
                    color = MaterialTheme.colorScheme.surface,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Column(modifier = Modifier.padding(20.dp)) {
                        Text(
                            text = "${route.name} 已没有可用库存",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = "这些耗材可能已被消耗、废弃，或颜色记录发生了变化。返回数据页可查看最新颜色库存。",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            return@Column
        }
        val scheme = MaterialTheme.colorScheme
        val displayColor = filamentDisplayColor(
            hex = detail.hex,
            isDark = scheme.surface.luminance() < 0.5f,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, top = 4.dp, end = 16.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item(key = "color-hero") { ColorDetailHero(detail, displayColor) }
            item(key = "color-specs") { ColorDetailSpecs(detail, displayColor) }
            item(key = "color-rolls") { ColorDetailRolls(detail) }
            item(key = "color-note") {
                DetailFootnote("颜色库存只统计剩余量大于 0 的单色卷；多色卷、已用尽与已废弃不计入。估值按各卷当前余量折算。")
            }
        }
    }
}

@Composable
private fun ColorDetailHero(detail: ColorStockDetail, displayColor: Color) {
    val scheme = MaterialTheme.colorScheme
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .width(20.dp)
                    .height(88.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(scheme.surfaceVariant)
                    .border(1.dp, scheme.outlineVariant, RoundedCornerShape(10.dp))
                    .padding(3.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(8.dp))
                        .background(displayColor)
                        .border(1.dp, scheme.outline.copy(alpha = 0.45f), RoundedCornerShape(8.dp))
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "剩余总量",
                    style = MaterialTheme.typography.labelMedium,
                    color = scheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = Formatters.gramsToKgWithUnit(detail.remainingGrams),
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${detail.rolls} 卷 · 估值 ${money(detail.valueCents)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = scheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun ColorDetailSpecs(detail: ColorStockDetail, displayColor: Color) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "规格分布",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${detail.specs.size} 种规格",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        val maxGrams = detail.specs.maxOfOrNull { it.remainingGrams }?.coerceAtLeast(1L) ?: 1L
        detail.specs.forEachIndexed { index, spec ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${spec.rolls} 卷",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = Formatters.gramsToKgWithUnit(spec.remainingGrams),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((spec.remainingGrams.toFloat() / maxGrams).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(displayColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDetailRolls(detail: ColorStockDetail) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "库存单卷",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${detail.rolls} 卷",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        detail.items.forEachIndexed { index, roll ->
            if (index > 0) {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
            ColorDetailRollRow(roll, detail.hex)
        }
    }
}

@Composable
private fun ColorDetailRollRow(roll: ColorStockRoll, hex: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorDots(hexes = listOf(hex), size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${shortRollNumber(roll.ticketNo)} · ${roll.brandName} · ${rollTypeLabel(roll)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${roll.status.label} · ${roll.inboundDate} 入库",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${roll.remainingGrams} / ${roll.unitWeightGrams} g",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = "${Formatters.remainingPercent(roll.remainingGrams, roll.unitWeightGrams)}% · ${money(roll.valueCents)}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun rollTypeLabel(roll: ColorStockRoll): String =
    if (roll.subtypeName.isBlank()) roll.typeName else "${roll.typeName}-${roll.subtypeName}"

/* ────────────────────────── 消耗趋势桶明细抽屉 ────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BucketUsageSheet(
    detail: BucketUsageDetail,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surface,
        scrimColor = Color.Black.copy(alpha = 0.32f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .fillMaxHeight(0.82f)
                .padding(start = 20.dp, end = 20.dp, bottom = 12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "消耗明细",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = detail.fullLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = {
                    scope.launch {
                        sheetState.hide()
                        onDismiss()
                    }
                }) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭消耗明细")
                }
            }
            Spacer(Modifier.height(8.dp))
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailMetric(
                            label = "消耗量",
                            value = "${detail.usageGrams} g",
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "折合金额",
                            value = Formatters.centsToYuanWithSymbol(detail.usageCostCents),
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "明细",
                            value = "${detail.rows.size} 条",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (detail.estimatedGrams > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "其中估算 ${detail.estimatedGrams} g",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            if (detail.rows.isEmpty()) {
                Box(
                    modifier = Modifier.fillMaxWidth().weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            text = "该时段暂无消耗",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = "登记消耗或发生库存调低后会显示在这里",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 10.dp)
                ) {
                    itemsIndexed(detail.rows, key = { _, row -> row.key }) { index, row ->
                        if (index > 0) {
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                        }
                        UsageDetailRow(row)
                    }
                }
            }
            Text(
                text = "仅展示有真实记录的消耗流水，按登记时间从新到旧排列；不再对缺失的历史做线性估算。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UsageDetailRow(row: UsageDetail) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorDots(hexes = row.hexes.ifEmpty { FALLBACK_USAGE_DOT }, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.material,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val time = row.occurredAt?.let { formatConsumeTime(it) }
            val source = when {
                row.estimated -> "线性估算"
                row.kind == ConsumptionKind.CONSUME -> "消耗登记"
                row.kind == ConsumptionKind.ADJUST -> "库存调低"
                else -> "库存变动"
            }
            Text(
                text = listOfNotNull(time, source).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.detail.isNotBlank()) {
                Text(
                    text = row.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${row.grams} g",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                maxLines = 1
            )
            Text(
                text = Formatters.centsToYuanWithSymbol(row.costCents),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            if (row.estimated) {
                Text(
                    text = "估算",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }
    }
}

private val FALLBACK_USAGE_DOT = listOf("#8B93A3")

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

private val PRICE_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatPriceDate(date: LocalDate): String = date.format(PRICE_DATE_FORMATTER)
