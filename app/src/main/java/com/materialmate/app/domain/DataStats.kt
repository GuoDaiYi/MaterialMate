package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeParseException
import java.time.temporal.ChronoUnit
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.roundToLong

/**
 * 数据页时间范围：默认「自动」，按记录数据的最早日期到今天自动决定窗口；
 * 另保留 7 天 / 30 天 / 3 个月 / 1 年四个手动窗口。
 */
enum class StatsRange(
    val label: String,
    val days: Long? = null,
    val months: Int? = null
) {
    AUTO("自动"),
    TODAY("1 天", days = 1),
    LAST_7_DAYS("7 天", days = 7),
    LAST_30_DAYS("30 天", days = 30),
    LAST_3_MONTHS("3 个月", months = 3),
    LAST_6_MONTHS("6 个月", months = 6),
    LAST_12_MONTHS("1 年", months = 12);

    val isDaily: Boolean get() = days != null

    /** 窗口天数，用于把「本期」折算成日均 / 年化。自动窗口由实际记录跨度决定。 */
    val windowDays: Long
        get() = days ?: (months ?: 1) * 30L

    companion object {
        /**
         * 数据页「消耗总览」可选的窗口（v5.2 方案 B）：7 天 / 30 天 / 3 个月 / 6 个月 / 1 年。
         *
         * 「1 天」已移除：当天消耗由消耗页最顶部的今日消耗看板承担，趋势不再重复展示。
         * [TODAY] 枚举保留仅为兼容旧统计引擎与既有测试，不在数据页界面上出现。
         */
        val consumptionTrendRanges = listOf(
            LAST_7_DAYS,
            LAST_30_DAYS,
            LAST_3_MONTHS,
            LAST_6_MONTHS,
            LAST_12_MONTHS
        )
    }
}

/** 一个统计桶：日视图是一天，月视图是一个月。 */
data class DataBucket(
    val label: String,
    val fullLabel: String,
    val start: LocalDate,
    val end: LocalDate,
    val usageGrams: Long = 0,
    val usageCostCents: Long = 0,
    val purchaseGrams: Long = 0,
    val purchaseAmountCents: Long = 0,
    val purchaseRolls: Int = 0,
    val estimated: Boolean = false
)

/**
 * 消耗趋势某个桶里的一条明细。
 *
 * - 真实流水：[occurredAt] 为事件时间，[kind] 为 CONSUME（消耗登记）或 ADJUST（调低余量）；
 * - 线性估算：[estimated] 为 true、[occurredAt] 与 [kind] 为 null，
 *   数值与桶里的估算口径完全一致（每卷每桶一行）。
 */
data class UsageDetail(
    val key: String,
    val occurredAt: Long?,
    val kind: ConsumptionKind?,
    val material: String,
    val colorName: String,
    val detail: String,
    val grams: Long,
    val costCents: Long,
    val estimated: Boolean,
    val hexes: List<String> = emptyList()
)

/**
 * 消耗趋势中一个柱条（某天或某月）的完整明细，与 [DataStats.buckets] 一一对应。
 * [rows] 先列真实流水（时间从新到旧），再列估算行；[usageGrams] / [usageCostCents]
 * 与该桶汇总值相等，[estimatedGrams] 是其中来自估算的克数。
 */
data class BucketUsageDetail(
    val label: String,
    val fullLabel: String,
    val start: LocalDate,
    val end: LocalDate,
    val usageGrams: Long,
    val usageCostCents: Long,
    val estimatedGrams: Long,
    val rows: List<UsageDetail>
)

/** 同规格耗材：颜色不参与，只有品牌 + 种类 + 子项 + 单卷重量。 */
data class SpecKey(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val unitWeightGrams: Int
) {
    val displayName: String
        get() {
            val type = if (subtypeName.isBlank()) typeName else "$typeName $subtypeName"
            return "$brandName · $type · ${Formatters.gramsToKg(unitWeightGrams)} kg"
        }
}

/** 价格横轴单位：采购跨度 ≤ 45 天按天、更长按月（最短天、最长月）。 */
enum class PriceAxisUnit { DAY, MONTH }

/** 价格折线上的一个采购桶：按天统计时是当天，按月统计时是该月 1 日。 */
data class PricePoint(
    /** 桶的起始日（按天是当天，按月是当月 1 日） */
    val date: LocalDate,
    val label: String,
    val centsPerKg: Long
)

/**
 * 价格折线的逐桶横轴：在 [unit] 粒度上从首个采购桶铺到最近采购桶，
 * 没有采购的桶值为 null（折线跨过空桶相连），各点横向位置与真实时间间隔一致。
 */
data class PriceAxis(
    val unit: PriceAxisUnit,
    val labels: List<String>,
    val values: List<Long?>,
    /** 横轴跨越的桶数（含首尾）；没有采购记录时为 0 */
    val spanUnits: Int
)

/** 价格轴按天统计的最长跨度，与自动时间范围的 45 天口径保持一致。 */
private const val PRICE_DAILY_MAX_DAYS = 45L

/** 一笔实际采购的日期与元/kg 价格，供价格卡片内的采购记录列表使用。 */
data class PricePurchase(
    val date: LocalDate,
    val centsPerKg: Long,
    val rolls: Int,
    /** 该笔采购的克数快照（单卷重量 × 卷数） */
    val grams: Long = 0L,
    /** 该笔采购的支出快照（分） */
    val amountCents: Long = 0L,
    /** 该笔采购登记时选择的颜色（同一规格可包含多种颜色） */
    val colorName: String = ""
)

/** 同一规格的购入价格汇总；[points] 只包含实际采购桶，逐桶横轴见 [SpecPrice.axis]。 */
data class SpecPrice(
    val key: SpecKey,
    val displayName: String,
    val purchaseRolls: Int,
    val purchaseGrams: Long,
    val purchaseAmountCents: Long,
    val averageCentsPerKg: Long,
    val latestCentsPerKg: Long,
    val firstCentsPerKg: Long,
    val changePercent: Int,
    /** 横轴单位：采购跨度 ≤ 45 天按天，更长按月 */
    val unit: PriceAxisUnit,
    val points: List<PricePoint>,
    val latestDate: LocalDate? = null,
    /** 该规格的全部采购记录，按时间从新到旧排列，供卡片内列表展示 */
    val purchases: List<PricePurchase> = emptyList()
) {
    val hasChange: Boolean get() = points.size >= 2

    /**
     * 逐桶展开的横轴：只有实际采购的桶有值，其余为 null（折线跨过空桶相连）。
     * 桶单位随采购跨度变化：跨度 ≤ 45 天按天，更长按月。
     */
    fun axis(): PriceAxis {
        if (points.isEmpty()) return PriceAxis(unit, emptyList(), emptyList(), 0)
        val byDate = points.associateBy { it.date }
        val labels = ArrayList<String>()
        val values = ArrayList<Long?>()
        var cursor = bucketStart(points.first().date)
        val end = bucketStart(points.last().date)
        val crossYear = cursor.year != end.year
        while (!cursor.isAfter(end)) {
            labels += when (unit) {
                PriceAxisUnit.DAY -> priceDayLabel(cursor)
                PriceAxisUnit.MONTH -> priceMonthLabel(YearMonth.from(cursor), crossYear)
            }
            values += byDate[cursor]?.centsPerKg
            cursor = when (unit) {
                PriceAxisUnit.DAY -> cursor.plusDays(1)
                PriceAxisUnit.MONTH -> cursor.plusMonths(1)
            }
        }
        return PriceAxis(unit = unit, labels = labels, values = values, spanUnits = labels.size)
    }

    private fun bucketStart(date: LocalDate): LocalDate =
        if (unit == PriceAxisUnit.DAY) date else date.withDayOfMonth(1)
}

