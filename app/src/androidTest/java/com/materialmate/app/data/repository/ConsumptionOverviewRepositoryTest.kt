package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.time.ZoneId

/**
 * v5.2 方案 B「消耗总览」真实 SQL / 触发器回归（生产 callback 的 in-memory Room）：
 * 验证 `colorUsageRows` 的分组与同口径过滤、上期对比、按色用量占比与「最先见底」估算，
 * 以及这些聚合在真实 Room 生成代码上可执行。
 */
@RunWith(AndroidJUnit4::class)
class ConsumptionOverviewRepositoryTest {
    private lateinit var database: AppDatabase
    private lateinit var inventory: InventoryRepository
    private lateinit var spools: SpoolRepository
    private val today: LocalDate = LocalDate.now()
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        spools.saveType(null, "总览测试料盘", "OVR", detachable = true)
        typeId = spools.types.first().single { it.code == "OVR" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRoll(colorName: String, colorCode: String, hex: String, priceCents: Long): InventoryItemEntity {
        val ticket = inventory.addBatch(
            brandName = "拓竹",
            brandCode = "BAM",
            typeName = "PLA",
            subtypeName = "Basic",
            colorName = colorName,
            colorCode = colorCode,
            colorHex = hex,
            colorHexes = hex,
            unitWeightGrams = 1000,
            rollCount = 1,
            totalPriceCents = priceCents,
            inboundDate = today.minusDays(45L),
            note = "",
            spoolAssignments = listOf(SpoolAssignment.New(typeId, true))
        ).getOrThrow().single()
        return inventory.items.first().first { it.ticketNo == ticket }
    }

    /** 直接写一条历史日期的 CONSUME 流水；businessDate / usage_daily 触发器由真实 schema 处理。 */
    private suspend fun log(item: InventoryItemEntity, daysAgo: Long, grams: Int) {
        val date = today.minusDays(daysAgo)
        val occurredAt = date.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        database.consumptionLogDao().insert(
            ConsumptionLogEntity(
                itemId = item.id,
                occurredAt = occurredAt,
                kind = "CONSUME",
                gramsDelta = -grams,
                remainingAfter = (item.remainingGrams - grams).coerceAtLeast(0),
                unitWeightGrams = item.unitWeightGrams,
                unitPriceCents = item.unitPriceCents,
                brandName = item.brandName,
                typeName = item.typeName,
                subtypeName = item.subtypeName,
                colorName = item.colorName,
                businessDate = date.toString()
            )
        )
    }

    @Test
    fun overviewReadsRealSqlAggregatesForComparisonColorSharesAndRunways() = runBlocking {
        val black = addRoll("黑", "BK", "#1E1E1E", priceCents = 2500)
        val white = addRoll("白", "WH", "#FFFFFF", priceCents = 3000)

        // 当前 7 天窗口：黑 100 g + 白 50 g = 150 g / 40 分；上一等长窗口：黑 60 g / 15 分。
        log(black, daysAgo = 2L, grams = 100)
        log(white, daysAgo = 1L, grams = 50)
        log(black, daysAgo = 8L, grams = 60)
        // 40 天前的历史消耗：不在当前窗口、不在上一窗口、也不在近 30 天续航窗口内。
        log(black, daysAgo = 40L, grams = 500)

        val home = StatsRepository(database.statsDao()).loadHome(StatsRange.LAST_7_DAYS, today)
        val trend = home.trend
        assertEquals(150L, trend.totalUsageGrams)
        assertEquals(400L, trend.totalUsageCostCents)
        assertEquals(7, trend.buckets.size)
        assertTrue(trend.bucketDaily)

        val overview = trend.overview
        assertNotNull(overview.comparison)
        assertEquals(60L, overview.comparison?.previousGrams)
        assertEquals(150, overview.comparison?.changePercent) // (150 − 60) ÷ 60 = +150%
        assertEquals(21L, overview.averageDailyGrams) // 150 ÷ 7
        assertEquals(57L, overview.averageDailyCostCents) // 400 ÷ 7

        // 「用在哪」与 usage_daily 同口径：当前窗口颜色分组之和 = 窗口总用量。
        assertEquals(150L, overview.colorUsages.sumOf { it.grams })
        assertEquals(listOf("黑", "白"), overview.colorUsages.map { it.name })
        assertEquals(listOf(100L, 50L), overview.colorUsages.map { it.grams })
        assertEquals(listOf(67, 33), overview.colorUsages.map { it.sharePercent })
        assertEquals(100, overview.colorUsages.sumOf { it.sharePercent })
        overview.colorUsages.forEach { usage ->
            assertEquals("字典色应解析成单色 HEX", 1, usage.hexes.size)
            assertTrue(usage.hexes.single().startsWith("#"))
        }

        // 「最先见底」按近 27–30 天的速度（固定近 30 天，不随 7 天窗口收窄）：
        // 黑 = 100 + 60 = 160 g；白 = 50 g；40 天前的 500 g 黑不计入。
        assertEquals(listOf("黑", "白"), overview.runways.map { it.name })
        val blackRunway = overview.runways.first()
        assertEquals(160L, blackRunway.usageGramsLast30Days)
        assertEquals(1000L, blackRunway.stockGrams)
        assertEquals(188, blackRunway.daysLeft) // round(1000 × 30 ÷ 160) = round(187.5) = 188
        assertEquals(today.plusDays(188), blackRunway.expectedEmptyDate)
        val whiteRunway = overview.runways.last()
        assertEquals(50L, whiteRunway.usageGramsLast30Days)
        assertEquals(600, whiteRunway.daysLeft)
        assertEquals(today.plusDays(600), whiteRunway.expectedEmptyDate)
    }
}
