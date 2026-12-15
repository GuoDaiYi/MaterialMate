package com.materialmate.app.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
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

@RunWith(AndroidJUnit4::class)
class ConsumeAdjustRepositoryTest {
    private lateinit var database: AppDatabase
    private lateinit var inventory: InventoryRepository
    private lateinit var spools: SpoolRepository
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        spools.saveType(null, "测试料盘", "TST", detachable = true)
        typeId = spools.types.first().single().id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRoll(detachable: Boolean = true): String = inventory.addBatch(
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
        inboundDate = LocalDate.of(2026, 12, 15),
        note = "",
        spoolAssignments = listOf(SpoolAssignment.New(typeId, detachable))
    ).getOrThrow().single()

    private suspend fun item(ticket: String) = inventory.items.first().first { it.ticketNo == ticket }

    private suspend fun allLogs(): List<ConsumptionLogEntity> = database.consumptionLogDao().all()

    private suspend fun assertFailsWithMessage(expected: String, block: suspend () -> Unit) {
        val error = runCatching { block() }.exceptionOrNull()
        assertTrue("expected IllegalArgumentException but was $error", error is IllegalArgumentException)
        assertEquals(expected, error?.message)
    }

    @Test
    fun adjustingGramsUpdatesLedgerSnapshotsRemainingAndStatus() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val firstLog = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        val secondLog = inventory.updateRoll(roll.id, 700, roll.note, logKind = ConsumptionKind.CONSUME)!!
        assertNotNull(firstLog)
        assertEquals(700, database.inventoryDao().find(roll.id)!!.remainingGrams)

        // 200 → 260：多消耗 60 g，当前剩余 640 g
        val raised = inventory.adjustConsume(firstLog, 260)
        assertEquals(200, raised.previousGrams)
        assertEquals(260, raised.newGrams)
        assertEquals(700, raised.currentRemainingBefore)
        assertEquals(640, raised.currentRemainingAfter)
        assertEquals(MaterialStatus.IN_USE, raised.newStatus)
        var current = database.inventoryDao().find(roll.id)!!
        assertEquals(640, current.remainingGrams)
        assertEquals(MaterialStatus.IN_USE.storageValue, current.status)
        var logs = allLogs().associateBy { it.id }
        assertEquals(-260, logs.getValue(firstLog).gramsDelta)
        assertEquals(740, logs.getValue(firstLog).remainingAfter)
        assertEquals(-100, logs.getValue(secondLog).gramsDelta)
        assertEquals(640, logs.getValue(secondLog).remainingAfter)

        // 260 → 150：退回 110 g，当前剩余 750 g；后一条流水的余量快照同步 +110
        val lowered = inventory.adjustConsume(firstLog, 150)
        assertEquals(750, lowered.currentRemainingAfter)
        logs = allLogs().associateBy { it.id }
        assertEquals(-150, logs.getValue(firstLog).gramsDelta)
        assertEquals(850, logs.getValue(firstLog).remainingAfter)
        assertEquals(-100, logs.getValue(secondLog).gramsDelta)
        assertEquals(750, logs.getValue(secondLog).remainingAfter)

        // 把后一条 100 g 调到 850 g：刚好用尽，状态转为已用尽
        val exhausted = inventory.adjustConsume(secondLog, 850)
        assertEquals(0, exhausted.currentRemainingAfter)
        assertEquals(MaterialStatus.USED_UP, exhausted.newStatus)
        current = database.inventoryDao().find(roll.id)!!
        assertEquals(0, current.remainingGrams)
        assertEquals(MaterialStatus.USED_UP.storageValue, current.status)
        logs = allLogs().associateBy { it.id }
        assertEquals(-850, logs.getValue(secondLog).gramsDelta)
        assertEquals(0, logs.getValue(secondLog).remainingAfter)
        // 较早那条流水不随后续调整变化
        assertEquals(-150, logs.getValue(firstLog).gramsDelta)
        assertEquals(850, logs.getValue(firstLog).remainingAfter)

