package com.materialmate.app.ui.stats

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.di.AppContainer
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.ReplenishSuggestion
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.StatsTab
import com.materialmate.app.ui.components.ChartLegend
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.DonutSlice
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.StackedShareBar
import com.materialmate.app.ui.components.chartPalette
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StatsScreen(
    container: AppContainer,
    snackbarHostState: SnackbarHostState
) {
    val viewModel: StatsViewModel = viewModel(factory = StatsViewModel.factory(container))
    val state by viewModel.state.collectAsStateWithLifecycle()
    val palette = chartPalette()
    var expenseSelection by rememberSaveable(state.range, state.category) { mutableStateOf<String?>(null) }
    var stockSelection by rememberSaveable(state.category) { mutableStateOf<String?>(null) }
    var specSelection by rememberSaveable(state.range, state.category) { mutableStateOf<String?>(null) }
    var priceSelection by rememberSaveable(state.range, state.category) { mutableStateOf<String?>(null) }
    val listStates = remember {
        listOf(LazyListState(), LazyListState(), LazyListState())
    }

    LaunchedEffect(Unit) { viewModel.refreshDate() }
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.refreshDate() }
    LaunchedEffect(state.message) {
        state.message?.let { message ->
            snackbarHostState.showSnackbar(message)
            viewModel.consumeMessage()
        }
    }

    Column(modifier = Modifier.fillMaxSize()) {
        StatsFilterHeader(
            tab = state.tab,
            range = state.range,
            category = state.category,
            categories = state.stats?.categories.orEmpty(),
            onTabChange = viewModel::onTabChange,
            onRangeChange = viewModel::onRangeChange,
            onCategoryChange = viewModel::onCategoryChange
        )

        val stats = state.stats
        when {
            stats == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator()
            }

            !stats.hasData -> StatsEmptyState()

            else -> LazyColumn(
                state = listStates[state.tab.ordinal],
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                when (state.tab) {
                    StatsTab.CONSUMPTION -> expenseLedger(stats, expenseSelection) { expenseSelection = it }
                    StatsTab.PURCHASE -> priceLedger(stats, specSelection, priceSelection, {
                        specSelection = it
                        priceSelection = null
                    }) { priceSelection = it }
                    StatsTab.INVENTORY -> inventoryItems(stats, palette, stockSelection) { stockSelection = it }
                }
                item { DataNote(stats) }
            }
        }
    }
}

/* ────────────────────────── 顶部筛选 ────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StatsFilterHeader(
    tab: StatsTab,
    range: StatsRange,
    category: String?,
    categories: List<String>,
    onTabChange: (StatsTab) -> Unit,
    onRangeChange: (StatsRange) -> Unit,
    onCategoryChange: (String?) -> Unit
) {
    Surface(color = MaterialTheme.colorScheme.surface) {
        Column {
            TabRow(
                selectedTabIndex = StatsTab.displayOrder.indexOf(tab),
                containerColor = MaterialTheme.colorScheme.surface
            ) {
                StatsTab.displayOrder.forEach { option ->
                    Tab(
                        selected = option == tab,
                        onClick = { onTabChange(option) },
                        text = {
                            Text(
                                text = option.label,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = if (option == tab) FontWeight.SemiBold else FontWeight.Normal
                            )
                        }
                    )
                }
            }
            // 库存是当前快照，不需要时间范围；只在消耗 / 采购页展示。
            if (tab != StatsTab.INVENTORY) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        StatsRange.entries.forEach { option ->
                            FilterChip(
                                selected = option == range,
                                onClick = { onRangeChange(option) },
                                label = { Text(option.label) }
                            )
                        }
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(
                        start = 16.dp,
                        end = 16.dp,
                        top = if (tab == StatsTab.INVENTORY) 8.dp else 2.dp,
                        bottom = 8.dp
                    ),
                verticalAlignment = Alignment.CenterVertically
            ) {
                CategoryFilterChip(
                    category = category,
                    categories = categories,
                    onSelect = onCategoryChange
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = if (category == null) "全部耗材" else category.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        }
    }
}

@Composable
private fun CategoryFilterChip(
    category: String?,
    categories: List<String>,
    onSelect: (String?) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        FilterChip(
            selected = category != null,
            onClick = { expanded = true },
            label = {
                Text(
                    text = category ?: "全部品类",
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.widthInMax()
                )
            },
            trailingIcon = {
                Icon(
                    imageVector = Icons.Filled.ArrowDropDown,
                    contentDescription = "选择品类",
                    modifier = Modifier.size(18.dp)
                )
            }
        )
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(
                text = { Text("全部品类") },
                onClick = {
                    onSelect(null)
                    expanded = false
                }
            )
            categories.forEach { name ->
                DropdownMenuItem(
                    text = { Text(name) },
                    onClick = {
                        onSelect(name)
                        expanded = false
                    }
                )
            }
        }
    }
}

/** 让「全部品类 / 具体品类」的筛选胶囊在窄屏也不会把时间范围挤出屏幕。 */
private fun Modifier.widthInMax(): Modifier = this.then(Modifier.width(84.dp))

