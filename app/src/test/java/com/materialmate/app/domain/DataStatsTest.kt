package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.ZoneId

class DataStatsTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 11)

    private fun item(
        id: String,
        brand: String = "拓竹",
        type: String = "PLA",
        subtype: String = "Basic",
        color: String = "白",
        unitWeight: Int = 1000,
        remaining: Int = 1000,
        priceCents: Int = 6900,
        inboundDate: String = "2026-11-01",
        status: MaterialStatus = MaterialStatus.UNOPENED,
        createdAt: Long = 1L
    ) = InventoryItemEntity(
        id = id,
        ticketNo = "261101-$brand-$color-$type-$subtype-01",
        brandName = brand,
        typeName = type,
        subtypeName = subtype,
        colorName = color,
        colorHex = "#FFFFFF",
        colorHexes = "#FFFFFF",
        unitWeightGrams = unitWeight,
        remainingGrams = remaining,
        unitPriceCents = priceCents,
        inboundDate = inboundDate,
        note = "",
        status = status.storageValue,
        createdAt = createdAt
    )

    private fun log(
        item: InventoryItemEntity,
        grams: Int,
        date: LocalDate,
        kind: ConsumptionKind = ConsumptionKind.CONSUME,
        remainingAfter: Int = item.remainingGrams,
        color: String = item.colorName
    ) = ConsumptionLogEntity(
        itemId = item.id,
        occurredAt = date.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli(),
        kind = kind.storageValue,
        gramsDelta = -grams,
        remainingAfter = remainingAfter,
        unitWeightGrams = item.unitWeightGrams,
        unitPriceCents = item.unitPriceCents,
        brandName = item.brandName,
        typeName = item.typeName,
        subtypeName = item.subtypeName,
        colorName = color
    )

    @Test
    fun purchaseLedgerRetainsDeletedStockAndSeparatesSameDayPrices() {
        val first = PurchaseRecordEntity(
            "first", today.toString(), 1, "拓竹", "PLA", "Basic", "白", 500, 2, 8000
        )
        val second = first.copy(id = "second", recordedAt = 2, rolls = 1, amountCents = 3500)
        val stats = StatsEngine.analyze(emptyList(), emptyList(), today, StatsRange.AUTO, "PLA", listOf(first, second))
        val prices = stats.ledger.prices.values.single()
        assertTrue(stats.hasData)
        assertEquals(11500L, stats.totalPurchaseAmountCents)
        assertEquals(listOf(4000L, 3500L), prices.map { it.centsPerRoll })
        assertEquals(listOf(8000L, 7000L), prices.map { it.centsPerKg })
        assertEquals(2, stats.ledger.expenses.size)
        assertEquals(0L, stats.currentStockGrams)
    }

    @Test
    fun stockTimelineReconcilesWithCurrentStockAfterDeletion() {
        val roll = item("deleted", inboundDate = "2026-10-01")
        val purchase = PurchaseRecordEntity(
            roll.id, roll.inboundDate, roll.createdAt, roll.brandName, roll.typeName,
            roll.subtypeName, roll.colorName, 1000, 1, 6900
        )
        val use = log(roll, 200, LocalDate.of(2026, 11, 15), remainingAfter = 800)
        val deletion = log(roll, 800, today, ConsumptionKind.REMOVE, remainingAfter = 0)
        val stats = StatsEngine.analyze(emptyList(), listOf(use, deletion), today, StatsRange.AUTO, null, listOf(purchase))
        assertEquals(800L, stats.inventoryTrend.points[1].grams)
        assertEquals(0L, stats.inventoryTrend.points.last().grams)
        assertEquals(2, stats.ledger.expenses.size)
        assertEquals(0L, stats.ledger.stock.first().balanceGrams)
    }

    @Test
    fun sameSpecMergesColorsIntoOnePriceLine() {
        val white = item("a", color = "白", priceCents = 6800)
        val gold = item("b", color = "金", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(white, gold),
            logs = emptyList(),
            today = today,
            range = StatsRange.LAST_3_MONTHS,
            category = null
        )
        assertEquals(1, stats.priceSpecs.size)
        assertEquals(2, stats.priceSpecs.first().purchaseRolls)
        // 两卷都是 1 kg：均价 = (68 + 72) / 2 元/kg
        assertEquals(7000L, stats.priceSpecs.first().averageCentsPerKg)
        // 同一月份的两笔采购在折线上合并为一个点
        assertEquals(1, stats.priceSpecs.first().points.size)
    }

    @Test
    fun autoWindowShrinksToDailyWhenHistoryIsShort() {
        val roll = item("a", inboundDate = today.minusDays(9).toString())
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        assertTrue(stats.bucketDaily)
        assertEquals(10, stats.buckets.size)
        assertEquals(today.minusDays(9), stats.buckets.first().start)
        assertEquals(today, stats.buckets.last().end)
    }

    @Test
    fun autoWindowGrowsToMonthlyWhenHistoryIsLong() {
        val roll = item("a", inboundDate = today.minusDays(100).toString())
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        assertFalse(stats.bucketDaily)
        // 2026-09-02 起：9 / 10 / 11 / 12 月共 4 个桶
        assertEquals(4, stats.buckets.size)
        assertEquals(9, stats.buckets.first().start.monthValue)
    }

    @Test
    fun priceLineOnlyUsesMonthsWithPurchaseRecords() {
        val january = item("a", inboundDate = "2026-01-10", priceCents = 6400)
        val march = item("b", inboundDate = "2026-03-10", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(january, march),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val spec = stats.priceSpecs.first()
        assertEquals(2, spec.points.size)
        assertEquals("1 月", spec.points[0].label)
        assertEquals("3 月", spec.points[1].label)
    }

    @Test
    fun priceAxisExpandsPurchaseSpanAndLeavesEmptyMonths() {
        val january = item("a", inboundDate = "2026-01-10", priceCents = 6400)
        val march = item("b", inboundDate = "2026-03-10", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(january, march),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val spec = stats.priceSpecs.first()
        val axis = spec.axis()
        // 采购跨度 1 月 → 3 月（59 天）：按月展开，2 月没有采购，值为 null
        assertEquals(PriceAxisUnit.MONTH, spec.unit)
        assertEquals(PriceAxisUnit.MONTH, axis.unit)
        assertEquals(3, axis.spanUnits)
        assertEquals(listOf("1 月", "2 月", "3 月"), axis.labels)
        assertEquals(listOf(6400L, null, 7200L), axis.values)
    }

    @Test
    fun priceAxisCrossesYearsWithYearLabels() {
        val november = item("a", inboundDate = "2025-11-10", priceCents = 6400)
        val march = item("b", inboundDate = "2026-03-10", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(november, march),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val axis = stats.priceSpecs.first().axis()
        assertEquals(PriceAxisUnit.MONTH, axis.unit)
        assertEquals(5, axis.spanUnits)
        assertEquals(listOf("25/11", "25/12", "26/01", "26/02", "26/03"), axis.labels)
        assertEquals(listOf(6400L, null, null, null, 7200L), axis.values)
    }

    @Test
    fun priceAxisUsesDaysWhenPurchaseSpanIsShort() {
        val december = item("a", inboundDate = "2026-12-01", priceCents = 6900)
        val later = item("b", inboundDate = "2026-12-04", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(december, later),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val spec = stats.priceSpecs.first()
        val axis = spec.axis()
        // 跨度 3 天：按天展开，中间没有采购的日期为 null
        assertEquals(PriceAxisUnit.DAY, spec.unit)
        assertEquals(listOf("12/1", "12/2", "12/3", "12/4"), axis.labels)
        assertEquals(listOf(6900L, null, null, 7200L), axis.values)
        assertEquals(2, spec.points.size)
    }

    @Test
    fun priceAxisSwitchesToMonthsBeyondFortyFiveDays() {
        val june = item("a", inboundDate = "2026-06-01", priceCents = 6900)
        val august = item("b", inboundDate = "2026-08-01", priceCents = 7200)
        val stats = StatsEngine.analyze(
            items = listOf(june, august),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val axis = stats.priceSpecs.first().axis()
        assertEquals(PriceAxisUnit.MONTH, axis.unit)
        assertEquals(listOf("6 月", "7 月", "8 月"), axis.labels)
        assertEquals(listOf(6900L, null, 7200L), axis.values)
    }

    @Test
    fun actualConsumptionComesFromLedgerByDay() {
        val roll = item("a", remaining = 700, inboundDate = "2026-11-01", status = MaterialStatus.IN_USE)
        val log = log(roll, grams = 300, date = today.minusDays(2))
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = listOf(log),
            today = today,
            range = StatsRange.LAST_7_DAYS,
            category = null
        )
        assertEquals(300L, stats.totalUsageGrams)
        // 300 g × ¥69 / 1000 g = ¥20.7
        assertEquals(2070L, stats.totalUsageCostCents)
        assertEquals(0, stats.estimateSharePercent)
        val consumedBucket = stats.buckets.first { it.end == today.minusDays(2) }
        assertEquals(300L, consumedBucket.usageGrams)
    }

    @Test
    fun windowBeforeLedgerStartFallsBackToEstimate() {
        // 60 天前入库、已用 300 g、没有任何流水：只能估算
        val roll = item(
            "a",
            remaining = 700,
            inboundDate = today.minusDays(60).toString(),
            status = MaterialStatus.IN_USE
        )
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = emptyList(),
            today = today,
            range = StatsRange.LAST_30_DAYS,
            category = null
        )
        assertTrue(stats.totalUsageGrams in 100..300)
        assertEquals(100, stats.estimateSharePercent)
        assertTrue(stats.buckets.any { it.estimated })
    }

    @Test
    fun inventoryTrendEndsAtCurrentRemainingAndReplenishmentSeesShortage() {
        val roll = item(
            "a",
            remaining = 240,
            inboundDate = today.minusDays(20).toString(),
            status = MaterialStatus.IN_USE
        )
        val logs = listOf(log(roll, grams = 760, date = today.minusDays(5)))
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = logs,
            today = today,
            range = StatsRange.LAST_12_MONTHS,
            category = null
        )
        assertEquals(240L, stats.currentStockGrams)
        assertEquals(240L, stats.inventoryTrend.points.last().grams)
        // 库存走势自动从最早入库月份（2026-11）画到当月（2026-12）
        assertEquals(2, stats.inventoryTrend.points.size)
        assertEquals("2026 年 11 月", stats.inventoryTrend.points.first().fullLabel)
        // 760 g / 30 天 ≈ 25.3 g/天，240 g 只够约 9 天
        assertEquals(9, stats.daysOfStock)
        assertEquals(1, stats.replenishments.size)
        assertTrue(stats.replenishments.first().rolls >= 1)
    }

    @Test
    fun discardDoesNotCountAsConsumption() {
        val discarded = item(
            "a",
            remaining = 1000,
            priceCents = 5000,
            inboundDate = today.minusDays(10).toString(),
            status = MaterialStatus.DISCARDED
        )
        val stats = StatsEngine.analyze(
            items = listOf(discarded),
            logs = listOf(
                log(
                    discarded,
                    grams = 1000,
                    date = today.minusDays(3),
                    kind = ConsumptionKind.DISCARD,
                    remainingAfter = 1000
                )
            ),
            today = today,
            range = StatsRange.LAST_30_DAYS,
            category = null
        )
        assertEquals(0L, stats.totalUsageGrams)
        assertEquals(1, stats.discardRolls)
        assertEquals(1000L, stats.discardGrams)
        assertNotNull(stats.ledgerStartLabel)
    }
}
