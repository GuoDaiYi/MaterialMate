package com.materialmate.app.data.repository

import com.materialmate.app.data.local.dao.BucketUsageRow
import com.materialmate.app.data.local.dao.ColorAggregateRow
import com.materialmate.app.data.local.dao.DailyUsageRow
import com.materialmate.app.data.local.dao.StatsDao
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.DataBucket
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class StatsRepositoryTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 16)

    private class FakeDao : StatsDao {
        var daily: List<DailyUsageRow> = emptyList()
        var purchases: List<PurchaseRecordEntity> = emptyList()
        var colors: List<ColorAggregateRow> = emptyList()
        var colorItems: List<InventoryItemEntity> = emptyList()
        var bucketRows: List<BucketUsageRow> = emptyList()
        var earliest: String? = null
        var revision: Long = 1L
        var dailyCalls = 0
        var purchaseCalls = 0
        var colorCalls = 0

        override fun observeRevision(): Flow<Long> = flowOf(revision)
        override suspend fun currentRevision(): Long = revision
        override suspend fun dailyUsage(startDate: String, endDate: String): List<DailyUsageRow> {
            dailyCalls++
            return daily.filter { it.businessDate in startDate..endDate }
        }
        override suspend fun allPurchases(): List<PurchaseRecordEntity> {
            purchaseCalls++
            return purchases
        }
        override suspend fun colorAggregates(): List<ColorAggregateRow> {
            colorCalls++
            return colors
        }
        // Emulate the normalised DAO contract: only rolls with exactly one
        // colour component whose name equals the requested colour.
        override suspend fun inStockByColor(name: String) = colorItems.filter { item ->
            val spec = ColorSpec.fromItem(item.colorName, item.colorHexes, item.colorHex)
            spec.size == 1 && spec.names.single().trim() == name
        }
        override suspend fun bucketUsageRows(startDate: String, endDate: String) = bucketRows
        override suspend fun earliestActivityDate() = earliest
    }

    private fun item(
        id: String,
        colorName: String,
        hex: String = "#E53935",
        hexes: String = hex,
        remaining: Int = 500,
        weight: Int = 1000,
        price: Int = 6000
    ) = InventoryItemEntity(
        id = id,
        ticketNo = "261215-BAM-RD-PLA-Basic-01",
        brandName = "拓竹",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = colorName,
        colorHex = hex,
        colorHexes = hexes,
        unitWeightGrams = weight,
        remainingGrams = remaining,
        unitPriceCents = price,
        inboundDate = "2026-12-01",
        note = "",
        status = "IN_USE",
        createdAt = 1L
    )

    @Test
    fun homeUsesDailyAggregatesAndKeepsTotalsReconciled() = runBlocking {
        val dao = FakeDao().apply {
            daily = listOf(
                DailyUsageRow("2026-12-10", 100, 650),
                DailyUsageRow("2026-12-16", 50, 320)
            )
        }
        val home = StatsRepository(dao).loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(7, home.trend.buckets.size)
        assertTrue(home.trend.bucketDaily)
        assertEquals(LocalDate.of(2026, 12, 10), home.trend.buckets.first().start)
        assertEquals(LocalDate.of(2026, 12, 16), home.trend.buckets.last().start)
        assertEquals(150L, home.trend.totalUsageGrams)
        assertEquals(970L, home.trend.totalUsageCostCents)
        assertEquals(home.trend.totalUsageGrams, home.trend.buckets.sumOf { it.usageGrams })
        assertEquals(50L, home.todayGrams)
        assertEquals(320L, home.todayCostCents)
    }

    @Test
    fun monthlyWindowAggregatesByMonthAndTodayIsNotMonthToDate() = runBlocking {
        val dao = FakeDao().apply {
            daily = listOf(
                DailyUsageRow("2026-10-03", 100, 100),
                DailyUsageRow("2026-11-05", 30, 30),
                DailyUsageRow("2026-11-30", 20, 20),
                DailyUsageRow("2026-12-02", 40, 40),
                DailyUsageRow("2026-12-16", 50, 50)
            )
        }
        val home = StatsRepository(dao).loadHome(StatsRange.LAST_3_MONTHS, today)
        assertFalse(home.trend.bucketDaily)
        assertEquals(listOf("10 月", "11 月", "12 月"), home.trend.buckets.map { it.label })
        assertEquals(listOf(100L, 50L, 90L), home.trend.buckets.map { it.usageGrams })
        assertEquals(240L, home.trend.totalUsageGrams)
        assertEquals(50L, home.todayGrams)
        assertEquals(50L, home.todayCostCents)
    }

    @Test
    fun bucketDetailIsBuiltOnDemandFromNarrowRows() = runBlocking {
        val dao = FakeDao().apply {
            bucketRows = listOf(
                BucketUsageRow(
                    id = 1, itemId = "a", occurredAt = 1000, kind = "CONSUME", gramsDelta = -100,
                    unitWeightGrams = 1000, unitPriceCents = 6000, brandName = "拓竹",
                    typeName = "PLA", subtypeName = "Basic", colorName = "红", detail = "首卷",
                    itemColorName = "红", itemColorHex = "#E53935", itemColorHexes = "#E53935"
                ),
                BucketUsageRow(
                    id = 2, itemId = "deleted", occurredAt = 2000, kind = "CONSUME", gramsDelta = -50,
                    unitWeightGrams = 1000, unitPriceCents = 8000, brandName = "三绿",
                    typeName = "PETG", subtypeName = "", colorName = "白", detail = "",
                    itemColorName = null, itemColorHex = null, itemColorHexes = null
                )
            )
        }
        val bucket = DataBucket(
            label = "12/16", fullLabel = "2026 年 12 月 16 日",
            start = today, end = today
        )
        val detail = StatsRepository(dao).loadBucketUsage(bucket)
        assertEquals(150L, detail.usageGrams)
        assertEquals(600L + 400L, detail.usageCostCents)
        assertEquals(0L, detail.estimatedGrams)
        assertEquals(2, detail.rows.size)
        assertEquals(100L, detail.rows.first().grams)
        assertEquals("红", detail.rows.first().colorName)
        assertEquals(listOf("#E53935"), detail.rows.first().hexes)
        assertEquals(emptyList<String>(), detail.rows.last().hexes)
        assertEquals("拓竹 · PLA Basic 红 1 kg", detail.rows.first().material)
        assertTrue(detail.rows.none { it.estimated })
        assertEquals(detail.usageGrams, detail.rows.sumOf { it.grams })
        assertEquals(detail.usageCostCents, detail.rows.sumOf { it.costCents })
    }

    @Test
    fun colorStocksExcludeMultiColorAndPercentagesSumTo100() = runBlocking {
        val dao = FakeDao().apply {
            colors = listOf(
                // roll_color aggregates: single-component rolls only count.
                ColorAggregateRow("红", "#E53935", componentCount = 1, rolls = 2, grams = 800),
                ColorAggregateRow("白", "#FFFFFF", componentCount = 1, rolls = 1, grams = 500),
                // Multi-colour rolls arrive as one aggregate row per component
                // with componentCount = 2 and must be excluded from stock.
                ColorAggregateRow("红", "#E53935", componentCount = 2, rolls = 3, grams = 900),
                ColorAggregateRow("金", "#D4AF37", componentCount = 2, rolls = 3, grams = 900)
            )
            colorItems = listOf(
                item("red-1", "红", remaining = 500, price = 6000),
                item("red-2", "红", remaining = 300, price = 6000),
                item("multi", "红/金", hexes = "#E53935|#D4AF37", remaining = 1000)
            )
        }
        val repository = StatsRepository(dao)
        val home = repository.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(listOf("红", "白"), home.trend.colorStocks.map { it.name })
        assertEquals(listOf(800L, 500L), home.trend.colorStocks.map { it.remainingGrams })
        assertEquals(100, home.trend.colorStocks.sumOf { it.sharePercent })
        assertEquals("#E53935", home.trend.colorStocks.first().hex)

        val detail = repository.loadColorDetail("红")
        assertNotNull(detail)
        assertEquals(2, detail!!.rolls)
        assertEquals(800L, detail.remainingGrams)
        assertEquals(2, detail.items.size)
        assertEquals(1, detail.specs.size)
        assertEquals(3000L + 1800L, detail.valueCents)
        assertNull(repository.loadColorDetail("不存在"))
    }

    @Test
    fun priceSpecsMergeColorsWithinSameSpecAndKeepPurchaseHistory() = runBlocking {
        val dao = FakeDao().apply {
            purchases = listOf(
                PurchaseRecordEntity(
                    id = "p1", inboundDate = "2026-12-01", recordedAt = 1L,
                    brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
                    unitWeightGrams = 1000, rolls = 2, amountCents = 12000
                ),
                PurchaseRecordEntity(
                    id = "p2", inboundDate = "2026-12-10", recordedAt = 2L,
                    brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "白",
                    unitWeightGrams = 1000, rolls = 1, amountCents = 7000
                ),
                PurchaseRecordEntity(
                    id = "p3", inboundDate = "2026-12-11", recordedAt = 3L,
                    brandName = "三绿", typeName = "PETG", subtypeName = "Basic", colorName = "白",
                    unitWeightGrams = 500, rolls = 1, amountCents = 3500
                ),
                PurchaseRecordEntity(
                    id = "future", inboundDate = "2027-01-01", recordedAt = 4L,
                    brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
                    unitWeightGrams = 1000, rolls = 1, amountCents = 9999
                )
            )
        }
        val home = StatsRepository(dao).loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(2, home.trend.priceSpecs.size)
        val pla = home.trend.priceSpecs.first { it.key.brandName == "拓竹" }
        assertEquals(3, pla.purchaseRolls)
        assertEquals(listOf("白", "红"), pla.purchases.map { it.colorName })
        assertEquals(19000L, pla.purchaseAmountCents)
        assertEquals(7000L, pla.latestCentsPerKg)
        assertEquals(6000L, pla.firstCentsPerKg)
        assertEquals(6333L, pla.averageCentsPerKg)
    }

    @Test
    fun rangeSwitchReusesPricesAndColorStocksUntilRevisionChanges() = runBlocking {
        val dao = FakeDao().apply {
            daily = listOf(
                DailyUsageRow("2026-12-10", 100, 650),
                DailyUsageRow("2026-12-16", 50, 320)
            )
            colors = listOf(
                ColorAggregateRow("红", "#E53935", componentCount = 1, rolls = 1, grams = 500)
            )
            purchases = listOf(
                PurchaseRecordEntity(
                    id = "p1", inboundDate = "2026-12-01", recordedAt = 1L,
                    brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
                    unitWeightGrams = 1000, rolls = 1, amountCents = 6000
                )
            )
        }
        val repository = StatsRepository(dao)
        val week = repository.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(1, dao.purchaseCalls)
        assertEquals(1, dao.colorCalls)
        // Current window + previous equal-length window; today's row is reused
        // from the window query instead of issuing a third daily query.
        assertEquals(2, dao.dailyCalls)

        val month = repository.loadHome(StatsRange.LAST_30_DAYS, today)
        assertEquals(30, month.trend.buckets.size)
        assertEquals(1, dao.purchaseCalls)
        assertEquals(1, dao.colorCalls)
        assertEquals(week.trend.priceSpecs, month.trend.priceSpecs)
        assertEquals(week.trend.colorStocks, month.trend.colorStocks)
        assertEquals(4, dao.dailyCalls)

        // A new revision invalidates the cache and picks up fresh purchases/stock.
        dao.revision = 2L
        dao.colors = listOf(
            ColorAggregateRow("红", "#E53935", componentCount = 1, rolls = 1, grams = 500),
            ColorAggregateRow("白", "#FFFFFF", componentCount = 1, rolls = 1, grams = 200)
        )
        dao.purchases = dao.purchases + PurchaseRecordEntity(
            id = "p2", inboundDate = "2026-12-12", recordedAt = 2L,
            brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
            unitWeightGrams = 1000, rolls = 1, amountCents = 7000
        )
        val refreshed = repository.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(2, dao.purchaseCalls)
        assertEquals(2, dao.colorCalls)
        assertEquals(listOf("红", "白"), refreshed.trend.colorStocks.map { it.name })
        assertEquals(7000L, refreshed.trend.priceSpecs.single().latestCentsPerKg)
    }

    @Test
    fun overviewComparesPreviousWindowAndAggregatesDailyAverage() = runBlocking {
        val dao = FakeDao().apply {
            daily = listOf(
                DailyUsageRow("2026-12-10", 100, 650),
                DailyUsageRow("2026-12-16", 50, 320),
                DailyUsageRow("2026-12-03", 40, 260),
                DailyUsageRow("2026-12-09", 70, 410)
            )
        }
        val home = StatsRepository(dao).loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(150L, home.trend.totalUsageGrams)
        val overview = home.trend.overview

        // 上一等长窗口 12/03–12/09 合计 110 g：150 相对 110 → +36%（四舍五入）。
        assertEquals(110L, overview.comparison?.previousGrams)
        assertEquals(36, overview.comparison?.changePercent)
        assertEquals(21L, overview.averageDailyGrams) // 150 / 7 天，向下取整
        assertEquals(138L, overview.averageDailyCostCents) // 970 / 7 天，向下取整
    }

    @Test
    fun monthlyOverviewComparesPreviousSameMonthSpanAndAveragesElapsedDays() = runBlocking {
        val dao = FakeDao().apply {
            daily = listOf(
                DailyUsageRow("2026-06-30", 999, 999), // 在上一窗口之前，必须忽略
                DailyUsageRow("2026-07-01", 1, 1),
                DailyUsageRow("2026-09-30", 49, 49),
                DailyUsageRow("2026-10-01", 100, 100),
                DailyUsageRow("2026-12-16", 200, 200)
            )
        }
        val home = StatsRepository(dao).loadHome(StatsRange.LAST_3_MONTHS, today)
        assertEquals(300L, home.trend.totalUsageGrams)
        val overview = home.trend.overview
        assertEquals(50L, overview.comparison?.previousGrams)
        assertEquals(500, overview.comparison?.changePercent) // (300 − 50) ÷ 50 = +500%
        // 10/01–12/16 共 77 个自然日（不是 90 天）：300 g / 300 分按实际天数取整。
        assertEquals(3L, overview.averageDailyGrams)
        assertEquals(3L, overview.averageDailyCostCents)
    }
}