/** 首次 → 最近采购跨度不超过 45 天时按天，否则按月。 */
private fun priceAxisUnit(first: LocalDate, latest: LocalDate): PriceAxisUnit =
    if (ChronoUnit.DAYS.between(first, latest) <= PRICE_DAILY_MAX_DAYS) {
        PriceAxisUnit.DAY
    } else {
        PriceAxisUnit.MONTH
    }

/** 按天横轴标签，与消耗趋势的日粒度一致（如 12/8）。 */
private fun priceDayLabel(date: LocalDate): String = "${date.monthValue}/${date.dayOfMonth}"

/** 按月横轴标签：跨度跨年时用「25/11」，否则用「11 月」。 */
private fun priceMonthLabel(month: YearMonth, crossYear: Boolean): String = if (crossYear) {
    "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
} else {
    "${month.monthValue} 月"
}

data class UsageRank(
    val name: String,
    val grams: Long,
    val costCents: Long,
    val sharePercent: Int
)

/**
 * 一个颜色的当前库存。
 *
 * 只统计单色卷：包含 2 种及以上颜色的多色卷（丝绸料）无法按颜色归属，
 * **直接不计入颜色库存**，因此各颜色卷数 / 克数之和不会超过实际库存总量。
 */
data class ColorStock(
    val name: String,
    val hex: String,
    val rolls: Int,
    val remainingGrams: Long,
    /** 该颜色在当前颜色库存总量中的占比（最大余数法取整，合计恒为 100） */
    val sharePercent: Int
)

/** 颜色详情里按「品牌 + 种类 + 子项 + 单卷重量」聚合的一行。 */
data class ColorStockSpec(
    val displayName: String,
    val rolls: Int,
    val remainingGrams: Long
)

/** 颜色详情里的一卷库存（只包含计入颜色库存的单色卷）。 */
data class ColorStockRoll(
    val itemId: String,
    val ticketNo: String,
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val unitWeightGrams: Int,
    val remainingGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val status: MaterialStatus,
    val valueCents: Long
)

/**
 * 某个颜色的库存详情，与 [DataStats.colorStocks] 的条目一一对应、同序。
 * 口径与颜色库存看板一致：剩余量 > 0、非已废弃的单色卷；多色卷不计入。
 */
data class ColorStockDetail(
    val name: String,
    val hex: String,
    val rolls: Int,
    val remainingGrams: Long,
    val sharePercent: Int,
    val valueCents: Long,
    val specs: List<ColorStockSpec>,
    val items: List<ColorStockRoll>
)

data class ReplenishSuggestion(
    val name: String,
    val remainingGrams: Long,
    val daysLeft: Int,
    val rolls: Int,
    val unitWeightGrams: Int,
    val estimatedCostCents: Long
)

data class InventoryPoint(
    val label: String,
    val fullLabel: String,
    val grams: Long,
    val estimated: Boolean,
    val month: YearMonth? = null
)

data class InventoryTrend(
    val points: List<InventoryPoint> = emptyList(),
    val forecast: List<InventoryPoint> = emptyList(),
    val depletionDate: LocalDate? = null
)

data class AgingStock(
    val unopenedRolls: Int = 0,
    val grams: Long = 0,
    val valueCents: Long = 0
)

/** 数据页一次计算得到的全部统计结果。 */
data class DataStats(
    val categories: List<String> = emptyList(),
    val category: String? = null,
    val range: StatsRange = StatsRange.AUTO,
    val buckets: List<DataBucket> = emptyList(),
    /** 当前窗口是否按天分桶；自动模式在记录跨度较短时按天、较长时按月。 */
    val bucketDaily: Boolean = false,
    val totalUsageGrams: Long = 0,
    val totalUsageCostCents: Long = 0,
    val totalPurchaseGrams: Long = 0,
    val totalPurchaseRolls: Int = 0,
    val totalPurchaseAmountCents: Long = 0,
    val averagePurchaseCentsPerKg: Long = 0,
    val avgDailyUsageGrams: Double = 0.0,
    val currentStockGrams: Long = 0,
    val currentStockValueCents: Long = 0,
    val daysOfStock: Int? = null,
    val usageRanking: List<UsageRank> = emptyList(),
    val discardRolls: Int = 0,
    val discardGrams: Long = 0,
    val discardValueCents: Long = 0,
    val discardFromPurchasePercent: Int = 0,
    val rollsByStatus: Map<MaterialStatus, Int> = emptyMap(),
    val gramsByStatus: Map<MaterialStatus, Long> = emptyMap(),
    /** 每个颜色的当前库存，按剩余克数降序；只统计单色卷，多色卷不计入。 */
    val colorStocks: List<ColorStock> = emptyList(),
    /** 每个颜色库存的逐卷明细，与 [colorStocks] 同序、同口径。 */
    val colorDetails: List<ColorStockDetail> = emptyList(),
    /** 消耗趋势每个桶的明细，与 [buckets] 一一对应。 */
    val usageDetails: List<BucketUsageDetail> = emptyList(),
    val priceSpecs: List<SpecPrice> = emptyList(),
    /** 每种规格的全部采购历史，按日期正序；供价格卡片与测试使用。 */
    val priceHistory: Map<SpecKey, List<PurchaseEntry>> = emptyMap(),
    val inventoryTrend: InventoryTrend = InventoryTrend(),
    val replenishments: List<ReplenishSuggestion> = emptyList(),
    val aging: AgingStock = AgingStock(),
    val turnoverPerYear: Double? = null,
    /** 窗口内按估算得到的消耗占比（0–100） */
    val estimateSharePercent: Int = 0,
    val ledgerStartLabel: String? = null,
    val ledger: StatsLedger = StatsLedger(),
    val hasData: Boolean = false,
    /** v5.2 方案 B「消耗总览」的派生指标（日均、上期对比、颜色用量占比、最先见底）。 */
    val overview: ConsumptionOverview = ConsumptionOverview()
)

/**
 * 数据统计引擎。
 *
 * 消耗口径是「流水 + 估算」混合：
 * - 有流水的日期按流水的实际克数统计；
 * - 流水产生之前的月份，仍按「入库日期 → 流水起点」线性摊分剩余量估算，并在界面标注「估算」。
 *
 * 这样升级后不用改动历史库存记录，也不会把旧数据算成 0；新数据从下一笔消耗开始变成精确值。
 */
