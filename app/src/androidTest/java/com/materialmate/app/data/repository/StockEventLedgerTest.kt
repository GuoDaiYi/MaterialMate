package com.materialmate.app.data.repository

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.StockEventEntity
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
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
 * Device-side checks for the MaterialMate v16 append-only inventory ledger
 * `stock_event`. Real Room/SQLite databases built with the production callbacks
 * (`AppDatabase.buildInMemory` → revision + usage_daily triggers and the two
 * append-only guards) and the real [InventoryRepository] / [SpoolRepository] /
 * [DictionaryRepository] / [StockEventRepository] are exercised.
 *
 * Invariant pinned throughout: for every roll, `SUM(deltaGrams)` over its whole
 * ledger equals `inventory_item.remainingGrams` while the roll is active, and
 * equals 0 once it has been deleted (the latest event is then `DELETE` with
 * `remainingAfter == 0`, `statusAfter == "DELETED"`). Zero-delta audit events
 * (NOTE / SPOOL_BIND / DOCUMENTED DISCARD-without-gram-change / DISCARD-spool-
 * release ...) never alter the sum.
 */
@RunWith(AndroidJUnit4::class)
class StockEventLedgerTest {

    private lateinit var context: Context
    private lateinit var database: AppDatabase
    private lateinit var spools: SpoolRepository
    private lateinit var inventory: InventoryRepository
    private lateinit var dictionary: DictionaryRepository
    private lateinit var ledger: StockEventRepository
    private lateinit var workDir: java.io.File
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        workDir = java.io.File(context.cacheDir, "mm-ledger-test-${System.nanoTime()}").apply { mkdirs() }
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        dictionary = DictionaryRepository(database.dictionaryDao(), database.inventoryDao(), database.spoolDao(), database)
        ledger = StockEventRepository(database)
        spools.saveType(null, "账本测试料盘", "LDG", detachable = true)
        typeId = spools.types.first().single { it.code == "LDG" }.id
    }

    @After
    fun tearDown() {
        runCatching { database.close() }
        workDir.deleteRecursively()
    }

    // ---------------------------------------------------------------- helpers

    private suspend fun addRolls(
        rollCount: Int = 1,
        weight: Int = 1000,
        totalPriceCents: Long = rollCount * 2500L,
        note: String = "",
        withSpool: Boolean = true,
        fixedSpool: Boolean = false,
        brandName: String = "拓竹",
        brandCode: String = "BAM",
        typeName: String = "PLA",
        subtypeName: String = "Basic",
        colorName: String = "红",
        colorCode: String = "RD",
        colorHex: String = "#E53935",
        colorHexes: String = "#E53935"
    ): List<String> {
        val assignments: List<SpoolAssignment> = when {
            !withSpool -> List(rollCount) { SpoolAssignment.None }
            else -> List(rollCount) { SpoolAssignment.New(typeId, detachable = !fixedSpool) }
        }
        val tickets = inventory.addBatch(
            brandName = brandName,
            brandCode = brandCode,
            typeName = typeName,
            subtypeName = subtypeName,
            colorName = colorName,
            colorCode = colorCode,
            colorHex = colorHex,
            colorHexes = colorHexes,
            unitWeightGrams = weight,
            rollCount = rollCount,
            totalPriceCents = totalPriceCents,
            inboundDate = LocalDate.of(2026, 12, 16),
            note = note,
            spoolAssignments = assignments
        ).getOrThrow()
        return tickets.map { ticket -> database.inventoryDao().findByTicket(ticket)!!.id }
    }

    private suspend fun item(id: String): InventoryItemEntity =
        requireNotNull(database.inventoryDao().find(id)) { "inventory row $id missing" }

    private suspend fun events(id: String): List<StockEventEntity> = ledger.eventsForItem(id)

    private suspend fun assertReconciled() {
        val verification = ledger.verify()
        assertTrue("ledger reconciliation failed: ${verification.mismatches}", verification.ok)
    }

    private fun tableCount(table: String): Long =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getLong(0)
        }

    // ------------------------------------------------------------------ tests

    @Test
    fun inboundAppendsOneInboundEventPerRollInStableOrderWithAuditSnapshots() = runBlocking {
        val ids = addRolls(rollCount = 3, weight = 750, totalPriceCents = 3001, note = "首批", withSpool = false)

        ids.forEachIndexed { index, id ->
            val roll = item(id)
            val rollEvents = events(id)
            assertEquals("one opening event per roll", 1, rollEvents.size)
            val event = rollEvents.single()
            assertEquals(id, event.itemId)
            assertEquals("INBOUND", event.eventType)
            assertEquals(roll.ticketNo, event.ticketNo)
            assertTrue(event.occurredAt > 0)
            assertEquals(BusinessDates.dayStringOf(event.occurredAt), event.businessDate)
            // delta = +unitWeightGrams, remainingAfter = the full opening roll,
            // statusAfter = its initial status.
            assertEquals(750, event.deltaGrams)
            assertEquals(750, event.remainingAfter)
            assertEquals("UNOPENED", event.statusAfter)
            // Complete independent audit snapshot.
            assertEquals(750, event.unitWeightGrams)
            assertEquals(if (index == 0) 1001 else 1000, event.unitPriceCents)
            assertEquals("拓竹", event.brandName)
            assertEquals("PLA", event.typeName)
            assertEquals("Basic", event.subtypeName)
            assertEquals("红", event.colorName)
            assertEquals("#E53935", event.colorHex)
            assertEquals("#E53935", event.colorHexes)
            assertEquals("首批", event.note)
            assertNull(event.referenceLogId)
            // Stable dictionary ids are frozen too (seed ids are non-null here).
            assertNotNull(event.brandId)
            assertNotNull(event.typeId)
            assertNotNull(event.subtypeId)
            assertEquals(roll.brandId, event.brandId)
            assertEquals(roll.typeId, event.typeId)
            assertEquals(roll.subtypeId, event.subtypeId)
            assertEquals("入库", event.detail)
            // Query API: sumDelta / latestEvent / observeEvents.
            assertEquals(750L, ledger.sumDelta(id))
            assertEquals(event, ledger.latestEvent(id))
            assertEquals(rollEvents, ledger.observeEvents(id).first())
        }

        // Stable insertion order = roll / ticket order for a batch.
        val all = ids.flatMap { events(it) }
        assertEquals(3, all.size)
        assertEquals(all.map { it.id }.sorted(), all.map { it.id })
        assertEquals(ids.map { item(it).ticketNo }, all.map { it.ticketNo })
        val verification = ledger.verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
        assertEquals(3, verification.activeItems)
        assertEquals(0, verification.deletedItems)
        assertEquals(3, verification.eventCount)
    }

    @Test
    fun consumeAdjustAndUndoAppendSignedEventsAndKeepSumEqualToRemaining() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500).single()
        val initial = item(id)
        assertEquals(1000, initial.remainingGrams)
        assertEquals("UNOPENED", initial.status)

        // --- consume 200 g: CONSUME, delta -200, linked to the new log id ---
        val consume1 = inventory.updateRoll(
            id, 800, "首次消耗", logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        var afterFirst = item(id)
        assertEquals(800, afterFirst.remainingGrams)
        assertEquals("IN_USE", afterFirst.status)
        var event = events(id).last()
        assertEquals("CONSUME", event.eventType)
        assertEquals(-200, event.deltaGrams)
        assertEquals(800, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(consume1, event.referenceLogId)
        assertEquals("首次消耗", event.note)
        assertEquals(afterFirst.ticketNo, event.ticketNo)
        assertEquals("CONSUME", database.consumptionLogDao().findById(consume1)!!.kind)
        assertReconciled()
        assertEquals(800L, ledger.sumDelta(id))

        // --- second consume 150 g ---
        val consume2 = inventory.updateRoll(
            id, 650, "第二次", logKind = ConsumptionKind.CONSUME, expectedVersion = afterFirst.version
        )!!
        event = events(id).last()
        assertEquals("CONSUME", event.eventType)
        assertEquals(-150, event.deltaGrams)
        assertEquals(650, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(consume2, event.referenceLogId)
        assertReconciled()

        // --- adjustConsume: 150 g → 100 g, remaining 650 → 700; ADJUST links the corrected log ---
        val adjustment = inventory.adjustConsume(consume2, 100, expectedVersion = item(id).version)
        assertEquals(650, adjustment.currentRemainingBefore)
        assertEquals(700, adjustment.currentRemainingAfter)
        event = events(id).last()
        assertEquals("ADJUST", event.eventType)
        assertEquals(50, event.deltaGrams)
        assertEquals(700, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(consume2, event.referenceLogId)
        assertTrue(event.detail.contains("150g"))
        assertTrue(event.detail.contains("100g"))
        assertEquals(-100, database.consumptionLogDao().findById(consume2)!!.gramsDelta)
        assertReconciled()
        assertEquals(700L, ledger.sumDelta(id))
        val eventCountAfterAdjust = events(id).size

        // --- no-op adjustConsume returns early: no projection write, no event, no log edit ---
        val beforeNoopLogs = database.consumptionLogDao().all()
        inventory.adjustConsume(consume2, 100, expectedVersion = item(id).version)
        assertEquals(eventCountAfterAdjust, events(id).size)
        assertEquals(beforeNoopLogs, database.consumptionLogDao().all())
        assertReconciled()

        // --- undo latest consume: deletes log2, restores +100 g → 800 g ---
        inventory.undoConsume(id, consume2, previousRemainingGrams = 800, previousStatus = MaterialStatus.IN_USE)
        event = events(id).last()
        assertEquals("UNDO_CONSUME", event.eventType)
        assertEquals(100, event.deltaGrams)
        assertEquals(800, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals("the deleted log id is kept as the frozen reference", consume2, event.referenceLogId)
        assertNull(database.consumptionLogDao().findById(consume2))
        assertEquals(800, item(id).remainingGrams)
        assertReconciled()
        assertEquals(800L, ledger.sumDelta(id))

        // --- undo the first consume: +200 g → full roll, status UNOPENED ---
        inventory.undoConsume(id, consume1, previousRemainingGrams = 1000, previousStatus = MaterialStatus.UNOPENED)
        event = events(id).last()
        assertEquals("UNDO_CONSUME", event.eventType)
        assertEquals(200, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertEquals(consume1, event.referenceLogId)
        val finalItem = item(id)
        assertEquals(1000, finalItem.remainingGrams)
        assertEquals("UNOPENED", finalItem.status)
        assertEquals(0, database.consumptionLogDao().all().size)
        assertReconciled()
        assertEquals(1000L, ledger.sumDelta(id))

        // Exact event script: signed deltas telescope to the live remaining grams.
        assertEquals(
            listOf("INBOUND", "CONSUME", "CONSUME", "ADJUST", "UNDO_CONSUME", "UNDO_CONSUME"),
            events(id).map { it.eventType }
        )
        assertEquals(listOf(1000, -200, -150, 50, 100, 200), events(id).map { it.deltaGrams })
        assertEquals(1000L, events(id).sumOf { it.deltaGrams.toLong() })
        assertEquals(6, ledger.count())
    }

    @Test
    fun manualAdjustAndNoteOnlyRollWritesAreAuditedWithoutFakeQuantityChanges() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, note = "原备注").single()
        val consume = inventory.updateRoll(
            id, 800, "消耗备注", logKind = ConsumptionKind.CONSUME, expectedVersion = item(id).version
        )!!
        assertReconciled()
        val afterConsume = item(id)

        // Note-only write with a CONSUME-shaped call: remaining is unchanged, so
        // no consumption_log row is written and the audit event is NOTE with delta 0
        // (never a fake CONSUME).
        val logsBefore = database.consumptionLogDao().all().size
        val noteOnlyLogId = inventory.updateRoll(
            id, 800, "只改备注", logKind = ConsumptionKind.CONSUME, expectedVersion = afterConsume.version
        )
        assertNull("zero-delta write must not create a consumption log", noteOnlyLogId)
        val afterNote = item(id)
        assertEquals(800, afterNote.remainingGrams)
        assertEquals("只改备注", afterNote.note)
        assertEquals("IN_USE", afterNote.status)
        assertEquals(logsBefore, database.consumptionLogDao().all().size)
        var event = events(id).last()
        assertEquals("NOTE", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(800, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertNull(event.referenceLogId)
        assertEquals("只改备注", event.note)
        assertEquals("备注更新", event.detail)
        assertReconciled()

        // Manual upward adjustment: real delta +100, ADJUST linked to the new log.
        val upLogId = inventory.updateRoll(
            id, 900, "修正余量", logKind = ConsumptionKind.ADJUST, expectedVersion = afterNote.version
        )!!
        assertEquals(900, item(id).remainingGrams)
        event = events(id).last()
        assertEquals("ADJUST", event.eventType)
        assertEquals(100, event.deltaGrams)
        assertEquals(900, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(upLogId, event.referenceLogId)
        assertEquals("修正余量", event.note)
        val upLog = database.consumptionLogDao().findById(upLogId)!!
        assertEquals("ADJUST", upLog.kind)
        assertEquals(100, upLog.gramsDelta)
        assertEquals(900, upLog.remainingAfter)
        assertTrue(upLogId != consume)
        assertReconciled()
        assertEquals(900L, ledger.sumDelta(id))

        // Manual downward adjustment: real delta -300, ADJUST linked to the new log.
        val downLogId = inventory.updateRoll(
            id, 600, "修正余量", logKind = ConsumptionKind.ADJUST, expectedVersion = item(id).version
        )!!
        event = events(id).last()
        assertEquals("ADJUST", event.eventType)
        assertEquals(-300, event.deltaGrams)
        assertEquals(600, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(downLogId, event.referenceLogId)
        assertReconciled()
        assertEquals(600L, ledger.sumDelta(id))

        assertEquals(listOf("INBOUND", "CONSUME", "NOTE", "ADJUST", "ADJUST"), events(id).map { it.eventType })
        assertEquals(listOf(1000, -200, 0, 100, -300), events(id).map { it.deltaGrams })
        assertEquals(600, item(id).remainingGrams)
    }

    @Test
    fun statusTransitionsRecordRealDeltasForDiscardRestoreUsedUpAndLoose() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500).single()
        inventory.updateRoll(id, 600, "", logKind = ConsumptionKind.CONSUME, expectedVersion = item(id).version)
        assertReconciled()

        // DISCARD: the projection keeps 600 g while the status becomes DISCARDED, so
        // the stock event's delta is 0 (no grams moved in inventory_item).
        inventory.updateStatus(id, MaterialStatus.DISCARDED, "受潮报废")
        var current = item(id)
        assertEquals(600, current.remainingGrams)
        assertEquals("DISCARDED", current.status)
        assertEquals("受潮报废", current.discardReason)
        var event = events(id).last()
        assertEquals("DISCARD", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(600, event.remainingAfter)
        assertEquals("DISCARDED", event.statusAfter)
        assertEquals("受潮报废", event.detail)
        val discardLog = database.consumptionLogDao().findById(event.referenceLogId!!)!!
        // consumption_log keeps its legacy virtual amount; the stock event does not
        // copy it because inventory_item.remainingGrams did not change.
        assertEquals("DISCARD", discardLog.kind)
        assertEquals(-600, discardLog.gramsDelta)
        assertReconciled()
        assertEquals(600L, ledger.sumDelta(id))

        // RESTORE to UNOPENED refills the projection 600 → 1000: real delta +400.
        inventory.updateStatus(id, MaterialStatus.UNOPENED, "干燥后恢复")
        current = item(id)
        assertEquals(1000, current.remainingGrams)
        assertEquals("UNOPENED", current.status)
        event = events(id).last()
        assertEquals("RESTORE", event.eventType)
        assertEquals(400, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        val restoreLog = database.consumptionLogDao().findById(event.referenceLogId!!)!!
        assertEquals("RESTORE", restoreLog.kind)
        // consumption_log keeps its legacy RESTORE amount (the full refilled grams),
        // while the stock event above records the real projection change +400.
        assertEquals(1000, restoreLog.gramsDelta)
        assertEquals(1000, restoreLog.remainingAfter)
        assertReconciled()
        assertEquals(1000L, ledger.sumDelta(id))

        // USED_UP empties the projection 1000 → 0: STATUS_CHANGE with real delta -1000.
        inventory.updateStatus(id, MaterialStatus.USED_UP, "")
        current = item(id)
        assertEquals(0, current.remainingGrams)
        assertEquals("USED_UP", current.status)
        event = events(id).last()
        assertEquals("STATUS_CHANGE", event.eventType)
        assertEquals(-1000, event.deltaGrams)
        assertEquals(0, event.remainingAfter)
        assertEquals("USED_UP", event.statusAfter)
        assertNotNull(event.referenceLogId)
        assertReconciled()
        assertEquals(0L, ledger.sumDelta(id))

        // LOOSE (markLoose detaches the spool, keeps 0 g): zero-delta STATUS_CHANGE.
        inventory.updateStatus(id, MaterialStatus.LOOSE, "拆成散盘")
        current = item(id)
        assertEquals(0, current.remainingGrams)
        assertEquals("LOOSE", current.status)
        event = events(id).last()
        assertEquals("STATUS_CHANGE", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(0, event.remainingAfter)
        assertEquals("LOOSE", event.statusAfter)
        assertEquals("拆成散盘", event.detail)
        assertNull("spool was detached when the roll became loose", database.spoolDao().findByItem(id))
        assertReconciled()
        assertEquals(0L, ledger.sumDelta(id))

        assertEquals(
            listOf("INBOUND", "CONSUME", "DISCARD", "RESTORE", "STATUS_CHANGE", "STATUS_CHANGE"),
            events(id).map { it.eventType }
        )
        assertEquals(listOf(1000, -400, 0, 400, -1000, 0), events(id).map { it.deltaGrams })
        assertEquals(listOf(1000, 600, 600, 1000, 0, 0), events(id).map { it.remainingAfter })
        assertEquals(
            listOf("UNOPENED", "IN_USE", "DISCARDED", "UNOPENED", "USED_UP", "LOOSE"),
            events(id).map { it.statusAfter }
        )
    }

    @Test
    fun editSpecAlwaysAuditsWithFinalSnapshotAndRealRemainingDelta() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500).single()
        inventory.updateRoll(id, 800, "", logKind = ConsumptionKind.CONSUME, expectedVersion = item(id).version)
        val beforeEdit = item(id)

        // Identity / colour / price / note edit that moves no grams: EDIT_SPEC delta 0
        // with the NEW ticket, colour, price and brand ids in its frozen snapshot.
        val ticketAfterIdentityEdit = inventory.updateMaterial(
            id,
            MaterialInfo(
                brandName = "三绿", brandCode = "SUN", typeName = "PETG", subtypeName = "Matte",
                colorName = "蓝", colorCode = "BU", colorHex = "#2F6FED", colorHexes = "#2F6FED",
                unitWeightGrams = 1000, unitPriceCents = 1600,
                inboundDate = beforeEdit.inboundDate, note = "改版"
            )
        )
        var current = item(id)
        assertTrue(ticketAfterIdentityEdit != beforeEdit.ticketNo)
        assertEquals(ticketAfterIdentityEdit, current.ticketNo)
        var event = events(id).last()
        assertEquals("EDIT_SPEC", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(800, event.remainingAfter)
        assertEquals("IN_USE", event.statusAfter)
        assertEquals(ticketAfterIdentityEdit, event.ticketNo)
        assertEquals("三绿", event.brandName)
        assertEquals("PETG", event.typeName)
        assertEquals("Matte", event.subtypeName)
        assertEquals("蓝", event.colorName)
        assertEquals("#2F6FED", event.colorHex)
        assertEquals("#2F6FED", event.colorHexes)
        assertEquals(1000, event.unitWeightGrams)
        assertEquals(1600, event.unitPriceCents)
        assertEquals("改版", event.note)
        val sanlu = database.dictionaryDao().observeBrands().first().single { it.name == "三绿" }
        assertEquals(sanlu.id, event.brandId)
        assertNotNull(event.typeId)
        assertNotNull(event.subtypeId)
        assertNull("no consumption log when the edit changes no grams", event.referenceLogId)
        assertReconciled()
        assertEquals(800L, ledger.sumDelta(id))

        // Lowering the roll weight below the remaining clamps the projection 800 → 500:
        // the edit's event carries the real -300 delta and links the ADJUST log.
        val ticketAfterWeightEdit = inventory.updateMaterial(
            id,
            MaterialInfo(
                brandName = "三绿", brandCode = "SUN", typeName = "PETG", subtypeName = "Matte",
                colorName = "蓝", colorCode = "BU", colorHex = "#2F6FED", colorHexes = "#2F6FED",
                unitWeightGrams = 500, unitPriceCents = 900,
                inboundDate = beforeEdit.inboundDate, note = "改小卷重"
            )
        )
        assertEquals("non-identity weight edit keeps the ticket", ticketAfterIdentityEdit, ticketAfterWeightEdit)
        current = item(id)
        assertEquals(500, current.remainingGrams)
        assertEquals(500, current.unitWeightGrams)
        assertEquals("UNOPENED", current.status)
        assertEquals(900, current.unitPriceCents)
        assertEquals("改小卷重", current.note)
        event = events(id).last()
        assertEquals("EDIT_SPEC", event.eventType)
        assertEquals(-300, event.deltaGrams)
        assertEquals(500, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertEquals(500, event.unitWeightGrams)
        assertEquals(900, event.unitPriceCents)
        assertEquals("改小卷重", event.note)
        val adjustLog = database.consumptionLogDao().findById(event.referenceLogId!!)!!
        assertEquals("ADJUST", adjustLog.kind)
        assertEquals(-300, adjustLog.gramsDelta)
        assertEquals(500, adjustLog.remainingAfter)
        assertReconciled()
        assertEquals(500L, ledger.sumDelta(id))
        assertEquals(listOf("INBOUND", "CONSUME", "EDIT_SPEC", "EDIT_SPEC"), events(id).map { it.eventType })
    }

    @Test
    fun deleteRollAndDeleteGroupAppendTerminalDeletePerRollAndKeepHistory() = runBlocking {
        val ids = addRolls(rollCount = 3, weight = 500, totalPriceCents = 1500, note = "组删")
        val (r1, r2, r3) = Triple(ids[0], ids[1], ids[2])
        inventory.updateRoll(r1, 300, "先用掉", logKind = ConsumptionKind.CONSUME, expectedVersion = item(r1).version)
        assertReconciled()

        // --- single roll delete (spool kept) ---
        val spool2 = database.spoolDao().findByItem(r2)!!.id
        val logsBeforeR2 = database.consumptionLogDao().all().size
        inventory.delete(r2, expectedSpoolIds = setOf(spool2), deleteSpools = false)
        assertNull(database.inventoryDao().find(r2))
        assertNotNull("deleteSpools=false keeps the spool row", database.spoolDao().findSpool(spool2))
        val logsAfterR2 = database.consumptionLogDao().all()
        assertEquals(logsBeforeR2 + 1, logsAfterR2.size)
        val r2RemoveLog = logsAfterR2.last()
        assertEquals("REMOVE", r2RemoveLog.kind)
        assertEquals(r2, r2RemoveLog.itemId)
        assertEquals(-500, r2RemoveLog.gramsDelta)
        val r2Events = events(r2)
        assertEquals(listOf("INBOUND", "DELETE"), r2Events.map { it.eventType })
        val r2Delete = r2Events.last()
        assertEquals(-500, r2Delete.deltaGrams)
        assertEquals(0, r2Delete.remainingAfter)
        assertEquals("DELETED", r2Delete.statusAfter)
        assertEquals(r2, r2Delete.itemId)
        assertEquals(r2RemoveLog.id, r2Delete.referenceLogId)
        assertEquals("组删", r2Delete.note) // frozen snapshot of the deleted roll
        assertEquals(0L, ledger.sumDelta(r2))
        assertEquals("DELETE", ledger.latestEvent(r2)!!.eventType)
        assertReconciled()

        // --- group delete of the remaining two rolls ---
        val groupSpools = listOf(r1, r3).map { database.spoolDao().findByItem(it)!!.id }.toSet()
        val deleted = inventory.deleteGroup(
            "拓竹", "PLA", "Basic", "红", 500,
            expectedRollCount = 2, expectedSpoolIds = groupSpools, deleteSpools = true
        )
        assertEquals(2, deleted)
        assertNull(database.inventoryDao().find(r1))
        assertNull(database.inventoryDao().find(r3))
        val r1Events = events(r1)
        val r3Events = events(r3)
        assertEquals(listOf("INBOUND", "CONSUME", "DELETE"), r1Events.map { it.eventType })
        assertEquals(listOf("INBOUND", "DELETE"), r3Events.map { it.eventType })
        val r1Delete = r1Events.last()
        val r3Delete = r3Events.last()
        assertEquals(-300, r1Delete.deltaGrams)
        assertEquals(0, r1Delete.remainingAfter)
        assertEquals("DELETED", r1Delete.statusAfter)
        assertEquals(-500, r3Delete.deltaGrams)
        assertEquals(0, r3Delete.remainingAfter)
        assertEquals("DELETED", r3Delete.statusAfter)
        assertEquals(r1, r1Delete.itemId)
        assertEquals(r3, r3Delete.itemId)
        assertNotNull("REMOVE log id is linked for a roll with positive remaining", r1Delete.referenceLogId)
        assertNotNull(r3Delete.referenceLogId)
        assertTrue("group DELETE events are appended in stable roll order", r1Delete.id < r3Delete.id)
        assertEquals(0L, ledger.sumDelta(r1))
        assertEquals(0L, ledger.sumDelta(r3))
        assertReconciled()
        val afterGroup = ledger.verify()
        assertEquals(0, afterGroup.activeItems)
        assertEquals(3, afterGroup.deletedItems)
        assertEquals(7, afterGroup.eventCount) // r1:3 + r2:2 + r3:2
        // History is permanent: deleting rows never removes or rewrites their ledger.
        assertEquals(7, listOf(r1, r2, r3).sumOf { events(it).size })

        // --- a DISCARDED roll still carries non-zero remaining in the projection:
        //     its DELETE must carry -remaining too, closing the ledger at 0 ---
        val discardedId = addRolls(rollCount = 1, weight = 300, totalPriceCents = 600, withSpool = false).single()
        inventory.updateStatus(discardedId, MaterialStatus.DISCARDED, "废掉")
        val beforeDelete = item(discardedId)
        assertEquals(300, beforeDelete.remainingGrams)
        assertEquals("DISCARDED", beforeDelete.status)
        val logsBeforeDiscardedDelete = database.consumptionLogDao().all().size
        inventory.delete(discardedId, expectedSpoolIds = emptySet(), deleteSpools = false)
        // Existing consumption_log policy is unchanged: a discarded roll adds no REMOVE log.
        assertEquals(logsBeforeDiscardedDelete, database.consumptionLogDao().all().size)
        val discardedEvents = events(discardedId)
        assertEquals(listOf("INBOUND", "DISCARD", "DELETE"), discardedEvents.map { it.eventType })
        val discardedDelete = discardedEvents.last()
        assertEquals(-300, discardedDelete.deltaGrams)
        assertEquals(0, discardedDelete.remainingAfter)
        assertEquals("DELETED", discardedDelete.statusAfter)
        assertNull(discardedDelete.referenceLogId)
        assertEquals(listOf(300, 0, -300), discardedEvents.map { it.deltaGrams })
        assertEquals(0L, ledger.sumDelta(discardedId))
        assertEquals("DELETE", ledger.latestEvent(discardedId)!!.eventType)
        val finalVerification = ledger.verify()
        assertTrue(finalVerification.mismatches.toString(), finalVerification.ok)
        assertEquals(4, finalVerification.deletedItems)
        assertEquals(0, finalVerification.activeItems)
    }

    @Test
    fun failedWritesLeaveNoEventAndNoPartialProjectionChange() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500).single()
        val initial = item(id)
        val logId = inventory.updateRoll(
            id, 800, "", logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        assertReconciled()

        val snapshotEvents = events(id)
        val snapshotLogs = database.consumptionLogDao().all()
        val snapshotItem = item(id)
        val snapshotRevision = database.statsDao().currentRevision()

        suspend fun assertNothingChanged(label: String) {
            assertEquals("$label: remaining", snapshotItem.remainingGrams, item(id).remainingGrams)
            assertEquals("$label: status", snapshotItem.status, item(id).status)
            assertEquals("$label: version", snapshotItem.version, item(id).version)
            assertEquals("$label: note", snapshotItem.note, item(id).note)
            assertEquals("$label: events", snapshotEvents, events(id))
            assertEquals("$label: consumption_log", snapshotLogs, database.consumptionLogDao().all())
            assertEquals("$label: revision", snapshotRevision, database.statsDao().currentRevision())
            assertReconciled()
        }

        // Stale consume: optimistic version check throws before any write / event.
        val staleConsume = runCatching {
            inventory.updateRoll(id, 700, "stale", logKind = ConsumptionKind.CONSUME, expectedVersion = 0)
        }.exceptionOrNull()
        assertTrue("stale consume must fail with InventoryChangedException, got $staleConsume", staleConsume is InventoryChangedException)
        assertNothingChanged("stale consume")

        // Stale adjustConsume.
        val staleAdjust = runCatching { inventory.adjustConsume(logId, 300, expectedVersion = 0) }.exceptionOrNull()
        assertTrue("stale adjust must fail with InventoryChangedException, got $staleAdjust", staleAdjust is InventoryChangedException)
        assertNothingChanged("stale adjust")

        // Out-of-bounds adjustConsume (5000 g > roll weight).
        val invalidAdjust = runCatching {
            inventory.adjustConsume(logId, 5000, expectedVersion = snapshotItem.version)
        }.exceptionOrNull()
        assertTrue("out-of-bounds adjust must fail with IllegalArgumentException, got $invalidAdjust", invalidAdjust is IllegalArgumentException)
        assertNothingChanged("out-of-bounds adjust")

        // Undo with a mismatched previous balance: rejected, latest consume stays.
        val badUndo = runCatching {
            inventory.undoConsume(id, logId, previousRemainingGrams = 999, previousStatus = MaterialStatus.UNOPENED)
        }.exceptionOrNull()
        assertTrue("stale undo must fail with IllegalArgumentException, got $badUndo", badUndo is IllegalArgumentException)
        assertNothingChanged("stale undo")

        // Discard without a reason fails validation before any write / event.
        val badDiscard = runCatching { inventory.updateStatus(id, MaterialStatus.DISCARDED, "   ") }.exceptionOrNull()
        assertTrue("discard without reason must fail, got $badDiscard", badDiscard is IllegalArgumentException)
        assertNothingChanged("discard without reason")

        // A multi-roll addBatch that fails on its second spool assignment (the
        // existing spool is already bound): the first roll, its roll_color /
        // purchase row, spool + sequence and its INBOUND event all roll back.
        val boundSpoolId = database.spoolDao().findByItem(id)!!.id
        val tables = listOf("inventory_item", "stock_event", "purchase_record", "roll_color", "spool", "spool_sequence")
        val countsBeforeBatch = tables.associateWith { tableCount(it) }
        val batch = inventory.addBatch(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 2, totalPriceCents = 5000,
            inboundDate = LocalDate.of(2026, 12, 16), note = "must rollback",
            spoolAssignments = listOf(SpoolAssignment.New(typeId, true), SpoolAssignment.Existing(boundSpoolId))
        )
        assertTrue("addBatch with an unavailable existing spool must fail", batch.isFailure)
        assertEquals(countsBeforeBatch, tables.associateWith { tableCount(it) })
        assertNothingChanged("failed batch")
    }

    @Test
    fun failureWhileAppendingEventRollsBackProjectionLogsAndDeletes() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, note = "回滚").single()
        val initial = item(id)
        val firstLog = inventory.updateRoll(
            id, 800, "首次", logKind = ConsumptionKind.CONSUME, expectedVersion = initial.version
        )!!
        assertReconciled()

        val db = database.openHelper.writableDatabase
        val before = item(id)
        val eventsBefore = events(id)
        val logsBefore = database.consumptionLogDao().all()
        val revisionBefore = database.statsDao().currentRevision()
        val rollColorBefore = database.rollColorDao().forItem(id)
        val spoolId = database.spoolDao().findByItem(id)!!.id

        // Inject a genuine SQLite failure at the LAST step of each write: the
        // stock_event INSERT itself aborts for this roll via a BEFORE INSERT
        // trigger. Every projection / log write that happened earlier in the same
        // transaction must be rolled back together with the absent event.
        db.execSQL(
            "CREATE TRIGGER trg_test_reject_stock_event BEFORE INSERT ON stock_event " +
                "WHEN NEW.itemId = '$id' BEGIN SELECT RAISE(ABORT, 'injected stock_event failure'); END"
        )
        try {
            // updateRoll: projection UPDATE + consumption_log INSERT happen first.
            val failedConsume = runCatching {
                inventory.updateRoll(id, 600, "不应写入", logKind = ConsumptionKind.CONSUME, expectedVersion = before.version)
            }.exceptionOrNull()
            assertNotNull("event insert failure must propagate from updateRoll", failedConsume)
            assertFalse("failure must not be reported as a stale-version error", failedConsume is InventoryChangedException)
            assertEquals(before, item(id))
            assertEquals(eventsBefore, events(id))
            assertEquals(logsBefore, database.consumptionLogDao().all())
            assertEquals(revisionBefore, database.statsDao().currentRevision())
            assertReconciled()

            // adjustConsume: consumption_log UPDATE + shift + projection UPDATE roll back.
            val failedAdjust = runCatching {
                inventory.adjustConsume(firstLog, 100, expectedVersion = before.version)
            }.exceptionOrNull()
            assertNotNull("event insert failure must propagate from adjustConsume", failedAdjust)
            assertEquals(before, item(id))
            assertEquals(eventsBefore, events(id))
            assertEquals(logsBefore, database.consumptionLogDao().all())
            assertEquals(revisionBefore, database.statsDao().currentRevision())
            assertReconciled()

            // updateStatus(DISCARDED): status, discardReason and the virtual DISCARD
            // consumption_log row roll back.
            val failedDiscard = runCatching {
                inventory.updateStatus(id, MaterialStatus.DISCARDED, "不应写入")
            }.exceptionOrNull()
            assertNotNull("event insert failure must propagate from updateStatus", failedDiscard)
            assertEquals(before, item(id))
            assertEquals(eventsBefore, events(id))
            assertEquals(logsBefore, database.consumptionLogDao().all())
            assertEquals(revisionBefore, database.statsDao().currentRevision())
            assertReconciled()

            // delete: the inventory row, roll_color rows, the REMOVE log and the
            // spool release all roll back together with the aborted terminal DELETE.
            val failedDelete = runCatching {
                inventory.delete(id, expectedSpoolIds = setOf(spoolId), deleteSpools = false)
            }.exceptionOrNull()
            assertNotNull("event insert failure must propagate from delete", failedDelete)
            assertEquals(before, item(id))
            assertEquals(rollColorBefore, database.rollColorDao().forItem(id))
            assertEquals(eventsBefore, events(id))
            assertEquals(logsBefore, database.consumptionLogDao().all())
            assertEquals(revisionBefore, database.statsDao().currentRevision())
            assertNotNull("spool must still be bound after the rolled-back delete", database.spoolDao().findSpool(spoolId)?.itemId)
            assertEquals(id, database.spoolDao().findSpool(spoolId)?.itemId)
            assertReconciled()
        } finally {
            db.execSQL("DROP TRIGGER IF EXISTS trg_test_reject_stock_event")
        }

        // Once the fault is removed the very same database works end-to-end and the
        // ledger continues from the unchanged history.
        val okLogId = inventory.updateRoll(
            id, 700, "故障解除", logKind = ConsumptionKind.CONSUME, expectedVersion = item(id).version
        )!!
        val okEvent = events(id).last()
        assertEquals("CONSUME", okEvent.eventType)
        assertEquals(-100, okEvent.deltaGrams)
        assertEquals(700, okEvent.remainingAfter)
        assertEquals(okLogId, okEvent.referenceLogId)
        assertEquals("故障解除", okEvent.note)
        assertEquals("首次", events(id).first { it.eventType == "CONSUME" }.note)
        assertReconciled()
        assertEquals(700L, ledger.sumDelta(id))
    }

    @Test
    fun stockEventIsAppendOnlyInSqliteAndInsertsBumpDataRevision() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, withSpool = false).single()
        val db = database.openHelper.writableDatabase

        // Both guards are real SQLite triggers on the table, not app-level checks.
        val guards = db.query(
            "SELECT name FROM sqlite_master WHERE type = 'trigger' AND tbl_name = 'stock_event' " +
                "AND name LIKE 'trg_stock_event_%' ORDER BY name"
        ).use { cursor -> buildList { while (cursor.moveToNext()) add(cursor.getString(0)) } }
        assertEquals(listOf("trg_stock_event_no_delete", "trg_stock_event_no_update"), guards)

        val original = events(id).single()
        val updateError = runCatching {
            db.execSQL(
                "UPDATE stock_event SET deltaGrams = 999, remainingAfter = 999, eventType = 'INBOUND', detail = 'tampered' WHERE id = ?",
                arrayOf<Any?>(original.id)
            )
        }.exceptionOrNull()
        assertTrue("UPDATE must be aborted by SQLite, got $updateError", updateError is SQLiteException)
        assertTrue("error should mention append-only: ${updateError?.message}", updateError!!.message!!.contains("append-only"))

        val deleteError = runCatching {
            db.execSQL("DELETE FROM stock_event WHERE id = ?", arrayOf<Any?>(original.id))
        }.exceptionOrNull()
        assertTrue("DELETE must be aborted by SQLite, got $deleteError", deleteError is SQLiteException)
        assertTrue("error should mention append-only: ${deleteError?.message}", deleteError!!.message!!.contains("append-only"))

        // Neither rejected statement changed anything.
        assertEquals(listOf(original), events(id))
        assertReconciled()
        assertEquals(1000L, ledger.sumDelta(id))

        // INSERT is the only mutation and bumps data_revision; the query API sees it.
        val revisionBefore = database.statsDao().currentRevision()!!
        val now = System.currentTimeMillis()
        val newId = database.stockEventDao().insert(
            StockEventEntity(
                itemId = id,
                ticketNo = original.ticketNo,
                eventType = "NOTE",
                occurredAt = now,
                businessDate = BusinessDates.dayStringOf(now),
                deltaGrams = 0,
                remainingAfter = original.remainingAfter,
                statusAfter = original.statusAfter,
                detail = "直接追加审计"
            )
        )
        assertTrue(newId > original.id)
        val revisionAfter = database.statsDao().currentRevision()!!
        assertEquals("INSERT into stock_event must bump data_revision exactly once", revisionBefore + 1, revisionAfter)
        assertEquals(newId, ledger.latestEvent(id)!!.id)
        assertEquals("直接追加审计", ledger.latestEvent(id)!!.detail)
        assertEquals(1000L, ledger.sumDelta(id))
        assertEquals(2, ledger.eventsForItem(id).size)
        assertEquals(ledger.eventsForItem(id), ledger.observeEvents(id).first())
        assertReconciled()
    }

    @Test
    fun spoolRepositoryWritesAreAuditedForBindUnbindDiscardReactivateAndDelete() = runBlocking {
        // --- bind(): SPOOL_BIND, zero delta, projection quantity untouched ---
        val rollA = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, withSpool = false).single()
        val freeNumber = spools.addSpool(typeId, detachable = true)
        val freeSpoolId = spools.spools.first().first { it.spool.number == freeNumber }.spool.id
        val versionBeforeBind = item(rollA).version
        spools.bind(rollA, freeSpoolId)
        val afterBind = item(rollA)
        assertEquals("UNOPENED", afterBind.status)
        assertEquals(1000, afterBind.remainingGrams)
        assertEquals(versionBeforeBind + 1, afterBind.version)
        assertEquals(freeSpoolId, database.spoolDao().findByItem(rollA)!!.id)
        var event = events(rollA).last()
        assertEquals("SPOOL_BIND", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertNull(event.referenceLogId)
        assertTrue(event.detail.contains("绑定料盘"))
        assertReconciled()

        // consume on the bound roll → CONSUME; release to LOOSE → SPOOL_UNBIND, delta 0.
        inventory.updateRoll(rollA, 800, "使用", logKind = ConsumptionKind.CONSUME, expectedVersion = afterBind.version)!!
        assertReconciled()
        spools.release(freeSpoolId, rollA, MaterialStatus.LOOSE, "拆盘保存余料")
        val afterRelease = item(rollA)
        assertEquals("LOOSE", afterRelease.status)
        assertEquals(800, afterRelease.remainingGrams)
        assertNull(database.spoolDao().findByItem(rollA))
        event = events(rollA).last()
        assertEquals("SPOOL_UNBIND", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(800, event.remainingAfter)
        assertEquals("LOOSE", event.statusAfter)
        assertNull(event.referenceLogId)
        assertTrue(event.detail.contains("退绑料盘"))
        assertReconciled()
        assertEquals(800L, ledger.sumDelta(rollA))
        assertEquals(listOf("INBOUND", "SPOOL_BIND", "CONSUME", "SPOOL_UNBIND"), events(rollA).map { it.eventType })

        // --- createAndBind(): SPOOL_BIND with the generated number; release to
        //     DISCARDED → DISCARD (projection keeps its grams, so delta 0) ---
        val rollB = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, withSpool = false).single()
        val numberB = spools.createAndBind(rollB, typeId, detachable = true)
        val spoolB = database.spoolDao().findByItem(rollB)!!
        assertEquals(numberB, spoolB.number)
        event = events(rollB).last()
        assertEquals("SPOOL_BIND", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertTrue(event.detail.contains(numberB))
        assertReconciled()
        inventory.updateRoll(rollB, 700, "", logKind = ConsumptionKind.CONSUME, expectedVersion = item(rollB).version)!!
        spools.release(spoolB.id, rollB, MaterialStatus.DISCARDED, "受潮报废")
        val afterDiscard = item(rollB)
        assertEquals("DISCARDED", afterDiscard.status)
        assertEquals(700, afterDiscard.remainingGrams)
        event = events(rollB).last()
        assertEquals("DISCARD", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(700, event.remainingAfter)
        assertEquals("DISCARDED", event.statusAfter)
        assertNotNull(event.referenceLogId)
        val virtualDiscard = database.consumptionLogDao().findById(event.referenceLogId!!)!!
        assertEquals("DISCARD", virtualDiscard.kind)
        assertEquals(-700, virtualDiscard.gramsDelta)
        assertReconciled()
        assertEquals(700L, ledger.sumDelta(rollB))

        // --- reactivate(): fixed spool exhausted after a consume to 0; roll → LOOSE ---
        val rollC = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, fixedSpool = true).single()
        val spoolC = database.spoolDao().findByItem(rollC)!!
        assertFalse(spoolC.detachable)
        inventory.updateRoll(rollC, 0, "用尽", logKind = ConsumptionKind.CONSUME, expectedVersion = item(rollC).version)
        assertEquals("USED_UP", item(rollC).status)
        assertTrue(database.spoolDao().findSpool(spoolC.id)!!.exhausted)
        spools.reactivate(spoolC.id, rollC, "拆解后复用")
        val afterReactivate = item(rollC)
        assertEquals("LOOSE", afterReactivate.status)
        assertEquals(0, afterReactivate.remainingGrams)
        assertNull(database.spoolDao().findByItem(rollC))
        assertFalse(database.spoolDao().findSpool(spoolC.id)!!.exhausted)
        event = events(rollC).last()
        assertEquals("SPOOL_UNBIND", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(0, event.remainingAfter)
        assertEquals("LOOSE", event.statusAfter)
        assertTrue(event.detail.contains("启用已用尽料盘"))
        assertReconciled()
        assertEquals(listOf("INBOUND", "CONSUME", "SPOOL_UNBIND"), events(rollC).map { it.eventType })

        // --- deleteSpool(deleteMaterial = false): roll kept, SPOOL_UNBIND audit ---
        val rollD = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500, withSpool = false).single()
        spools.bind(rollD, freeSpoolId) // the first detachable spool was released above and is idle again
        val beforeDeleteSpoolD = item(rollD)
        val spoolDBefore = database.spoolDao().findByItem(rollD)!!
        spools.deleteSpool(spoolDBefore.id, rollD, deleteMaterial = false)
        assertNull(database.spoolDao().findSpool(spoolDBefore.id))
        val afterDeleteSpoolD = item(rollD)
        assertEquals("UNOPENED", afterDeleteSpoolD.status)
        assertEquals(1000, afterDeleteSpoolD.remainingGrams)
        assertTrue(afterDeleteSpoolD.spoolRegistered)
        assertTrue(afterDeleteSpoolD.version > beforeDeleteSpoolD.version)
        event = events(rollD).last()
        assertEquals("SPOOL_UNBIND", event.eventType)
        assertEquals(0, event.deltaGrams)
        assertEquals(1000, event.remainingAfter)
        assertEquals("UNOPENED", event.statusAfter)
        assertTrue(event.detail.contains("删除料盘"))
        assertReconciled()
        assertEquals(listOf("INBOUND", "SPOOL_BIND", "SPOOL_UNBIND"), events(rollD).map { it.eventType })

        // --- deleteSpool(deleteMaterial = true): terminal DELETE with -remaining ---
        val rollE = addRolls(rollCount = 1, weight = 400, totalPriceCents = 800, note = "料盘同删").single()
        val spoolE = database.spoolDao().findByItem(rollE)!!
        val logsBeforeE = database.consumptionLogDao().all()
        spools.deleteSpool(spoolE.id, rollE, deleteMaterial = true)
        assertNull(database.inventoryDao().find(rollE))
        assertNull(database.spoolDao().findSpool(spoolE.id))
        val logsAfterE = database.consumptionLogDao().all()
        assertEquals(logsBeforeE.size + 1, logsAfterE.size)
        val removeLogE = logsAfterE.last()
        assertEquals("REMOVE", removeLogE.kind)
        assertEquals(rollE, removeLogE.itemId)
        assertEquals(-400, removeLogE.gramsDelta)
        val eventsE = events(rollE)
        assertEquals(listOf("INBOUND", "DELETE"), eventsE.map { it.eventType })
        event = eventsE.last()
        assertEquals(-400, event.deltaGrams)
        assertEquals(0, event.remainingAfter)
        assertEquals("DELETED", event.statusAfter)
        assertEquals(removeLogE.id, event.referenceLogId)
        assertEquals("料盘同删", event.note)
        assertEquals(0L, ledger.sumDelta(rollE))
        assertEquals("DELETE", ledger.latestEvent(rollE)!!.eventType)
        val finalVerification = ledger.verify()
        assertTrue(finalVerification.mismatches.toString(), finalVerification.ok)
        assertEquals(1, finalVerification.deletedItems)
        assertEquals(4, finalVerification.activeItems) // rolls A, B, C, D remain active rows
    }

    @Test
    fun dictionaryRenameSnapshotBackfillDoesNotForgeStockEvents() = runBlocking {
        val id = addRolls(rollCount = 1, weight = 1000, totalPriceCents = 2500).single()
        val tuo = database.dictionaryDao().observeBrands().first().single { it.name == "拓竹" }
        val eventsBefore = events(id)
        val itemBefore = item(id)
        assertEquals(1, eventsBefore.size)
        assertEquals("拓竹", eventsBefore.single().brandName)

        // Renaming a dictionary row only rewrites display snapshots (inventory,
        // consumption_log, purchase_record) and bumps the inventory version. It is
        // deliberately NOT recorded as a stock event for every touched roll.
        dictionary.renameBrand(tuo.id, tuo.name, "拓竹改名", "BAM").getOrThrow()
        val renamed = item(id)
        assertEquals("拓竹改名", renamed.brandName)
        assertEquals("the dictionary backfill bumps the inventory version", itemBefore.version + 1, renamed.version)
        assertEquals("dictionary display backfill must not append stock events", eventsBefore, events(id))
        assertEquals(itemBefore.remainingGrams, renamed.remainingGrams)
        assertReconciled()

        // A later user write snapshots the current name; older events keep their
        // frozen historical audit snapshot untouched.
        inventory.updateRoll(id, 900, "改名后消耗", logKind = ConsumptionKind.CONSUME, expectedVersion = renamed.version)
        val newEvent = events(id).last()
        assertEquals("CONSUME", newEvent.eventType)
        assertEquals(-100, newEvent.deltaGrams)
        assertEquals("拓竹改名", newEvent.brandName)
        assertEquals("拓竹", events(id).first().brandName)
        assertEquals("改名后消耗", newEvent.note)
        assertEquals("拓竹改名", item(id).brandName)
        assertReconciled()
        assertEquals(900L, ledger.sumDelta(id))
    }
}
