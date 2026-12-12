package com.materialmate.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.StackedBarChart
import com.materialmate.app.ui.components.chartPalette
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

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun ConsumptionTrendCard(
    range: StatsRange,
    trend: com.materialmate.app.domain.DataStats,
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
                Text(
                    text = Formatters.gramsToKgWithUnit(trend.totalUsageGrams),
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Bold
                )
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

            val useKg = trend.totalUsageGrams >= 1000
            val values = trend.buckets.map {
                if (useKg) it.usageGrams / 1000.0 else it.usageGrams.toDouble()
            }
            val average = values.average()
            StackedBarChart(
                labels = trend.buckets.map { it.label },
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
                color = palette[(spec.displayName.hashCode() and Int.MAX_VALUE) % palette.size],
                modifier = Modifier.fillParentMaxWidth(0.9f)
            )
        }
    }
}

@Composable
private fun PriceSpecCard(
    spec: SpecPrice,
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

            if (spec.points.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                MultiLineChart(
                    labels = spec.points.map { it.monthLabel },
                    series = listOf(
                        ChartSeries(
                            name = "元/kg",
                            color = color,
                            values = spec.points.map { it.centsPerKg.toDouble() }
                        )
                    ),
                    axisText = ::moneyAxis,
                    height = 132.dp
                )
            }
        }
    }
}

@Composable
private fun PriceChangeLabel(changePercent: Int, hasChange: Boolean) {
    if (!hasChange) {
        Text(
            text = "首次采购",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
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
            fontWeight = FontWeight.SemiBold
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
