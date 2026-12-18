package com.materialmate.app.domain

import kotlin.math.roundToInt

/**
 * 「消耗总览」的数据模型：全部是 `StatsRepository.loadHome` 在一次有界读取中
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

/** 消耗总览趋势图之外的派生指标。 */
data class ConsumptionOverview(
    /** 当前窗口的日均用量（totalUsageGrams ÷ 窗口自然日数，整数克向下取整）。 */
    val averageDailyGrams: Long = 0,
    /** 当前窗口的日均折合金额（totalUsageCostCents ÷ 窗口自然日数，整数分向下取整）。 */
    val averageDailyCostCents: Long = 0,
    val comparison: UsageComparison? = null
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
