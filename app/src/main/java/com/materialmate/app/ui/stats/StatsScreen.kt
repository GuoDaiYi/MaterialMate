package com.materialmate.app.ui.stats

import androidx.activity.BackEventCompat
import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ReceiptLong
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.ChevronRight
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.ColorStock
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.PriceAxis
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.chartPalette
import com.materialmate.app.ui.components.filamentDisplayColor
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.map
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/** 数据页内部的页面：主列表或两个二级详情入口。 */
internal sealed interface StatsRoute {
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
    snackbarHostState: SnackbarHostState,
    onDetailVisibilityChange: (Boolean) -> Unit = {}
) {
    val viewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = chartPalette()
    val homeListState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var predictiveBackProgress by remember { mutableFloatStateOf(0f) }
    var predictiveBackEdge by remember { mutableIntStateOf(BackEventCompat.EDGE_LEFT) }

    LaunchedEffect(Unit) { viewModel.refreshDate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }
    LaunchedEffect(state.detailOpen) {
        onDetailVisibilityChange(state.detailOpen)
        if (!state.detailOpen) predictiveBackProgress = 0f
    }
    DisposableEffect(Unit) {
        onDispose { onDetailVisibilityChange(false) }
    }
    LaunchedEffect(viewModel, snackbarHostState) {
        viewModel.state.map { it.message }
            .filterNotNull()
            .collect { message ->
                viewModel.consumeMessage()
                snackbarHostState.showSnackbar(message)
            }
    }

    // Android 预测性返回手势规范（patterns/predictive-back）：
    // 在二级详情页边缘滑动时实时缩放页面（100% → 90%）并圆角预览，取消时平滑弹回，提交后返回数据主页。
    PredictiveBackHandler(enabled = state.detailOpen) { progressFlow ->
        try {
            progressFlow.collect { backEvent ->
                predictiveBackProgress = backEvent.progress.coerceIn(0f, 1f)
                predictiveBackEdge = backEvent.swipeEdge
            }
            predictiveBackProgress = 0f
            viewModel.closeDetail()
        } catch (_: CancellationException) {
            predictiveBackProgress = 0f
        }
    }

    val animatedBackProgress by animateFloatAsState(
        targetValue = if (state.detailOpen) predictiveBackProgress else 0f,
        animationSpec = tween(durationMillis = 120, easing = FastOutSlowInEasing),
        label = "statsPredictiveBack"
    )
    val detailPreviewModifier = if (animatedBackProgress > 0f) {
        val scale = predictiveBackScale(animatedBackProgress)
        val corner = predictiveBackCornerDp(animatedBackProgress).dp
        val shiftFactor = predictiveBackTranslationFactor(
            progress = animatedBackProgress,
            swipeFromLeft = predictiveBackEdge == BackEventCompat.EDGE_LEFT
        )
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
            translationX = size.width * shiftFactor
            shape = RoundedCornerShape(corner)
            clip = true
        }
    } else {
        Modifier
    }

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
                    onMetricChange = viewModel::onTrendMetricChange,
                    onSelectBucket = { index ->
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        viewModel.openBucketDetail(index)
                    },
                    onColorClick = viewModel::openColorDetail,
                    onOpenPurchases = { spec -> viewModel.openPriceDetail(spec.key) }
                )
                is StatsRoute.Price -> Box(modifier = Modifier.fillMaxSize().then(detailPreviewModifier)) {
                    PriceDetailPage(
                        route = target,
                        palette = palette,
                        onBack = viewModel::closeDetail
                    )
                }
                is StatsRoute.Color -> Box(modifier = Modifier.fillMaxSize().then(detailPreviewModifier)) {
                    ColorDetailPage(
                        route = target,
                        onBack = viewModel::closeDetail
                    )
                }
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
    onMetricChange: (TrendMetric) -> Unit,
    onSelectBucket: (Int) -> Unit,
    onColorClick: (String) -> Unit,
    onOpenPurchases: (SpecPrice) -> Unit
) {
    LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 20.dp, top = 4.dp, end = 20.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item { ColorStockCard(stocks = trend.colorStocks, onColorClick = onColorClick) }
        item {
            ConsumptionOverviewCard(
                range = state.trendRange,
                metric = state.trendMetric,
                trend = trend,
                palette = palette,
                selectedIndex = state.selectedBucketIndex,
                onRangeChange = onRangeChange,
                onMetricChange = onMetricChange,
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

/* ────────────────────────── 颜色库存 ────────────────────────── */

private const val COLOR_STOCK_COLUMNS = 5
private val COLOR_STOCK_BAR_HEIGHT = 38.dp
private val COLOR_STOCK_BAR_WIDTH = 12.dp

/**
 * 颜色库存色卡墙：Pantone 色卡风格，每个颜色独立一张小卡片，一行 5 个。
 */
@Composable
private fun ColorStockCard(stocks: List<ColorStock>, onColorClick: (String) -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.fillMaxWidth()) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "颜色库存",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                modifier = Modifier
                    .weight(1f)
                    .semantics { heading() }
            )
            Text(
                text = if (stocks.isEmpty()) "暂无库存" else "${stocks.size} 种颜色",
                style = MaterialTheme.typography.labelMedium.tnum(),
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary
            )
        }
        if (stocks.isEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = "还没有带余量的耗材，入库后这里会按颜色显示库存。",
                style = MaterialTheme.typography.bodyMedium,
                color = scheme.onSurfaceVariant
            )
            return@Column
        }
        val maxGrams = remember(stocks) { stocks.maxOf { it.remainingGrams }.coerceAtLeast(1L) }
        val rows = remember(stocks) { stocks.chunked(COLOR_STOCK_COLUMNS) }
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            rows.forEach { row ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    row.forEach { stock ->
                        ColorStockColumn(
                            stock = stock,
                            fraction = (stock.remainingGrams.toFloat() / maxGrams).coerceIn(0f, 1f),
                            onClick = { onColorClick(stock.name) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    repeat(COLOR_STOCK_COLUMNS - row.size) {
                        Spacer(Modifier.weight(1f))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = "竖条以最多颜色为 100% · 点按查看详情 · 多色卷不计入",
            style = MaterialTheme.typography.labelSmall,
            color = scheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ColorStockColumn(
    stock: ColorStock,
    fraction: Float,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape(14.dp)
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val barColor = remember(stock.hex, isDark, scheme.onSurface, scheme.onSurfaceVariant) {
        filamentDisplayColor(
            hex = stock.hex,
            isDark = isDark,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
    }
    Surface(
        onClick = onClick,
        shape = shape,
        color = scheme.surface,
        border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
        modifier = modifier.semantics {
            contentDescription =
                "${stock.name}色，${stock.rolls} 卷，剩余 ${Formatters.gramsToKgUpToTwoDecimalsWithUnit(stock.remainingGrams)}，点击查看颜色库存详情"
        }
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp, vertical = 10.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Box(
                modifier = Modifier
                    .width(COLOR_STOCK_BAR_WIDTH)
                    .height(COLOR_STOCK_BAR_HEIGHT)
                    .clip(RoundedCornerShape(999.dp))
                    .background(scheme.surfaceContainer),
                contentAlignment = Alignment.BottomCenter
            ) {
                if (fraction > 0f) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .fillMaxHeight(fraction.coerceAtLeast(0.10f))
                            .clip(RoundedCornerShape(999.dp))
                            .background(barColor)
                            .border(
                                width = 0.5.dp,
                                color = scheme.outline.copy(alpha = if (isDark) 0.35f else 0.25f),
                                shape = RoundedCornerShape(999.dp)
                            )
                    )
                }
            }
            Spacer(Modifier.height(7.dp))
            Text(
                text = stock.name,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "${stock.rolls}卷",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = scheme.onSurfaceVariant,
                maxLines = 1
            )
            Text(
                text = Formatters.gramsToKgUpToTwoDecimalsWithUnit(stock.remainingGrams),
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
                maxLines = 1
            )
        }
    }
}

/* ────────────────────────── 价格走势 ────────────────────────── */

@Composable
private fun PriceCarouselHeader() {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 4.dp, start = 4.dp, end = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "价格走势",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() }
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
        WorkshopCard(cornerRadius = 20.dp) {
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
    val scheme = MaterialTheme.colorScheme
    WorkshopCard(modifier = modifier, cornerRadius = 22.dp) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(4.dp)
                .background(color)
        )
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = spec.displayName,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${money(spec.latestCentsPerKg)}/kg",
                    style = MaterialTheme.typography.titleLarge.tnum(),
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
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = scheme.onSurfaceVariant
            )

            if (axis.labels.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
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
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = scheme.outlineVariant.copy(alpha = 0.7f)
                )
                Spacer(Modifier.height(10.dp))
                Surface(
                    onClick = onOpenPurchases,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 48.dp)
                        .semantics {
                            contentDescription =
                                "查看 ${spec.displayName} 的采购记录，共 ${spec.purchases.size} 笔"
                        },
                    shape = RoundedCornerShape(12.dp),
                    color = scheme.surfaceContainer
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 48.dp)
                            .padding(horizontal = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Outlined.ReceiptLong,
                            contentDescription = null,
                            tint = scheme.primary,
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
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            color = scheme.onSurfaceVariant
                        )
                        Spacer(Modifier.width(2.dp))
                        Icon(
                            imageVector = Icons.Outlined.ChevronRight,
                            contentDescription = null,
                            tint = scheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun PriceChangeLabel(changePercent: Int, hasChange: Boolean) {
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
            style = MaterialTheme.typography.labelSmall.tnum(),
            color = color,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1
        )
    }
}