/* ────────────────────────── 库存 ────────────────────────── */

private fun androidx.compose.foundation.lazy.LazyListScope.inventoryItems(
    stats: DataStats,
    palette: List<Color>,
    selection: String?,
    onSelect: (String?) -> Unit
) {
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBlock(
                modifier = Modifier.weight(1f),
                title = "当前库存",
                value = kgText(stats.currentStockGrams),
                caption = "${stats.currentRolls} 卷 · ${yuanText(stats.currentStockValueCents)}"
            )
            StatBlock(
                modifier = Modifier.weight(1f),
                title = "可用天数",
                value = stats.daysOfStock?.let { "约 $it 天" } ?: "—",
                caption = if (stats.daysOfStock == null) "近 30 天无消耗" else "按近 30 天速度"
            )
            StatBlock(
                modifier = Modifier.weight(1f),
                title = "周转",
                value = stats.turnoverPerYear?.let { "%.1f 次/年".format(it) } ?: "—",
                caption = "消耗 ÷ 平均库存"
            )
        }
    }

    item { InventoryTrendCard(stats, palette, selection, onSelect) }
    val selected = stats.inventoryTrend.points.firstOrNull { it.fullLabel == selection }
    stockLedger(stats, selected, onSelect)
    item { ReplenishCard(stats) }
    item { StockStructureCard(stats, palette) }
    item { AgingCard(stats) }
}

@Composable
private fun InventoryTrendCard(stats: DataStats, palette: List<Color>, selection: String?, onSelect: (String?) -> Unit) {
    val history = stats.inventoryTrend.points
    val forecast = stats.inventoryTrend.forecast
    val labels = history.map { it.label } + forecast.map { it.label }
    val historyValues = history.map { it.grams / 1000.0 } + List(forecast.size) { null }
    val forecastValues: List<Double?> = if (forecast.isEmpty()) {
        emptyList()
    } else {
        List((history.size - 1).coerceAtLeast(0)) { null } +
            listOfNotNull(history.lastOrNull()?.grams?.div(1000.0)) +
            forecast.map { it.grams / 1000.0 }
    }
    val depletion = stats.inventoryTrend.depletionDate

    SectionCard(
        title = "库存变化",
        subtitle = "月末库存 · 点击历史节点查看当月流水" +
            if (depletion != null) " · 预计 ${depletion.monthValue}/${depletion.dayOfMonth} 见底" else ""
    ) {
        if (labels.isEmpty()) {
            EmptyHint("暂无库存走势")
            return@SectionCard
        }
        val series = buildList {
            add(
                ChartSeries(
                    name = "历史库存",
                    color = palette.first(),
                    values = historyValues
                )
            )
            if (forecastValues.isNotEmpty()) {
                add(
                    ChartSeries(
                        name = "预测",
                        color = MaterialTheme.colorScheme.outline,
                        values = forecastValues,
                        dashed = true,
                        showDots = false
                    )
                )
            }
        }
        MultiLineChart(
            labels = labels,
            series = series,
            axisText = { kgAxis(it) },
            height = 190.dp,
            includeZero = true,
            selectedIndex = history.indexOfFirst { it.fullLabel == selection }.takeIf { it >= 0 },
            onSelect = { index -> history.getOrNull(index)?.let { onSelect(it.fullLabel) } }
        )
        Spacer(Modifier.height(8.dp))
        ChartLegend(
            items = listOf(
                DonutSlice("历史库存", 0.0, palette.first()),
                DonutSlice("按近 30 天速度预测", 0.0, MaterialTheme.colorScheme.outline)
            )
        )
    }
}

@Composable
private fun ReplenishCard(stats: DataStats) {
    SectionCard(
        title = "补货预警",
        subtitle = "按各规格近 30 天速度 · 只列 60 天内见底"
    ) {
        if (stats.replenishments.isEmpty()) {
            EmptyHint("暂无需要补货的规格")
            return@SectionCard
        }
        stats.replenishments.forEach { item ->
            ReplenishRow(item)
        }
    }
}

