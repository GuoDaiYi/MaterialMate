package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.InventoryItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * 数据页统计口径回归测试：摊分总量、占比合计、按 kg 加权均价。
 */
class UsageStatsTest {

    private val today = LocalDate.of(2026, 12, 10)

    private fun roll(
        id: String = "r1",
        type: String = "PLA",
        brand: String = "拓竹",
        weight: Int = 1000,
        remaining: Int = 0,
        priceCents: Int = 3000,
        inboundDate: String = "2026-12-01",
        status: String = "USED_UP"
    ) = InventoryItemEntity(
        id = id,
        ticketNo = "ticket-$id",
        brandName = brand,
        typeName = type,
        subtypeName = "Basic",
        colorName = "白",
        colorHex = "#FFFFFF",
        unitWeightGrams = weight,
        remainingGrams = remaining,
        unitPriceCents = priceCents,
        inboundDate = inboundDate,
        note = "",
        status = status,
        discardReason = "",
        createdAt = 0L
    )

    @Test
    fun monthlyUsageAllocationKeepsTotalUsage() {
        val items = listOf(
            // 60 天前入库、已用尽的一卷，消耗应摊到跨过的两个月
            roll(id = "a", inboundDate = "2026-10-11"),
            // 未拆封的卷不产生消耗
            roll(id = "b", remaining = 1000, status = "UNOPENED", inboundDate = "2026-11-20"),
            // 已用一半的卷，只贡献 500 g
            roll(id = "c", remaining = 500, status = "IN_USE", inboundDate = "2026-12-01")
        )

        val summary = UsageStats.analyze(items, today, StatsRange.LAST_6, category = null)

        assertEquals(1500L, summary.totalUsageGrams)
        val allocated = summary.months.sumOf { it.usageGrams }
        // 逐月取整会有几克的误差，但总量必须守得住
        assertTrue("摊分合计 $allocated 偏离总用量", kotlin.math.abs(allocated - 1500L) <= 3L)
    }

    @Test
    fun sharePercentsAlwaysSumToHundred() {
        val items = (1..3).map { index ->
            roll(id = "r$index", type = "T$index", inboundDate = "2026-11-0$index")
        }

        val summary = UsageStats.analyze(items, today, StatsRange.LAST_6, category = null)

        assertEquals(3, summary.shares.size)
        assertEquals(100, summary.shares.sumOf { it.sharePercent })
    }

    @Test
    fun priceTrendUsesWeightedPricePerKg() {
        val items = listOf(
            roll(id = "a", weight = 1000, priceCents = 3000, inboundDate = "2026-11-05"),
            roll(id = "b", weight = 500, priceCents = 1650, inboundDate = "2026-11-20")
        )

        val summary = UsageStats.analyze(items, today, StatsRange.LAST_6, category = null)
        val trend = summary.priceTrends.single()

        assertEquals("PLA", trend.name)
        // (3000 + 1650) 分 ÷ 1.5 kg = 3100 分/kg
        assertEquals(3100L, trend.latestCentsPerKg)
        assertEquals(1, trend.points.size)
        assertEquals(false, trend.hasChange)
    }

    @Test
    fun shorterRangeKeepsRecentUsageAndAllTimeIndicators() {
        val items = listOf(
            roll(id = "old", type = "旧品类", inboundDate = "1900-01-01"),
            roll(id = "new", type = "新品类", inboundDate = "2026-12-01", remaining = 900)
        )

        val all = UsageStats.analyze(items, today, StatsRange.ALL, category = null)
        val recent = UsageStats.analyze(items, today, StatsRange.LAST_3, category = null)

        assertEquals(24, all.months.size)
        assertEquals(all.months.takeLast(3).map { it.usageGrams }, recent.months.map { it.usageGrams })
        assertEquals(all.lastMonth?.usageGrams, recent.lastMonth?.usageGrams)
        assertEquals(all.previousMonth?.usageGrams, recent.previousMonth?.usageGrams)
        assertEquals(1100L, recent.totalUsageGrams)
        assertEquals(6000L, recent.totalPurchaseAmountCents)
        assertEquals(all.stock, recent.stock)
        assertEquals(listOf("旧品类", "新品类"), recent.chartOrder)
        assertEquals(all.chartOrder, recent.chartOrder)
    }

    @Test
    fun allRangeKeepsWindowForOldUnusedPurchase() {
        val items = listOf(roll(inboundDate = "2000-01-01", remaining = 1000, status = "UNOPENED"))

        val summary = UsageStats.analyze(items, today, StatsRange.ALL, category = null)

        assertEquals(24, summary.months.size)
        assertEquals(0, summary.months.sumOf { it.purchaseRolls })
        assertEquals(1, summary.totalPurchaseRolls)
    }
}
