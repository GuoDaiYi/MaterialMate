package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate
import java.util.concurrent.atomic.AtomicInteger

/**
 * Device-level verification of the inbound page's bounded available-spool read
 * model against a real Room database seeded through the real repositories.
 *
 * It pins the same semantics the inbound screen relies on:
 *  - only idle, non-exhausted spools are offered (`SpoolRecord.isAvailable`);
 *  - the default page is bounded (25 rows) and "load more" is a keyset over
 *    `s.id DESC`, so increasing the loaded window only appends;
 *  - number / type name / type code search matches literally, including `%`,
 *    `_` and the `!` escape character;
 *  - a whole batch larger than one page can be fetched in one proposal query
 *    and is still written atomically by `InventoryRepository.addBatch`;
 *  - binding, releasing and renaming a spool type are reflected by the same
 *    queries, and `data_revision` / Room invalidation emits for those writes.
 */
@RunWith(AndroidJUnit4::class)
class InboundQueryRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var spools: SpoolRepository
    private lateinit var inventory: InventoryRepository
    private lateinit var queries: InboundQueryRepository
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(
            inventoryDao = database.inventoryDao(),
            consumptionLogDao = database.consumptionLogDao(),
            database = database,
            spoolRepository = spools
        )
        queries = InboundQueryRepository(database)
        spools.saveType(null, "测试料盘", "TST", detachable = true)
        typeId = spools.types.first().single { it.code == "TST" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRollsResult(
        count: Int,
        assignments: List<SpoolAssignment>
    ): Result<List<String>> = inventory.addBatch(
        brandName = "拓竹",
        brandCode = "",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "红",
        colorCode = "",
        colorHex = "#E53935",
        colorHexes = "#E53935",
        unitWeightGrams = 1000,
        rollCount = count,
        totalPriceCents = 2500L * count,
        inboundDate = LocalDate.of(2026, 12, 16),
        note = "",
        spoolAssignments = assignments
    )

    private suspend fun addRolls(
        count: Int = 1,
        assignments: List<SpoolAssignment> = List(count) { SpoolAssignment.None }
    ): List<InventoryItemEntity> {
        val tickets = addRollsResult(count, assignments).getOrThrow()
        return tickets.map { database.inventoryDao().findByTicket(it) }
    }

    private fun countRows(table: String): Int =
        database.openHelper.readableDatabase.query("SELECT COUNT(*) FROM $table").use { cursor ->
            if (cursor.moveToFirst()) cursor.getInt(0) else 0
        }

    private suspend fun awaitCondition(timeoutMs: Long = 5_000L, condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (!condition()) {
            if (System.currentTimeMillis() > deadline) {
                throw AssertionError("condition was not met within ${timeoutMs}ms")
            }
            delay(20)
        }
    }

    @Test
    fun availableQueryOnlyOffersIdleSpoolsAndPagesByKeyset() = runBlocking {
        // 57 idle detachable/fixed spools, one extra newest idle fixed spool,
        // two spools bound to rolls (one detachable, one fixed) and one exhausted fixed spool.
        val idleNumbers = (1..57).map { index -> spools.addSpool(typeId, detachable = index % 2 == 0) }
        val newestIdleFixed = spools.addSpool(typeId, detachable = false)
        val boundRolls = addRolls(
            count = 2,
            assignments = listOf(
                SpoolAssignment.New(typeId, detachable = true),
                SpoolAssignment.New(typeId, detachable = false)
            )
        )
        val exhaustedRoll = addRolls(
            count = 1,
            assignments = listOf(SpoolAssignment.New(typeId, detachable = false))
        ).single()
        inventory.updateStatus(exhaustedRoll.id, MaterialStatus.USED_UP, "")

        assertEquals(58, (idleNumbers + newestIdleFixed).distinct().size)
        val allRecords = spools.spools.first()
        // Ground truth comes from the existing entity rule, not from the new repository.
        val expected = allRecords.filter { it.isAvailable }.sortedByDescending { it.spool.id }
        assertEquals(58, expected.size)
        val boundSpoolIds = allRecords.filter { it.spool.itemId != null }.map { it.spool.id }.toSet()
        assertEquals(3, boundSpoolIds.size) // two bound + the exhausted fixed spool stays bound
        val exhaustedSpool = allRecords.single { it.spool.itemId == exhaustedRoll.id }
        assertTrue(exhaustedSpool.spool.exhausted)
        assertFalse(exhaustedSpool.isAvailable)
        assertTrue(boundRolls.all { roll -> allRecords.any { it.spool.itemId == roll.id } })

        val pageSize = InboundSpoolRules.PAGE_SIZE
        val page1 = queries.availableSpoolPage("", afterId = null, limit = pageSize)
        assertEquals(25, page1.spools.size)
        assertEquals(58, page1.totalCount)
        assertEquals(expected.take(25).map { it.spool.id }, page1.spools.map { it.id })
        assertTrue(page1.spools.all { it.typeName == "测试料盘" && it.typeCode == "TST" })
        assertTrue(page1.spools.all { it.id !in boundSpoolIds })
        assertEquals("newest idle spool sorts first", newestIdleFixed, page1.spools.first().number)
        assertFalse("fixed spools are still selectable when idle", page1.spools.first().detachable)
        assertEquals(expected.first().displayName, page1.spools.first().displayName)
        assertEquals("$newestIdleFixed · 测试料盘", page1.spools.first().displayName)

        val page2 = queries.availableSpoolPage("", afterId = page1.spools.last().id, limit = pageSize)
        assertEquals(25, page2.spools.size)
        assertEquals(58, page2.totalCount)
        assertEquals(expected.subList(25, 50).map { it.spool.id }, page2.spools.map { it.id })

        val page3 = queries.availableSpoolPage("", afterId = page2.spools.last().id, limit = pageSize)
        assertEquals(expected.subList(50, 58).map { it.spool.id }, page3.spools.map { it.id })
        assertEquals(58, page3.totalCount)

        val page4 = queries.availableSpoolPage("", afterId = page3.spools.last().id, limit = pageSize)
        assertTrue("no rows after the smallest id", page4.spools.isEmpty())
        assertEquals(58, page4.totalCount)

        val collected = page1.spools + page2.spools + page3.spools
        assertEquals(58, collected.size)
        assertEquals("keyset pages never overlap", collected.size, collected.map { it.id }.toSet().size)
        assertTrue(collected.none { it.id in boundSpoolIds })
        assertTrue(collected.none { it.id == exhaustedSpool.spool.id })

        // A non-positive limit never reads rows, but still reports the total.
        val empty = queries.availableSpoolPage("", afterId = null, limit = 0)
        assertTrue(empty.spools.isEmpty())
        assertEquals(58, empty.totalCount)

        // A larger explicit limit is the same ordered prefix (a refresh reloading several pages).
        val loadedFifty = queries.availableSpoolPage("", afterId = null, limit = 50)
        assertEquals(50, loadedFifty.spools.size)
        assertEquals(expected.take(50).map { it.spool.id }, loadedFifty.spools.map { it.id })
    }

    @Test
    fun searchMatchesNumberTypeNameAndCodeWithLiteralWildcards() = runBlocking {
        // A type whose name contains the LIKE wildcards and the escape character.
        spools.saveType(null, "PLA_100%!", "SPC", detachable = true)
        val specialType = spools.types.first().single { it.code == "SPC" }
        val specialNumber = spools.addSpool(specialType.id, detachable = true)
        val tstNumbers = (1..28).map { spools.addSpool(typeId, detachable = true) }
        // A raw spool number containing wildcards, inserted through the DAO.
        database.spoolDao().insertSpool(
            SpoolEntity(number = "RAW_%_01", typeId = typeId, detachable = true)
        )
        // Bound TST spool: must never appear in any search result.
        addRolls(count = 1, assignments = listOf(SpoolAssignment.New(typeId, detachable = true)))
        val specialId = queries.availableSpoolPage("SPC", null, 100).spools.single().id
        val rawId = queries.availableSpoolPage("RAW_%", null, 100).spools.single().id

        val all = queries.availableSpoolPage("", null, 100)
        assertEquals("30 idle spools: 28 TST + 1 SPC + 1 raw TST-type", 30, all.totalCount)
        assertEquals(30, all.spools.size)
        assertTrue(all.spools.any { it.number == specialNumber })
        assertTrue(all.spools.none { it.number == "TST-029" })

        suspend fun ids(query: String): Pair<Int, List<Long>> {
            val page = queries.availableSpoolPage(query, null, 100)
            assertEquals("total and rows agree for query '$query'", page.totalCount, page.spools.size)
            return page.totalCount to page.spools.map { it.id }
        }

        // Blank / surrounding whitespace means no filter.
        assertEquals(30 to all.spools.map { it.id }, ids("   "))

        // Type code match is ASCII-case-insensitive and trims surrounding blanks.
        assertEquals(1 to listOf(specialId), ids("SPC"))
        assertEquals(1 to listOf(specialId), ids("spc"))
        assertEquals(1 to listOf(specialId), ids("  SPC  "))
        assertEquals(1 to listOf(specialId), ids("spc-001"))

        // Type name match: literal underscore, percent, exclamation mark.
        assertEquals(1 to listOf(specialId), ids("PLA_100%!"))
        assertEquals(1 to listOf(specialId), ids("100%"))
        assertEquals(1 to listOf(specialId), ids("_100%"))
        assertEquals(1 to listOf(specialId), ids("!"))
        assertEquals(1 to listOf(specialId), ids("PLA_100"))
        // Underscore alone only matches rows that literally contain '_' (SPC type name + raw number).
        assertEquals(2 to listOf(rawId, specialId), ids("_"))
        // Percent alone only matches rows that literally contain '%' (not all 30 spools).
        assertEquals(2 to listOf(rawId, specialId), ids("%"))
        assertEquals(1 to listOf(rawId), ids("RAW_%"))

        // Spool number search (TST-001 ... TST-028 idle; TST-029 is bound and hidden).
        assertEquals(1 to listOf(queries.availableSpoolPage("", null, 100).spools.single { it.number == "TST-001" }.id), ids("TST-001"))
        assertEquals("TST-001", queries.availableSpoolPage("tst-001", null, 100).spools.single().number)
        assertEquals(9, ids("TST-00").first)
        // Type name in Chinese matches every idle TST-type spool (28 generated + raw one).
        assertEquals(29, ids("测试料盘").first)
        // Type code TST also matches all TST-type spools (28 by number prefix + raw one by code).
        assertEquals(29, ids("TST").first)
        assertEquals(0, ids("不存在的盘").first)
        assertEquals(0, ids("%%%").first)

        // Search results paginate with the same keyset and never duplicate.
        val searchFirst = queries.availableSpoolPage("TST", null, InboundSpoolRules.PAGE_SIZE)
        assertEquals(25, searchFirst.spools.size)
        assertEquals(29, searchFirst.totalCount)
        val searchSecond = queries.availableSpoolPage("TST", searchFirst.spools.last().id, InboundSpoolRules.PAGE_SIZE)
        assertEquals(4, searchSecond.spools.size)
        assertEquals(29, searchSecond.totalCount)
        val merged = (searchFirst.spools + searchSecond.spools).map { it.id }
        assertEquals(29, merged.size)
        assertEquals(29, merged.toSet().size)
        assertEquals(ids("TST").second, merged)
    }

    @Test
    fun bulkProposalCanFetchThirtySpoolsBeyondOnePageAndBatchWritesAtomically() = runBlocking {
        val idleNumbers = (1..40).map { spools.addSpool(typeId, detachable = true) }
        assertEquals(40, idleNumbers.distinct().size)
        val all = queries.availableSpoolPage("", null, 100)
        assertEquals(40, all.totalCount)
        assertEquals(40, all.spools.size)

        // 30 needed > PAGE_SIZE (25): the proposal query must not be capped to a page.
        val chosen = queries.availableSpoolsForAssignment(30)
        assertEquals(30, chosen.size)
        assertEquals(30, chosen.map { it.id }.toSet().size)
        assertEquals(all.spools.take(30).map { it.id }, chosen.map { it.id })
        assertEquals("newest first, same order as the picker", all.spools.first().id, chosen.first().id)
        assertTrue(queries.availableSpoolsForAssignment(0).isEmpty())
        assertTrue(queries.availableSpoolsForAssignment(-3).isEmpty())

        // Filling the whole 30-roll inbound batch with those existing assignments succeeds.
        val assignments = chosen.map { SpoolAssignment.Existing(it.id) }
        val tickets = addRolls(count = 30, assignments = assignments)
        assertEquals(30, tickets.size)
        assertEquals(30, tickets.toSet().size)
        val chosenIds = chosen.map { it.id }.toSet()
        val afterFirstBatch = spools.spools.first()
        val boundChosen = afterFirstBatch.filter { it.spool.id in chosenIds }
        assertEquals(30, boundChosen.size)
        assertTrue(boundChosen.all { it.spool.itemId != null && it.materialTicketNo != null })
        assertTrue(boundChosen.all { it.materialStatus == MaterialStatus.UNOPENED.storageValue })
        assertEquals(tickets.map { it.ticketNo }.toSet(), boundChosen.mapNotNull { it.materialTicketNo }.toSet())

        // They immediately disappear from the available set; only 10 idle spools remain.
        val remaining = queries.availableSpoolPage("", null, 100)
        assertEquals(10, remaining.totalCount)
        assertEquals(10, remaining.spools.size)
        assertTrue(remaining.spools.none { it.id in chosenIds })
        assertEquals(10, queries.availableSpoolsForAssignment(30).size)
        val firstRemainingPage = queries.availableSpoolPage("", null, InboundSpoolRules.PAGE_SIZE)
        assertEquals("only the 10 remaining idle spools fit, fewer than one page", 10, firstRemainingPage.spools.size)
        assertEquals(10, firstRemainingPage.totalCount)
        assertEquals(0, firstRemainingPage.spools.count { it.id in chosenIds })

        // A stale assignment (already bound by the first batch) rejects the whole second batch:
        // addBatch's own transaction rolls back the inventory rows and purchase record.
        val inventoryBefore = countRows("inventory_item")
        val purchaseBefore = countRows("purchase_record")
        val failed = addRollsResult(
            count = 2,
            assignments = listOf(
                SpoolAssignment.Existing(chosen.first().id),
                SpoolAssignment.Existing(remaining.spools.first().id)
            )
        )
        assertTrue("a stale existing spool must fail addBatch", failed.isFailure)
        val message = failed.exceptionOrNull()?.message.orEmpty()
        assertTrue("failure names the unavailable spool: $message", message.contains("不可用"))
        assertEquals("no partial inventory rows survive", inventoryBefore, countRows("inventory_item"))
        assertEquals("no partial purchase record survives", purchaseBefore, countRows("purchase_record"))
        val afterFailure = queries.availableSpoolPage("", null, 100)
        assertEquals("the untouched second spool is still available", 10, afterFailure.totalCount)
        assertTrue(afterFailure.spools.any { it.id == remaining.spools.first().id })
        assertTrue(remaining.spools.none { it.id in chosenIds })
    }

    @Test
    fun bindReleaseAndTypeRenameRefreshThroughRevisionSignals() = runBlocking {
        val firstNumber = spools.addSpool(typeId, detachable = true)
        val secondNumber = spools.addSpool(typeId, detachable = true)
        val newestNumber = spools.addSpool(typeId, detachable = true)
        val initial = queries.availableSpoolPage("", null, InboundSpoolRules.PAGE_SIZE)
        assertEquals(3, initial.totalCount)
        assertEquals(listOf(newestNumber, secondNumber, firstNumber), initial.spools.map { it.number })
        val newest = initial.spools.first()
        val other = initial.spools.last()

        val signals = AtomicInteger(0)
        val collector = launch(Dispatchers.Default) {
            queries.observeChanges().collect { signals.incrementAndGet() }
        }
        try {
            awaitCondition { signals.get() > 0 }
            val baselineBeforeBind = signals.get()

            // Bind the newest idle spool to a fresh roll: it leaves the available set.
            val roll = addRolls(count = 1, assignments = listOf(SpoolAssignment.None)).single()
            spools.bind(roll.id, newest.id)
            awaitCondition { signals.get() > baselineBeforeBind }

            val afterBind = queries.availableSpoolPage("", null, InboundSpoolRules.PAGE_SIZE)
            assertEquals(2, afterBind.totalCount)
            assertEquals(listOf(secondNumber, firstNumber), afterBind.spools.map { it.number })
            assertTrue(afterBind.spools.none { it.id == newest.id })
            assertTrue(queries.availableSpoolsByIds(listOf(newest.id)).isEmpty())
            assertEquals(
                "still-available ids come back, the bound one does not",
                setOf(other.id, initial.spools[1].id),
                queries.availableSpoolsByIds(listOf(newest.id, other.id, initial.spools[1].id)).map { it.id }.toSet()
            )

            // Consume the bound roll to 0 and release its detachable spool: it is available again
            // and, keeping its original (newest) id, sorts first once more.
            val beforeConsume = database.inventoryDao().find(roll.id)!!
            inventory.updateRoll(
                id = beforeConsume.id,
                remainingGrams = 0,
                note = "",
                logKind = ConsumptionKind.CONSUME,
                expectedVersion = beforeConsume.version
            )
            assertTrue("bound spool is not offered while used up but still attached", queries.availableSpoolPage("", null, 100).spools.none { it.id == newest.id })
            val baselineBeforeRelease = signals.get()
            spools.release(newest.id, roll.id, MaterialStatus.LOOSE, "拆盘保存")
            awaitCondition { signals.get() > baselineBeforeRelease }

            val afterRelease = queries.availableSpoolPage("", null, InboundSpoolRules.PAGE_SIZE)
            assertEquals(3, afterRelease.totalCount)
            assertEquals("released spool returns at its id position", newest.id, afterRelease.spools.first().id)
            assertEquals(newestNumber, afterRelease.spools.first().number)
            assertEquals(listOf(newest.id), queries.availableSpoolsByIds(listOf(newest.id)).map { it.id })

            // An exhausted fixed (non-detachable) spool is never offered.
            val fixedRoll = addRolls(
                count = 1,
                assignments = listOf(SpoolAssignment.New(typeId, detachable = false))
            ).single()
            val fixedSpoolId = spools.spools.first().single { it.spool.itemId == fixedRoll.id }.spool.id
            inventory.updateStatus(fixedRoll.id, MaterialStatus.USED_UP, "")
            val fixedSpool = spools.spools.first().single { it.spool.id == fixedSpoolId }
            assertTrue(fixedSpool.spool.exhausted)
            val afterFixedExhausted = queries.availableSpoolPage("", null, 100)
            assertEquals(3, afterFixedExhausted.totalCount)
            assertTrue(afterFixedExhausted.spools.none { it.id == fixedSpoolId })

            // Renaming the spool type is reflected by the same read model.
            val type = spools.types.first().single { it.code == "TST" }
            val baselineBeforeRename = signals.get()
            spools.saveType(type.id, "测试料盘改", "TSX", true)
            awaitCondition { signals.get() > baselineBeforeRename }

            val renamedByCode = queries.availableSpoolPage("TSX", null, InboundSpoolRules.PAGE_SIZE)
            assertEquals(3, renamedByCode.totalCount)
            assertTrue(renamedByCode.spools.all { it.typeName == "测试料盘改" && it.typeCode == "TSX" })
            assertEquals(newestNumber, renamedByCode.spools.single { it.id == newest.id }.number)
            assertEquals("$newestNumber · 测试料盘改", renamedByCode.spools.single { it.id == newest.id }.displayName)
            assertEquals(3, queries.availableSpoolPage("测试料盘改", null, InboundSpoolRules.PAGE_SIZE).totalCount)
        } finally {
            collector.cancelAndJoin()
        }
    }
}
