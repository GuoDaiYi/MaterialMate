package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v5.2 方案 B「消耗总览」的纯逻辑边界：
 * 上期变化（含上期为 0 / 无可比窗口）、图例超过 9 色的合并规则。
 *
 * 说明：2026-12-18 按用户审核意见删除「最先见底」卡片后，`ColorRunway` / `buildColorRunways`
 * 及其估算法则测试一并移除（历史 v5.2 记录仍可在 git 历史查看）。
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

    @Test
    fun legendKeepsColorsUpToLimitAndMergesTheTailIntoOther() {
        val nine = (1..9).map { index ->
            ColorUsage(
                name = "色$index",
                grams = (10 - index) * 100L,
                sharePercent = 10,
                hexes = listOf("#123456")
            )
        }
        assertEquals(9, colorUsageLegend(nine).size)
        assertEquals(nine, colorUsageLegend(nine, 9))

        val ten = nine + ColorUsage(name = "色10", grams = 55, sharePercent = 3, hexes = emptyList())
        val merged = colorUsageLegend(ten, 9)
        assertEquals(9, merged.size)
        assertEquals(ten.take(8), merged.take(8))
        val other = merged.last()
        assertEquals("其他", other.name)
        assertEquals(155L, other.grams) // 色9 的 100 g + 色10 的 55 g
        assertEquals(13, other.sharePercent) // 10 + 3
        assertTrue("合并项用中性色，不携带单个颜色的 HEX", other.hexes.isEmpty())
        assertEquals(13, ten.drop(8).sumOf { it.sharePercent })

        assertTrue(colorUsageLegend(emptyList()).isEmpty())
        assertTrue(colorUsageLegend(ten, maxEntries = 0).isEmpty())
    }
}