@Composable
private fun ReplenishRow(item: ReplenishSuggestion) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = item.name,
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = "剩 ${item.remainingGrams} g · 可用 ${item.daysLeft} 天",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        if (item.daysLeft <= 14) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = MaterialTheme.colorScheme.tertiaryContainer,
                contentColor = MaterialTheme.colorScheme.onTertiaryContainer
            ) {
                Text(
                    text = "${item.daysLeft} 天",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                )
            }
            Spacer(Modifier.width(6.dp))
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "建议 ${item.rolls} 卷",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = FontWeight.SemiBold
            )
            Text(
                text = yuanText(item.estimatedCostCents),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun StockStructureCard(stats: DataStats, palette: List<Color>) {
    val statuses = MaterialStatus.entries
    val segments = statuses.mapNotNull { status ->
        val rolls = stats.rollsByStatus[status] ?: 0
        if (rolls <= 0) null else DonutSlice(status.label, rolls.toDouble(), palette[status.ordinal % palette.size])
    }
    SectionCard(
        title = "库存结构",
        subtitle = "共 ${stats.currentRolls} 卷 · 剩余 ${kgText(stats.currentStockGrams)}"
    ) {
        if (segments.isEmpty()) {
            EmptyHint("暂无库存")
            return@SectionCard
        }
        StackedShareBar(segments = segments)
        Spacer(Modifier.height(10.dp))
        statuses.forEach { status ->
            val rolls = stats.rollsByStatus[status] ?: 0
            if (rolls <= 0) return@forEach
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(Modifier.size(8.dp).background(palette[status.ordinal % palette.size], CircleShape))
                Spacer(Modifier.width(8.dp))
                Text(
                    text = status.label,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "$rolls 卷",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(48.dp),
                    textAlign = TextAlign.End
                )
                Text(
                    text = kgText(stats.gramsByStatus[status] ?: 0L),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.width(64.dp),
                    textAlign = TextAlign.End
                )
            }
        }
    }
}

@Composable
private fun AgingCard(stats: DataStats) {
    SectionCard(
        title = "库龄",
        subtitle = "未拆封超过 60 天"
    ) {
        if (stats.aging.unopenedRolls == 0) {
            EmptyHint("暂无库龄过长的未拆封耗材")
        } else {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = Icons.Outlined.WarningAmber,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.tertiary,
                    modifier = Modifier.size(18.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${stats.aging.unopenedRolls} 卷未拆封超过 60 天",
                        style = MaterialTheme.typography.bodySmall,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "${kgText(stats.aging.grams)} · 估值 ${yuanText(stats.aging.valueCents)} · 建议优先使用",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

/* ────────────────────────── 通用 ────────────────────────── */

@Composable
internal fun StatBlock(
    modifier: Modifier = Modifier,
    title: String,
    value: String,
    caption: String
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = value,
                style = MaterialTheme.typography.titleMedium,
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

@Composable
internal fun SectionCard(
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
            subtitle?.let {
                Spacer(Modifier.height(2.dp))
                Text(
                    text = it,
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
internal fun EmptyHint(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(vertical = 10.dp)
    )
}

@Composable
private fun StatsEmptyState() {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            imageVector = Icons.Outlined.BarChart,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(48.dp)
        )
        Spacer(Modifier.height(10.dp))
        Text(
            text = "暂无统计数据",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold
        )
        Spacer(Modifier.height(4.dp))
        Text(
            text = "先在入库页登记耗材，数据会实时汇总到这里",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center
        )
    }
}

@Composable
private fun DataNote(stats: DataStats) {
    val lines = buildList {
        if (stats.ledgerStartLabel == null) {
            add("尚未产生消耗流水：当前消耗量由「单卷重量 − 剩余重量」按入库日期线性摊分估算。")
        } else {
            add(
                "消耗流水自 ${stats.ledgerStartLabel} 开始记录，此后为实际克数；此前月份仍按剩余量线性摊分估算" +
                    if (stats.estimateSharePercent > 0) "（本窗口约 ${stats.estimateSharePercent}% 为估算）" else ""
            )
        }
        add("时间范围默认「自动」：按已有记录自动收窄或拉长窗口；记录跨度 ≤ 45 天按天、更长按月。")
        add("采购按入库日期归期，删除库存不删除采购记录；旧数据只能导入升级时仍存在的单卷。库存历史为推算，可能受旧流水缺失和资料修改影响。")
    }
    Text(
        text = lines.joinToString("\n"),
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
}

/* ────────────────────────── 格式化 ────────────────────────── */

private fun kgText(grams: Long): String = Formatters.gramsToKgWithUnit(grams)

private fun yuanText(cents: Long): String = Formatters.centsToYuanWithSymbol(cents)

private fun kgAxis(value: Double): String =
    if (value >= 10.0) {
        "${value.roundToInt()} kg"
    } else {
        "${(Math.round(value * 10) / 10.0)} kg"
    }
