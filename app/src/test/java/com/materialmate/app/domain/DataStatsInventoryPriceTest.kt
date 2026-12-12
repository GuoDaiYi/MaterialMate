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
        assertEquals(7300L, stats.priceSpecs.single().latestCentsPerKg)
        assertEquals(6400L, stats.priceSpecs.single().firstCentsPerKg)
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
