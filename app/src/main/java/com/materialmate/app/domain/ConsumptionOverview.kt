package com.materialmate.app.domain

import kotlin.math.roundToInt

/**
 * v5.2 方案 B「消耗总览」的数据模型：全部是 `StatsRepository.loadHome` 在一次有界读取中
 * 从 SQL 聚合得到的派生值，不携带原始流水、库存或采购明细。
 */

/**
 * 当前窗口与紧邻的上一等长窗口的用量对比（「较前 30 天」）。
 *
 * - 按天窗口（7 / 30 天）：上一窗口是紧邻当前起始日前的同样天数；
 * - 按月窗口（3 / 6 / 12 个月）：上一窗口是紧邻的同样月份数，结束于当前窗口首日前一天；
 * - 上期为 0（或窗口不可比）时不编造百分比，[changePercent] 为 null。
 */
data class UsageComparison(
    val previousGrams: Long,
    val changePercent: Int? = null
)

/**
 * 一种颜色在当前窗口内的用量。
 *
 * 颜色按消耗流水的 `colorName` 快照聚合（与明细同源）；[hexes] 由颜色字典 / HEX 名称解析，
 * 单色为 1 个 HEX，多色为各分量 HEX，无法解析时为空（界面回退到中性色）。
 */
data class ColorUsage(
    val name: String,
    val grams: Long,
    val sharePercent: Int,
    val hexes: List<String>
)

/** 消耗总览（v5.2 方案 B）趋势图之外的派生指标。 */
data class ConsumptionOverview(
    /** 当前窗口的日均用量（totalUsageGrams ÷ 窗口自然日数，整数克向下取整）。 */
    val averageDailyGrams: Long = 0,
    /** 当前窗口的日均折合金额（totalUsageCostCents ÷ 窗口自然日数，整数分向下取整）。 */
    val averageDailyCostCents: Long = 0,
    val comparison: UsageComparison? = null,
    /** 当前窗口按颜色用量，用量降序；sharePercent 用最大余数法合计恒为 100。 */
    val colorUsages: List<ColorUsage> = emptyList()
)

/**
 * 计算当前窗口相对上一等长窗口的变化。
 *
 * [previousGrams] 为 null 表示窗口不可比（如自动范围）；0 表示上一窗口没有消耗，
 * 此时不给出无穷大的百分比。[currentGrams] / [previousGrams] 均为克。
 */
fun usageComparison(currentGrams: Long, previousGrams: Long?): UsageComparison? {
    if (previousGrams == null) return null
    val percent = if (previousGrams > 0L) {
        ((currentGrams - previousGrams) * 100.0 / previousGrams).roundToInt()
    } else {
        null
    }
    return UsageComparison(previousGrams = previousGrams, changePercent = percent)
}

/**
 * 「用在哪」图例与堆叠条的展示分组：颜色数不超过 [maxEntries] 时全部展示；
 * 超过时保留前 [maxEntries] - 1 名，把其余颜色合并为一个「其他」项，保证条带仍是同一总量。
 * 合并后的「其他」不携带 HEX（界面用中性色绘制）。
 */
fun colorUsageLegend(usages: List<ColorUsage>, maxEntries: Int = 9): List<ColorUsage> {
    if (maxEntries <= 0) return emptyList()
    if (usages.size <= maxEntries) return usages
    val head = usages.take((maxEntries - 1).coerceAtLeast(1))
    val rest = usages.drop(head.size)
    return head + ColorUsage(
        name = "其他",
        grams = rest.sumOf { it.grams },
        sharePercent = rest.sumOf { it.sharePercent },
        hexes = emptyList()
    )
}
