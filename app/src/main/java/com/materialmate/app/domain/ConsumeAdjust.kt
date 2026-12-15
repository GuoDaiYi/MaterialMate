package com.materialmate.app.domain

/** 调整一条已登记消耗数量的可行范围（克，闭区间）。 */
data class ConsumeAdjustmentBounds(
    val minGrams: Int,
    val maxGrams: Int
)

/**
 * 计算把「已登记消耗 [consumedGrams] g」改成新数量时的上下界。
 *
 * 当前剩余为 [currentRemainingGrams] g、单卷重量为 [unitWeightGrams] g：
 * - 调大消耗：最多不能把当前剩余扣成负数 → 上限 = 已登记消耗 + 当前剩余；
 * - 调小消耗：剩余不能超过整卷重量 → 下限 = 已登记消耗 + 当前剩余 − 单卷重量（至少 1 g）。
 *
 * 下限不会大于上限；调用方按闭区间校验即可。
 */
fun consumeAdjustmentBounds(
    consumedGrams: Int,
    currentRemainingGrams: Int,
    unitWeightGrams: Int
): ConsumeAdjustmentBounds {
    val consumed = consumedGrams.coerceAtLeast(1)
    val remaining = currentRemainingGrams.coerceAtLeast(0)
    val weight = unitWeightGrams.coerceAtLeast(0)
    val max = consumed + remaining
    val min = maxOf(1, max - weight)
    return ConsumeAdjustmentBounds(minGrams = min.coerceAtMost(max), maxGrams = max)
}
