package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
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

/**
 * End-to-end Room checks for the v5 write protocol and SQL-first stats reads.
 * Uses the production callbacks so revision triggers are exercised too.
 */
@RunWith(AndroidJUnit4::class)
class StatsAndWriteProtocolTest {
    private lateinit var database: AppDatabase
    private lateinit var inventory: InventoryRepository
    private lateinit var spools: SpoolRepository
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        spools.saveType(null, "协议测试料盘", "TST", detachable = true)
        typeId = spools.types.first().single { it.code == "TST" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRoll(): String {
        val ticket = inventory.addBatch(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 1, totalPriceCents = 2500,
            inboundDate = LocalDate.now(), note = "",
            spoolAssignments = listOf(SpoolAssignment.New(typeId, true))
        ).getOrThrow().single()
        return database.inventoryDao().findByTicket(ticket).id
    }

    @Test
    fun optimisticVersionPreventsLostUpdatesAndStaleAdjustments() = runBlocking {
        val id = addRoll()
        val initial = database.inventoryDao().find(id)!!
        assertEquals(0L, initial.version)

        val logId = inventory.updateRoll(
            id = id, remainingGrams = 800, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        val afterFirst = database.inventoryDao().find(id)!!
        assertEquals(800, afterFirst.remainingGrams)
        assertEquals(1L, afterFirst.version)

        // A second writer still holding version 0 must not overwrite the 800 g state.
        val stale = runCatching {
            inventory.updateRoll(
                id = id, remainingGrams = 700, note = "stale",
                logKind = ConsumptionKind.CONSUME, expectedVersion = 0
            )
        }.exceptionOrNull()
        assertTrue(stale is InventoryChangedException)
        assertEquals(800, database.inventoryDao().find(id)!!.remainingGrams)

        val staleAdjust = runCatching {
            inventory.adjustConsume(logId, 300, expectedVersion = 0)
        }.exceptionOrNull()
        assertTrue(staleAdjust is InventoryChangedException)

        val adjusted = inventory.adjustConsume(logId, 300, expectedVersion = afterFirst.version)
        assertEquals(700, adjusted.currentRemainingAfter)
        assertEquals(2L, database.inventoryDao().find(id)!!.version)
    }

    @Test
    fun undoOnlyLatestConsumeAndRestoresRelativeBalance() = runBlocking {
        val id = addRoll()
        val initial = database.inventoryDao().find(id)!!
        val firstLog = inventory.updateRoll(
            id, 900, "", logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        val afterFirst = database.inventoryDao().find(id)!!
        val secondLog = inventory.updateRoll(
            id, 800, "", logKind = ConsumptionKind.CONSUME, expectedVersion = afterFirst.version
        )!!

        val staleUndo = runCatching {
            inventory.undoConsume(id, firstLog, 1000, MaterialStatus.UNOPENED)
        }.exceptionOrNull()
        assertTrue(staleUndo is IllegalArgumentException)
        assertTrue(staleUndo!!.message!!.contains("最近一条"))
        assertEquals(800, database.inventoryDao().find(id)!!.remainingGrams)

        inventory.undoConsume(id, secondLog, 900, MaterialStatus.IN_USE)
        assertEquals(900, database.inventoryDao().find(id)!!.remainingGrams)
        assertEquals(1, database.consumptionLogDao().all().size)

        inventory.undoConsume(id, firstLog, 1000, MaterialStatus.UNOPENED)
        assertEquals(1000, database.inventoryDao().find(id)!!.remainingGrams)
        assertEquals(0, database.consumptionLogDao().all().size)
    }

    @Test
    fun sqlAggregatesAndOnDemandDetailsSeeTheCommittedLedger() = runBlocking {
        val id = addRoll()
        val initial = database.inventoryDao().find(id)!!
        val logId = inventory.updateRoll(
            id, 800, "", logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        val afterConsume = database.inventoryDao().find(id)!!
        inventory.adjustConsume(logId, 300, expectedVersion = afterConsume.version)

        val today = LocalDate.now()
        val repository = StatsRepository(database.statsDao())
        val home = repository.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(300L, home.todayGrams)
        assertEquals(750L, home.todayCostCents)
        assertEquals(300L, home.trend.totalUsageGrams)
        assertEquals(750L, home.trend.totalUsageCostCents)
        assertEquals(7, home.trend.buckets.size)
        assertEquals(300L, home.trend.buckets.last().usageGrams)
        assertTrue(home.trend.colorStocks.any { it.name == "红" && it.remainingGrams == 700L })

        val bucket = home.trend.buckets.last()
        val detail = repository.loadBucketUsage(bucket)
        assertEquals(300L, detail.usageGrams)
        assertEquals(750L, detail.usageCostCents)
        assertEquals(1, detail.rows.size)
        assertEquals(300L, detail.rows.single().grams)
        assertEquals(750L, detail.rows.single().costCents)
        assertTrue(detail.rows.single().hexes.isNotEmpty())

        val color = repository.loadColorDetail("红")
        assertNotNull(color)
        assertEquals(700L, color!!.remainingGrams)
        assertEquals(1750L, color.valueCents)
    }

    @Test
    fun revisionRowChangesAfterEachKindOfWrite() = runBlocking {
        val repository = StatsRepository(database.statsDao())
        val before = repository.observeRevision().first()
        val id = addRoll()
        val afterInbound = repository.observeRevision().first()
        assertTrue(afterInbound > before)

        val item = database.inventoryDao().find(id)!!
        val logId = inventory.updateRoll(
            id, 800, "", logKind = ConsumptionKind.CONSUME, expectedVersion = item.version
        )!!
        val afterConsume = repository.observeRevision().first()
        assertTrue(afterConsume > afterInbound)

        inventory.adjustConsume(logId, 300, expectedVersion = database.inventoryDao().find(id)!!.version)
        val afterAdjust = repository.observeRevision().first()
        assertTrue(afterAdjust > afterConsume)
    }
}