        // 已用尽后把 850 g 调小到 300 g：恢复余量 550 g 并回到已使用
        val restored = inventory.adjustConsume(secondLog, 300)
        assertEquals(550, restored.currentRemainingAfter)
        assertEquals(MaterialStatus.IN_USE, restored.newStatus)
        current = database.inventoryDao().find(roll.id)!!
        assertEquals(550, current.remainingGrams)
        assertEquals(MaterialStatus.IN_USE.storageValue, current.status)
        logs = allLogs().associateBy { it.id }
        assertEquals(-300, logs.getValue(secondLog).gramsDelta)
        assertEquals(550, logs.getValue(secondLog).remainingAfter)
    }

    @Test
    fun adjustingRejectsOutOfBoundsAmountsAndLeavesDataUntouched() = runBlocking {
        val ticket = addRoll()
        val roll = item(ticket)
        val firstLog = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!

        // 已登记 200 g、当前剩余 800 g、整卷 1000 g：上限是 200 + 800 = 1000 g
        assertFailsWithMessage("最多可调整为 1000 g") { inventory.adjustConsume(firstLog, 1001) }
        assertFailsWithMessage("消耗量需大于 0") { inventory.adjustConsume(firstLog, 0) }
        var current = database.inventoryDao().find(roll.id)!!
        assertEquals(800, current.remainingGrams)
        var log = allLogs().single()
        assertEquals(-200, log.gramsDelta)
        assertEquals(800, log.remainingAfter)

        // 相同数量：不改任何数据
        val same = inventory.adjustConsume(firstLog, 200)
        assertEquals(200, same.previousGrams)
        assertEquals(200, same.newGrams)
        assertEquals(800, same.currentRemainingAfter)
        assertEquals(800, database.inventoryDao().find(roll.id)!!.remainingGrams)

        // 用尽后再调大超过当前可用量：上限 = 已登记 + 当前剩余 = 800 + 0
        val exhaustLog = inventory.updateRoll(roll.id, 0, roll.note, logKind = ConsumptionKind.CONSUME)!!
        assertFailsWithMessage("最多可调整为 800 g") { inventory.adjustConsume(exhaustLog, 801) }
        current = database.inventoryDao().find(roll.id)!!
        assertEquals(0, current.remainingGrams)
        assertEquals(MaterialStatus.USED_UP.storageValue, current.status)
        assertEquals(800, allLogs().first { it.id == exhaustLog }.let { -it.gramsDelta })

        // 把已用尽那笔 800 g 调小到 300 g：剩余 500 g、回到已使用
        val restored = inventory.adjustConsume(exhaustLog, 300)
        assertEquals(500, restored.currentRemainingAfter)
        current = database.inventoryDao().find(roll.id)!!
        assertEquals(500, current.remainingGrams)
        assertEquals(MaterialStatus.IN_USE.storageValue, current.status)
        log = allLogs().first { it.id == exhaustLog }
        assertEquals(-300, log.gramsDelta)
        assertEquals(500, log.remainingAfter)
    }

    @Test
    fun adjustingRejectsNonConsumeLogsDeletedAndDiscardedMaterials() = runBlocking {
        val adjustTicket = addRoll()
        val adjustRoll = item(adjustTicket)
        val adjustLog = inventory.updateRoll(adjustRoll.id, 900, adjustRoll.note)!!
        assertFailsWithMessage("只能调整消耗记录") { inventory.adjustConsume(adjustLog, 50) }

        val deletedTicket = addRoll()
        val deletedRoll = item(deletedTicket)
        val deletedLog = inventory.updateRoll(deletedRoll.id, 900, deletedRoll.note, logKind = ConsumptionKind.CONSUME)!!
        val deletedSpoolId = spools.spools.first().first { it.materialTicketNo == deletedTicket }.spool.id
        inventory.delete(deletedRoll.id, setOf(deletedSpoolId), deleteSpools = false)
        assertFailsWithMessage("该耗材已删除，无法调整消耗") { inventory.adjustConsume(deletedLog, 50) }

        val discardedTicket = addRoll()
        val discardedRoll = item(discardedTicket)
        val discardedLog = inventory.updateRoll(discardedRoll.id, 900, discardedRoll.note, logKind = ConsumptionKind.CONSUME)!!
        inventory.updateStatus(discardedRoll.id, MaterialStatus.DISCARDED, "受潮")
        assertFailsWithMessage("已废弃的耗材无法调整消耗") { inventory.adjustConsume(discardedLog, 50) }
        assertEquals(900, database.inventoryDao().find(discardedRoll.id)!!.remainingGrams)
        assertEquals(-100, allLogs().first { it.id == discardedLog }.gramsDelta)
    }

    @Test
    fun usingUpViaAdjustmentExhaustsFixedSpoolAndRestoringKeepsItExhausted() = runBlocking {
        val ticket = addRoll(detachable = false)
        val roll = item(ticket)
        val logId = inventory.updateRoll(roll.id, 800, roll.note, logKind = ConsumptionKind.CONSUME)!!
        var spool = spools.spools.first().single().spool
        assertEquals(false, spool.exhausted)

        val exhausted = inventory.adjustConsume(logId, 1000)
        assertEquals(MaterialStatus.USED_UP, exhausted.newStatus)
        spool = spools.spools.first().single().spool
        assertEquals(roll.id, spool.itemId)
        assertTrue(spool.exhausted)

        // 与撤回口径一致：调回有余量时不自动启用已用尽的不可拆料盘
        val restored = inventory.adjustConsume(logId, 600)
        assertEquals(MaterialStatus.IN_USE, restored.newStatus)
        assertEquals(400, database.inventoryDao().find(roll.id)!!.remainingGrams)
        assertTrue(spools.spools.first().single().spool.exhausted)
    }
}
