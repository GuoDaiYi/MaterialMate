package com.materialmate.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.automirrored.outlined.TrendingDown
import androidx.compose.material.icons.automirrored.outlined.TrendingFlat
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.CategoryPriceTrend
import com.materialmate.app.domain.CategoryShare
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.MonthlyUsage
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.StockBreakdown
import com.materialmate.app.domain.UsageSummary
import com.materialmate.app.ui.components.ChartLegend
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.DonutSlice
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.ShareDonut
import com.materialmate.app.ui.components.StackedBarChart
import com.materialmate.app.ui.components.StackedShareBar
import com.materialmate.app.ui.components.chartPalette
import kotlin.math.roundToLong

/** 趋势图纵轴口径：使用重量或使用金额。 */
private enum class TrendMetric(val label: String) {
    USAGE_GRAMS("使用量"),
    USAGE_COST("使用金额")
}

// 价格对比表的固定列宽
private val PRICE_CELL_WIDTH = 62.dp
private val CHANGE_CELL_WIDTH = 52.dp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    var metric by rememberSaveable { mutableStateOf(TrendMetric.USAGE_GRAMS) }

    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    val summary = state.summary

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, top = 8.dp, end = 16.dp, bottom = 24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        if (!summary.hasData) {
            item { StatsEmptyState() }
        } else {
            item { LastMonthCard(summary = summary, label = state.lastMonthLabel) }

            item { KpiGrid(summary = summary) }

            item {
                StatsFilterBar(
                    range = state.range,
                    category = state.category,
                    categories = state.categories,
                    onRangeChange = viewModel::onRangeChange,
                    onCategoryChange = viewModel::onCategoryChange
                )
            }

            item { StockStructureCard(stock = summary.stock) }

            item {
                TrendCard(
                    summary = summary,
                    metric = metric,
                    onMetricChange = { metric = it }
                )
            }

            item { ShareCard(summary = summary) }

            item { PriceTrendCard(summary = summary) }

            item { MonthlyTableCard(summary = summary) }

            item {
                Text(
                    text = "使用量由「单卷重量 − 剩余重量」反推，并按每卷「入库日期 → 今天」的天数" +
                        "线性摊分到各月，属估算值，会随剩余量变化重算；采购量与采购金额直接取自入库记录。",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

/* ────────────────────────── 上月概览 ────────────────────────── */

@Composable
private fun LastMonthCard(summary: UsageSummary, label: String) {
    val last = summary.lastMonth
    val growth = summary.lastMonthGrowthPercent

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "上月耗材使用",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = label,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                growth?.let { GrowthChip(percent = it) }
            }

            Spacer(Modifier.height(14.dp))

            Row {
                MetricBlock(
                    value = kgWithUnit(last?.usageGrams ?: 0L),
                    label = "使用量",
                    modifier = Modifier.weight(1f)
                )
                MetricBlock(
                    value = Formatters.centsToYuanWithSymbol(last?.usageCostCents ?: 0L),
                    label = "使用金额",
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            Spacer(Modifier.height(10.dp))

            Text(
                text = "当月采购 ${last?.purchaseRolls ?: 0} 卷 · " +
                    kgWithUnit(last?.purchaseGrams ?: 0L) + " · " +
                    Formatters.centsToYuanWithSymbol(last?.purchaseAmountCents ?: 0L),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

@Composable
private fun MetricBlock(value: String, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier) {
        Text(
            text = value,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/** 用量环比：上升用暖赭、下降用松绿，与「涨 / 跌」的直觉一致。 */
@Composable
private fun GrowthChip(percent: Int) {
    val up = percent > 0
    val container = when {
        percent > 0 -> MaterialTheme.colorScheme.tertiaryContainer
        percent < 0 -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surfaceVariant
    }
    val content = when {
        percent > 0 -> MaterialTheme.colorScheme.onTertiaryContainer
        percent < 0 -> MaterialTheme.colorScheme.onPrimaryContainer
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
    Surface(shape = RoundedCornerShape(999.dp), color = container, contentColor = content) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = when {
                    percent > 0 -> Icons.AutoMirrored.Outlined.TrendingUp
                    percent < 0 -> Icons.AutoMirrored.Outlined.TrendingDown
                    else -> Icons.AutoMirrored.Outlined.TrendingFlat
                },
                contentDescription = null,
                modifier = Modifier.size(14.dp)
            )
            Spacer(Modifier.width(4.dp))
            Text(
                text = if (up || percent < 0) "环比 ${if (up) "+" else ""}$percent%" else "环比持平",
                style = MaterialTheme.typography.labelSmall
            )
        }
    }
}

/* ────────────────────────── 关键指标 ────────────────────────── */

@Composable
private fun KpiGrid(summary: UsageSummary) {
    val stock = summary.stock
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiCard(
                title = "累计消耗",
                value = kgWithUnit(summary.totalUsageGrams),
                caption = "折合 ${Formatters.centsToYuanWithSymbol(summary.totalUsageCostCents)}",
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "累计采购",
                value = Formatters.centsToYuanWithSymbol(summary.totalPurchaseAmountCents),
                caption = "${summary.totalPurchaseRolls} 卷 · 均价 " +
                    "${Formatters.centsToYuanWithSymbol(summary.averageCentsPerKg)}/kg",
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            KpiCard(
                title = "库存估值",
                value = Formatters.centsToYuanWithSymbol(stock.estimatedValueCents),
                caption = "剩余 ${kgWithUnit(stock.remainingGrams)}",
                modifier = Modifier.weight(1f)
            )
            KpiCard(
                title = "库存可用",
                value = stock.daysOfStock?.let { "约 $it 天" } ?: "—",
                caption = if (stock.daysOfStock == null) "近 90 天无消耗" else "按近 90 天消耗速度",
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun KpiCard(
    title: String,
    value: String,
    caption: String,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = caption,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

/* ────────────────────────── 筛选 ────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsFilterBar(
    range: StatsRange,
    category: String?,
    categories: List<String>,
    onRangeChange: (StatsRange) -> Unit,
    onCategoryChange: (String?) -> Unit
) {
    Column {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            StatsRange.entries.forEach { option ->
                FilterChip(
                    selected = option == range,
                    onClick = { onRangeChange(option) },
                    label = { Text(option.label) }
                )
            }
        }

        Spacer(Modifier.height(8.dp))

        var expanded by remember { mutableStateOf(false) }
        ExposedDropdownMenuBox(
            expanded = expanded,
            onExpandedChange = { expanded = it }
        ) {
            OutlinedTextField(
                value = category ?: "全部品类",
                onValueChange = {},
                readOnly = true,
                singleLine = true,
                label = { Text("品类") },
                trailingIcon = {
                    ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded)
                },
                modifier = Modifier
                    .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                    .fillMaxWidth()
            )
            ExposedDropdownMenu(
                expanded = expanded,
                onDismissRequest = { expanded = false }
            ) {
                DropdownMenuItem(
                    text = { Text("全部品类") },
                    onClick = {
                        onCategoryChange(null)
                        expanded = false
                    }
                )
                categories.forEach { name ->
                    DropdownMenuItem(
                        text = { Text(name) },
                        onClick = {
                            onCategoryChange(name)
                            expanded = false
                        }
                    )
                }
            }
        }
    }
}

/* ────────────────────────── 库存结构 ────────────────────────── */

@Composable
private fun StockStructureCard(stock: StockBreakdown) {
    val scheme = MaterialTheme.colorScheme
    val slices = stock.slices
    SectionCard(
        title = "库存结构",
        subtitle = "共 ${stock.totalRolls} 卷 · 入库 ${kgWithUnit(stock.totalGrams)}"
    ) {
        StackedShareBar(
            segments = slices.map { slice ->
                DonutSlice(slice.status.label, slice.rolls.toDouble(), statusColor(slice.status))
            }
        )
        Spacer(Modifier.height(12.dp))
        slices.forEach { slice ->
            StructureRow(
                name = slice.status.label,
                detail = if (slice.grams > 0) {
                    "${slice.rolls} 卷 · ${kgWithUnit(slice.grams)}"
                } else {
                    "${slice.rolls} 卷"
                },
                percent = slice.percent,
                color = statusColor(slice.status)
            )
        }

        if (stock.discardedRolls > 0) {
            Spacer(Modifier.height(10.dp))
            HorizontalDivider(color = scheme.outlineVariant)
            Spacer(Modifier.height(10.dp))
            Text(
                text = "废弃损耗 ${kgWithUnit(stock.discardedGrams)}，折合 " +
                    "${Formatters.centsToYuanWithSymbol(stock.discardedValueCents)}，" +
                    "占入库总量 ${stock.discardLossPercent}%",
                style = MaterialTheme.typography.bodySmall,
                color = scheme.error
            )
        }
    }
}

/**
 * 状态 → 配色。新增耗材状态时这里会编译报错，强制补一个颜色，
 * 避免新状态在堆叠条里没有颜色可画。
 */
@Composable
private fun statusColor(status: MaterialStatus): Color = when (status) {
    MaterialStatus.UNOPENED -> MaterialTheme.colorScheme.primary
    MaterialStatus.IN_USE -> MaterialTheme.colorScheme.tertiary
    MaterialStatus.USED_UP -> MaterialTheme.colorScheme.outline
    MaterialStatus.DISCARDED -> MaterialTheme.colorScheme.error
}

@Composable
private fun StructureRow(
    name: String,
    detail: String,
    percent: Int,
    color: Color
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = color,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.size(8.dp)
        ) {}
        Spacer(Modifier.width(8.dp))
        Text(
            text = name,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.width(48.dp)
        )
        Text(
            text = detail,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = "$percent%",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/* ────────────────────────── 月度趋势 ────────────────────────── */

@Composable
private fun TrendCard(
    summary: UsageSummary,
    metric: TrendMetric,
    onMetricChange: (TrendMetric) -> Unit
) {
    val dimension = summary.shareDimensionLabel
    val selector: (MonthlyUsage) -> Map<String, Long> = when (metric) {
        TrendMetric.USAGE_GRAMS -> { month -> month.usageByShare }
        TrendMetric.USAGE_COST -> { month -> month.costByShare }
    }
    val toValue: (Long) -> Double = when (metric) {
        TrendMetric.USAGE_GRAMS -> { grams -> grams / 1000.0 }
        TrendMetric.USAGE_COST -> { cents -> cents / 100.0 }
    }
    val colorMap = chartColorMap(summary)
    val series = buildStackedSeries(
        months = summary.months,
        selector = selector,
        toValue = toValue,
        colorMap = colorMap,
        fallbackColor = MaterialTheme.colorScheme.outline
    )
    val unit = if (metric == TrendMetric.USAGE_GRAMS) "kg" else "元"

    SectionCard(
        title = "月度使用趋势",
        subtitle = "按${dimension}堆叠 · 单位：$unit · 估算"
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            TrendMetric.entries.forEach { option ->
                FilterChip(
                    selected = option == metric,
                    onClick = { onMetricChange(option) },
                    label = { Text(option.label) }
                )
            }
        }
        Spacer(Modifier.height(10.dp))
        StackedBarChart(
            labels = summary.months.map { it.axisLabel },
            series = series,
            axisText = { compactNumber(it) },
            totalText = { compactNumber(it) },
            emptyText = "该时间段没有消耗记录"
        )
        if (series.isNotEmpty()) {
            Spacer(Modifier.height(10.dp))
            ChartLegend(items = series.map { DonutSlice(it.name, 0.0, it.color) })
        }
    }
}

/**
 * 把按维度拆分的每月数值整理成堆叠柱的序列：取金额 / 用量前 6 项，
 * 其余合并为「其他」，全零序列不再绘制。
 */
private fun buildStackedSeries(
    months: List<MonthlyUsage>,
    selector: (MonthlyUsage) -> Map<String, Long>,
    toValue: (Long) -> Double,
    colorMap: Map<String, Color>,
    fallbackColor: Color
): List<ChartSeries> {
    val totals = LinkedHashMap<String, Long>()
    months.forEach { month ->
        selector(month).forEach { (name, value) ->
            totals[name] = (totals[name] ?: 0L) + value
        }
    }
    val ordered = totals.entries
        .filter { it.value > 0 }
        .sortedByDescending { it.value }
        .map { it.key }
    if (ordered.isEmpty()) return emptyList()

    // 用量大的排在柱子底部（先画），叠加顺序与阅读顺序一致
    val top = ordered.take(6)
    val rest = ordered.drop(6)
    val series = top.map { name ->
        ChartSeries(
            name = name,
            color = colorMap[name] ?: fallbackColor,
            values = months.map { month -> toValue(selector(month)[name] ?: 0L) }
        )
    }.toMutableList()

    if (rest.isNotEmpty()) {
        series += ChartSeries(
            name = "其他",
            color = fallbackColor,
            values = months.map { month ->
                toValue(rest.sumOf { selector(month)[it] ?: 0L })
            }
        )
    }
    return series.filter { entry -> entry.values.any { (it ?: 0.0) > 0.0 } }
}

/* ────────────────────────── 占比 ────────────────────────── */

@Composable
private fun ShareCard(summary: UsageSummary) {
    val palette = chartPalette()
    val shares = summary.shares
    val colorMap = chartColorMap(summary)

    SectionCard(
        title = "各${summary.shareDimensionLabel}使用占比",
        subtitle = "统计范围：${summary.months.firstOrNull()?.fullLabel ?: "—"} – " +
            "${summary.months.lastOrNull()?.fullLabel ?: "—"}"
    ) {
        if (shares.isEmpty()) {
            EmptyHint("该时间段没有消耗记录")
            return@SectionCard
        }

        val top = shares.take(6)
        val rest = shares.drop(6)
        val slices = top.map { share ->
            DonutSlice(
                name = share.name,
                value = share.grams.toDouble(),
                color = colorMap[share.name] ?: MaterialTheme.colorScheme.outline
            )
        }.toMutableList()
        if (rest.isNotEmpty()) {
            slices += DonutSlice(
                name = "其他",
                value = rest.sumOf { it.grams }.toDouble(),
                color = palette[6 % palette.size]
            )
        }

        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            ShareDonut(
                slices = slices,
                centerTitle = "总用量",
                centerValue = kgWithUnit(shares.sumOf { it.grams })
            )
        }

        Spacer(Modifier.height(12.dp))

        top.forEach { share ->
            ShareRow(
                share = share,
                color = colorMap[share.name] ?: MaterialTheme.colorScheme.outline
            )
        }
        if (rest.isNotEmpty()) {
            val grams = rest.sumOf { it.grams }
            val cost = rest.sumOf { it.costCents }
            ShareRow(
                share = CategoryShare(
                    name = "其他 ${rest.size} 项",
                    grams = grams,
                    costCents = cost,
                    sharePercent = rest.sumOf { it.sharePercent }
                ),
                color = palette[6 % palette.size]
            )
        }
    }
}

@Composable
private fun ShareRow(share: CategoryShare, color: Color) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            color = color,
            shape = RoundedCornerShape(999.dp),
            modifier = Modifier.size(8.dp)
        ) {}
        Spacer(Modifier.width(8.dp))
        Text(
            text = share.name,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        Text(
            text = kgWithUnit(share.grams),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.End,
            modifier = Modifier.width(78.dp),
            maxLines = 1
        )
        Text(
            text = "${share.sharePercent}%",
            style = MaterialTheme.typography.bodySmall,
            textAlign = TextAlign.End,
            modifier = Modifier.width(44.dp),
            maxLines = 1
        )
    }
}

/* ────────────────────────── 品类价格变化 ────────────────────────── */

@Composable
private fun PriceTrendCard(summary: UsageSummary) {
    val trends = summary.priceTrends.take(6)
    val axisMonths = summary.months
    val colorMap = chartColorMap(summary)

    SectionCard(
        title = "各品类购入均价变化",
        subtitle = "元/kg · 按当月入库记录加权平均"
    ) {
        if (trends.isEmpty()) {
            EmptyHint("该时间段没有采购记录")
            return@SectionCard
        }

        val series = trends.map { trend ->
            val byMonth = trend.points.associate { it.month to it.centsPerKg / 100.0 }
            ChartSeries(
                name = trend.name,
                color = colorMap[trend.name] ?: MaterialTheme.colorScheme.outline,
                values = axisMonths.map { byMonth[it.month] }
            )
        }

        MultiLineChart(
            labels = axisMonths.map { it.axisLabel },
            series = series,
            axisText = { compactNumber(it) }
        )

        Spacer(Modifier.height(10.dp))
        ChartLegend(items = series.map { DonutSlice(it.name, 0.0, it.color) })

        Spacer(Modifier.height(14.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Spacer(Modifier.height(8.dp))

        PriceHeaderRow()
        trends.forEach { trend ->
            PriceRow(trend = trend)
        }
    }
}

@Composable
private fun PriceHeaderRow() {
    Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            text = "品类",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f)
        )
        TableHeaderCell(text = "首次", modifier = Modifier.width(PRICE_CELL_WIDTH))
        TableHeaderCell(text = "最新", modifier = Modifier.width(PRICE_CELL_WIDTH))
        TableHeaderCell(text = "涨跌", modifier = Modifier.width(CHANGE_CELL_WIDTH))
    }
}

@Composable
private fun PriceRow(trend: CategoryPriceTrend) {
    val scheme = MaterialTheme.colorScheme
    val changeColor = when {
        !trend.hasChange -> scheme.onSurfaceVariant
        trend.changePercent > 0 -> scheme.tertiary
        trend.changePercent < 0 -> scheme.primary
        else -> scheme.onSurfaceVariant
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = trend.name,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
        PriceCell(Formatters.centsToYuan(trend.firstCentsPerKg), PRICE_CELL_WIDTH)
        PriceCell(Formatters.centsToYuan(trend.latestCentsPerKg), PRICE_CELL_WIDTH)
        Text(
            text = if (trend.hasChange) {
                "${if (trend.changePercent > 0) "+" else ""}${trend.changePercent}%"
            } else {
                "—"
            },
            style = MaterialTheme.typography.bodySmall,
            color = changeColor,
            textAlign = TextAlign.End,
            modifier = Modifier.width(CHANGE_CELL_WIDTH),
            maxLines = 1
        )
    }
}

@Composable
private fun PriceCell(text: String, width: Dp) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.End,
        modifier = Modifier.width(width),
        maxLines = 1
    )
}

/* ────────────────────────── 月度明细表 ────────────────────────── */

@Composable
private fun MonthlyTableCard(summary: UsageSummary) {
    val months = summary.months
    val totalUsage = months.sumOf { it.usageGrams }
    val totalCost = months.sumOf { it.usageCostCents }
    val totalPurchaseGrams = months.sumOf { it.purchaseGrams }
    val totalPurchaseAmount = months.sumOf { it.purchaseAmountCents }

    SectionCard(
        title = "月度明细",
        subtitle = "使用量单位为 kg 且为估算值；采购量与金额取自入库记录"
    ) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            TableHeaderCell(
                text = "月份",
                align = TextAlign.Start,
                modifier = Modifier.weight(1.05f)
            )
            TableHeaderCell(text = "用量", modifier = Modifier.weight(0.95f))
            TableHeaderCell(text = "使用金额", modifier = Modifier.weight(1.1f))
            TableHeaderCell(text = "采购量", modifier = Modifier.weight(0.95f))
            TableHeaderCell(text = "采购金额", modifier = Modifier.weight(1.1f))
        }
        Spacer(Modifier.height(6.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        months.forEach { month ->
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 5.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                TableBodyCell(
                    text = "${month.month.year}-${month.month.monthValue.toString().padStart(2, '0')}",
                    modifier = Modifier.weight(1.05f),
                    align = TextAlign.Start
                )
                TableBodyCell(
                    text = kgText(month.usageGrams),
                    modifier = Modifier.weight(0.95f)
                )
                TableBodyCell(
                    text = "¥${Formatters.centsToYuan(month.usageCostCents)}",
                    modifier = Modifier.weight(1.1f)
                )
                TableBodyCell(
                    text = kgText(month.purchaseGrams),
                    modifier = Modifier.weight(0.95f)
                )
                TableBodyCell(
                    text = "¥${Formatters.centsToYuan(month.purchaseAmountCents)}",
                    modifier = Modifier.weight(1.1f)
                )
            }
        }

        Spacer(Modifier.height(4.dp))
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = "小计",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1.05f)
            )
            TableBodyCell(
                text = kgText(totalUsage),
                modifier = Modifier.weight(0.95f),
                bold = true
            )
            TableBodyCell(
                text = "¥${Formatters.centsToYuan(totalCost)}",
                modifier = Modifier.weight(1.1f),
                bold = true
            )
            TableBodyCell(
                text = kgText(totalPurchaseGrams),
                modifier = Modifier.weight(0.95f),
                bold = true
            )
            TableBodyCell(
                text = "¥${Formatters.centsToYuan(totalPurchaseAmount)}",
                modifier = Modifier.weight(1.1f),
                bold = true
            )
        }
    }
}