/* ────────────────────────── 格式化 ────────────────────────── */

internal fun money(cents: Long): String = Formatters.centsToYuanWithSymbol(cents)

internal fun kgAxis(value: Double): String =
    if (value >= 10.0) {
        "${value.roundToInt()} kg"
    } else {
        "${(Math.round(value * 10) / 10.0)} kg"
    }

internal fun barKgText(value: Double): String {
    val grams = (value * 1000).roundToInt()
    return if (grams < 1000) {
        "$grams g"
    } else {
        "${(grams / 100).toDouble() / 10} kg"
    }
}

internal fun moneyAxis(cents: Double): String {
    val value = cents.roundToLong()
    return if (value % 100 == 0L) "¥${value / 100}" else money(value)
}

/**
 * 预测性返回全屏表面缩放比例（Google Android Design Motion 规范：100% → 90%）。
 */
internal fun predictiveBackScale(progress: Float): Float =
    1f - 0.10f * progress.coerceIn(0f, 1f)

/**
 * 预测性返回预览圆角（0dp → 24dp，体现表面脱离屏幕边缘的视觉提示）。
 */
internal fun predictiveBackCornerDp(progress: Float): Float =
    24f * progress.coerceIn(0f, 1f)

/**
 * 预测性返回水平偏移系数（最多位移宽度的 5%，保留边缘边距）。
 */
internal fun predictiveBackTranslationFactor(progress: Float, swipeFromLeft: Boolean): Float {
    val p = progress.coerceIn(0f, 1f)
    return if (swipeFromLeft) 0.05f * p else -0.05f * p
}
