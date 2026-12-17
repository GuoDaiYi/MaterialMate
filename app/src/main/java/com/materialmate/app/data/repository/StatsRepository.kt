package com.materialmate.app.data.repository

import com.materialmate.app.data.local.dao.DailyUsageRow
import com.materialmate.app.data.local.dao.StatsDao
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.BucketUsageDetail
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.ColorStock
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.ColorStockRoll
import com.materialmate.app.domain.ColorStockSpec
import com.materialmate.app.domain.ColorUsage
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.ConsumptionOverview
import com.materialmate.app.domain.DataBucket
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.PurchaseEntry
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.StatsEngine
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageDetail
import com.materialmate.app.domain.buildColorRunways
import com.materialmate.app.domain.usageComparison
import kotlinx.coroutines.flow.Flow
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.floor
import kotlin.math.roundToLong

/** Small, bounded home snapshot: aggregates only, never the raw ledger. */
data class StatsHome(
    val trend: DataStats,
    val todayGrams: Long,
    val todayCostCents: Long
)

/**
 * One local day's real consumption aggregate (`usage_daily`): grams used and
 * the cost converted with each ledger row's own unit price.
 *
 * Shared by the data page's trend window and the consume page's top
 * 「今日消耗」card, so both surfaces always show the same number.
 */
data class TodayUsage(
    val grams: Long,
    val costCents: Long
)

/**
 * SQL-first read side for the data page (v5).
 *
 * Fresh installs have no pre-ledger history to estimate, so every displayed
 * number comes from real ledger rows or the current inventory. The hot path
 * reads a handful of daily aggregate rows; detail rows are fetched only when
 * the user opens one bucket or one color. Nothing here observes full tables.
 */
class StatsRepository(private val dao: StatsDao) {

    fun observeRevision(): Flow<Long> = dao.observeRevision()

    /** Loads only today's aggregate row; never materialises individual logs. */
    suspend fun loadTodayUsage(today: LocalDate): TodayUsage {
        val rows = dao.dailyUsage(today.toString(), today.toString())
        return TodayUsage(
            grams = rows.sumOf { it.grams },
            costCents = rows.sumOf { it.costCents }
        )
    }

    suspend fun loadHome(range: StatsRange, today: LocalDate): StatsHome {
        val window = resolveWindow(range, today)
        val start = window.buckets.first().start.toString()
        val end = window.buckets.last().end.toString()
        val daily = dao.dailyUsage(start, end)
        val buckets = if (window.daily) {
            val byDate = daily.associateBy { it.businessDate }
            window.buckets.map { bucket ->
                val row = byDate[bucket.start.toString()]
                bucket.copy(
                    usageGrams = row?.grams ?: 0L,
                    usageCostCents = row?.costCents ?: 0L
                )
            }
        } else {
            val byMonth = HashMap<YearMonth, MutableList<DailyUsageRow>>()
            daily.forEach { row ->
                parseDate(row.businessDate)?.let { date ->
                    byMonth.getOrPut(YearMonth.from(date)) { mutableListOf() } += row
                }
            }
            window.buckets.map { bucket ->
                val rows = byMonth[YearMonth.from(bucket.start)].orEmpty()
                bucket.copy(
                    usageGrams = rows.sumOf { it.grams },
                    usageCostCents = rows.sumOf { it.costCents }
                )
            }
        }
        val totalGrams = buckets.sumOf { it.usageGrams }
        val totalCost = buckets.sumOf { it.usageCostCents }

        val prices = loadPrices(today)
        val colorStocks = buildColorStocks()
        val overview = buildOverview(
            range = range,
            window = window,
            today = today,
            totalGrams = totalGrams,
            totalCostCents = totalCost,
            colorStocks = colorStocks
        )
        val stats = DataStats(
            range = range,
            buckets = buckets,
            bucketDaily = window.daily,
            totalUsageGrams = totalGrams,
            totalUsageCostCents = totalCost,
            colorStocks = colorStocks,
            priceSpecs = prices,
            hasData = true,
            overview = overview
        )
        // The last bucket of a monthly window is month-to-date, not "today".
        // Always ask for today's own day row.
        val todayUsage = loadTodayUsage(today)
        return StatsHome(
            trend = stats,
            todayGrams = todayUsage.grams,
            todayCostCents = todayUsage.costCents
        )
    }

