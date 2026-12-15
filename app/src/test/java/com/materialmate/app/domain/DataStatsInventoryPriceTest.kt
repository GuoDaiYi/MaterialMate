package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class DataStatsInventoryPriceTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 11)

    private val purchaseToday = PurchaseRecordEntity(
        id = "today",
        inboundDate = today.toString(),
        recordedAt = 1,
        brandName = "Bambu",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "White",
        unitWeightGrams = 1000,
        rolls = 1,
        amountCents = 7000
    )

    @Test
    fun priceHistoryKeepsPurchasesOutsideSelectedWindow() {
        val oldPurchase = PurchaseRecordEntity(
            id = "old",
            inboundDate = "2026-01-10",
            recordedAt = 1,
            brandName = "Bambu",
            typeName = "PLA",
            subtypeName = "Basic",
            colorName = "White",
            unitWeightGrams = 1000,
            rolls = 1,
            amountCents = 6400
        )
        val newPurchase = oldPurchase.copy(
            id = "new",
            inboundDate = "2026-12-10",
            recordedAt = 2,
            amountCents = 7300
        )

        val stats = StatsEngine.analyze(
            items = emptyList(),
            logs = emptyList(),
            today = today,
            range = StatsRange.LAST_7_DAYS,
            category = null,
            purchases = listOf(oldPurchase, newPurchase)
        )

        assertTrue(stats.priceHistory.isNotEmpty())
        val history = stats.priceHistory.values.single()
        assertEquals(2, history.size)
        val spec = stats.priceSpecs.single()
        assertEquals(7300L, spec.latestCentsPerKg)
        assertEquals(6400L, spec.firstCentsPerKg)
        // 价格卡片内的采购记录按时间从新到旧排列，包含每笔采购的日期与元/kg 价格
        assertEquals(listOf("2026-12-10", "2026-01-10"), spec.purchases.map { it.date.toString() })
        assertEquals(listOf(7300L, 6400L), spec.purchases.map { it.centsPerKg })
        assertEquals(listOf(1, 1), spec.purchases.map { it.rolls })
        // 二级采购记录页需要的逐笔快照字段：重量、金额与颜色
        assertEquals(listOf(1000L, 1000L), spec.purchases.map { it.grams })
        assertEquals(listOf(7300L, 6400L), spec.purchases.map { it.amountCents })
        assertEquals(listOf("White", "White"), spec.purchases.map { it.colorName })
        // 7 天窗口只把 12-10 的采购计入本期支出
        assertEquals(7300L, stats.totalPurchaseAmountCents)
    }

    @Test
    fun todayRangeUsesSingleDailyBucket() {
        val stats = StatsEngine.analyze(
            items = emptyList(),
            logs = emptyList(),
            today = today,
            range = StatsRange.TODAY,
            category = null,
            purchases = listOf(purchaseToday)
        )

        assertTrue(stats.hasData)
        assertEquals(1, stats.buckets.size)
        assertEquals(today, stats.buckets.single().start)
        assertEquals(today, stats.buckets.single().end)
    }

    @Test
    fun sixMonthRangeUsesSixMonthlyBuckets() {
        val stats = StatsEngine.analyze(
            items = emptyList(),
            logs = emptyList(),
            today = today,
            range = StatsRange.LAST_6_MONTHS,
            category = null,
            purchases = listOf(purchaseToday)
        )

        assertEquals(6, stats.buckets.size)
        assertEquals(7, stats.buckets.first().start.monthValue)
        assertEquals(12, stats.buckets.last().start.monthValue)
    }
}
