package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/** 数据页二级入口的数据底座：颜色明细、消耗趋势桶明细与采购逐笔字段。 */
class StatsDetailsTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 11)
    private val zone: ZoneId = ZoneId.systemDefault()

    private fun item(
        id: String,
        colorName: String = "红",
        hex: String = "#E53935",
        unitWeight: Int = 1000,
        remaining: Int = 800,
        priceCents: Int = 2500,
        inboundDate: String = "2026-11-01",
        status: MaterialStatus = MaterialStatus.IN_USE,
        brand: String = "拓竹",
        type: String = "PLA",
        subtype: String = "Basic"
    ) = InventoryItemEntity(
        id = id,
        ticketNo = "261101-$id-PLA-Basic-01",
        brandName = brand,
        typeName = type,
        subtypeName = subtype,
        colorName = colorName,
        colorHex = hex,
        colorHexes = hex,
        unitWeightGrams = unitWeight,
        remainingGrams = remaining,
        unitPriceCents = priceCents,
        inboundDate = inboundDate,
        note = "",
        status = status.storageValue,
        createdAt = 1L
    )

    private fun log(
        item: InventoryItemEntity,
        grams: Int,
        at: LocalDateTime,
        kind: ConsumptionKind = ConsumptionKind.CONSUME
    ) = ConsumptionLogEntity(
        itemId = item.id,
        occurredAt = at.atZone(zone).toInstant().toEpochMilli(),
        kind = kind.storageValue,
        gramsDelta = -grams,
        remainingAfter = item.remainingGrams,
        unitWeightGrams = item.unitWeightGrams,
        unitPriceCents = item.unitPriceCents,
        brandName = item.brandName,
        typeName = item.typeName,
        subtypeName = item.subtypeName,
        colorName = item.colorName
    )

    @Test
    fun dailyBucketDetailsAddUpToBucketTotalsAndFlagEstimates() {
        val roll = item(id = "red", remaining = 700)
        val use = log(roll, 100, LocalDateTime.of(2026, 12, 5, 14, 30))
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = listOf(use),
            today = today,
            range = StatsRange.LAST_30_DAYS,
            category = null
        )

        assertEquals(30, stats.buckets.size)
        assertEquals(stats.buckets.size, stats.usageDetails.size)
        stats.buckets.zip(stats.usageDetails).forEachIndexed { index, (bucket, detail) ->
            assertEquals("bucket $index 名称", bucket.label, detail.label)
            assertEquals("bucket $index 起始日", bucket.start, detail.start)
            assertEquals("bucket $index 克数", bucket.usageGrams, detail.usageGrams)
            assertEquals("bucket $index 金额", bucket.usageCostCents, detail.usageCostCents)
            assertEquals("bucket $index 明细克数合计", bucket.usageGrams, detail.rows.sumOf { it.grams })
            assertEquals("bucket $index 明细金额合计", bucket.usageCostCents, detail.rows.sumOf { it.costCents })
            assertEquals(
                "bucket $index 估算克数",
                detail.rows.filter { it.estimated }.sumOf { it.grams },
                detail.estimatedGrams
            )
        }

        val useDay = stats.usageDetails.single { it.start == LocalDate.of(2026, 12, 5) }
        assertEquals(100L, useDay.usageGrams)
        val onlyRow = useDay.rows.single()
        assertFalse(onlyRow.estimated)
        assertEquals(ConsumptionKind.CONSUME, onlyRow.kind)
        assertEquals(use.occurredAt, onlyRow.occurredAt)
        assertEquals(100L, onlyRow.grams)
        assertEquals(250L, onlyRow.costCents)
        assertEquals(listOf("#E53935"), onlyRow.hexes)
        assertTrue(onlyRow.material.contains("拓竹"))
        assertTrue(onlyRow.material.contains("1 kg"))
        assertEquals(1, useDay.rows.count { !it.estimated })

        val estimatedDay = stats.usageDetails.first { it.estimatedGrams > 0 }
        assertTrue(estimatedDay.rows.any { it.estimated })
        assertTrue(stats.usageDetails.filter { it.estimatedGrams > 0 }.all { detail ->
            detail.rows.filter { it.estimated }.all { row ->
                row.occurredAt == null && row.kind == null && row.grams > 0
            }
        })

        // 没有任何事件也没有估算的桶：明细为空，汇总为 0。
        val emptyDay = stats.usageDetails.last()
        assertEquals(LocalDate.of(2026, 12, 11), emptyDay.start)
        assertEquals(0L, emptyDay.usageGrams)
        assertTrue(emptyDay.rows.isEmpty())
    }

    @Test
    fun monthlyBucketDetailAggregatesLogsInsideThatMonth() {
        val roll = item(id = "red", remaining = 500, inboundDate = "2026-11-03")
        val nov = log(roll, 200, LocalDateTime.of(2026, 11, 3, 10, 15))
        val dec = log(roll, 100, LocalDateTime.of(2026, 12, 5, 9, 5))
        val stats = StatsEngine.analyze(
            items = listOf(roll),
            logs = listOf(nov, dec),
            today = today,
            range = StatsRange.LAST_3_MONTHS,
            category = null
        )

        assertEquals(listOf(10, 11, 12), stats.buckets.map { it.start.monthValue })
        val novDetail = stats.usageDetails.single { it.start.monthValue == 11 }
        val decDetail = stats.usageDetails.single { it.start.monthValue == 12 }
        assertEquals(200L, novDetail.usageGrams)
        assertEquals(200L, novDetail.rows.single().grams)
        assertEquals(0L, novDetail.estimatedGrams)
        assertEquals(100L, decDetail.usageGrams)
        assertEquals(dec.occurredAt, decDetail.rows.single().occurredAt)
        assertTrue(stats.usageDetails.single { it.start.monthValue == 10 }.rows.isEmpty())
    }

    @Test
    fun colorDetailListsOnlySingleColorRollsAndMatchesSummary() {
        val redA = item(id = "redA", remaining = 800, priceCents = 2500)
        val redB = item(id = "redB", unitWeight = 500, remaining = 300, priceCents = 1300)
        val white = item(id = "white", colorName = "白", hex = "#FFFFFF", remaining = 600)
        val multi = item(
            id = "multi",
            colorName = "红/金",
            hex = "#E53935|#D4AF37",
            remaining = 500
        )
        val discarded = item(id = "discarded", remaining = 900, status = MaterialStatus.DISCARDED)
        val empty = item(id = "empty", remaining = 0, status = MaterialStatus.USED_UP)
        val blue = item(id = "blue", colorName = "蓝", hex = "#1E88E5", remaining = 1200)
        val stats = StatsEngine.analyze(
            items = listOf(redA, redB, white, multi, discarded, empty, blue),
            logs = emptyList(),
            today = today,
            range = StatsRange.LAST_30_DAYS,
            category = null,
            purchases = emptyList()
        )

        assertEquals(listOf("蓝", "红", "白"), stats.colorStocks.map { it.name })
        assertEquals(stats.colorStocks.map { it.name }, stats.colorDetails.map { it.name })
        stats.colorStocks.zip(stats.colorDetails).forEach { (stock, detail) ->
            assertEquals(stock.name, detail.name)
            assertEquals(stock.hex, detail.hex)
            assertEquals(stock.rolls, detail.rolls)
            assertEquals(stock.remainingGrams, detail.remainingGrams)
            assertEquals(stock.sharePercent, detail.sharePercent)
            assertEquals(stock.rolls, detail.items.size)
            assertEquals(stock.rolls, detail.specs.sumOf { it.rolls })
            assertEquals(stock.remainingGrams, detail.specs.sumOf { it.remainingGrams })
            assertEquals(stock.remainingGrams, detail.items.sumOf { it.remainingGrams.toLong() })
        }
        assertEquals(100, stats.colorDetails.sumOf { it.sharePercent })

        val red = stats.colorDetails.single { it.name == "红" }
        assertEquals("#E53935", red.hex)
        assertEquals(2, red.rolls)
        assertEquals(1100L, red.remainingGrams)
        assertEquals(listOf("redA", "redB"), red.items.map { it.itemId })
        assertEquals(listOf("1 kg", "0.5 kg"), red.specs.map { it.displayName.substringAfterLast(" · ") })
        assertEquals(2780L, red.valueCents)
        assertTrue(red.items.none { it.itemId == "multi" || it.itemId == "discarded" || it.itemId == "empty" })
        assertTrue(stats.colorDetails.none { it.name == "红/金" || it.name == "金" })

        val blueDetail = stats.colorDetails.single { it.name == "蓝" }
        assertEquals(1, blueDetail.rolls)
        assertEquals("#1E88E5", blueDetail.hex)
        assertEquals(1200L, blueDetail.remainingGrams)
    }

    @Test
    fun emptyInventoryHasNoColorDetails() {
        val stats = StatsEngine.analyze(
            items = emptyList(),
            logs = emptyList(),
            today = today,
            range = StatsRange.TODAY,
            category = null,
            purchases = emptyList()
        )
        assertTrue(stats.colorDetails.isEmpty())
        assertTrue(stats.usageDetails.isEmpty())
        assertTrue(stats.hasData.not())
        assertNull(stats.colorDetails.firstOrNull())
    }
}