    /**
     * v5.2 方案 B「消耗总览」的派生指标，全部来自有界聚合查询：
     * 上期总量取上一等长窗口的 `usage_daily` 合计；颜色用量按窗口内的 `consumption_log`
     * 分组（最多十几行）；「最先见底」固定按最近 30 天速度，用当前颜色库存与近 30 天的
     * 按色用量估算。不读取逐笔流水，也不把全库库存 / 流水载入内存。
     */
    private suspend fun buildOverview(
        range: StatsRange,
        window: StatsWindow,
        today: LocalDate,
        totalGrams: Long,
        totalCostCents: Long,
        colorStocks: List<ColorStock>
    ): ConsumptionOverview {
        val start = window.buckets.first().start
        val end = window.buckets.last().end
        val windowDays = (ChronoUnit.DAYS.between(start, end) + 1).coerceAtLeast(1)

        val previousGrams = previousWindow(range, start)?.let { (previousStart, previousEnd) ->
            dao.dailyUsage(previousStart.toString(), previousEnd.toString()).sumOf { it.grams }
        }
        val comparison = usageComparison(totalGrams, previousGrams)

        val usageRows = dao.colorUsageRows(start.toString(), end.toString())
        val labels = dao.colorLabelHexes().associate { it.name to it.hex }
        val percents = allocatePercents(usageRows.map { it.grams })
        val colorUsages = usageRows.mapIndexed { index, row ->
            ColorUsage(
                name = row.colorName.trim().ifBlank { "未标注颜色" },
                grams = row.grams,
                sharePercent = percents[index],
                hexes = resolveColorHexes(row.colorName, labels)
            )
        }

        // 「最先见底」固定按最近 30 天速度估算，不随顶部窗口切换（短窗口波动太大）。
        val last30Start = today.minusDays(29)
        val usage30 = dao.colorUsageRows(last30Start.toString(), today.toString())
            .map { it.colorName to it.grams }
        val runways = buildColorRunways(colorStocks, usage30, today)

        return ConsumptionOverview(
            averageDailyGrams = totalGrams / windowDays,
            averageDailyCostCents = totalCostCents / windowDays,
            comparison = comparison,
            colorUsages = colorUsages,
            runways = runways
        )
    }

    /**
     * 当前窗口紧邻的上一等长窗口（闭区间）：
     * 按天窗口向前平移同样天数；按月窗口向前平移同样月份数、结束于当前首日前一天。
     * 自动范围 / 无法确定跨度的范围不参与对比（返回 null）。
     */
    private fun previousWindow(range: StatsRange, currentStart: LocalDate): Pair<LocalDate, LocalDate>? {
        val days = range.days
        if (days != null) {
            val previousEnd = currentStart.minusDays(1)
            return previousEnd.minusDays(days - 1) to previousEnd
        }
        val months = range.months ?: return null
        val previousStart = YearMonth.from(currentStart).minusMonths(months.toLong()).atDay(1)
        return previousStart to currentStart.minusDays(1)
    }

    /**
     * Loads only the rows inside one opened bucket. For a 30-day window this is
     * at most a month of data; for a year it is on demand rather than retained
     * by every refresh.
     */
    suspend fun loadBucketUsage(bucket: DataBucket): BucketUsageDetail {
        val rows = dao.bucketUsageRows(bucket.start.toString(), bucket.end.toString())
        var grams = 0L
        var cost = 0L
        val details = rows.map { row ->
            val used = -row.gramsDelta.toLong()
            val costCents = (used.toDouble() * row.unitPriceCents /
                row.unitWeightGrams.coerceAtLeast(1)).roundToLong()
            grams += used
            cost += costCents
            val hexes = row.itemColorName?.let { itemColor ->
                ColorSpec.fromItem(
                    itemColor,
                    row.itemColorHexes.orEmpty(),
                    row.itemColorHex.orEmpty()
                ).hexes
            }.orEmpty()
            UsageDetail(
                key = "log-${row.id}",
                occurredAt = row.occurredAt,
                kind = ConsumptionKind.fromStorage(row.kind),
                material = materialLabel(
                    row.brandName,
                    row.typeName,
                    row.subtypeName,
                    row.colorName,
                    row.unitWeightGrams
                ),
                colorName = row.colorName,
                detail = row.detail,
                grams = used,
                costCents = costCents,
                estimated = false,
                hexes = hexes
            )
        }
        return BucketUsageDetail(
            label = bucket.label,
            fullLabel = bucket.fullLabel,
            start = bucket.start,
            end = bucket.end,
            usageGrams = grams,
            usageCostCents = cost,
            estimatedGrams = 0L,
            rows = details
        )
    }

