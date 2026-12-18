package com.materialmate.app.domain

import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.ChronoUnit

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
internal const val PRICE_DAILY_MAX_DAYS = 45L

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
internal fun priceAxisUnit(first: LocalDate, latest: LocalDate): PriceAxisUnit =
    if (ChronoUnit.DAYS.between(first, latest) <= PRICE_DAILY_MAX_DAYS) {
        PriceAxisUnit.DAY
    } else {
        PriceAxisUnit.MONTH
    }

/** 按天横轴标签，与消耗趋势的日粒度一致（如 12/8）。 */
internal fun priceDayLabel(date: LocalDate): String = "${date.monthValue}/${date.dayOfMonth}"

/** 按月横轴标签：跨度跨年时用「25/11」，否则用「11 月」。 */
internal fun priceMonthLabel(month: YearMonth, crossYear: Boolean): String = if (crossYear) {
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
    /** v5.2 方案 B「消耗总览」的派生指标（日均、上期对比、颜色用量占比）。 */
    val overview: ConsumptionOverview = ConsumptionOverview()
)