object StatsEngine {

    private const val TARGET_COVER_DAYS = 45
    private const val RECENT_USAGE_DAYS = 30L
    private const val AGING_DAYS = 60L
    private const val FORECAST_MONTHS = 3

    /** 自动窗口：跨度不超过该天数按天分桶，超过则按月分桶。 */
    private const val AUTO_DAILY_MAX_DAYS = 45L

    /** 自动按月窗口最多向前展开的月份数，避免异常入库日期把图表拉得过长。 */
    private const val AUTO_MAX_MONTHS = 60

    fun categoryOptions(items: List<InventoryItemEntity>): List<String> =
        items.asSequence()
            .map { it.typeName }
            .filter { it.isNotBlank() }
            .distinct()
            .sorted()
            .toList()

    fun analyze(
        items: List<InventoryItemEntity>,
        logs: List<ConsumptionLogEntity>,
        today: LocalDate,
        range: StatsRange,
        category: String?,
        purchases: List<PurchaseRecordEntity> = items.map {
            PurchaseRecordEntity(
                it.id, it.inboundDate, it.createdAt, it.brandName, it.typeName, it.subtypeName,
                it.colorName, it.unitWeightGrams, 1, it.unitPriceCents.toLong(), imported = true
            )
        }
    ): DataStats {
        val categories = (categoryOptions(items) + purchases.map { it.typeName } + logs.map { it.typeName })
            .filter { it.isNotBlank() }.distinct().sorted()
        val safeCategory = category?.takeIf { it in categories }
        val scoped = if (safeCategory == null) items else items.filter { it.typeName == safeCategory }
        val scopedPurchases = purchases.filter { safeCategory == null || it.typeName == safeCategory }
        if (scoped.isEmpty() && scopedPurchases.isEmpty() && logs.none { safeCategory == null || it.typeName == safeCategory }) {
            return DataStats(
                categories = categories,
                category = safeCategory,
                range = range,
                ledgerStartLabel = ledgerStart(logs)?.toString()
            )
        }

        val ledgerStart = ledgerStart(logs)
        val categoryLogs = if (safeCategory == null) {
            logs
        } else {
            logs.filter { it.typeName == safeCategory }
        }
        val logsByItem = categoryLogs.groupBy { it.itemId }
        val statsWindow = resolveWindow(range, scoped, categoryLogs, scopedPurchases, today)
        val window = statsWindow.buckets.toMutableList()
        val bucketIndexByDate = HashMap<LocalDate, Int>()
        val bucketIndexByMonth = HashMap<YearMonth, Int>()
        window.forEachIndexed { index, bucket ->
            if (statsWindow.daily) {
                bucketIndexByDate[bucket.start] = index
            } else {
                bucketIndexByMonth[YearMonth.from(bucket.start)] = index
            }
        }
        // 每个桶的逐笔明细；与上面的汇总循环共用同一批 index，保证数字完全一致。
        val detailRows: List<MutableList<UsageDetail>> = window.indices.map { mutableListOf() }
        val hexesByItem: Map<String, List<String>> = scoped.associate { item ->
            item.id to ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex).hexes
        }

        // ── 采购：完全按入库记录归桶，不做估算 ─────────────────────────
        var totalPurchaseGrams = 0L
        var totalPurchaseAmount = 0L
        var totalPurchaseRolls = 0
        scopedPurchases.forEach { item ->
            val date = parseDate(item.inboundDate) ?: return@forEach
            if (date < window.first().start || date > today) return@forEach
            val index = if (statsWindow.daily) {
                bucketIndexByDate[date]
            } else {
                bucketIndexByMonth[YearMonth.from(date)]
            } ?: return@forEach
            val bucket = window[index]
            window[index] = bucket.copy(
                purchaseGrams = bucket.purchaseGrams + item.unitWeightGrams.toLong() * item.rolls,
                purchaseAmountCents = bucket.purchaseAmountCents + item.amountCents,
                purchaseRolls = bucket.purchaseRolls + item.rolls
            )
            totalPurchaseGrams += item.unitWeightGrams.toLong() * item.rolls
            totalPurchaseAmount += item.amountCents
            totalPurchaseRolls += item.rolls
        }

        // ── 实际消耗：流水里 CONSUME 与「调低的 ADJUST」 ────────────────
        val rankGrams = LinkedHashMap<String, Long>()
        val rankCost = HashMap<String, Long>()
        var totalUsageGrams = 0.0
        var totalUsageCost = 0.0

        categoryLogs.forEach { log ->
            val date = epochDate(log.occurredAt)
            if (date < window.first().start || date > today) return@forEach
            val grams = usageGrams(log) ?: return@forEach
            val cost = grams.toDouble() * log.unitPriceCents / log.unitWeightGrams.coerceAtLeast(1)
            val costCents = cost.roundToLong()
            val index = if (statsWindow.daily) {
                bucketIndexByDate[date]
            } else {
                bucketIndexByMonth[YearMonth.from(date)]
            } ?: return@forEach
            val bucket = window[index]
            window[index] = bucket.copy(
                usageGrams = bucket.usageGrams + grams,
                usageCostCents = bucket.usageCostCents + costCents
            )
            val key = materialLabel(log.brandName, log.typeName, log.subtypeName, log.colorName, log.unitWeightGrams)
            rankGrams[key] = (rankGrams[key] ?: 0L) + grams
            rankCost[key] = (rankCost[key] ?: 0L) + costCents
            val kind = ConsumptionKind.fromStorage(log.kind)
            detailRows[index] += UsageDetail(
                key = "log-${log.id}",
                occurredAt = log.occurredAt,
                kind = kind,
                material = key,
                colorName = log.colorName,
                detail = log.detail,
                grams = grams,
                costCents = costCents,
                estimated = false,
                hexes = hexesByItem[log.itemId].orEmpty()
            )
            totalUsageGrams += grams
            totalUsageCost += cost
        }

