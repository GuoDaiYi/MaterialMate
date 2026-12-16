package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.MaterialStatus
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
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
 * Device-level verification of the consume page's bounded SQL read model
 * against a real Room database seeded through the real repositories.
 */
@RunWith(AndroidJUnit4::class)
class ConsumeQueryRepositoryTest {

    private lateinit var database: AppDatabase
    private lateinit var inventory: InventoryRepository
    private lateinit var spools: SpoolRepository
    private lateinit var queries: ConsumeQueryRepository
    private var typeId = 0L

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        queries = ConsumeQueryRepository(database)
        spools.saveType(null, "测试料盘", "TST", detachable = true)
        typeId = spools.types.first().single { it.code == "TST" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    private suspend fun addRolls(
        brand: String = "拓竹",
        typeName: String = "PLA",
        subtype: String = "Basic",
        color: String = "红",
        colorHex: String = "#E53935",
        colorHexes: String = colorHex,
        count: Int = 1,
        weight: Int = 1000,
        assignments: List<SpoolAssignment> = List(count) { SpoolAssignment.None }
    ): List<InventoryItemEntity> {
        val tickets = inventory.addBatch(
            brandName = brand,
            brandCode = "",
            typeName = typeName,
            subtypeName = subtype,
            colorName = color,
            colorCode = "",
            colorHex = colorHex,
            colorHexes = colorHexes,
            unitWeightGrams = weight,
            rollCount = count,
            totalPriceCents = 2500L * count,
            inboundDate = LocalDate.of(2026, 12, 15),
            note = "",
            spoolAssignments = assignments
        ).getOrThrow()
        return tickets.map { database.inventoryDao().findByTicket(it) }
    }

    private suspend fun current(id: String): InventoryItemEntity = database.inventoryDao().find(id)!!

    @Test
    fun consumableCountsAndQuickOptionCountsMatchTheInMemorySemantics() = runBlocking {
        // Partial consumption of an UNOPENED roll needs a real bound spool through InventoryRepository.
        val a = addRolls(
            color = "红", count = 2,
            assignments = List(2) { SpoolAssignment.New(typeId, true) }
        )
        val b = addRolls(color = "白", colorHex = "#FFFFFF", colorHexes = "#FFFFFF")
        val c = addRolls(brand = "三绿", typeName = "PETG", subtype = "Matte", color = "红", count = 2)
        val d = addRolls(brand = "三绿", typeName = "PETG", subtype = "Matte", color = "蓝", colorHex = "#2F6FED")
        val e = addRolls(
            color = "红/金",
            colorHex = "#E53935",
            colorHexes = "#E53935|#D4AF37"
        )
        val usedUp = addRolls(brand = "三绿", typeName = "PETG", subtype = "Matte", color = "红")
        val discarded = addRolls(color = "白", colorHex = "#FFFFFF", colorHexes = "#FFFFFF")
        val loose = addRolls(brand = "三绿", typeName = "PETG", subtype = "Matte", color = "蓝", colorHex = "#2F6FED")

        // Real writes through InventoryRepository: partial consume -> IN_USE, plus each terminal state.
        inventory.updateRoll(
            id = a[0].id, remainingGrams = 800, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = a[0].version
        )
        inventory.updateStatus(usedUp[0].id, MaterialStatus.USED_UP, "")
        inventory.updateStatus(discarded[0].id, MaterialStatus.DISCARDED, "受潮")
        inventory.updateStatus(loose[0].id, MaterialStatus.LOOSE, "")

        // 7 consumable rolls: a0(IN_USE 800), a1, b, c0, c1, d, e.
        assertEquals(7, queries.consumableRollCount())

        val colors = queries.colorOptions(ConsumeFilter())
        assertEquals(
            mapOf("红" to 4, "白" to 1, "红/金" to 1, "蓝" to 1),
            colors.associate { it.label to it.count }
        )
        assertEquals("红", colors.first().label)
        assertEquals(listOf("#E53935"), colors.first { it.label == "红" }.hexes)
        assertEquals(
            "multi-colour rows stay one exact color group and keep both swatches",
            listOf("#E53935", "#D4AF37"),
            colors.first { it.label == "红/金" }.hexes
        )
        assertEquals(listOf("#FFFFFF"), colors.first { it.label == "白" }.hexes)
        assertEquals(listOf("#2F6FED"), colors.first { it.label == "蓝" }.hexes)

        val brands = queries.brandOptions(ConsumeFilter())
        assertEquals(mapOf("拓竹" to 4, "三绿" to 3), brands.associate { it.label to it.count })
        assertTrue(brands.all { it.hexes.isEmpty() })
        val types = queries.typeOptions(ConsumeFilter())
        assertEquals(mapOf("PLA" to 4, "PETG" to 3), types.associate { it.label to it.count })

        // Option counts only include rolls matching the OTHER selected dimensions.
        val colorsForSungreen = queries.colorOptions(ConsumeFilter(brand = "三绿"))
        assertEquals(mapOf("红" to 2, "蓝" to 1), colorsForSungreen.associate { it.label to it.count })
        val colorsForBambuPla = queries.colorOptions(ConsumeFilter(brand = "拓竹", typeName = "PLA"))
        assertEquals(mapOf("红" to 2, "白" to 1, "红/金" to 1), colorsForBambuPla.associate { it.label to it.count })
        val brandsForRed = queries.brandOptions(ConsumeFilter(color = "红"))
        assertEquals(mapOf("拓竹" to 2, "三绿" to 2), brandsForRed.associate { it.label to it.count })
        // Equal counts sort by label ascending (Unicode code point order, same as Kotlin).
        assertEquals(listOf("三绿", "拓竹"), brandsForRed.map { it.label })
        val brandsForRedGold = queries.brandOptions(ConsumeFilter(color = "红/金"))
        assertEquals(listOf("拓竹" to 1), brandsForRedGold.map { it.label to it.count })
        val typesForSungreen = queries.typeOptions(ConsumeFilter(brand = "三绿"))
        assertEquals(mapOf("PETG" to 3), typesForSungreen.associate { it.label to it.count })
        assertTrue(queries.colorOptions(ConsumeFilter(brand = "不存在")).isEmpty())
        assertTrue(queries.brandOptions(ConsumeFilter(color = "不存在")).isEmpty())
        assertTrue(queries.typeOptions(ConsumeFilter(brand = "不存在")).isEmpty())
        // The dimension's own selection never removes options from its own list.
        assertEquals(
            mapOf("PLA" to 4, "PETG" to 3),
            queries.typeOptions(ConsumeFilter(typeName = "不存在")).associate { it.label to it.count }
        )

        // Candidate counts & rows use exact equality on colorName (no partial multi-colour matches).
        assertEquals(0, queries.countCandidates(ConsumeFilter()))
        assertTrue(queries.candidateRolls(ConsumeFilter(), 100).isEmpty())
        assertEquals(4, queries.countCandidates(ConsumeFilter(color = "红")))
        assertEquals(2, queries.countCandidates(ConsumeFilter(color = "红", brand = "拓竹")))
        assertEquals(1, queries.countCandidates(ConsumeFilter(color = "红/金")))
        assertEquals(0, queries.countCandidates(ConsumeFilter(color = "金")))

        val expectedRed = (a + c).map { current(it.id) }.sortedWith(redRollOrder)
        val redRows = queries.candidateRolls(ConsumeFilter(color = "红"), 100)
        assertEquals(expectedRed.map { it.id }, redRows.map { it.item.id })
        assertEquals("IN_USE rolls sort before UNOPENED rolls", a[0].id, redRows.first().item.id)
        assertEquals(800, redRows.first().item.remainingGrams)
        assertEquals(
            spools.spools.first().single { it.spool.itemId == a[0].id }.number,
            redRows.first().spoolNumber
        )

        assertEquals(a[0].id, queries.findConsumableRoll(a[0].id)?.item?.id)
        assertEquals(800, queries.findConsumableRoll(a[0].id)?.item?.remainingGrams)
        assertNotNull(queries.findConsumableRoll(e[0].id))
        assertNull("USED_UP is not consumable", queries.findConsumableRoll(usedUp[0].id))
        assertNull("DISCARDED is not consumable even with remaining grams", queries.findConsumableRoll(discarded[0].id))
        assertNull("LOOSE is not consumable", queries.findConsumableRoll(loose[0].id))
        assertNull(queries.findConsumableRoll("missing-id"))

        // Consuming the last gram removes the roll from counts/options/candidates on the next query.
        val inUse = current(a[0].id)
        inventory.updateRoll(
            id = inUse.id, remainingGrams = 0, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = inUse.version
        )
        assertEquals(6, queries.consumableRollCount())
        assertEquals(3, queries.countCandidates(ConsumeFilter(color = "红")))
        assertEquals(3, queries.colorOptions(ConsumeFilter()).first { it.label == "红" }.count)
    }

    @Test
    fun candidatePagingIsOrderedUniqueCompleteAndCarriesJoinedSpoolNumbers() = runBlocking {
        val redFilter = ConsumeFilter(color = "红")
        // Two real batches (max 99 per batch) -> 150 matching rolls plus 3 rolls of another colour.
        val firstBatch = addRolls(color = "红", count = 90)
        val secondBatch = addRolls(color = "红", count = 60)
        val blue = addRolls(color = "蓝", colorHex = "#2F6FED", count = 3)
        val allRed = firstBatch + secondBatch
        assertEquals(150, allRed.size)

        val emptyNumber = spools.addSpool(typeId, detachable = true)
        val emptySpoolId = spools.spools.first().single { it.number == emptyNumber }.spool.id
        spools.bind(allRed[0].id, emptySpoolId)

        // Make one roll IN_USE so tier ordering (IN_USE first, then ticketNo) is exercised.
        // Partial consumption of an UNOPENED roll requires a real bound spool first.
        val thirdSpoolNumber = spools.addSpool(typeId, detachable = true)
        val thirdSpoolId = spools.spools.first().single { it.number == thirdSpoolNumber }.spool.id
        spools.bind(allRed[2].id, thirdSpoolId)
        val third = current(allRed[2].id)
        inventory.updateRoll(
            id = third.id, remainingGrams = 900, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = third.version
        )

        assertEquals(150, queries.countCandidates(redFilter))
        assertEquals(3, queries.countCandidates(ConsumeFilter(color = "蓝")))
        assertEquals(150, queries.countCandidates(ConsumeFilter(color = "红", brand = "拓竹", typeName = "PLA")))
        assertEquals(0, queries.countCandidates(ConsumeFilter(color = "红", typeName = "PETG")))

        val expectedOrder = allRed
            .map { current(it.id) }
            .sortedWith(
                compareBy<InventoryItemEntity> { if (it.status == MaterialStatus.IN_USE.storageValue) 0 else 1 }
                    .thenBy { it.brandName }
                    .thenBy { it.typeName }
                    .thenBy { it.subtypeName }
                    .thenBy { it.colorName }
                    .thenBy { it.remainingGrams }
                    .thenBy { it.ticketNo }
            )
            .map { it.id }
        assertEquals(150, expectedOrder.toSet().size)

        val firstPage = queries.candidateRolls(redFilter, 100)
        assertEquals(100, firstPage.size)
        assertEquals(expectedOrder.take(100), firstPage.map { it.item.id })
        assertEquals("IN_USE roll comes first", third.id, firstPage.first().item.id)

        val twoPages = queries.candidateRolls(redFilter, 200)
        assertEquals(150, twoPages.size)
        assertEquals("the first page is a stable prefix of the bigger page", firstPage.map { it.item.id }, twoPages.take(100).map { it.item.id })
        assertEquals(expectedOrder, twoPages.map { it.item.id })
        assertEquals("no duplicate candidates across pages", 150, twoPages.map { it.item.id }.toSet().size)
        assertEquals(expectedOrder, queries.candidateRolls(redFilter, 500).map { it.item.id })

        // Joined spool number is present for the bound roll and null for an unbound one (no N+1).
        val boundRow = twoPages.first { it.item.id == allRed[0].id }
        assertEquals(emptyNumber, boundRow.spoolNumber)
        assertNull(twoPages.first { it.item.id == allRed[1].id }.spoolNumber)

        // Another colour never leaks into the red candidate set.
        val blueRows = queries.candidateRolls(ConsumeFilter(color = "蓝"), 100)
        assertEquals(blue.map { it.id }.toSet(), blueRows.map { it.item.id }.toSet())
        assertTrue(blueRows.all { it.item.colorName == "蓝" && it.spoolNumber == null })

        // Unique-match shape: a fresh spec with one roll, then two, then back to one after a terminal write.
        val uniqueFilter = ConsumeFilter(color = "透明", brand = "JAYO", typeName = "ABS")
        val unique = addRolls(brand = "JAYO", typeName = "ABS", color = "透明", colorHex = "#00FFFFFF")
        assertEquals(1, queries.countCandidates(uniqueFilter))
        assertEquals(unique[0].id, queries.candidateRolls(uniqueFilter, 100).single().item.id)
        assertEquals(
            listOf("透明" to 1),
            queries.colorOptions(ConsumeFilter(brand = "JAYO", typeName = "ABS")).map { it.label to it.count }
        )

        val second = addRolls(brand = "JAYO", typeName = "ABS", color = "透明", colorHex = "#00FFFFFF")
        assertEquals(2, queries.countCandidates(uniqueFilter))
        assertEquals(2, queries.candidateRolls(uniqueFilter, 100).size)

        val secondNow = current(second[0].id)
        inventory.updateRoll(
            id = secondNow.id, remainingGrams = 0, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = secondNow.version
        )
        assertEquals(1, queries.countCandidates(uniqueFilter))
        assertEquals(unique[0].id, queries.candidateRolls(uniqueFilter, 100).single().item.id)
    }

    @Test
    fun availableSpoolsOnlyListsIdleUnexhaustedSpoolsWithPaginationAndRefreshAfterBindRelease() = runBlocking {
        // 25 idle detachable spools, one idle fixed spool, two bound spools and one exhausted fixed spool.
        val emptyNumbers = (1..25).map { spools.addSpool(typeId, detachable = true) }
        val fixedEmptyNumber = spools.addSpool(typeId, detachable = false)
        val boundRolls = addRolls(
            brand = "JAYO", typeName = "ABS", color = "透明", colorHex = "#00FFFFFF", count = 2,
            assignments = listOf(SpoolAssignment.New(typeId, true), SpoolAssignment.New(typeId, false))
        )
        val exhaustedRoll = addRolls(
            brand = "JAYO", typeName = "ABS", color = "透明", colorHex = "#00FFFFFF", count = 1,
            assignments = listOf(SpoolAssignment.New(typeId, false))
        ).single()
        inventory.updateStatus(exhaustedRoll.id, MaterialStatus.USED_UP, "")

        assertTrue(emptyNumbers.all { it.startsWith("TST-") })
        val allSpoolRecords = spools.spools.first()
        val expectedAvailable = allSpoolRecords.filter { it.isAvailable }
        assertEquals(26, expectedAvailable.size)
        assertEquals(26, queries.availableSpoolCount())
        assertTrue(
            "bound and exhausted spools are never part of the available set",
            expectedAvailable.none { it.spool.itemId != null || it.spool.exhausted }
        )

        val expectedOrder = expectedAvailable.sortedByDescending { it.spool.id }
        val firstPage = queries.availableSpools(20)
        assertEquals(20, firstPage.size)
        assertEquals(expectedOrder.take(20).map { it.spool.id }, firstPage.map { it.spool.id })
        assertTrue(firstPage.all { it.isAvailable && it.materialTicketNo == null && it.materialStatus == null })
        assertEquals(expectedOrder.map { it.spool.id }, queries.availableSpools(40).map { it.spool.id })
        assertEquals("increasing the limit only appends", firstPage.map { it.spool.id }, queries.availableSpools(40).take(20).map { it.spool.id })
        assertTrue(queries.availableSpools(0).isEmpty())
        assertEquals(fixedEmptyNumber, queries.availableSpools(40).first { it.spool.number == fixedEmptyNumber }.spool.number)

        // Release a used-up roll's detachable spool through the real repository: it becomes available.
        val detachableRoll = current(boundRolls[0].id)
        inventory.updateRoll(
            id = detachableRoll.id, remainingGrams = 0, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = detachableRoll.version
        )
        val recordToRelease = spools.spools.first().single { it.spool.itemId == detachableRoll.id }
        assertTrue(recordToRelease.spool.detachable)
        assertFalse(recordToRelease.isAvailable)
        spools.release(recordToRelease.spool.id, detachableRoll.id, MaterialStatus.LOOSE, "拆盘保存")
        assertEquals(27, queries.availableSpoolCount())
        val afterRelease = queries.availableSpools(100)
        assertEquals("newly released spool has the newest id and sorts first", recordToRelease.spool.id, afterRelease.first().spool.id)
        assertEquals(27, afterRelease.size)

        // Bind an idle spool to a fresh roll: it disappears from the available set immediately.
        val freshRoll = addRolls(brand = "JAYO", typeName = "ABS", color = "透明", colorHex = "#00FFFFFF").single()
        val toBind = afterRelease.first { it.spool.id != recordToRelease.spool.id }
        spools.bind(freshRoll.id, toBind.spool.id)
        assertEquals(26, queries.availableSpoolCount())
        val afterBind = queries.availableSpools(100)
        assertTrue("bound spool must no longer be offered", afterBind.none { it.spool.id == toBind.spool.id })
        assertEquals(26, afterBind.size)

        // Small spool-type dictionary used by the binding dialog.
        val types = queries.spoolTypes()
        assertEquals(types.map { it.id }.sorted(), types.map { it.id })
        val testType = types.single { it.code == "TST" }
        assertEquals("测试料盘", testType.name)
        assertTrue(testType.detachableByDefault)
        assertTrue(types.any { it.code == "BAM" })
    }

    @Test
    fun recentConsumptionsAreBoundedJoinedAndMatchRealRepositoryWrites() = runBlocking {
        val spoolNumber = spools.addSpool(typeId, detachable = true)
        val spoolId = spools.spools.first().single { it.number == spoolNumber }.spool.id
        val a = addRolls(color = "红").single()
        spools.bind(a.id, spoolId)
        val b = addRolls(
            color = "白", colorHex = "#FFFFFF", colorHexes = "#FFFFFF",
            assignments = listOf(SpoolAssignment.New(typeId, true))
        ).single()
        val bSpoolNumber = spools.spools.first().single { it.spool.itemId == b.id }.number
        val bSpoolId = spools.spools.first().single { it.spool.itemId == b.id }.spool.id
        val c = addRolls(brand = "三绿", typeName = "PETG", subtype = "Matte", color = "蓝", colorHex = "#2F6FED").single()
        // D is unbound: consuming all of its UNOPENED stock ends at USED_UP, no spool required.
        val d = addRolls(color = "灰", colorHex = "#9AA0A6").single()

        var rollA = current(a.id)
        val log1 = inventory.updateRoll(a.id, 950, "", logKind = ConsumptionKind.CONSUME, expectedVersion = rollA.version)!!
        rollA = current(a.id)
        val log2 = inventory.updateRoll(a.id, 920, "", logKind = ConsumptionKind.CONSUME, expectedVersion = rollA.version)!!
        val rollB = current(b.id)
        val log3 = inventory.updateRoll(b.id, 980, "", logKind = ConsumptionKind.CONSUME, expectedVersion = rollB.version)!!
        val log4 = inventory.updateRoll(d.id, 0, "", logKind = ConsumptionKind.CONSUME, expectedVersion = d.version)!!

        // Adjust the earlier A consumption; the joined current-roll fields must reflect the new stock.
        rollA = current(a.id)
        inventory.adjustConsume(log1, 80, expectedVersion = rollA.version)
        // Discard C adds a DISCARD ledger row but no CONSUME entry.
        inventory.updateStatus(c.id, MaterialStatus.DISCARDED, "受潮")

        val expectedLogs = database.consumptionLogDao().all()
            .filter { it.kind == "CONSUME" && it.gramsDelta < 0 }
            .sortedWith(compareByDescending<ConsumptionLogEntity> { it.occurredAt }.thenByDescending { it.id })
        assertEquals(4, expectedLogs.size)
        assertEquals(setOf(log1, log2, log3, log4), expectedLogs.map { it.id }.toSet())
        assertEquals(4, queries.consumeLogCount())

        val allRows = queries.recentConsumptions(300)
        assertEquals(expectedLogs.map { it.id }, allRows.map { it.log.id })
        val byLog = allRows.associateBy { it.log.id }

        val freshA = current(a.id)
        val row1 = byLog.getValue(log1)
        assertEquals("adjusted log grams", -80, row1.log.gramsDelta)
        assertEquals(freshA.remainingGrams, row1.item?.remainingGrams)
        assertEquals(freshA.version, row1.item?.version)
        assertEquals(spoolNumber, row1.spoolNumber)
        assertEquals("红", row1.item?.colorName)
        assertEquals("CONSUME", row1.log.kind)
        assertEquals("拓竹", row1.log.brandName)
        assertEquals("PLA", row1.log.typeName)
        assertEquals(-30, byLog.getValue(log2).log.gramsDelta)
        assertEquals(spoolNumber, byLog.getValue(log2).spoolNumber)
        assertEquals("白", byLog.getValue(log3).item?.colorName)
        assertEquals(bSpoolNumber, byLog.getValue(log3).spoolNumber)
        assertEquals("灰", byLog.getValue(log4).item?.colorName)
        assertNull("an unbound roll has no spool number", byLog.getValue(log4).spoolNumber)
        assertEquals(0, byLog.getValue(log4).item?.remainingGrams)

        val newest = queries.recentConsumptions(1)
        assertEquals(listOf(expectedLogs.first().id), newest.map { it.log.id })
        assertTrue(queries.recentConsumptions(0).isEmpty())

        assertEquals(2, queries.recentConsumptions(2).size)
        assertEquals(4, queries.recentConsumptions(300).size)

        // Deleting B keeps its ledger rows readable: item becomes null, snapshot names stay.
        inventory.delete(b.id, expectedSpoolIds = setOf(bSpoolId), deleteSpools = false)
        assertEquals("deleting a roll adds a REMOVE row, never a CONSUME row", 4, queries.consumeLogCount())
        val afterDelete = queries.recentConsumptions(300)
        assertEquals(4, afterDelete.size)
        val deletedRow = afterDelete.single { it.log.id == log3 }
        assertNull(deletedRow.item)
        assertNull(deletedRow.spoolNumber)
        assertEquals("白", deletedRow.log.colorName)
        assertEquals("拓竹", deletedRow.log.brandName)
        assertEquals(4, afterDelete.map { it.log.id }.toSet().size)
    }

    @Test
    fun dataRevisionAdvancesForInventoryAndSpoolWrites() = runBlocking {
        val start = database.statsDao().currentRevision()!!
        val roll = addRolls(color = "红").single()
        val afterInventoryInsert = database.statsDao().currentRevision()!!
        assertTrue("inventory insert must bump data_revision", afterInventoryInsert > start)

        val number = spools.addSpool(typeId, detachable = true)
        val afterSpoolInsert = database.statsDao().currentRevision()!!
        assertTrue("spool insert must bump data_revision", afterSpoolInsert > afterInventoryInsert)

        val spoolId = spools.spools.first().single { it.number == number }.spool.id
        spools.bind(roll.id, spoolId)
        val afterBind = database.statsDao().currentRevision()!!
        assertTrue("spool bind must bump data_revision", afterBind > afterSpoolInsert)
        assertEquals(0, queries.availableSpoolCount())
        assertEquals(
            "the candidate row picks up the newly bound spool number",
            number,
            queries.candidateRolls(ConsumeFilter(color = "红"), 100).single().spoolNumber
        )

        val bound = current(roll.id)
        inventory.updateRoll(
            id = bound.id, remainingGrams = 0, note = "",
            logKind = ConsumptionKind.CONSUME, expectedVersion = bound.version
        )
        val afterConsume = database.statsDao().currentRevision()!!
        assertTrue("inventory update + consume log must bump data_revision", afterConsume > afterBind)
        assertEquals(0, queries.consumableRollCount())
        assertEquals(1, queries.consumeLogCount())

        val record = spools.spools.first().single { it.spool.id == spoolId }
        spools.release(spoolId, roll.id, MaterialStatus.LOOSE, "拆盘保存")
        val afterRelease = database.statsDao().currentRevision()!!
        assertTrue("spool release must bump data_revision", afterRelease > afterConsume)
        assertEquals(1, queries.availableSpoolCount())
        assertEquals(number, queries.availableSpools(20).single().spool.number)
    }

    @Test
    fun changeSignalEmitsAfterSpoolOnlyWriteSoAvailableSpoolsRefresh() = runBlocking {
        val channel = Channel<Unit>(Channel.UNLIMITED)
        val job = launch { queries.observeChanges().collect { channel.trySend(Unit) } }
        try {
            // Initial revision emission signals that the flow is live.
            withTimeout(5_000) { channel.receive() }
            while (channel.tryReceive().isSuccess) { /* drain duplicates, if any */ }
            assertEquals(0, queries.availableSpoolCount())

            // Spool-only write: no inventory/log row changes, only spool tables (and data_revision trigger).
            val number = spools.addSpool(typeId, detachable = true)
            withTimeout(5_000) { channel.receive() }

            // After the signal the consume read model sees the new empty spool.
            assertEquals(1, queries.availableSpoolCount())
            assertEquals(number, queries.availableSpools(20).single().spool.number)
        } finally {
            job.cancel()
        }
    }

    private val redRollOrder: Comparator<InventoryItemEntity> =
        compareBy<InventoryItemEntity> { if (it.status == MaterialStatus.IN_USE.storageValue) 0 else 1 }
            .thenBy { it.brandName }
            .thenBy { it.typeName }
            .thenBy { it.subtypeName }
            .thenBy { it.colorName }
            .thenBy { it.remainingGrams }
            .thenBy { it.ticketNo }
}
