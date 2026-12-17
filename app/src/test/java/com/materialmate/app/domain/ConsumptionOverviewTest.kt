package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * v5.2 方案 B「消耗总览」的纯逻辑边界：
 * 上期变化（含上期为 0 / 无可比窗口）、「最先见底」估算法则、图例超过 9 色的合并规则。
 */
class ConsumptionOverviewTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 17)

    private fun stock(
        name: String,
        grams: Long,
        hex: String = "#111111",
        rolls: Int = 1
    ) = ColorStock(name = name, hex = hex, rolls = rolls, remainingGrams = grams, sharePercent = 0)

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
    fun runwaysUseThirtyDaySpeedRoundDaysSortAscendingAndLimitTopThree() {
        val stocks = listOf(
            stock("黑", 1100),
            stock("白", 2400),
            stock("红", 750),
            stock("粉", 250),
            stock("蓝", 50) // 近 30 天没有消耗：无法估算，不出现
        )
        val usage = listOf("黑" to 1420L, "白" to 1060L, "红" to 920L, "粉" to 280L)

        val result = buildColorRunways(stocks, usage, today)
        assertEquals(listOf("黑", "红", "粉"), result.map { it.name })
        assertEquals(listOf(23, 24, 27), result.map { it.daysLeft })

        val black = result.first()
        assertEquals(1100L, black.stockGrams)
        assertEquals(1420L, black.usageGramsLast30Days)
        assertEquals(23, black.daysLeft) // round(1100 × 30 ÷ 1420) = 23
        assertEquals(LocalDate.of(2027, 1, 9), black.expectedEmptyDate)
        assertEquals("#111111", black.hex)
        assertEquals(LocalDate.of(2027, 1, 10), result[1].expectedEmptyDate)
        assertEquals(LocalDate.of(2027, 1, 13), result[2].expectedEmptyDate)
    }

    @Test
    fun runwaysExcludeZeroUsageClampToOneDayMergeDuplicateRowsAndRespectLimit() {
        // 余量极小：按速度不足 1 天，至少显示「约 1 天」。
        val tiny = buildColorRunways(listOf(stock("黑", 1)), listOf("黑" to 100000L), today).single()
        assertEquals(1, tiny.daysLeft)
        assertEquals(today.plusDays(1), tiny.expectedEmptyDate)

        // 同一颜色的多行用量先求和。
        val merged = buildColorRunways(
            listOf(stock("黑", 100)),
            listOf("黑" to 50L, "黑" to 50L),
            today
        ).single()
        assertEquals(100L, merged.usageGramsLast30Days)
        assertEquals(30, merged.daysLeft)

        // 天数相同 → 余量更大的排前面；名称稳定排序。
        val ties = buildColorRunways(
            listOf(stock("甲", 100), stock("乙", 200), stock("丙", 300)),
            listOf("甲" to 100L, "乙" to 200L, "丙" to 300L),
            today
        )
        assertEquals(listOf("丙", "乙", "甲"), ties.map { it.name })

        assertTrue(buildColorRunways(emptyList(), emptyList(), today).isEmpty())
        assertTrue(buildColorRunways(listOf(stock("黑", 100)), listOf("黑" to 100L), today, limit = 0).isEmpty())
        assertEquals(1, buildColorRunways(
            listOf(stock("黑", 100), stock("白", 100)),
            listOf("黑" to 100L, "白" to 100L),
            today,
            limit = 1
        ).size)
        // 无库存的颜色（即使有历史用量）不参与续航。
        assertTrue(buildColorRunways(emptyList(), listOf("黑" to 1420L), today).isEmpty())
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