        // ── 估算消耗：流水开始之前的部分，按线性摊分 ───────────────────
        var estimatedUsageGrams = 0.0
        scoped.forEach { item ->
            val inbound = parseDate(item.inboundDate) ?: return@forEach
            val usedAtStart = usedAtLedgerStart(item, logsByItem[item.id].orEmpty(), ledgerStart)
            if (usedAtStart <= 0.0) return@forEach
            val estimateEnd = if (ledgerStart != null) ledgerStart.minusDays(1) else today
            if (estimateEnd < inbound) return@forEach
            val totalEstimateDays = daysInclusive(inbound, estimateEnd).toDouble().coerceAtLeast(1.0)
            window.forEachIndexed { index, bucket ->
                val overlapEnd = minOf(bucket.end, estimateEnd)
                if (overlapEnd < bucket.start || overlapEnd < inbound) return@forEachIndexed
                val overlap = overlapDays(bucket.start, bucket.end, inbound, estimateEnd)
                if (overlap <= 0) return@forEachIndexed
                val grams = usedAtStart * overlap / totalEstimateDays
                if (grams <= 0.0) return@forEachIndexed
                val cost = grams * item.unitPriceCents / item.unitWeightGrams.coerceAtLeast(1)
                val gramsRounded = grams.roundToLong()
                val costCents = cost.roundToLong()
                val current = window[index]
                window[index] = current.copy(
                    usageGrams = current.usageGrams + gramsRounded,
                    usageCostCents = current.usageCostCents + costCents,
                    estimated = true
                )
                val key = materialLabel(
                    item.brandName,
                    item.typeName,
                    item.subtypeName,
                    item.colorName,
                    item.unitWeightGrams
                )
                rankGrams[key] = (rankGrams[key] ?: 0L) + gramsRounded
                rankCost[key] = (rankCost[key] ?: 0L) + costCents
                detailRows[index] += UsageDetail(
                    key = "estimate-${item.id}-$index",
                    occurredAt = null,
                    kind = null,
                    material = key,
                    colorName = item.colorName,
                    detail = "",
                    grams = gramsRounded,
                    costCents = costCents,
                    estimated = true,
                    hexes = hexesByItem[item.id].orEmpty()
                )
                totalUsageGrams += grams
                totalUsageCost += cost
                estimatedUsageGrams += grams
            }
        }

        // ── 库存：排除已废弃，剩余量 + 估算价值 ─────────────────────────
        val stockItems = scoped.filter { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
        val currentStockGrams = stockItems.sumOf { it.remainingGrams.toLong() }
        val currentStockValue = estimateValueCents(stockItems)
        // 颜色库存只看「还有余量」的单色卷：已用尽（0 g）、已废弃与多色卷都不计入
        val colorDetails = buildColorStockDetails(stockItems.filter { it.remainingGrams > 0 })
        val colorStocks = colorDetails.map { detail ->
            ColorStock(
                name = detail.name,
                hex = detail.hex,
                rolls = detail.rolls,
                remainingGrams = detail.remainingGrams,
                sharePercent = detail.sharePercent
            )
        }
        val usageDetails = window.mapIndexed { index, bucket ->
            val rows = detailRows[index].sortedWith(
                compareBy<UsageDetail> { it.estimated }
                    .thenByDescending { it.occurredAt ?: Long.MIN_VALUE }
            )
            BucketUsageDetail(
                label = bucket.label,
                fullLabel = bucket.fullLabel,
                start = bucket.start,
                end = bucket.end,
                usageGrams = bucket.usageGrams,
                usageCostCents = bucket.usageCostCents,
                estimatedGrams = rows.filter { it.estimated }.sumOf { it.grams },
                rows = rows
            )
        }

        val recentUsage = usageInWindow(
            items = scoped,
            logsByItem = logsByItem,
            ledgerStart = ledgerStart,
            start = today.minusDays(RECENT_USAGE_DAYS - 1),
            end = today
        )
        val dailyUsage = recentUsage / RECENT_USAGE_DAYS
        val daysOfStock = if (dailyUsage > 0.0) {
            (currentStockGrams / dailyUsage).roundToInt().coerceAtLeast(0)
        } else {
            null
        }

        // ── 同规格价格与完整采购历史（颜色不参与分组）─────────────────
        val purchaseHistory = scopedPurchases
            .mapNotNull { record ->
                val date = parseDate(record.inboundDate) ?: return@mapNotNull null
                if (date > today) return@mapNotNull null
                PurchaseEntry(date, record)
            }
            .groupBy {
                SpecKey(it.record.brandName, it.record.typeName, it.record.subtypeName, it.record.unitWeightGrams)
            }
            .mapValues { (_, entries) ->
                entries.sortedWith(compareBy({ it.date }, { it.record.recordedAt }, { it.record.id }))
            }
        val specPrices = purchaseHistory
            .map { (key, entries) -> buildSpecPrice(key, entries) }
            .sortedWith(
                compareByDescending<SpecPrice> { it.latestDate ?: LocalDate.MIN }
                    .thenBy { it.displayName }
            )

        // ── 库存结构 / 损耗 / 库龄 ─────────────────────────────────────
        val rollsByStatus = HashMap<MaterialStatus, Int>()
        val gramsByStatus = HashMap<MaterialStatus, Long>()
        scoped.forEach { item ->
            val status = MaterialStatus.fromStorage(item.status)
            rollsByStatus[status] = (rollsByStatus[status] ?: 0) + 1
            gramsByStatus[status] = (gramsByStatus[status] ?: 0L) + item.remainingGrams
        }

        val discarded = scoped.filter { MaterialStatus.fromStorage(it.status) == MaterialStatus.DISCARDED }
        val discardGrams = discarded.sumOf { it.remainingGrams.toLong() }
        val discardValue = estimateValueCents(discarded)

        val agingCutoff = today.minusDays(AGING_DAYS)
        val agingItems = stockItems.filter {
            MaterialStatus.fromStorage(it.status) == MaterialStatus.UNOPENED &&
                parseDate(it.inboundDate)?.isBefore(agingCutoff) == true
        }
        val aging = AgingStock(
            unopenedRolls = agingItems.size,
            grams = agingItems.sumOf { it.unitWeightGrams.toLong() },
            valueCents = agingItems.sumOf { it.unitPriceCents.toLong() }
        )

        // ── 补货建议 ───────────────────────────────────────────────────
        val usageByMaterial = recentUsageByMaterial(
            items = scoped,
            logsByItem = logsByItem,
            ledgerStart = ledgerStart,
            today = today
        )
        val replenishments = buildReplenishments(scoped, usageByMaterial)

        // ── 库存走势 + 预测 ────────────────────────────────────────────
        val ledger = buildStatsLedger(scopedPurchases, categoryLogs, window, today, currentStockGrams, ledgerStart)
        val inventoryTrend = buildInventoryTrend(
            items = scoped,
            logsByItem = logsByItem,
            ledgerStart = ledgerStart,
            today = today,
            dailyUsage = dailyUsage,
            stockRows = ledger.stock,
            currentStockGrams = currentStockGrams
        )

        // 周转率用「近 1 年消耗 ÷ 平均库存」，不随顶部时间范围变化，避免 30 天窗口算出失真倍数
        val avgInventory = inventoryTrend.points
            .map { it.grams }
            .filter { it > 0 }
            .average()
        val yearlyUsage = usageInWindow(
            items = scoped,
            logsByItem = logsByItem,
            ledgerStart = ledgerStart,
            start = today.minusDays(364),
            end = today
        )
        val turnover = if (avgInventory > 0) yearlyUsage / avgInventory else null

        val ranking = buildRanking(rankGrams, rankCost, totalUsageGrams)

        return DataStats(
            categories = categories,
            category = safeCategory,
            range = range,
            buckets = window,
            bucketDaily = statsWindow.daily,
            totalUsageGrams = totalUsageGrams.roundToLong(),
            totalUsageCostCents = totalUsageCost.roundToLong(),
            totalPurchaseGrams = totalPurchaseGrams,
            totalPurchaseRolls = totalPurchaseRolls,
            totalPurchaseAmountCents = totalPurchaseAmount,
            averagePurchaseCentsPerKg = if (totalPurchaseGrams > 0) {
                totalPurchaseAmount * 1000 / totalPurchaseGrams
            } else {
                0
            },
            avgDailyUsageGrams = if (statsWindow.days > 0) totalUsageGrams / statsWindow.days else 0.0,
            currentStockGrams = currentStockGrams,
            currentStockValueCents = currentStockValue,
            daysOfStock = daysOfStock,
            usageRanking = ranking,
            discardRolls = discarded.size,
            discardGrams = discardGrams,
            discardValueCents = discardValue,
            discardFromPurchasePercent = if (scoped.isNotEmpty()) {
                val allInboundGrams = scoped.sumOf { it.unitWeightGrams.toLong() }
                if (allInboundGrams > 0) {
                    (discardGrams * 100.0 / allInboundGrams).roundToInt()
                } else {
                    0
                }
            } else {
                0
            },
            rollsByStatus = rollsByStatus,
            gramsByStatus = gramsByStatus,
            colorStocks = colorStocks,
            colorDetails = colorDetails,
            usageDetails = usageDetails,
            priceSpecs = specPrices,
            priceHistory = purchaseHistory,
            inventoryTrend = inventoryTrend,
            replenishments = replenishments,
            aging = aging,
            turnoverPerYear = turnover,
            estimateSharePercent = if (totalUsageGrams > 0) {
                (estimatedUsageGrams * 100.0 / totalUsageGrams).roundToInt().coerceIn(0, 100)
            } else {
                0
            },
            ledgerStartLabel = ledgerStart?.toString(),
            ledger = ledger,
            hasData = true
        )
    }