    /** Loads one color's detail on demand, using the same share/value rules as the dashboard. */
    suspend fun loadColorDetail(name: String): ColorStockDetail? {
        val stock = buildColorStocks().firstOrNull { it.name == name } ?: return null
        // The DAO selects only rolls with exactly one roll_color row whose
        // normalised name equals `name`; no parsing of legacy snapshot columns
        // happens here, so roll_color is the single authority.
        val items = dao.inStockByColor(name)
        if (items.isEmpty()) return null
        val specs = items.groupBy { SpecKey(it.brandName, it.typeName, it.subtypeName, it.unitWeightGrams) }
            .map { (key, group) ->
                ColorStockSpec(
                    displayName = key.displayName,
                    rolls = group.size,
                    remainingGrams = group.sumOf { it.remainingGrams.toLong() }
                )
            }
            .sortedWith(compareByDescending<ColorStockSpec> { it.remainingGrams }.thenBy { it.displayName })
        return ColorStockDetail(
            name = stock.name,
            hex = stock.hex,
            rolls = stock.rolls,
            remainingGrams = stock.remainingGrams,
            sharePercent = stock.sharePercent,
            valueCents = estimateValueCents(items),
            specs = specs,
            items = items.map { item ->
                ColorStockRoll(
                    itemId = item.id,
                    ticketNo = item.ticketNo,
                    brandName = item.brandName,
                    typeName = item.typeName,
                    subtypeName = item.subtypeName,
                    unitWeightGrams = item.unitWeightGrams,
                    remainingGrams = item.remainingGrams,
                    unitPriceCents = item.unitPriceCents,
                    inboundDate = item.inboundDate,
                    status = MaterialStatus.fromStorage(item.status),
                    valueCents = estimateValueCents(listOf(item))
                )
            }
        )
    }

    private suspend fun loadPrices(today: LocalDate): List<SpecPrice> {
        val history = dao.allPurchases()
            .mapNotNull { record ->
                val date = parseDate(record.inboundDate) ?: return@mapNotNull null
                if (date > today) return@mapNotNull null
                PurchaseEntry(date, record)
            }
            .groupBy { entry ->
                SpecKey(
                    entry.record.brandName,
                    entry.record.typeName,
                    entry.record.subtypeName,
                    entry.record.unitWeightGrams
                )
            }
            .mapValues { (_, entries) ->
                entries.sortedWith(
                    compareBy<PurchaseEntry> { it.date }
                        .thenBy { it.record.recordedAt }
                        .thenBy { it.record.id }
                )
            }
        return history
            .map { (key, entries) -> StatsEngine.buildSpecPrice(key, entries) }
            .sortedWith(
                compareByDescending<SpecPrice> { it.latestDate ?: LocalDate.MIN }
                    .thenBy { it.displayName }
            )
    }

    private suspend fun buildColorStocks(): List<ColorStock> {
        val grouped = LinkedHashMap<String, ColorAcc>()
        for (row in dao.colorAggregates()) {
            // The SQL already restricts to rolls with exactly one roll_color
            // row; keep the explicit cardinality guard so a fake/older DAO can
            // never leak a multi-colour roll into colour stock either.
            if (row.componentCount != 1) continue
            val name = row.colorName.trim()
            if (name.isEmpty()) continue
            val hex = row.colorHex
            val existing = grouped[name]
            if (existing == null) {
                grouped[name] = ColorAcc(hex, row.rolls, row.grams)
            } else {
                existing.rolls += row.rolls
                existing.grams += row.grams
            }
        }
        val ordered = grouped.entries.sortedWith(
            compareByDescending<Map.Entry<String, ColorAcc>> { it.value.grams }
                .thenByDescending { it.value.rolls }
                .thenBy { it.key }
        )
        val percents = allocatePercents(ordered.map { it.value.grams })
        return ordered.mapIndexed { index, (name, acc) ->
            ColorStock(
                name = name,
                hex = acc.hex,
                rolls = acc.rolls,
                remainingGrams = acc.grams,
                sharePercent = percents[index]
            )
        }
    }

    private data class StatsWindow(val buckets: List<DataBucket>, val daily: Boolean)

    private data class ColorAcc(val hex: String, var rolls: Int, var grams: Long)

