package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.InventoryItemEntity
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.roundToInt
import kotlin.math.roundToLong

private fun percentOf(part: Long, total: Long): Int =
    if (total <= 0) 0 else ((part.toDouble() / total) * 100).roundToInt().coerceIn(0, 100)

/**
 * 最大余数法：把各项占比取整成整数且保证合计正好 100%，
 * 避免出现 62% + 17% + 12% + 10% = 101% 这类看起来矛盾的数字。
 */
private fun allocatePercents(values: List<Long>): List<Int> {
    val total = values.sum()
    if (total <= 0) return values.map { 0 }
    val exact = values.map { it.toDouble() * 100 / total }
    val percents = exact.map { kotlin.math.floor(it).toInt() }.toMutableList()
    val remainder = 100 - percents.sum()
    exact.indices.sortedByDescending { exact[it] - percents[it] }
        .take(remainder.coerceAtLeast(0))
        .forEach { percents[it] += 1 }
    return percents
}

/** 数据页的时间范围筛选，[months] 为 0 表示不限月份。 */
enum class StatsRange(val label: String, val months: Int) {
    LAST_3("3 个月", 3),
    LAST_6("6 个月", 6),
    LAST_12("12 个月", 12),
    ALL("全部", 0)
}

/** 单个月份的使用与采购汇总。 */
data class MonthlyUsage(
    val month: YearMonth,
    val axisLabel: String,
    val usageGrams: Long,
    val usageCostCents: Long,
    val usageByShare: Map<String, Long>,
    val costByShare: Map<String, Long>,
    val purchaseGrams: Long,
    val purchaseAmountCents: Long,
    val purchaseRolls: Int
) {
    val fullLabel: String get() = "${month.year} 年 ${month.monthValue} 月"

    val hasAny: Boolean
        get() = usageGrams > 0 || purchaseRolls > 0
}

/** 占比维度中的一项（品类或品牌）。 */
data class CategoryShare(
    val name: String,
    val grams: Long,
    val costCents: Long,
    val sharePercent: Int
)

/** 某品类的单月购入均价。 */
data class PricePoint(
    val month: YearMonth,
    val centsPerKg: Long,
    val axisLabel: String
)

/** 同一品类的购入价格变化。 */
data class CategoryPriceTrend(
    val name: String,
    val points: List<PricePoint>,
    val firstCentsPerKg: Long,
    val latestCentsPerKg: Long,
    val changePercent: Int,
    val purchaseGrams: Long,
    val purchaseAmountCents: Long
) {
    val hasChange: Boolean get() = points.size >= 2
}

/** 库存结构里的一行：某种状态的卷数、剩余重量与卷数占比。 */
data class StatusSlice(
    val status: MaterialStatus,
    val rolls: Int,
    val grams: Long,
    val percent: Int
)

/**
 * 当前库存结构与可用性。
 *
 * 各状态的卷数 / 重量存成以 [MaterialStatus] 为键的 Map，展示顺序直接取枚举声明顺序——
 * 将来增加第五种状态时，这里不用改，页面会自动多出一行（颜色等展示细节由编译器强制补齐）。
 */
data class StockBreakdown(
    val totalRolls: Int = 0,
    val totalGrams: Long = 0,
    val remainingGrams: Long = 0,
    val estimatedValueCents: Long = 0,
    val rollsByStatus: Map<MaterialStatus, Int> = emptyMap(),
    val gramsByStatus: Map<MaterialStatus, Long> = emptyMap(),
    val discardedValueCents: Long = 0,
    /** 按近 90 天消耗速度估算的可用天数，无消耗时为 null */
    val daysOfStock: Int? = null
) {
    /** 按枚举声明顺序排好的结构行，占比合计正好 100% */
    val slices: List<StatusSlice>
        get() {
            val ordered = MaterialStatus.entries
            val percents = allocatePercents(ordered.map { rolls(it).toLong() })
            return ordered.mapIndexed { index, status ->
                StatusSlice(
                    status = status,
                    rolls = rolls(status),
                    grams = grams(status),
                    percent = percents[index]
                )
            }
        }

    fun rolls(status: MaterialStatus): Int = rollsByStatus[status] ?: 0

    fun grams(status: MaterialStatus): Long = gramsByStatus[status] ?: 0L

    val discardedRolls: Int get() = rolls(MaterialStatus.DISCARDED)
    val discardedGrams: Long get() = grams(MaterialStatus.DISCARDED)

    /** 废弃剩余重量占全部入库重量的比例，作为损耗率 */
    val discardLossPercent: Int get() = percentOf(discardedGrams, totalGrams)
}