    /** 消耗页顶部「本月估算消耗」：与数据页同一套流水 + 估算口径。 */
    fun monthUsage(
        items: List<InventoryItemEntity>,
        logs: List<ConsumptionLogEntity>,
        today: LocalDate,
        month: YearMonth
    ): Pair<Long, Long> {
        val start = month.atDay(1)
        val end = minOf(month.atEndOfMonth(), today)
        if (end < start) return 0L to 0L
        val ledgerStart = ledgerStart(logs)
        val logsByItem = logs.groupBy { it.itemId }
        var grams = 0.0
        var cost = 0.0
        logs.forEach { log ->
            val date = epochDate(log.occurredAt)
            if (date < start || date > end) return@forEach
            val used = usageGrams(log) ?: return@forEach
            grams += used
            cost += used.toDouble() * log.unitPriceCents / log.unitWeightGrams.coerceAtLeast(1)
        }
        items.forEach { item ->
            val inbound = parseDate(item.inboundDate) ?: return@forEach
            val usedAtStart = usedAtLedgerStart(item, logsByItem[item.id].orEmpty(), ledgerStart)
            if (usedAtStart <= 0.0) return@forEach
            val estimateEnd = if (ledgerStart != null) ledgerStart.minusDays(1) else today
            if (estimateEnd < inbound) return@forEach
            val totalDays = daysInclusive(inbound, estimateEnd).toDouble().coerceAtLeast(1.0)
            val overlap = overlapDays(start, end, inbound, estimateEnd)
            if (overlap <= 0) return@forEach
            val estimate = usedAtStart * overlap / totalDays
            grams += estimate
            cost += estimate * item.unitPriceCents / item.unitWeightGrams.coerceAtLeast(1)
        }
        return grams.roundToLong() to cost.roundToLong()
    }

    /** 某个月的库存估值（分），供消耗页不需要；保留给后续扩展。 */
    private fun ledgerStart(logs: List<ConsumptionLogEntity>): LocalDate? =
        logs.minOfOrNull { it.occurredAt }?.let(::epochDate)

    private fun epochDate(millis: Long): LocalDate =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

    private fun usageGrams(log: ConsumptionLogEntity): Long? {
        val kind = ConsumptionKind.fromStorage(log.kind)
        return when {
            kind == ConsumptionKind.CONSUME && log.gramsDelta < 0 -> -log.gramsDelta.toLong()
            kind == ConsumptionKind.ADJUST && log.gramsDelta < 0 -> -log.gramsDelta.toLong()
            else -> null
        }
    }

    private data class StatsWindow(
        val buckets: List<DataBucket>,
        val daily: Boolean,
        val days: Long
    )

    /**
     * 解析统计窗口。
     *
     * 自动模式（默认）以「当前品类最早一条入库 / 流水记录」为起点：
     * - 跨度 ≤ 45 天：按天分桶，记录少时窗口自然收窄；
     * - 跨度 > 45 天：按月分桶，记录多时窗口自然拉长（最多 60 个月）。
     */
    private fun resolveWindow(
        range: StatsRange,
        items: List<InventoryItemEntity>,
        logs: List<ConsumptionLogEntity>,
        purchases: List<PurchaseRecordEntity>,
        today: LocalDate
    ): StatsWindow {
        if (range != StatsRange.AUTO) {
            return StatsWindow(
                buckets = buildBuckets(today, range),
                daily = range.isDaily,
                days = range.windowDays
            )
        }
        val earliest = listOfNotNull(
            earliestRecordDate(items, logs, today),
            purchases.mapNotNull { parseDate(it.inboundDate) }.filter { it <= today }.minOrNull()
        ).minOrNull()
        val start = earliest ?: today.minusDays(29)
        val spanDays = daysInclusive(start, today).coerceAtLeast(1)
        return if (spanDays <= AUTO_DAILY_MAX_DAYS) {
            StatsWindow(
                buckets = buildDailyBuckets(start, today),
                daily = true,
                days = spanDays
            )
        } else {
            StatsWindow(
                buckets = buildMonthlyBuckets(start, today),
                daily = false,
                days = spanDays
            )
        }
    }

    private fun earliestRecordDate(
        items: List<InventoryItemEntity>,
        logs: List<ConsumptionLogEntity>,
        today: LocalDate
    ): LocalDate? {
        var earliest: LocalDate? = null
        items.forEach { item ->
            val date = parseDate(item.inboundDate) ?: return@forEach
            if (date.isAfter(today)) return@forEach
            if (earliest == null || date.isBefore(earliest)) earliest = date
        }
        logs.forEach { log ->
            val date = epochDate(log.occurredAt)
            if (date.isAfter(today)) return@forEach
            if (earliest == null || date.isBefore(earliest)) earliest = date
        }
        return earliest
    }

    private fun buildBuckets(today: LocalDate, range: StatsRange): List<DataBucket> {
        val crossYear = today.minusMonths(11).year != today.year
        return if (range.isDaily) {
            val days = range.days ?: 7
            (0 until days.toInt()).map { offset ->
                val date = today.minusDays((days - 1 - offset))
                dailyBucket(date)
            }
        } else {
            val months = range.months ?: 12
            val currentMonth = YearMonth.from(today)
            (0 until months).map { offset ->
                val month = currentMonth.minusMonths((months - 1 - offset).toLong())
                monthBucket(month, today, crossYear)
            }
        }
    }

