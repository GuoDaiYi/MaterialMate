package com.materialmate.app.ui.stats

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.InventoryPoint
import com.materialmate.app.domain.LedgerEntry
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.StackedBarChart
import java.time.YearMonth
import kotlin.math.roundToLong

internal fun LazyListScope.expenseLedger(stats: DataStats, selection: String?, onSelect: (String?) -> Unit) {
    val selected = stats.buckets.firstOrNull { it.fullLabel == selection }
    item {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            StatBlock(Modifier.weight(1f), "采购支出", money(stats.totalPurchaseAmountCents), "${stats.totalPurchaseRolls} 卷 · 按入库日期")
            StatBlock(Modifier.weight(1f), "消耗成本", money(stats.totalUsageCostCents),
                if (stats.estimateSharePercent > 0) "含历史估算" else "按耗材用量折算")
        }
    }
    item {
        SectionCard("花销走势", "点击柱子查看对应明细 · 两项金额分别统计") {
            val labels = stats.buckets.map { it.label }
            val index = selected?.let(stats.buckets::indexOf)
            StackedBarChart(labels, listOf(ChartSeries("采购支出", MaterialTheme.colorScheme.primary,
                stats.buckets.map { it.purchaseAmountCents.toDouble() })), ::axisMoney, ::axisMoney,
                height = 124.dp, emptyText = "这段时间没有采购支出", selectedIndex = index,
                onSelect = { onSelect(stats.buckets[it].fullLabel) })
            Text("消耗成本", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.tertiary)
            StackedBarChart(labels, listOf(ChartSeries("消耗成本", MaterialTheme.colorScheme.tertiary,
                stats.buckets.map { it.usageCostCents.toDouble() })), ::axisMoney, ::axisMoney,
                height = 124.dp, emptyText = "这段时间没有消耗成本", selectedIndex = index,
                onSelect = { onSelect(stats.buckets[it].fullLabel) })
        }
    }
    val rows = stats.ledger.expenses.filter { selected == null || it.date in selected.start..selected.end }
    ledgerRows("花销明细", selected?.fullLabel, onSelect, rows, showCost = true,
        note = if (selected?.estimated == true || (selected == null && stats.buckets.any { it.estimated })) {
            "趋势与合计含历史估算；估算没有逐笔记录。"
        } else null)
}

internal fun LazyListScope.stockLedger(stats: DataStats, selection: InventoryPoint?, onSelect: (String?) -> Unit) {
    val rows = stats.ledger.stock.filter { selection?.month == null || YearMonth.from(it.date) == selection.month }
    ledgerRows("库存变更记录", selection?.fullLabel, onSelect, rows, showCost = false,
        note = "按日期排序 · 日末库存由当前余量和已记录变更倒推。")
}

private fun LazyListScope.ledgerRows(
    title: String, selection: String?, onSelect: (String?) -> Unit, rows: List<LedgerEntry>,
    showCost: Boolean, note: String?
) {
    item {
        SectionCard(title, note) {
            if (selection != null) TextButton(onClick = { onSelect(null) }) { Text("$selection · 显示全部") }
            if (rows.isEmpty()) EmptyHint("这段时间没有逐笔记录")
        }
    }
    itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
        Column {
            if (index == 0 || rows[index - 1].date != row.date) {
                Text(row.date.toString(), style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                if (!showCost) row.balanceGrams?.let {
                    Text("推算日末库存 · ${Formatters.gramsToKgWithUnit(it)}", style = MaterialTheme.typography.labelSmall)
                }
            }
            val name = when (row.kind) {
                null -> if (showCost) "采购" else "入库"
                ConsumptionKind.CONSUME -> "消耗"
                ConsumptionKind.ADJUST -> "调整"
                ConsumptionKind.DISCARD -> "废弃"
                ConsumptionKind.REMOVE -> "删除"
                ConsumptionKind.RESTORE -> "恢复"
            }
            DetailRow("$name · ${row.material}", row.detail,
                if (showCost) money(row.amountCents ?: 0) else "${if (row.gramsDelta > 0) "+" else ""}${row.gramsDelta} g")
        }
    }
}