    private suspend fun resolveWindow(range: StatsRange, today: LocalDate): StatsWindow {
        if (range != StatsRange.AUTO) {
            return if (range.isDaily) {
                val days = range.days ?: 1L
                val start = today.minusDays(days - 1)
                StatsWindow(
                    buckets = (0 until days.toInt()).map { offset ->
                        dailyBucket(start.plusDays(offset.toLong()))
                    },
                    daily = true
                )
            } else {
                val months = range.months ?: 12
                val last = YearMonth.from(today)
                val first = last.minusMonths((months - 1).toLong())
                val crossYear = first.year != last.year
                StatsWindow(
                    buckets = (0 until months).map { offset ->
                        monthBucket(first.plusMonths(offset.toLong()), today, crossYear)
                    },
                    daily = false
                )
            }
        }
        val earliest = dao.earliestActivityDate()?.let(::parseDate)
        val firstDate = earliest?.takeIf { !it.isAfter(today) } ?: today.minusDays(29)
        val span = ChronoUnit.DAYS.between(firstDate, today).coerceAtLeast(0) + 1
        return if (span <= 45) {
            StatsWindow(
                buckets = (0 until span.toInt()).map { offset ->
                    dailyBucket(firstDate.plusDays(offset.toLong()))
                },
                daily = true
            )
        } else {
            val firstMonth = YearMonth.from(firstDate)
            val lastMonth = YearMonth.from(today)
            val total = ChronoUnit.MONTHS.between(firstMonth, lastMonth).toInt() + 1
            val visible = total.coerceAtMost(60)
            val visibleFirst = lastMonth.minusMonths((visible - 1).toLong())
            val crossYear = visibleFirst.year != lastMonth.year
            StatsWindow(
                buckets = (0 until visible).map { offset ->
                    monthBucket(visibleFirst.plusMonths(offset.toLong()), today, crossYear)
                },
                daily = false
            )
        }
    }

    private fun dailyBucket(date: LocalDate) = DataBucket(
        label = "${date.monthValue}/${date.dayOfMonth}",
        fullLabel = "${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日",
        start = date,
        end = date
    )

    private fun monthBucket(month: YearMonth, today: LocalDate, crossYear: Boolean) = DataBucket(
        label = if (crossYear) {
            "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
        } else {
            "${month.monthValue} 月"
        },
        fullLabel = "${month.year} 年 ${month.monthValue} 月",
        start = month.atDay(1),
        end = minOf(month.atEndOfMonth(), today)
    )

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    private fun materialLabel(brand: String, type: String, subtype: String, color: String, grams: Int): String {
        val typePart = if (subtype.isBlank()) type else "$type $subtype"
        return "$brand · $typePart $color ${Formatters.gramsToKg(grams)} kg"
    }

    private fun estimateValueCents(items: List<InventoryItemEntity>): Long {
        var scaled = 0L
        for (item in items) {
            if (item.unitWeightGrams <= 0) continue
            val numerator = item.unitPriceCents.toLong() * item.remainingGrams * 10_000L
            scaled += (numerator * 2 + item.unitWeightGrams) / (2L * item.unitWeightGrams)
        }
        return (scaled + 5_000) / 10_000
    }

    private fun allocatePercents(values: List<Long>): List<Int> {
        val total = values.sum()
        if (total <= 0) return values.map { 0 }
        val exact = values.map { it.toDouble() * 100 / total }
        val percents = exact.map { floor(it).toInt() }.toMutableList()
        val remainder = 100 - percents.sum()
        exact.indices.sortedByDescending { exact[it] - percents[it] }
            .take(remainder.coerceAtLeast(0))
            .forEach { percents[it] += 1 }
        return percents
    }
}

private val HEX_COLOR_NAME = Regex("^#[0-9a-fA-F]{6}([0-9a-fA-F]{2})?$")

/**
 * 把消耗流水里的颜色快照名称解析成真实线材色 HEX 列表（v5.2 方案 B「用在哪」/「最先见底」）。
 *
 * - 单色字典名（如「黑」）→ 对应 HEX；
 * - 多色（如「红/金」）→ 按 `/` 拆分后逐个解析，顺序与名称一致；
 * - 自定义色的名称本身就是 HEX（如 `#8E24AA` 或 `#8E24AA/#D4AF37`）→ 直接使用；
 * - 任何一段无法解析（例如历史被改名 / 删除的字典色）→ 返回空列表，界面用中性色兜底，
 *   不拿半个颜色冒充多色。
 *
 * @param labels 颜色字典的 名称 → HEX 映射；大小写与首尾空白在函数内归一化。
 */
internal fun resolveColorHexes(colorName: String, labels: Map<String, String>): List<String> {
    val parts = colorName.split('/').map { it.trim() }.filter { it.isNotEmpty() }
    if (parts.isEmpty()) return emptyList()
    val normalized = labels.entries.associate { it.key.trim().lowercase() to it.value.trim() }
    val resolved = parts.map { part ->
        if (HEX_COLOR_NAME.matches(part)) part.uppercase() else normalized[part.lowercase()]
    }
    if (resolved.any { it.isNullOrBlank() }) return emptyList()
    return resolved.filterNotNull().map { it.trim().uppercase() }
}