    private fun buildDailyBuckets(start: LocalDate, end: LocalDate): List<DataBucket> {
        val days = daysInclusive(start, end).toInt().coerceAtLeast(1)
        return (0 until days).map { offset -> dailyBucket(start.plusDays(offset.toLong())) }
    }

    private fun buildMonthlyBuckets(start: LocalDate, end: LocalDate): List<DataBucket> {
        val firstMonth = YearMonth.from(start)
        val lastMonth = YearMonth.from(end)
        val totalMonths = (ChronoUnit.MONTHS.between(firstMonth, lastMonth).toInt() + 1)
            .coerceAtLeast(1)
        val visibleMonths = totalMonths.coerceAtMost(AUTO_MAX_MONTHS)
        val visibleFirst = lastMonth.minusMonths((visibleMonths - 1).toLong())
        val crossYear = visibleFirst.year != lastMonth.year
        return (0 until visibleMonths).map { offset ->
            val month = visibleFirst.plusMonths(offset.toLong())
            monthBucket(month, end, crossYear)
        }
    }

    private fun dailyBucket(date: LocalDate): DataBucket = DataBucket(
        label = "${date.monthValue}/${date.dayOfMonth}",
        fullLabel = "${date.year} 年 ${date.monthValue} 月 ${date.dayOfMonth} 日",
        start = date,
        end = date
    )

    private fun monthBucket(month: YearMonth, end: LocalDate, crossYear: Boolean): DataBucket {
        val start = month.atDay(1)
        return DataBucket(
            label = if (crossYear) {
                "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
            } else {
                "${month.monthValue} 月"
            },
            fullLabel = "${month.year} 年 ${month.monthValue} 月",
            start = start,
            end = minOf(month.atEndOfMonth(), end)
        )
    }

    /**
     * 流水起点时该卷已经用了多少克。
     * 用「当前剩余 − 流水起点之后的全部变化」反推；没有流水时按今天剩余量估算。
     */
    private fun usedAtLedgerStart(
        item: InventoryItemEntity,
        itemLogs: List<ConsumptionLogEntity>,
        ledgerStart: LocalDate?
    ): Double {
        val unitWeight = item.unitWeightGrams.coerceAtLeast(1)
        if (ledgerStart == null) {
            return (item.unitWeightGrams - item.remainingGrams).coerceAtLeast(0).toDouble()
        }
        // 只统计真正改动 remainingGrams 的流水；DISCARD 的 −剩余 是库存口径的虚拟变化
        val deltaAfterStart = itemLogs.asSequence()
            .filter { epochDate(it.occurredAt) >= ledgerStart }
            .filter {
                val kind = ConsumptionKind.fromStorage(it.kind)
                kind == ConsumptionKind.CONSUME || kind == ConsumptionKind.ADJUST
            }
            .sumOf { it.gramsDelta.toLong() }
        val remainingAtStart = (item.remainingGrams - deltaAfterStart)
            .coerceIn(0, item.unitWeightGrams.toLong())
        return (unitWeight - remainingAtStart).coerceAtLeast(0).toDouble()
    }

    private fun usageInWindow(
        items: List<InventoryItemEntity>,
        logsByItem: Map<String, List<ConsumptionLogEntity>>,
        ledgerStart: LocalDate?,
        start: LocalDate,
        end: LocalDate
    ): Double {
        var grams = 0.0
        logsByItem.values.flatten().forEach { log ->
            val date = epochDate(log.occurredAt)
            if (date < start || date > end) return@forEach
            usageGrams(log)?.let { grams += it }
        }
        items.forEach { item ->
            val inbound = parseDate(item.inboundDate) ?: return@forEach
            val usedAtStart = usedAtLedgerStart(item, logsByItem[item.id].orEmpty(), ledgerStart)
            if (usedAtStart <= 0.0) return@forEach
            val estimateEnd = if (ledgerStart != null) ledgerStart.minusDays(1) else end
            if (estimateEnd < inbound) return@forEach
            val overlap = overlapDays(start, end, inbound, estimateEnd)
            if (overlap <= 0) return@forEach
            val totalDays = daysInclusive(inbound, estimateEnd).toDouble().coerceAtLeast(1.0)
            grams += usedAtStart * overlap / totalDays
        }
        return grams
    }

    private fun recentUsageByMaterial(
        items: List<InventoryItemEntity>,
        logsByItem: Map<String, List<ConsumptionLogEntity>>,
        ledgerStart: LocalDate?,
        today: LocalDate
    ): Map<String, Double> {
        val start = today.minusDays(RECENT_USAGE_DAYS - 1)
        val result = HashMap<String, Double>()
        logsByItem.values.flatten().forEach { log ->
            val date = epochDate(log.occurredAt)
            if (date < start || date > today) return@forEach
            val used = usageGrams(log) ?: return@forEach
            val key = materialLabel(log.brandName, log.typeName, log.subtypeName, log.colorName, log.unitWeightGrams)
            result[key] = (result[key] ?: 0.0) + used
        }
        items.forEach { item ->
            val inbound = parseDate(item.inboundDate) ?: return@forEach
            val usedAtStart = usedAtLedgerStart(item, logsByItem[item.id].orEmpty(), ledgerStart)
            if (usedAtStart <= 0.0) return@forEach
            val estimateEnd = if (ledgerStart != null) ledgerStart.minusDays(1) else today
            if (estimateEnd < inbound) return@forEach
            val overlap = overlapDays(start, today, inbound, estimateEnd)
            if (overlap <= 0) return@forEach
            val totalDays = daysInclusive(inbound, estimateEnd).toDouble().coerceAtLeast(1.0)
            val key = materialLabel(
                item.brandName,
                item.typeName,
                item.subtypeName,
                item.colorName,
                item.unitWeightGrams
            )
            result[key] = (result[key] ?: 0.0) + usedAtStart * overlap / totalDays
        }
        return result
    }