@Composable
private fun TableHeaderCell(
    text: String,
    modifier: Modifier = Modifier,
    align: TextAlign = TextAlign.End
) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = align,
        modifier = modifier,
        maxLines = 1
    )
}

@Composable
private fun TableBodyCell(
    text: String,
    modifier: Modifier,
    align: TextAlign = TextAlign.End,
    bold: Boolean = false
) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        fontWeight = if (bold) FontWeight.SemiBold else FontWeight.Normal,
        textAlign = align,
        modifier = modifier,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis
    )
}

/* ────────────────────────── 通用 ────────────────────────── */

@Composable
private fun SectionCard(
    title: String,
    subtitle: String? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold
            )
            if (!subtitle.isNullOrBlank()) {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 12.dp)
    )
}

@Composable
private fun StatsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 64.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        Icon(
            imageVector = Icons.Outlined.BarChart,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp)
        )
        Text(text = "暂无统计数据", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "去「入库」登记耗材，这里会自动汇总使用与采购数据",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

/**
 * 系列色映射：按整份数据的使用量从大到小排一次序，再依次取色，
 * 趋势图、占比图、价格图共用同一份映射——同一品类在三张图里永远是同一个颜色，
 * 切换时间范围也不会变色（用量最大的那个固定拿到品牌主色）。
 */
@Composable
private fun chartColorMap(summary: UsageSummary): Map<String, Color> {
    val palette = chartPalette()
    val totals = LinkedHashMap<String, Long>()
    summary.months.forEach { month ->
        month.usageByShare.forEach { (name, value) ->
            totals[name] = (totals[name] ?: 0L) + value
        }
    }
    // 只有采购、没有消耗的品类也要有稳定颜色
    summary.priceTrends.forEach { trend ->
        if (!totals.containsKey(trend.name)) totals[trend.name] = 0L
    }
    val ordered = totals.entries
        .sortedWith(compareByDescending<Map.Entry<String, Long>> { it.value }.thenBy { it.key })
        .map { it.key }
    return remember(ordered, palette) {
        ordered.withIndex().associate { (index, name) -> name to palette[index % palette.size] }
    }
}

/** 统计口径的千克文案：按 10 g 取整（最多两位小数），避免出现 46.699 kg 这类长数字。 */
private fun kgText(grams: Long): String = Formatters.gramsToKg(((grams + 5) / 10) * 10)

private fun kgWithUnit(grams: Long): String = "${kgText(grams)} kg"

/** 坐标轴与柱顶数字：过千取整、其余最多两位小数，避免图内文字过长。 */
private fun compactNumber(value: Double): String {
    if (value <= 0.0) return "0"
    val decimals = when {
        value >= 100 -> 0
        value >= 10 -> 1
        else -> 2
    }
    val factor = when (decimals) {
        0 -> 1L
        1 -> 10L
        else -> 100L
    }
    val scaled = (value * factor).roundToLong()
    val whole = scaled / factor
    val frac = (scaled % factor).toInt()
    if (decimals == 0 || frac == 0) return whole.toString()
    val fracText = frac.toString().padStart(decimals, '0').trimEnd('0')
    return "$whole.$fracText"
}
