package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

/**
 * v5.2 「删除消耗记录」的事务 / 账本 / 日统计回归。
 *
 * Uses the production database callbacks ([AppDatabase.buildInMemory]) so the
 * `consumption_log` → `usage_daily` / `data_revision` triggers and the
 * append-only `stock_event` guards are exercised, not just the repositories.
 */
@RunWith(AndroidJUnit4::class)
class ConsumeDeleteRepositoryTest {
    private lateinit var database: AppDatabase
    private lateinit var inventory: InventoryRepository
    private lateinit var spools: SpoolRepository
    private lateinit var ledger: StockEventRepository
    private lateinit var stats: StatsRepository
    private lateinit var queries: ConsumeQueryRepository
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        ledger = StockEventRepository(database)
        stats = StatsRepository(database.statsDao())
        queries = ConsumeQueryRepository(database)
        spools.saveType(null, "删除测试料盘", "DLT", detachable = true)
        typeId = spools.types.first().single { it.code == "DLT" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRoll(): String = inventory.addBatch(
        brandName = "拓竹",
        brandCode = "BAM",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "白",
        colorCode = "WH",
        colorHex = "#FFFFFF",
        colorHexes = "#FFFFFF",
        unitWeightGrams = 1000,
        rollCount = 1,
        totalPriceCents = 2500,
        inboundDate = LocalDate.now(),
        note = "",
        spoolAssignments = listOf(SpoolAssignment.New(typeId, true))
    ).getOrThrow().single()

    private suspend fun item(ticket: String) =
        inventory.items.first().first { it.ticketNo == ticket }

    private suspend fun allLogs(): List<ConsumptionLogEntity> = database.consumptionLogDao().all()

    private suspend fun todayGrams(): Long = stats.loadTodayUsage(LocalDate.now()).grams

    private suspend fun todayCost(): Long = stats.loadTodayUsage(LocalDate.now()).costCents

    private suspend fun assertFailsWithMessage(expected: String, block: suspend () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("expected IllegalArgumentException but was $error", error is IllegalArgumentException)
        assertEquals(expected, error?.message)
    }

    @Test
    fun deletingAnOlderConsumeRestoresStockShiftsLaterSnapshotAndUpdatesTodayUsage() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val firstLog = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        val secondLog = inventory.updateRoll(
            roll.id, 700, roll.note, logKind = ConsumptionKind.CONSUME,
            expectedVersion = database.inventoryDao().find(roll.id)!!.version
        )!!
        assertEquals(300L, todayGrams())
        assertEquals(750L, todayCost())
        val revisionBefore = database.statsDao().currentRevision()!!

        // 删除较早的 200 g：700 → 900，后面那条 100 g 的「事件后剩余」快照同步 +200。
        val deletion = inventory.deleteConsume(firstLog, expectedVersion = database.inventoryDao().find(roll.id)!!.version)
        assertEquals(firstLog, deletion.logId)
        assertEquals(200, deletion.grams)
        assertTrue(deletion.stockRestored)
        assertEquals(200, deletion.restoredGrams)
        assertEquals(700, deletion.previousRemaining)
        assertEquals(900, deletion.newRemaining)
        assertEquals(MaterialStatus.IN_USE, deletion.newStatus)

        val current = database.inventoryDao().find(roll.id)!!
        assertEquals(900, current.remainingGrams)
        assertEquals(MaterialStatus.IN_USE.storageValue, current.status)
        assertNull(database.consumptionLogDao().findById(firstLog))
        val remainingLog = allLogs().single()
        assertEquals(secondLog, remainingLog.id)
        assertEquals(-100, remainingLog.gramsDelta)
        assertEquals(900, remainingLog.remainingAfter)
        assertEquals(listOf(secondLog), queries.recentConsumptions(10).map { it.log.id })
        assertEquals(1, queries.consumeLogCount())

        // 日统计触发器同事务回滚掉这 200 g / ¥5.00；数据页读到的今日消耗与消耗趋势一起变化。
        assertEquals(100L, todayGrams())
        assertEquals(250L, todayCost())
        val home = stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertEquals(100L, home.todayGrams)
        assertEquals(250L, home.todayCostCents)
        assertEquals(100L, home.trend.totalUsageGrams)
        assertEquals(250L, home.trend.totalUsageCostCents)
        assertTrue(database.statsDao().currentRevision()!! > revisionBefore)

        // 追加式账本追加一条 UNDO_CONSUME（引用被删流水 id），总额与投影仍对账。
        val event = ledger.eventsForItem(roll.id).last()
        assertEquals("UNDO_CONSUME", event.eventType)
        assertEquals(200, event.deltaGrams)
        assertEquals(900, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(firstLog, event.referenceLogId)
        assertTrue(event.detail.contains("删除消耗记录"))
        assertEquals(900L, ledger.sumDelta(roll.id))
        assertTrue(ledger.verify().ok)
    }

    @Test
    fun deletingTheOnlyConsumeRestoresTheFullUnopenedRoll() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val logId = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        assertEquals(200L, todayGrams())

        val deletion = inventory.deleteConsume(logId)
        assertTrue(deletion.stockRestored)
        assertEquals(200, deletion.restoredGrams)
        assertEquals(1000, deletion.newRemaining)
        assertEquals(MaterialStatus.UNOPENED, deletion.newStatus)

        val current = database.inventoryDao().find(roll.id)!!
        assertEquals(1000, current.remainingGrams)
        assertEquals(MaterialStatus.UNOPENED.storageValue, current.status)
        assertTrue(allLogs().isEmpty())
        assertTrue(queries.recentConsumptions(10).isEmpty())
        assertEquals(0, queries.consumeLogCount())
        assertEquals(0L, todayGrams())
        assertEquals(0L, todayCost())
        assertTrue(ledger.verify().ok)
    }