    private fun buildReplenishments(
        items: List<InventoryItemEntity>,
        recentUsageByMaterial: Map<String, Double>
    ): List<ReplenishSuggestion> {
        val groups = items
            .filter { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
            .filter { it.remainingGrams > 0 }
            .groupBy {
                materialLabel(it.brandName, it.typeName, it.subtypeName, it.colorName, it.unitWeightGrams)
            }
        return groups.mapNotNull { (name, group) ->
            val used = recentUsageByMaterial[name] ?: return@mapNotNull null
            val daily = used / RECENT_USAGE_DAYS
            if (daily <= 0.0) return@mapNotNull null
            val remaining = group.sumOf { it.remainingGrams.toLong() }
            val daysLeft = (remaining / daily).roundToInt().coerceAtLeast(0)
            if (daysLeft > 60) return@mapNotNull null
            val unitWeight = group.first().unitWeightGrams.coerceAtLeast(1)
            val needGrams = daily * TARGET_COVER_DAYS - remaining
            val rolls = if (needGrams <= 0) 0 else ceil(needGrams / unitWeight).toInt().coerceIn(1, 9)
            if (rolls == 0) return@mapNotNull null
            val avgPrice = group.sumOf { it.unitPriceCents.toLong() } / group.size
            ReplenishSuggestion(
                name = name,
                remainingGrams = remaining,
                daysLeft = daysLeft,
                rolls = rolls,
                unitWeightGrams = unitWeight,
                estimatedCostCents = avgPrice * rolls
            )
        }.sortedBy { it.daysLeft }.take(5)
    }

    private fun buildInventoryTrend(
        items: List<InventoryItemEntity>,
        logsByItem: Map<String, List<ConsumptionLogEntity>>,
        ledgerStart: LocalDate?,
        today: LocalDate,
        dailyUsage: Double,
        stockRows: List<LedgerEntry>,
        currentStockGrams: Long
    ): InventoryTrend {
        val currentMonth = YearMonth.from(today)
        // 库存走势同样按记录自动伸缩：从最早入库月份画到当月，最多 60 个月。
        val earliestMonth = stockRows.lastOrNull()?.date
            ?.let(YearMonth::from)
            ?: currentMonth
        val monthCount = (ChronoUnit.MONTHS.between(earliestMonth, currentMonth).toInt() + 1)
            .coerceIn(1, AUTO_MAX_MONTHS)
        val months = (0 until monthCount)
            .map { offset -> currentMonth.minusMonths((monthCount - 1 - offset).toLong()) }
        val crossYear = months.first().year != months.last().year
        val anchorDate = ledgerStart?.minusDays(1)

        val points = months.map { month ->
            val pointDate = minOf(month.atEndOfMonth(), today)
            val label = if (crossYear) {
                "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
            } else {
                "${month.monthValue} 月"
            }
            val fullLabel = "${month.year} 年 ${month.monthValue} 月"
            val estimated = pointDate != today && (ledgerStart == null || pointDate < ledgerStart)
            val grams = if (pointDate == today) {
                currentStockGrams
            } else if (ledgerStart == null) {
                estimatedStockAt(
                    items = items,
                    logsByItem = logsByItem,
                    ledgerStart = null,
                    ledgerStartDate = null,
                    pointDate = pointDate,
                    today = today
                )
            } else if (pointDate < ledgerStart) {
                estimatedStockAt(
                    items = items,
                    logsByItem = logsByItem,
                    ledgerStart = ledgerStart,
                    ledgerStartDate = anchorDate,
                    pointDate = pointDate,
                    today = today
                )
            } else {
                (currentStockGrams - stockRows.sumOf { if (it.date > pointDate) it.gramsDelta else 0L })
                    .coerceAtLeast(0)
            }
            InventoryPoint(label = label, fullLabel = fullLabel, grams = grams, estimated = estimated, month = month)
        }

        // 预测：按近 30 天速度外推，画到见底或最多 3 个月
        val forecast = ArrayList<InventoryPoint>()
        var depletionDate: LocalDate? = null
        val currentStock = points.lastOrNull()?.grams ?: 0L
        if (dailyUsage > 0.0 && currentStock > 0) {
            val daysToEmpty = (currentStock / dailyUsage).roundToLong().coerceAtLeast(1)
            depletionDate = today.plusDays(daysToEmpty)
            for (offset in 1..FORECAST_MONTHS) {
                val month = currentMonth.plusMonths(offset.toLong())
                val monthEnd = month.atEndOfMonth()
                if (monthEnd.isAfter(today.plusDays(daysToEmpty))) {
                    val emptyLabel = if (crossYear) {
                        "${(depletionDate.year % 100).toString().padStart(2, '0')}/${depletionDate.monthValue.toString().padStart(2, '0')}"
                    } else {
                        "${depletionDate.monthValue} 月"
                    }
                    forecast += InventoryPoint(
                        label = emptyLabel,
                        fullLabel = "${depletionDate.year} 年 ${depletionDate.monthValue} 月",
                        grams = 0L,
                        estimated = true
                    )
                    break
                }
                val remainingDays = ChronoUnit.DAYS.between(today, monthEnd).coerceAtLeast(0)
                val grams = (currentStock - dailyUsage * remainingDays).roundToLong().coerceAtLeast(0)
                val label = if (crossYear) {
                    "${(month.year % 100).toString().padStart(2, '0')}/${month.monthValue.toString().padStart(2, '0')}"
                } else {
                    "${month.monthValue} 月"
                }
                forecast += InventoryPoint(
                    label = label,
                    fullLabel = "${month.year} 年 ${month.monthValue} 月",
                    grams = grams,
                    estimated = true
                )
            }
        }
        return InventoryTrend(points = points, forecast = forecast, depletionDate = depletionDate)
    }

    private fun estimatedStockAt(
        items: List<InventoryItemEntity>,
        logsByItem: Map<String, List<ConsumptionLogEntity>>,
        ledgerStart: LocalDate?,
        ledgerStartDate: LocalDate?,
        pointDate: LocalDate,
        today: LocalDate
    ): Long {
        var stock = 0.0
        items.forEach { item ->
            val inbound = parseDate(item.inboundDate) ?: return@forEach
            if (inbound > pointDate) return@forEach
            val itemLogs = logsByItem[item.id].orEmpty()
            val discardedAfterStart = ledgerStartDate != null && itemLogs.any {
                ConsumptionKind.fromStorage(it.kind) == ConsumptionKind.DISCARD &&
                    epochDate(it.occurredAt) > ledgerStartDate
            }
            if (MaterialStatus.fromStorage(item.status) == MaterialStatus.DISCARDED &&
                !discardedAfterStart
            ) {
                return@forEach
            }
            val usedAtStart = usedAtLedgerStart(item, itemLogs, ledgerStart)
            val estimateEnd = ledgerStartDate ?: today
            if (estimateEnd < inbound) return@forEach
            val totalDays = daysInclusive(inbound, estimateEnd).toDouble().coerceAtLeast(1.0)
            val usedDays = daysInclusive(inbound, minOf(pointDate, estimateEnd)).toDouble()
            val remaining = item.unitWeightGrams - usedAtStart * usedDays / totalDays
            stock += remaining.coerceIn(0.0, item.unitWeightGrams.toDouble())
        }
        return stock.roundToLong().coerceAtLeast(0)
    }

    /** 由采购记录构造同规格价格走势；颜色不参与，金额按实际采购克数加权。 */
    internal fun buildSpecPrice(key: SpecKey, entries: List<PurchaseEntry>): SpecPrice {
        val totalGrams = entries.sumOf { it.grams }
        val totalAmount = entries.sumOf { it.record.amountCents }
        val sorted = entries.sortedWith(
            compareBy<PurchaseEntry> { it.date }
                .thenBy { it.record.recordedAt }
                .thenBy { it.record.id }
        )
        val first = sorted.first()
        val latest = sorted.last()
        val firstPerKg = first.centsPerKg ?: 0L
        val latestPerKg = latest.centsPerKg ?: 0L

        // 跨度短按天、跨度长按月：同一规格的采购合并到对应粒度的桶里
        val unit = priceAxisUnit(first.date, latest.date)
        val points = when (unit) {
            PriceAxisUnit.DAY -> sorted
                .groupBy { it.date }
                .toSortedMap()
                .map { (date, dayEntries) ->
                    PricePoint(
                        date = date,
                        label = priceDayLabel(date),
                        centsPerKg = centsPerKgOf(dayEntries)
                    )
                }
            PriceAxisUnit.MONTH -> {
                val byMonth = sorted.groupBy { YearMonth.from(it.date) }.toSortedMap()
                val crossYear = byMonth.keys.first().year != byMonth.keys.last().year
                byMonth.map { (month, monthEntries) ->
                    PricePoint(
                        date = month.atDay(1),
                        label = priceMonthLabel(month, crossYear),
                        centsPerKg = centsPerKgOf(monthEntries)
                    )
                }
            }
        }
        return SpecPrice(
            key = key,
            displayName = key.displayName,
            purchaseRolls = sorted.sumOf { it.record.rolls },
            purchaseGrams = totalGrams,
            purchaseAmountCents = totalAmount,
            averageCentsPerKg = if (totalGrams > 0) totalAmount * 1000 / totalGrams else 0,
            latestCentsPerKg = latestPerKg,
            firstCentsPerKg = firstPerKg,
            changePercent = if (firstPerKg > 0) {
                ((latestPerKg - firstPerKg) * 100.0 / firstPerKg).roundToInt()
            } else {
                0
            },
            unit = unit,
            points = points,
            latestDate = latest.date,
            purchases = sorted.asReversed().map { entry ->
                PricePurchase(
                    date = entry.date,
                    centsPerKg = entry.centsPerKg ?: 0L,
                    rolls = entry.record.rolls,
                    grams = entry.grams,
                    amountCents = entry.record.amountCents,
                    colorName = entry.record.colorName
                )
            }
        )
    }

    /** 一批采购按克数加权的元/kg。 */
    private fun centsPerKgOf(entries: List<PurchaseEntry>): Long {
        val grams = entries.sumOf { it.grams }
        return if (grams > 0) entries.sumOf { it.record.amountCents } * 1000 / grams else 0L
    }

    private fun buildRanking(
        grams: Map<String, Long>,
        cost: Map<String, Long>,
        total: Double
    ): List<UsageRank> {
        if (grams.isEmpty() || total <= 0.0) return emptyList()
        val sorted = grams.entries.sortedByDescending { it.value }
        val merged = sorted.take(6).map { it.key to it.value }.toMutableList()
        if (sorted.size > 6) {
            merged += "其他" to sorted.drop(6).sumOf { it.value }
        }
        val percents = allocatePercents(merged.map { it.second })
        return merged.mapIndexed { index, (name, value) ->
            UsageRank(
                name = name,
                grams = value,
                costCents = cost[name] ?: 0L,
                sharePercent = percents[index]
            )
        }
    }

    /**
     * 按颜色聚合当前库存。
     *
     * 颜色名来自 `colorName`，统一走 [ColorSpec] 还原，历史单色数据（只有 `colorHex`）
     * 也能正确落到颜色上。多色卷不归属到任何单个颜色，直接跳过。
     */
    private fun buildColorStockDetails(items: List<InventoryItemEntity>): List<ColorStockDetail> {
        if (items.isEmpty()) return emptyList()
        val grouped = LinkedHashMap<String, MutableList<InventoryItemEntity>>()
        val hexes = HashMap<String, String>()
        items.forEach { item ->
            val spec = ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
            // 多色卷（2 种及以上颜色）不再拆到各颜色或按比例折算，整体不计入颜色库存
            if (spec.size != 1) return@forEach
            val name = spec.names.single().trim()
            if (name.isEmpty()) return@forEach
            grouped.getOrPut(name) { mutableListOf() } += item
            val hex = spec.hexes.firstOrNull() ?: item.colorHex
            if (hex.isNotBlank() && hexes[name].isNullOrBlank()) hexes[name] = hex
        }
        val ordered = grouped.entries.sortedWith(
            compareByDescending<Map.Entry<String, MutableList<InventoryItemEntity>>> { entry ->
                entry.value.sumOf { it.remainingGrams.toLong() }
            }
                .thenByDescending { it.value.size }
                .thenBy { it.key }
        )
        val gramsList = ordered.map { entry -> entry.value.sumOf { it.remainingGrams.toLong() } }
        val percents = allocatePercents(gramsList)
        return ordered.mapIndexed { index, (name, group) ->
            val sortedRolls = group.sortedWith(
                compareByDescending<InventoryItemEntity> { it.remainingGrams }
                    .thenBy { it.inboundDate }
                    .thenBy { it.ticketNo }
            )
            val specs = group.groupBy { SpecKey(it.brandName, it.typeName, it.subtypeName, it.unitWeightGrams) }
                .map { (key, list) ->
                    ColorStockSpec(
                        displayName = key.displayName,
                        rolls = list.size,
                        remainingGrams = list.sumOf { it.remainingGrams.toLong() }
                    )
                }
                .sortedWith(compareByDescending<ColorStockSpec> { it.remainingGrams }.thenBy { it.displayName })
            ColorStockDetail(
                name = name,
                hex = hexes[name].orEmpty(),
                rolls = group.size,
                remainingGrams = gramsList[index],
                sharePercent = percents[index],
                valueCents = estimateValueCents(group),
                specs = specs,
                items = sortedRolls.map { item ->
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
    }

    private fun estimateValueCents(items: List<InventoryItemEntity>): Long {
        var scaled = 0L // 1/10000 分
        for (item in items) {
            if (item.unitWeightGrams <= 0) continue
            val numerator = item.unitPriceCents.toLong() * item.remainingGrams * 10_000L
            scaled += (numerator * 2 + item.unitWeightGrams) / (2L * item.unitWeightGrams)
        }
        return (scaled + 5_000) / 10_000
    }

    /** 最大余数法：占比取整后合计恒为 100%。 */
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

    private fun materialLabel(
        brand: String,
        type: String,
        subtype: String,
        color: String,
        grams: Int
    ): String {
        val typePart = if (subtype.isBlank()) type else "$type $subtype"
        return "$brand · $typePart $color ${Formatters.gramsToKg(grams)} kg"
    }

    private fun parseDate(text: String): LocalDate? = try {
        LocalDate.parse(text.trim())
    } catch (_: DateTimeParseException) {
        null
    }

    private fun daysInclusive(start: LocalDate, end: LocalDate): Long {
        if (end.isBefore(start)) return 0
        return ChronoUnit.DAYS.between(start, end) + 1
    }

    private fun overlapDays(
        rangeStart: LocalDate,
        rangeEnd: LocalDate,
        segmentStart: LocalDate,
        segmentEnd: LocalDate
    ): Long {
        val start = maxOf(rangeStart, segmentStart)
        val end = minOf(rangeEnd, segmentEnd)
        if (end.isBefore(start)) return 0
        return ChronoUnit.DAYS.between(start, end) + 1
    }
}
