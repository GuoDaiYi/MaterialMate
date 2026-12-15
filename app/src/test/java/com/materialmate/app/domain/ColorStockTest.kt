package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.InventoryItemEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/** 数据页「颜色库存」看板的聚合口径。 */
class ColorStockTest {

    private val today: LocalDate = LocalDate.of(2026, 12, 14)

    private fun item(
        id: String,
        color: String,
        colorHexes: String,
        remaining: Int,
        unitWeight: Int = 1000,
        status: MaterialStatus = MaterialStatus.IN_USE
    ) = InventoryItemEntity(
        id = id,
        ticketNo = "261214-BAM-WH-PLA-Basic-$id",
        brandName = "拓竹",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = color,
        colorHex = colorHexes.substringBefore('|'),
        colorHexes = colorHexes,
        unitWeightGrams = unitWeight,
        remainingGrams = remaining,
        unitPriceCents = 6900,
        inboundDate = "2026-11-01",
        note = "",
        status = status.storageValue,
        createdAt = 1L
    )

    @Test
    fun singleColorRollsAreSummedAndSortedByRemainingGrams() {
        val stats = StatsEngine.analyze(
            items = listOf(
                item("a", "黑", "#000000", 1000),
                item("b", "黑", "#000000", 500),
                item("c", "白", "#FFFFFF", 600),
                item("d", "红", "#FF0000", 200)
            ),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val stocks = stats.colorStocks
        assertEquals(listOf("黑", "白", "红"), stocks.map { it.name })
        assertEquals(listOf(2, 1, 1), stocks.map { it.rolls })
        assertEquals(listOf(1500L, 600L, 200L), stocks.map { it.remainingGrams })
        // 1500 / 2300 → 65%，600 → 26%，200 → 9%
        assertEquals(listOf(65, 26, 9), stocks.map { it.sharePercent })
        assertEquals(100, stocks.sumOf { it.sharePercent })
        assertEquals("#000000", stocks.first().hex)
    }

    @Test
    fun multiColorRollsAreExcludedFromColorStock() {
        val stats = StatsEngine.analyze(
            items = listOf(
                item("silk", "红/金", "#FF0000|#FFD700", 800),
                item("red", "红", "#FF0000", 1000)
            ),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        val stocks = stats.colorStocks.associateBy { it.name }
        assertEquals(setOf("红"), stocks.keys)
        assertEquals(1, stocks.getValue("红").rolls)
        assertEquals(1000L, stocks.getValue("红").remainingGrams)
        assertEquals(100, stocks.getValue("红").sharePercent)
    }

    @Test
    fun inventoryWithOnlyMultiColorRollsHasEmptyColorStock() {
        val stats = StatsEngine.analyze(
            items = listOf(
                item("silk", "蓝/紫/青", "#0000FF|#800080|#00FFFF", 1200)
            ),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        assertTrue(stats.colorStocks.isEmpty())
    }

    @Test
    fun discardedAndUsedUpRollsAreNotCounted() {
        val stats = StatsEngine.analyze(
            items = listOf(
                item("keep", "黑", "#000000", 500),
                item("discard", "蓝", "#0000FF", 900, status = MaterialStatus.DISCARDED),
                item("empty", "灰", "#808080", 0, status = MaterialStatus.USED_UP)
            ),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        assertEquals(listOf("黑"), stats.colorStocks.map { it.name })
        assertEquals(1, stats.colorStocks.single().rolls)
        assertEquals(500L, stats.colorStocks.single().remainingGrams)
    }

    @Test
    fun emptyInventoryProducesEmptyColorStocks() {
        val stats = StatsEngine.analyze(
            items = emptyList(),
            logs = emptyList(),
            today = today,
            range = StatsRange.AUTO,
            category = null
        )
        assertTrue(stats.colorStocks.isEmpty())
    }
}