/** 数据页一次计算得到的全部统计结果。 */
data class UsageSummary(
    val months: List<MonthlyUsage> = emptyList(),
    val lastMonth: MonthlyUsage? = null,
    val previousMonth: MonthlyUsage? = null,
    val shares: List<CategoryShare> = emptyList(),
    val shareDimensionLabel: String = "品类",
    val priceTrends: List<CategoryPriceTrend> = emptyList(),
    val stock: StockBreakdown = StockBreakdown(),
    val totalUsageGrams: Long = 0,
    val totalUsageCostCents: Long = 0,
    val totalPurchaseGrams: Long = 0,
    val totalPurchaseAmountCents: Long = 0,
    val totalPurchaseRolls: Int = 0,
    val averageCentsPerKg: Long = 0,
    val hasData: Boolean = false
) {
    /** 上月相对上上月的用量环比，上上月无消耗时为 null（无法计算） */
    val lastMonthGrowthPercent: Int?
        get() {
            val previous = previousMonth?.usageGrams ?: 0
            val current = lastMonth?.usageGrams ?: 0
            if (previous <= 0) return null
            return ((current - previous) * 100.0 / previous).roundToInt()
        }

    val totalUsageKgLabel: String get() = Formatters.gramsToKg(totalUsageGrams)
}

/**
 * 使用量与采购量统计。
 *
 * 应用没有单独记录「领用流水」，使用量只能由「单卷重量 − 剩余重量」反推；
 * 为了让使用量能落到具体月份，这里把每卷的已用克数按「入库日期 → 今天」的天数
 * 线性摊分到它跨越的每个月份（界面标注为「估算」）。采购数据直接来自入库记录，不做摊分。
 */
object UsageStats {

    // 可用天数按近 90 天的消耗速度估算
    private const val RECENT_WINDOW_DAYS = 90L

    // 「全部」最多回看 24 个月，避免图表与表格被超长历史挤扁
    private const val MAX_ALL_MONTHS = 24

    /** 品类筛选项：取自库存中实际出现过的耗材种类，按名称排序。 */
    fun categoryOptions(items: List<InventoryItemEntity>): List<String> =
        items.asSequence()
            .map { it.typeName }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()

    fun analyze(
        items: List<InventoryItemEntity>,
        today: LocalDate,
        range: StatsRange,
        category: String?
    ): UsageSummary {
        val scoped = if (category.isNullOrBlank()) {
            items
        } else {
            items.filter { it.typeName == category }
        }
        if (scoped.isEmpty()) return UsageSummary()

        val currentMonth = YearMonth.from(today)
        // 已限定某个品类时，占比维度改为品牌，否则品类占比只剩一项
        val shareKey: (InventoryItemEntity) -> String = if (category.isNullOrBlank()) {
            { item -> item.typeName }
        } else {
            { item -> item.brandName }
        }

        val buckets = HashMap<YearMonth, MonthBucket>()
        val priceBuckets = HashMap<PriceBucketKey, LongArray>()
        val recentWindowStart = today.minusDays(RECENT_WINDOW_DAYS - 1)

        var recentUsageGrams = 0.0
        var totalUsageGrams = 0L
        var totalUsageCost = 0.0
        var totalPurchaseGrams = 0L
        var totalPurchaseAmount = 0L
        var totalPurchaseRolls = 0

        for (item in scoped) {
            val unitWeight = item.unitWeightGrams.coerceAtLeast(1)
            val purchaseDate = parseDate(item.inboundDate) ?: today
            val purchaseMonth = YearMonth.from(purchaseDate)

            // 采购侧：完全按入库记录归月，不做任何估算
            buckets.bucket(purchaseMonth).apply {
                purchaseGrams += item.unitWeightGrams.toLong()
                purchaseAmountCents += item.unitPriceCents.toLong()
                purchaseRolls += 1
            }
            priceBuckets.getOrPut(PriceBucketKey(item.typeName, purchaseMonth)) { LongArray(2) }
                .let { bucket ->
                    bucket[0] += item.unitWeightGrams.toLong()
                    bucket[1] += item.unitPriceCents.toLong()
                }

            totalPurchaseGrams += item.unitWeightGrams.toLong()
            totalPurchaseAmount += item.unitPriceCents.toLong()
            totalPurchaseRolls += 1

            val usedGrams = (item.unitWeightGrams - item.remainingGrams).coerceAtLeast(0)
            totalUsageGrams += usedGrams.toLong()
            if (usedGrams <= 0) continue

            val usedCost = usedGrams.toDouble() * item.unitPriceCents / unitWeight
            totalUsageCost += usedCost

            // 入库日期晚于今天（手工改错日期）时从今天开始摊分，避免出现负窗口
            val startDate = if (purchaseDate.isAfter(today)) today else purchaseDate
            val totalDays = ChronoUnit.DAYS.between(startDate, today) + 1
            recentUsageGrams += usedGrams.toDouble() *
                overlapDays(startDate, today, recentWindowStart, today) / totalDays

            var month = YearMonth.from(startDate)
            while (!month.isAfter(currentMonth)) {
                val overlap = overlapDays(
                    startDate,
                    today,
                    month.atDay(1),
                    month.atEndOfMonth()
                )
                if (overlap > 0) {
                    val share = overlap / totalDays
                    val bucket = buckets.bucket(month)
                    val key = shareKey(item)
                    bucket.usageGrams += usedGrams * share
                    bucket.usageCostCents += usedCost * share
                    bucket.usageByShare[key] = (bucket.usageByShare[key] ?: 0.0) + usedGrams * share
                    bucket.costByShare[key] = (bucket.costByShare[key] ?: 0.0) + usedCost * share
                }
                month = month.plusMonths(1)
            }
        }

        val monthKeys = monthKeysFor(range, currentMonth, buckets.keys)
        val crossYear = monthKeys.first().year != monthKeys.last().year
        val months = monthKeys.map { month ->
            monthUsage(month, buckets[month], crossYear)
        }

        val shares = buildShares(months)
        val priceTrends = buildPriceTrends(priceBuckets, monthKeys.toSet(), crossYear)
        val stock = buildStock(scoped, recentUsageGrams)

        return UsageSummary(
            months = months,
            lastMonth = monthUsage(currentMonth.minusMonths(1), buckets[currentMonth.minusMonths(1)], crossYear),
            previousMonth = monthUsage(currentMonth.minusMonths(2), buckets[currentMonth.minusMonths(2)], crossYear),
            shares = shares,
            shareDimensionLabel = if (category.isNullOrBlank()) "品类" else "品牌",
            priceTrends = priceTrends,
            stock = stock,
            totalUsageGrams = totalUsageGrams,
            totalUsageCostCents = totalUsageCost.roundToLong(),
            totalPurchaseGrams = totalPurchaseGrams,
            totalPurchaseAmountCents = totalPurchaseAmount,
            totalPurchaseRolls = totalPurchaseRolls,
            averageCentsPerKg = if (totalPurchaseGrams > 0) {
                totalPurchaseAmount * 1000 / totalPurchaseGrams
            } else {
                0
            },
            hasData = true
        )
    }