    @Test
    fun deletingAConsumeOnAnAlreadyFullRollClampsWithoutInventingGrams() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val logId = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        // 之后被手动改回「未拆封」，余量已是 1000 g：删除旧消耗不能再加 200 g。
        inventory.updateStatus(roll.id, MaterialStatus.UNOPENED, "")
        val before = database.inventoryDao().find(roll.id)!!
        assertEquals(1000, before.remainingGrams)
        assertEquals(MaterialStatus.UNOPENED.storageValue, before.status)

        val deletion = inventory.deleteConsume(logId, expectedVersion = before.version)
        assertTrue(deletion.stockRestored)
        assertEquals(0, deletion.restoredGrams)
        assertEquals(1000, deletion.previousRemaining)
        assertEquals(1000, deletion.newRemaining)
        assertEquals(MaterialStatus.UNOPENED, deletion.newStatus)
        assertNull(database.consumptionLogDao().findById(logId))
        val current = database.inventoryDao().find(roll.id)!!
        assertEquals(1000, current.remainingGrams)
        assertEquals(MaterialStatus.UNOPENED.storageValue, current.status)

        val event = ledger.eventsForItem(roll.id).last()
        assertEquals("UNDO_CONSUME", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertEquals(logId, event.referenceLogId)
        assertEquals(1000L, ledger.sumDelta(roll.id))
        assertTrue(ledger.verify().ok)
        assertEquals(0L, todayGrams())
    }

    @Test
    fun deletingAConsumeOfADiscardedRollOnlyRemovesTheRecordWithoutTouchingStock() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val logId = inventory.updateRoll(roll.id, 900, roll.note, logKind = ConsumptionKind.CONSUME)!!
        inventory.updateStatus(roll.id, MaterialStatus.DISCARDED, "受潮")
        val before = database.inventoryDao().find(roll.id)!!
        val eventCount = ledger.eventsForItem(roll.id).size
        assertEquals(MaterialStatus.DISCARDED.storageValue, before.status)
        assertEquals(900, before.remainingGrams)

        val deletion = inventory.deleteConsume(logId)
        assertFalse(deletion.stockRestored)
        assertEquals(0, deletion.restoredGrams)
        assertNull(deletion.newStatus)
        assertNull(database.consumptionLogDao().findById(logId))

        val after = database.inventoryDao().find(roll.id)!!
        assertEquals(900, after.remainingGrams)
        assertEquals(MaterialStatus.DISCARDED.storageValue, after.status)
        // 记录型删除不追加库存事件；已废弃卷的投影与账本保持不变。
        assertEquals(eventCount, ledger.eventsForItem(roll.id).size)
        assertEquals(900L, ledger.sumDelta(roll.id))
        assertTrue(ledger.verify().ok)
        assertEquals(0L, todayGrams())
    }

    @Test
    fun deletingAConsumeOfADeletedRollOnlyRemovesTheRecordAndKeepsTerminalLedger() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val logId = inventory.updateRoll(roll.id, 900, roll.note, logKind = ConsumptionKind.CONSUME)!!
        val spoolId = spools.spools.first().first { it.materialTicketNo == ticket }.spool.id
        inventory.delete(roll.id, setOf(spoolId), deleteSpools = false)
        val eventCount = ledger.eventsForItem(roll.id).size
        assertNull(database.inventoryDao().find(roll.id))

        val deletion = inventory.deleteConsume(logId)
        assertFalse(deletion.stockRestored)
        assertEquals(0, deletion.restoredGrams)
        assertNull(deletion.newStatus)
        assertNull(database.consumptionLogDao().findById(logId))
        assertNull(database.inventoryDao().find(roll.id))
        // DELETE 事件仍是该卷最后一条事件，账本禁止改删。
        assertEquals(eventCount, ledger.eventsForItem(roll.id).size)
        assertEquals("DELETE", ledger.eventsForItem(roll.id).last().eventType)
        assertEquals(0L, ledger.sumDelta(roll.id))
        assertTrue(ledger.verify().ok)
        assertEquals(0L, todayGrams())
    }

    @Test
    fun deletingRejectsNonConsumeMissingRowsAndStaleVersionsWithoutSideEffects() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val consumeLog = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        // 默认 logKind=ADJUST：这是手动调整，不是消耗记录，不能从消耗列表删除。
        val adjustLog = inventory.updateRoll(roll.id, 700, roll.note)!!
        val version = database.inventoryDao().find(roll.id)!!.version

        assertFailsWithMessage("只能删除消耗记录") { inventory.deleteConsume(adjustLog) }
        assertFailsWithMessage("这条消耗记录已不存在") { inventory.deleteConsume(123_456L) }
        val stale = runCatching { inventory.deleteConsume(consumeLog, expectedVersion = version - 1) }.exceptionOrNull()
        assertTrue("stale delete must be rejected, got $stale", stale is InventoryChangedException)

        // 全部失败路径都不得改动流水或库存。
        assertNotNull(database.consumptionLogDao().findById(consumeLog))
        assertEquals(2, allLogs().size)
        assertEquals(700, database.inventoryDao().find(roll.id)!!.remainingGrams)
    }
}
