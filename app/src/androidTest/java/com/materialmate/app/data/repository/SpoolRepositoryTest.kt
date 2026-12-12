package com.materialmate.app.data.repository

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.domain.MaterialStatus
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class SpoolRepositoryTest {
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

    @Test
    fun batchMixesAssignmentsAndRollsBackWhenAnExistingSpoolIsNoLongerAvailable() = runBlocking {
        val emptyNumber = spools.addSpool(typeId, detachable = true)
        val emptyId = spools.spools.first().single().spool.id
        val existing = SpoolAssignment.Existing(emptyId)
        val new = SpoolAssignment.New(typeId, detachable = false)

        val tickets = add(SpoolAssignment.None, new, existing).getOrThrow()
        val assignments = spools.spools.first().associateBy { it.materialTicketNo }
        assertFalse(assignments.containsKey(tickets[0]))
        assertEquals("TST-002", assignments.getValue(tickets[1]).number)
        assertEquals(emptyNumber, assignments.getValue(tickets[2]).number)
        assertEquals(100L, inventory.items.first().sumOf { it.unitPriceCents.toLong() })
        assertTrue(inventory.items.first().all { it.spoolRegistered })

        assertTrue(add(new, existing).isFailure)
        assertEquals(3, inventory.items.first().size)
        assertEquals(2, spools.spools.first().size)
        assertEquals("TST-003", spools.addSpool(typeId, detachable = true))
    }

    @Test
    fun releasesRequireAReasonOnlyWhenTheFilamentHasNotBeenUsedUp() = runBlocking {
        add(SpoolAssignment.New(typeId, detachable = true)).getOrThrow()
        val first = inventory.items.first().single()
        val spool = spools.spools.first().single().spool
        assertTrue(runCatching { spools.release(spool.id, first.id, MaterialStatus.LOOSE, "提前拆") }.isFailure)
        inventory.updateRoll(first.id, 0, "")
        spools.release(spool.id, first.id, MaterialStatus.LOOSE, "")
        assertEquals(MaterialStatus.LOOSE.storageValue, database.inventoryDao().find(first.id)?.status)
        assertTrue(spools.spools.first().single().isAvailable)
        assertTrue(runCatching { inventory.updateRoll(first.id, 300, "") }.isFailure)

        inventory.updateStatus(first.id, MaterialStatus.USED_UP, "")
        assertEquals(0, database.inventoryDao().find(first.id)?.remainingGrams)
        inventory.updateRoll(first.id, 300, "")
        spools.bind(first.id, spool.id)
        assertTrue(runCatching { spools.release(spool.id, first.id, MaterialStatus.LOOSE, " ") }.isFailure)
        spools.release(spool.id, first.id, MaterialStatus.LOOSE, "拆盘保存余料")
        assertEquals(300, database.inventoryDao().find(first.id)?.remainingGrams)
        assertTrue(spools.spools.first().single().isAvailable)
        inventory.updateStatus(first.id, MaterialStatus.IN_USE, "", SpoolAssignment.Existing(spool.id))
        spools.release(spool.id, first.id, MaterialStatus.DISCARDED, "剩余线材受潮")
        val final = database.inventoryDao().find(first.id)!!
        assertEquals(MaterialStatus.DISCARDED.storageValue, final.status)
        assertEquals(300, final.remainingGrams)
        assertEquals("剩余线材受潮", final.discardReason)
        assertTrue(spools.spools.first().single().isAvailable)
    }

    @Test
    fun fixedSpoolRequiresManualReactivationAndSurvivesSingleSidedDeletion() = runBlocking {
        add(SpoolAssignment.New(typeId, detachable = false)).getOrThrow()
        val item = inventory.items.first().single()
        val spool = spools.spools.first().single().spool
        inventory.updateStatus(item.id, MaterialStatus.USED_UP, "")
        assertTrue(spools.spools.first().single().spool.exhausted)
        assertTrue(runCatching { spools.release(spool.id, item.id, MaterialStatus.LOOSE, "") }.isFailure)
        assertTrue(runCatching { inventory.updateRoll(item.id, 100, "") }.isFailure)
        spools.reactivate(spool.id, item.id, "拆解后复用")
        assertTrue(spools.spools.first().single().isAvailable)
        assertEquals(MaterialStatus.LOOSE.storageValue, database.inventoryDao().find(item.id)?.status)

        val newTicket = add(SpoolAssignment.Existing(spool.id)).getOrThrow().single()
        val newItem = inventory.items.first().first { it.ticketNo == newTicket }
        inventory.delete(newItem.id, setOf(spool.id), deleteSpools = false)
        val preservedSpool = spools.spools.first().single().spool
        assertTrue(preservedSpool.exhausted)
        assertNull(preservedSpool.itemId)

        spools.reactivate(spool.id, null, "重新启用")
        add(SpoolAssignment.Existing(spool.id)).getOrThrow()
        val boundItemId = spools.spools.first().single().spool.itemId!!
        spools.deleteSpool(spool.id, boundItemId, deleteMaterial = false)
        assertTrue(database.inventoryDao().find(boundItemId)!!.spoolRegistered)
        assertTrue(spools.spools.first().isEmpty())
    }

    @Test
    fun firstUseRequiresBindingFromStatusAndRemainingWeight() = runBlocking {
        add(SpoolAssignment.None, SpoolAssignment.None).getOrThrow()
        val (first, second) = inventory.items.first()
        assertTrue(runCatching { inventory.updateStatus(first.id, MaterialStatus.IN_USE, "") }
            .exceptionOrNull() is SpoolRequiredException)
        assertTrue(runCatching { inventory.updateRoll(second.id, 450, "draft") }
            .exceptionOrNull() is SpoolRequiredException)
        assertTrue(inventory.items.first().all { it.status == MaterialStatus.UNOPENED.storageValue && it.remainingGrams == 1000 })

        inventory.updateStatus(first.id, MaterialStatus.IN_USE, "", SpoolAssignment.New(typeId, false))
        val fixed = spools.spools.first().single()
        assertTrue(runCatching { inventory.updateRoll(second.id, 450, "draft", SpoolAssignment.Existing(fixed.spool.id)) }.isFailure)
        assertEquals(1000, database.inventoryDao().find(second.id)?.remainingGrams)

        assertTrue(runCatching { inventory.updateStatus(first.id, MaterialStatus.LOOSE, "") }.isFailure)
        inventory.updateStatus(first.id, MaterialStatus.LOOSE, "确认拆盘")
        assertEquals(MaterialStatus.LOOSE.storageValue, database.inventoryDao().find(first.id)?.status)
        assertEquals(1000, database.inventoryDao().find(first.id)?.remainingGrams)
        assertTrue(spools.spools.first().single().isAvailable)
        inventory.updateRoll(second.id, 450, "draft", SpoolAssignment.Existing(fixed.spool.id))
        val updated = database.inventoryDao().find(second.id)!!
        assertEquals(MaterialStatus.IN_USE.storageValue, updated.status)
        assertEquals(450, updated.remainingGrams)
        assertEquals("draft", updated.note)
        assertEquals(second.id, spools.spools.first().single().spool.itemId)
    }

    @Test
    fun directLooseStateWorksWithNoSpoolAndReleasesAnExhaustedFixedSpool() = runBlocking {
        add(SpoolAssignment.None, SpoolAssignment.New(typeId, false)).getOrThrow()
        val (fixed, unbound) = inventory.items.first()
        inventory.updateStatus(unbound.id, MaterialStatus.LOOSE, "")
        assertEquals(MaterialStatus.LOOSE.storageValue, database.inventoryDao().find(unbound.id)?.status)
        inventory.updateRoll(fixed.id, 0, "")
        assertTrue(spools.spools.first().single().spool.exhausted)
        inventory.updateStatus(fixed.id, MaterialStatus.LOOSE, "")
        assertTrue(spools.spools.first().single().isAvailable)
    }

    @Test
    fun groupDeletionAppliesTheChosenSpoolActionToEveryRoll() = runBlocking {
        val detachable = SpoolAssignment.New(typeId, detachable = true)
        val fixed = SpoolAssignment.New(typeId, detachable = false)
        add(detachable, fixed, SpoolAssignment.None).getOrThrow()
        val spoolIds = spools.spools.first().map { it.spool.id }.toSet()
        assertTrue(runCatching { deleteGroup(2, spoolIds, deleteSpools = false) }.isFailure)
        assertTrue(runCatching { deleteGroup(3, emptySet(), deleteSpools = true) }.isFailure)
        assertEquals(3, inventory.items.first().size)
        assertEquals(3, deleteGroup(3, spoolIds, deleteSpools = false))
        val preserved = spools.spools.first().associateBy { it.spool.detachable }
        assertTrue(preserved.getValue(true).isAvailable)
        assertTrue(preserved.getValue(false).spool.exhausted)
        assertTrue(preserved.values.all { it.spool.itemId == null })

        val reusable = preserved.getValue(true).spool.id
        add(SpoolAssignment.Existing(reusable)).getOrThrow()
        assertEquals(1, deleteGroup(1, setOf(reusable), deleteSpools = true))
        assertEquals(preserved.getValue(false).spool.id, spools.spools.first().single().spool.id)
    }

    private suspend fun deleteGroup(count: Int, spoolIds: Set<Long>, deleteSpools: Boolean) =
        inventory.deleteGroup("拓竹", "PLA", "Basic", "红", 1000, count, spoolIds, deleteSpools)

    private suspend fun add(vararg assignments: SpoolAssignment) = inventory.addBatch(
        brandName = "拓竹",
        brandCode = "BAM",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "红",
        colorCode = "RD",
        colorHex = "#E53935",
        colorHexes = "#E53935",
        unitWeightGrams = 1000,
        rollCount = assignments.size,
        totalPriceCents = 100,
        inboundDate = LocalDate.of(2026, 12, 11),
        note = "",
        spoolAssignments = assignments.toList()
    )
}