    private fun monthKeysFor(
        range: StatsRange,
        currentMonth: YearMonth,
        dataMonths: Set<YearMonth>
    ): List<YearMonth> {
        val earliest = dataMonths.minOrNull()
        val start = when {
            range.months > 0 -> currentMonth.minusMonths(range.months - 1L)
            earliest != null -> maxOf(earliest, currentMonth.minusMonths(MAX_ALL_MONTHS - 1L))
            else -> currentMonth
        }
        val safeStart = if (start.isAfter(currentMonth)) currentMonth else start
        return buildList {
            var month = safeStart
            while (!month.isAfter(currentMonth)) {
                add(month)
                month = month.plusMonths(1)
            }
        }
    }

    private fun monthUsage(
        month: YearMonth,
        bucket: MonthBucket?,
        crossYear: Boolean
    ): MonthlyUsage = MonthlyUsage(
        month = month,
        axisLabel = axisLabel(month, crossYear),
        usageGrams = bucket?.usageGrams?.roundToLong() ?: 0L,
        usageCostCents = bucket?.usageCostCents?.roundToLong() ?: 0L,
        usageByShare = bucket?.usageByShare.orEmpty().mapValues { it.value.roundToLong() },
        costByShare = bucket?.costByShare.orEmpty().mapValues { it.value.roundToLong() },
        purchaseGrams = bucket?.purchaseGrams ?: 0L,
        purchaseAmountCents = bucket?.purchaseAmountCents ?: 0L,
        purchaseRolls = bucket?.purchaseRolls ?: 0
    )

    private fun buildShares(months: List<MonthlyUsage>): List<CategoryShare> {
        val grams = LinkedHashMap<String, Long>()
        val cost = HashMap<String, Long>()
        for (month in months) {
            month.usageByShare.forEach { (name, value) ->
                grams[name] = (grams[name] ?: 0L) + value
            }
            month.costByShare.forEach { (name, value) ->
                cost[name] = (cost[name] ?: 0L) + value
            }
        }
        val total = grams.values.sum()
        if (total <= 0) return emptyList()
        val sorted = grams.entries.sortedByDescending { it.value }
        val percents = allocatePercents(sorted.map { it.value })

        return sorted.mapIndexed { index, entry ->
            CategoryShare(
                name = entry.key,
                grams = entry.value,
                costCents = cost[entry.key] ?: 0L,
                sharePercent = percents[index].coerceIn(0, 100)
            )
        }
    }

