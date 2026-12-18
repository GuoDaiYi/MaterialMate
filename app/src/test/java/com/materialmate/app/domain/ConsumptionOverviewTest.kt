package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 「消耗总览」的纯逻辑边界：上期变化（含上期为 0 / 无可比窗口）。
 */
class ConsumptionOverviewTest {

    @Test
    fun usageComparisonRoundsPercentAndNeverInventsInfinityForAZeroPreviousPeriod() {
        assertEquals(UsageComparison(previousGrams = 1440, changePercent = 12), usageComparison(1610, 1440))
        assertEquals(UsageComparison(previousGrams = 110, changePercent = 36), usageComparison(150, 110))
        assertEquals(UsageComparison(previousGrams = 100, changePercent = -100), usageComparison(0, 100))
        assertEquals(UsageComparison(previousGrams = 100, changePercent = 0), usageComparison(100, 100))

        val previousZero = usageComparison(1610, 0)
        requireNotNull(previousZero)
        assertEquals(0L, previousZero.previousGrams)
        assertNull(previousZero.changePercent)

        val bothZero = usageComparison(0, 0)
        requireNotNull(bothZero)
        assertNull(bothZero.changePercent)
        assertNull("自动范围等不可比窗口不给出对比", usageComparison(1610, null))
    }
}