internal fun LazyListScope.priceLedger(
    stats: DataStats, specSelection: String?, selection: String?,
    onSpec: (String) -> Unit, onSelect: (String?) -> Unit
) {
    val specs = stats.ledger.prices.keys.sortedBy { it.displayName }
    val spec = specs.firstOrNull { specId(it) == specSelection } ?: specs.firstOrNull()
    val rows = stats.ledger.prices[spec].orEmpty()
    val selectedIndex = rows.indexOfFirst { it.record.id == selection }.takeIf { it >= 0 }
    item {
        SectionCard("购入价格", "同品牌、种类、子项和单卷重量 · 颜色不参与分组") {
            if (spec == null) {
                EmptyHint("这段时间没有采购记录")
            } else {
                var expanded by remember { mutableStateOf(false) }
                TextButton(onClick = { expanded = true }) { Text("${spec.displayName} ▾") }
                DropdownMenu(expanded, onDismissRequest = { expanded = false }) {
                    specs.forEach { option ->
                        DropdownMenuItem(text = { Text(option.displayName) }, onClick = {
                            onSpec(specId(option))
                            expanded = false
                        })
                    }
                }
                val latest = rows.last().centsPerRoll
                val previous = rows.getOrNull(rows.lastIndex - 1)?.centsPerRoll
                Text("最新 ${money(latest)}/卷", style = MaterialTheme.typography.titleLarge)
                Text(if (previous == null) "只有一笔记录，暂无涨跌对比" else
                    "上次 ${money(previous)}/卷 · ${when {
                        latest > previous -> "上涨 ${money(latest - previous)}"
                        latest < previous -> "下降 ${money(previous - latest)}"
                        else -> "持平"
                    }}", style = MaterialTheme.typography.bodySmall)
                MultiLineChart(rows.map { "${it.date.monthValue}/${it.date.dayOfMonth}" },
                    listOf(ChartSeries("单卷价", MaterialTheme.colorScheme.primary, rows.map { it.centsPerRoll.toDouble() })),
                    ::axisMoney, height = 150.dp, selectedIndex = selectedIndex,
                    onSelect = { onSelect(rows[it].record.id) })
                Text("元/卷 · 按采购顺序排列 · 点击节点查看记录", style = MaterialTheme.typography.labelSmall)
            }
        }
    }
    if (rows.isEmpty()) return
    item {
        SectionCard("采购价格明细") {
            if (selectedIndex != null) TextButton(onClick = { onSelect(null) }) { Text("显示全部记录") }
        }
    }
    val visible = selectedIndex?.let { listOf(rows[it]) } ?: rows.asReversed()
    itemsIndexed(visible, key = { _, row -> row.record.id }) { _, row ->
        val units = row.centsPerKg?.let { " · ${money(it)}/kg" }.orEmpty()
        val imported = if (row.record.imported) " · 旧库存导入" else ""
        DetailRow("${row.date} · ${row.record.rolls} 卷", "${row.record.colorName}$units$imported",
            "${money(row.centsPerRoll)}/卷")
    }
}

private fun specId(spec: SpecKey): String = listOf(spec.brandName, spec.typeName, spec.subtypeName)
    .joinToString("") { "${it.length}:$it" } + spec.unitWeightGrams

@Composable
private fun DetailRow(title: String, detail: String, value: String) {
    Surface(shape = MaterialTheme.shapes.medium, color = MaterialTheme.colorScheme.surfaceVariant) {
        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.bodyMedium)
                if (detail.isNotBlank()) Text(detail, style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
        }
    }
}

private fun money(cents: Long): String = Formatters.centsToYuanWithSymbol(cents)
private fun axisMoney(cents: Double): String = if (cents.roundToLong() % 100 == 0L) {
    "¥${cents.roundToLong() / 100}"
} else money(cents.roundToLong())
