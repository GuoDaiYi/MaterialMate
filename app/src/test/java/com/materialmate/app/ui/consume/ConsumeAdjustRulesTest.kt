package com.materialmate.app.ui.consume

import com.materialmate.app.domain.consumeAdjustmentBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ConsumeAdjustRulesTest {

    @Test
    fun normalRollCanBeAdjustedBetweenOneGramAndAllStock() {
        // 已消耗 200 g、当前剩余 800 g、整卷 1000 g：可调到 1–1000 g
        val bounds = consumeAdjustmentBounds(consumedGrams = 200, currentRemainingGrams = 800, unitWeightGrams = 1000)
        assertEquals(1, bounds.minGrams)
        assertEquals(1000, bounds.maxGrams)
    }

    @Test
    fun raisingConsumptionCannotExceedCurrentRemainingStock() {
        // 已登记 200 g，之后又消耗到只剩 300 g：最多只能调到 200 + 300 = 500 g
        val bounds = consumeAdjustmentBounds(consumedGrams = 200, currentRemainingGrams = 300, unitWeightGrams = 1000)
        assertEquals(1, bounds.minGrams)
        assertEquals(500, bounds.maxGrams)
    }

    @Test
    fun usedUpRollCanOnlyLowerItsRegisteredConsumption() {
        // 已登记 200 g 且当前剩余 0 g：不能再调大，只能调小以恢复余量
        val bounds = consumeAdjustmentBounds(consumedGrams = 200, currentRemainingGrams = 0, unitWeightGrams = 1000)
        assertEquals(1, bounds.minGrams)
        assertEquals(200, bounds.maxGrams)
    }

    @Test
    fun loweringConsumptionCannotPushRemainingAboveUnitWeight() {
        // 单卷重量后来被改为 1000 g、当前剩余 0 g，但历史登记消耗是 1500 g：
        // 调小到 1500 以上会把剩余推过整卷重量，因此下限是 1500 − 1000 = 500 g。
        val bounds = consumeAdjustmentBounds(consumedGrams = 1500, currentRemainingGrams = 0, unitWeightGrams = 1000)
        assertEquals(500, bounds.minGrams)
        assertEquals(1500, bounds.maxGrams)
    }

    @Test
    fun boundsAlwaysStayOrderedForEdgeInputs() {
        val cases = listOf(
            Triple(1, 0, 1000),
            Triple(50, 50, 100),
            Triple(200, 5000, 1000),
            Triple(1, 1, 0),
            Triple(0, 0, 0)
        )
        cases.forEach { (consumed, remaining, weight) ->
            val bounds = consumeAdjustmentBounds(consumed, remaining, weight)
            assertTrue("min must not exceed max for $consumed/$remaining/$weight", bounds.minGrams <= bounds.maxGrams)
            assertTrue(bounds.minGrams >= 1)
        }
    }

    @Test
    fun consumeTimeUsesReadableFullLocalTimestamp() {
        val zone = ZoneId.of("Asia/Shanghai")
        val millis = LocalDateTime.of(2026, 12, 15, 18, 5).atZone(zone).toInstant().toEpochMilli()
        assertEquals("2026-12-15 18:05", formatConsumeTime(millis, zone))
    }
}