    private fun buildPriceTrends(
        priceBuckets: Map<PriceBucketKey, LongArray>,
        months: Set<YearMonth>,
        crossYear: Boolean
    ): List<CategoryPriceTrend> {
        val points = HashMap<String, MutableList<PricePoint>>()
        val grams = HashMap<String, Long>()
        val amount = HashMap<String, Long>()

        for ((key, value) in priceBuckets) {
            if (key.month !in months || value[0] <= 0) continue
            points.getOrPut(key.category) { mutableListOf() }.add(
                PricePoint(
                    month = key.month,
                    // 购入均价换算成「分 / kg」，与界面展示的「元/kg」同口径
                    centsPerKg = value[1] * 1000 / value[0],
                    axisLabel = axisLabel(key.month, crossYear)
                )
            )
            grams[key.category] = (grams[key.category] ?: 0L) + value[0]
            amount[key.category] = (amount[key.category] ?: 0L) + value[1]
        }

        return points.map { (name, list) ->
            val sorted = list.sortedBy { it.month }
            val first = sorted.first().centsPerKg
            val latest = sorted.last().centsPerKg
            CategoryPriceTrend(
                name = name,
                points = sorted,
                firstCentsPerKg = first,
                latestCentsPerKg = latest,
                changePercent = if (first > 0) {
                    ((latest - first) * 100.0 / first).roundToInt()
                } else {
                    0
                },
                purchaseGrams = grams[name] ?: 0L,
                purchaseAmountCents = amount[name] ?: 0L
            )
        }.sortedByDescending { it.purchaseAmountCents }
    }

    private fun buildStock(items: List<InventoryItemEntity>, recentUsageGrams: Double): StockBreakdown {
        val rolls = HashMap<MaterialStatus, Int>()
        val grams = HashMap<MaterialStatus, Long>()
        var totalGrams = 0L
        var remainingGrams = 0L

        for (item in items) {
            val status = MaterialStatus.fromStorage(item.status)
            rolls[status] = (rolls[status] ?: 0) + 1
            grams[status] = (grams[status] ?: 0L) + item.remainingGrams.toLong()
            totalGrams += item.unitWeightGrams.toLong()
            remainingGrams += item.remainingGrams.toLong()
        }

        val dailyUsage = recentUsageGrams / RECENT_WINDOW_DAYS
        return StockBreakdown(
            totalRolls = items.size,
            totalGrams = totalGrams,
            remainingGrams = remainingGrams,
            estimatedValueCents = estimateValueCents(items),
            rollsByStatus = rolls,
            gramsByStatus = grams,
            discardedValueCents = estimateValueCents(
                items.filter { MaterialStatus.fromStorage(it.status) == MaterialStatus.DISCARDED }
            ),
            daysOfStock = if (dailyUsage > 0) {
                (remainingGrams / dailyUsage).roundToInt().coerceAtLeast(0)
            } else {
                null
            }
        )
    }

    /**
     * 估算价值（分）：单卷价值 = 单价 × 剩余克数 ÷ 单卷克数，按 4 位小数四舍五入后累加。
     * 与库存页「估算价值」保持同一口径，两页数字必须一致。
     */
    private fun estimateValueCents(items: List<InventoryItemEntity>): Long {
        var scaled = 0L // 单位：1/10000 分
        for (item in items) {
            if (item.unitWeightGrams <= 0) continue
            val numerator = item.unitPriceCents.toLong() * item.remainingGrams * 10_000L
            scaled += (numerator * 2 + item.unitWeightGrams) / (2L * item.unitWeightGrams)
        }
        return (scaled + 5_000) / 10_000
    }

    // 跨年时用「26/11」，同一年只用「11 月」，避免坐标轴出现重复月份
    private fun axisLabel(month: YearMonth, crossYear: Boolean): String = if (crossYear) {
        "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
    } else {
        "${month.monthValue} 月"
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    /** 两个日期区间的重叠天数，无重叠返回 0。 */
    private fun overlapDays(
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        segmentStart: LocalDate,
        segmentEnd: LocalDate
    ): Double {
        val start = if (rangeStart.isAfter(segmentStart)) rangeStart else segmentStart
        val end = if (rangeEnd.isBefore(segmentEnd)) rangeEnd else segmentEnd
        if (end.isBefore(start)) return 0.0
        return (ChronoUnit.DAYS.between(start, end) + 1).toDouble()
    }

    private class MonthBucket {
        var usageGrams = 0.0
        var usageCostCents = 0.0
        val usageByShare = HashMap<String, Double>()
        val costByShare = HashMap<String, Double>()
        var purchaseGrams = 0L
        var purchaseAmountCents = 0L
        var purchaseRolls = 0
    }

    private data class PriceBucketKey(val category: String, val month: YearMonth)

    private fun HashMap<YearMonth, MonthBucket>.bucket(month: YearMonth): MonthBucket =
        getOrPut(month) { MonthBucket() }
}
