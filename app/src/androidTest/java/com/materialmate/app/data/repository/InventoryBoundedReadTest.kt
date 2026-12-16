package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.dao.InventoryGroupSummaryRow
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.data.local.entity.SpoolSequenceEntity
import com.materialmate.app.domain.InventoryCriteria
import com.materialmate.app.domain.InventoryGroupKey
import com.materialmate.app.domain.InventoryQueryRules
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.RollCursor
import com.materialmate.app.domain.SpoolCriteria
import com.materialmate.app.domain.SpoolStatusFilter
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
import java.util.UUID

/**
 * Device-side checks for the v5.1 bounded inventory/spool read path against a
 * real SQLite database built with the production callbacks (so revision
 * triggers and the schema are exercised too).
 */
@RunWith(AndroidJUnit4::class)
class InventoryBoundedReadTest {

    private lateinit var database: AppDatabase
    private lateinit var repository: InventoryRepository
    private lateinit var spools: SpoolRepository
    private lateinit var dao: InventoryDao
    private var typeId = 0L
    private var clock = 1_000L
    private var ticketSeq = 0

    @Before
    fun setUp() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = AppDatabase.buildInMemory(context)
        spools = SpoolRepository(database)
        dao = database.inventoryDao()
        repository = InventoryRepository(dao, database.consumptionLogDao(), database, spools)
        spools.saveType(null, "读路径料盘", "IRD", detachable = true)
        typeId = spools.types.first().single { it.code == "IRD" }.id
    }

    @After
    fun tearDown() {
        database.close()
    }

    // ------------------------------------------------------------------
    // Fixtures / helpers
    // ------------------------------------------------------------------

    private fun nextCreatedAt(): Long = ++clock

    private suspend fun insertRoll(
        brand: String = "拓竹",
        type: String = "PLA",
        subtype: String = "Basic",
        color: String = "红",
        weight: Int = 1000,
        remaining: Int = weight,
        price: Int = 2500,
        status: MaterialStatus = MaterialStatus.UNOPENED,
        ticket: String? = null,
        note: String = "",
        createdAt: Long? = null,
        colorHex: String = "#E53935",
        colorHexes: String = "#E53935",
        id: String = UUID.randomUUID().toString()
    ): InventoryItemEntity {
        val entity = InventoryItemEntity(
            id = id,
            ticketNo = ticket ?: "T-${++ticketSeq}-${id.take(6)}",
            brandName = brand,
            typeName = type,
            subtypeName = subtype,
            colorName = color,
            colorHex = colorHex,
            colorHexes = colorHexes,
            unitWeightGrams = weight,
            remainingGrams = remaining,
            unitPriceCents = price,
            inboundDate = "2026-12-01",
            note = note,
            status = status.storageValue,
            createdAt = createdAt ?: nextCreatedAt()
        )
        dao.insertAll(listOf(entity))
        return entity
    }

    private suspend fun page(
        criteria: InventoryCriteria,
        after: InventoryGroupKey? = null,
        limit: Int = InventoryQueryRules.GROUP_PAGE_SIZE
    ): InventoryPageSnapshot = repository.loadInventoryPage(
        statusFilter = criteria.statusFilter,
        pattern = criteria.searchPattern,
        after = after,
        limit = limit
    )

    /** Walks every group page through the keyset cursor, exactly like "load more groups". */
    private suspend fun allGroupPages(
        criteria: InventoryCriteria,
        limit: Int = InventoryQueryRules.GROUP_PAGE_SIZE
    ): List<InventoryGroupSummaryRow> {
        val result = ArrayList<InventoryGroupSummaryRow>()
        var after: InventoryGroupKey? = null
        var guard = 0
        while (true) {
            check(guard++ < 1000) { "pagination did not terminate" }
            val snapshot = page(criteria, after, limit)
            if (snapshot.groups.isEmpty()) break
            result += snapshot.groups
            after = snapshot.groups.last().key
            if (snapshot.groups.size < limit) break
        }
        return result
    }

    private suspend fun allRollPages(
        group: InventoryGroupKey,
        criteria: InventoryCriteria,
        limit: Int = InventoryQueryRules.ROLL_PAGE_SIZE
    ): List<InventoryItemEntity> {
        val result = ArrayList<InventoryItemEntity>()
        var after: RollCursor? = null
        var guard = 0
        while (true) {
            check(guard++ < 1000) { "roll pagination did not terminate" }
            // Ask for limit + 1 like the ViewModel does to learn whether more exist.
            val rows = repository.loadGroupRolls(
                group = group,
                statusFilter = criteria.statusFilter,
                pattern = criteria.searchPattern,
                after = after,
                limit = limit + 1
            )
            val pageRows = rows.take(limit)
            if (pageRows.isEmpty()) break
            result += pageRows
            after = RollCursor(pageRows.last().createdAt, pageRows.last().id)
            if (rows.size <= limit) break
        }
        return result
    }

    private suspend fun revision(): Long = dao.observeRevision().first()

    private suspend fun assertRevisionBumped(label: String, block: suspend () -> Unit) {
        val before = revision()
        block()
        val after = revision()
        assertTrue("$label should bump data_revision ($before -> $after)", after > before)
    }

    private fun rawLong(sql: String, vararg args: String): Long =
        database.openHelper.readableDatabase.query(sql, args).use { cursor ->
            cursor.moveToFirst()
            cursor.getLong(0)
        }

    private suspend fun findIdByTicket(ticket: String): String = dao.findByTicket(ticket).id

    // ------------------------------------------------------------------
    // Group pagination
    // ------------------------------------------------------------------

    @Test
    fun groupHeadersPageByKeysetWithoutDuplicatesOrGapsAndCountsComeFromSql() = runBlocking {
        // 40 distinct groups × 2 rolls: one IN_USE (400 g) + one UNOPENED (full weight).
        val expected = ArrayList<InventoryGroupKey>()
        for (i in 0 until 40) {
            val brand = "品牌${i % 7}"
            val type = if (i % 2 == 0) "PLA" else "PETG"
            val subtype = if (i % 3 == 0) "Basic" else "Matte"
            val color = "色%02d".format(i)
            val weight = if (i % 2 == 0) 1000 else 500
            expected += InventoryGroupKey(brand, type, subtype, color, weight)
            insertRoll(brand = brand, type = type, subtype = subtype, color = color, weight = weight,
                remaining = 400, status = MaterialStatus.IN_USE)
            insertRoll(brand = brand, type = type, subtype = subtype, color = color, weight = weight,
                remaining = weight, status = MaterialStatus.UNOPENED)
        }
        val sortedExpected = expected.sortedWith(com.materialmate.app.domain.InventoryPaging.GROUP_ORDER)

        // Default page: status = IN_USE ("已使用"), only the matching roll counts.
        val criteria = InventoryCriteria(status = MaterialStatus.IN_USE)
        val first = page(criteria)
        assertEquals(16, first.groups.size)
        assertEquals(40, first.totals.groupCount)
        assertEquals(40, first.totals.rollCount)
        first.groups.forEach { row ->
            assertEquals(1, row.rollCount)
            assertEquals(400, row.remainingGrams)
        }

        val walked = allGroupPages(criteria)
        assertEquals(40, walked.size)
        assertEquals(sortedExpected, walked.map { it.key })
        assertEquals(40, walked.map { it.key.storageKey }.toSet().size)
        walked.forEach { row ->
            assertEquals(1, row.rollCount)
            assertEquals(400, row.remainingGrams)
        }

        // Unfiltered: every group aggregates both rolls from SQL (not from a loaded page).
        val all = InventoryCriteria(status = null)
        val allWalked = allGroupPages(all)
        assertEquals(sortedExpected, allWalked.map { it.key })
        val byKey = allWalked.associateBy { it.key }
        for (key in expected) {
            val row = byKey.getValue(key)
            assertEquals(2, row.rollCount)
            assertEquals((400 + key.unitWeightGrams).toLong(), row.remainingGrams.toLong())
        }

        // Page 2 continued from page 1's last cursor must start exactly after it.
        val second = page(criteria, first.groups.last().key)
        assertEquals(16, second.groups.size)
        assertEquals(walked.subList(16, 32).map { it.key }, second.groups.map { it.key })
        assertTrue(second.groups.none { it.key in first.groups.map { g -> g.key } })
    }

    // ------------------------------------------------------------------
    // Literal search pushed down to SQL over every field and every page
    // ------------------------------------------------------------------

    @Test
    fun searchIsLiteralAndRunsInSqlOverAllFieldsAndPages() = runBlocking {
        // Two groups whose names differ only by the wildcard characters.
        val pct = insertRoll(brand = "100%纯", type = "PLA", color = "红", status = MaterialStatus.UNOPENED)
        val pct2 = insertRoll(brand = "100%纯", type = "PLA", color = "红", status = MaterialStatus.UNOPENED, createdAt = pct.createdAt + 1)
        val x = insertRoll(brand = "100X纯", type = "PLA", color = "红", status = MaterialStatus.UNOPENED)
        val underscore = insertRoll(brand = "普通品牌", type = "PETG", subtype = "Matte", color = "A_B", status = MaterialStatus.UNOPENED)
        val axb = insertRoll(brand = "普通品牌", type = "PETG", subtype = "Matte", color = "AXB", status = MaterialStatus.UNOPENED)
        // Roll-level note with a literal percent sign.
        insertRoll(brand = "备注品牌", type = "PLA", subtype = "Basic", color = "蓝", status = MaterialStatus.UNOPENED, note = "50%折扣")
        // A target roll in a group that sorts beyond the first page, found only by ticket.
        var special: InventoryItemEntity? = null
        for (i in 0 until 20) {
            val roll = insertRoll(brand = "填充${"%02d".format(i)}", type = "ABS", subtype = "Matte", color = "灰${i}",
                status = MaterialStatus.UNOPENED, ticket = if (i == 12) "T-SPECIAL-77" else null,
                note = if (i == 12) "needle-in-note" else "")
            if (i == 12) special = roll
        }
        // Another roll in the same target group that does NOT contain the ticket/note text.
        val specialGroupOther = insertRoll(brand = "填充12", type = "ABS", subtype = "Matte", color = "灰12",
            status = MaterialStatus.UNOPENED, createdAt = special!!.createdAt + 5)
        // A roll in a group whose brand does not match, but whose bound spool type/code/number does.
        val spoolRoll = insertRoll(brand = "绑定料盘品牌", type = "PLA", subtype = "Basic", color = "绿",
            status = MaterialStatus.IN_USE, remaining = 600)
        val spoolNumber = spools.addSpool(typeId, detachable = true)
        spools.bind(spoolRoll.id, rawLong("SELECT id FROM spool WHERE number = ?", spoolNumber))
        val thirdRollInSpoolGroup = insertRoll(brand = "绑定料盘品牌", type = "PLA", subtype = "Basic", color = "绿",
            status = MaterialStatus.IN_USE, remaining = 500)

        // --- literal "%" ---
        val percent = InventoryCriteria(rawQuery = "%", status = null)
        val percentGroups = allGroupPages(percent)
        // Groups with a literal '%' in ANY searched field: brand "100%纯" (2 rolls) and
        // note "50%折扣" (only that roll in its group).
        assertEquals(2, percentGroups.size)
        assertEquals(setOf(pct.brandName, "备注品牌"), percentGroups.map { it.brandName }.toSet())
        val pctRow = percentGroups.single { it.brandName == "100%纯" }
        assertEquals(2, pctRow.rollCount)
        assertEquals((pct.remainingGrams + pct2.remainingGrams).toLong(), pctRow.remainingGrams.toLong())
        val noteRow = percentGroups.single { it.brandName == "备注品牌" }
        assertEquals(1, noteRow.rollCount)
        val percentTotals = page(percent).totals
        assertEquals(2, percentTotals.groupCount)
        assertEquals(3, percentTotals.rollCount)

        // --- literal "_" ---
        val underscoreCriteria = InventoryCriteria(rawQuery = "_", status = null)
        val underRows = allGroupPages(underscoreCriteria)
        assertEquals(1, underRows.size)
        assertEquals(underscore.brandName, underRows.single().brandName)
        assertEquals("A_B", underRows.single().colorName)
        assertEquals(1, underRows.single().rollCount)
        assertEquals(underscore.id, allRollPages(underscoreCriteria.let { underRows.single().key }, underscoreCriteria).single().id)

        // "100_" must NOT behave like a single-character wildcard: 100X纯 is not a literal match.
        val literal100 = InventoryCriteria(rawQuery = "100_", status = null)
        assertEquals(0, page(literal100).totals.groupCount)
        assertEquals(0, allGroupPages(literal100).size)

        // --- ticket search, '#' prefix, and roll-only group filtering ---
        val specialByTicket = InventoryCriteria(rawQuery = "T-SPECIAL-77", status = null)
        assertEquals(specialByTicket.term, InventoryCriteria(rawQuery = "#T-SPECIAL-77", status = null).term)
        val ticketRows = allGroupPages(specialByTicket)
        assertEquals(1, ticketRows.size)
        assertEquals("填充12", ticketRows.single().brandName)
        assertEquals(1, ticketRows.single().rollCount)
        assertEquals(special!!.id, allRollPages(ticketRows.single().key, specialByTicket).single().id)
        // The other roll of that group exists but is not returned by the filtered roll page.
        assertNotNull(dao.find(specialGroupOther.id))

        // --- note search ---
        val noteCriteria = InventoryCriteria(rawQuery = "needle-in-note", status = null)
        val noteRows = allGroupPages(noteCriteria)
        assertEquals(1, noteRows.size)
        assertEquals("填充12", noteRows.single().brandName)
        assertEquals(1, noteRows.single().rollCount)

        // --- bound spool: number/display name, type name, type code ---
        for ((query, label) in listOf(
            spoolNumber to "spool number",
            "读路径料盘" to "spool type name",
            "IRD" to "spool type code"
        )) {
            val criteria = InventoryCriteria(rawQuery = query, status = null)
            val rows = allGroupPages(criteria)
            assertEquals("query $label", 1, rows.size)
            assertEquals("query $label", "绑定料盘品牌", rows.single().brandName)
            assertEquals("query $label", 1, rows.single().rollCount)
            val rolls = allRollPages(rows.single().key, criteria)
            assertEquals("query $label", listOf(spoolRoll.id), rolls.map { it.id })
            assertFalse("query $label", rolls.any { it.id == thirdRollInSpoolGroup.id })
        }

        // --- group-name search finds groups beyond the first page ---
        val far = InventoryCriteria(rawQuery = "填充12", status = null)
        val farTotals = page(far).totals
        assertEquals(1, farTotals.groupCount)
        assertEquals(2, farTotals.rollCount)
        assertEquals("填充12", allGroupPages(far).single().brandName)
        // "填充1" matches 填充10..填充19 (10 groups) - none on the unfiltered first page need to be loaded.
        val prefix = InventoryCriteria(rawQuery = "填充1", status = null)
        assertEquals(10, page(prefix).totals.groupCount)
        assertEquals(10, allGroupPages(prefix).size)
        assertNotNull(axb)
        assertNotNull(x)
    }

    // ------------------------------------------------------------------
    // Status filter pushed down (legacy IN_STOCK maps to IN_USE)
    // ------------------------------------------------------------------

    @Test
    fun statusFilterMatchesOnlyMatchingRollsAndIncludesLegacyInStock() = runBlocking {
        val group = InventoryGroupKey("状态品牌", "PLA", "Basic", "紫", 1000)
        val unopened = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.UNOPENED, remaining = 1000)
        val inUse = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.IN_USE, remaining = 700)
        val legacy = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.IN_USE, remaining = 300)
        // Raw legacy storage value: displayed and filtered as IN_USE by fromStorage.
        dao.updateStatus(legacy.id, "IN_STOCK", "", 300)
        val usedUp = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.USED_UP, remaining = 0)
        val discarded = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.DISCARDED, remaining = 250)
        val loose = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.LOOSE, remaining = 0)

        suspend fun assertFilter(status: MaterialStatus?, expectedIds: List<String>, expectedRemaining: Int) {
            val criteria = InventoryCriteria(status = status)
            val snapshot = page(criteria)
            val row = snapshot.groups.singleOrNull { it.key == group }
            assertNotNull("group missing for $status", row)
            assertEquals("rollCount for $status", expectedIds.size, row!!.rollCount)
            assertEquals("remaining for $status", expectedRemaining, row.remainingGrams)
            assertEquals("totals.rollCount for $status", expectedIds.size, snapshot.totals.rollCount)
            assertEquals(1, snapshot.totals.groupCount)
            val rolls = allRollPages(group, criteria)
            assertEquals("roll ids for $status", expectedIds, rolls.map { it.id })
        }

        assertFilter(null, listOf(unopened.id, inUse.id, legacy.id, usedUp.id, discarded.id, loose.id), 1000 + 700 + 300 + 0 + 250 + 0)
        assertFilter(MaterialStatus.IN_USE, listOf(inUse.id, legacy.id), 700 + 300)
        assertFilter(MaterialStatus.UNOPENED, listOf(unopened.id), 1000)
        assertFilter(MaterialStatus.USED_UP, listOf(usedUp.id), 0)
        assertFilter(MaterialStatus.DISCARDED, listOf(discarded.id), 250)
        assertFilter(MaterialStatus.LOOSE, listOf(loose.id), 0)

        // Combining search + status: the roll note matches only one IN_USE roll.
        val searched = insertRoll(brand = group.brandName, type = group.typeName, subtype = group.subtypeName,
            color = group.colorName, status = MaterialStatus.IN_USE, remaining = 450, note = "combined-search")
        val combined = InventoryCriteria(rawQuery = "combined-search", status = MaterialStatus.IN_USE)
        val combinedRow = page(combined).groups.single { it.key == group }
        assertEquals(1, combinedRow.rollCount)
        assertEquals(450, combinedRow.remainingGrams)
        assertEquals(listOf(searched.id), allRollPages(group, combined).map { it.id })
        assertEquals(0, page(combined.copy(status = MaterialStatus.DISCARDED)).totals.rollCount)

        // Global stats ignore the status filter/search and exclude only DISCARDED.
        // 7 inserted rolls - 1 discarded = 6 active rolls.
        val stats = repository.loadInventoryStats()
        assertEquals(6, stats.rollCount)
        assertEquals(1000 + 700 + 300 + 0 + 0 + 450, stats.remainingGrams)
        assertEquals(1, stats.typeCount)
    }

    // ------------------------------------------------------------------
    // Global SQL stats + exact rounding
    // ------------------------------------------------------------------

    @Test
    fun statsAreGlobalSqlAggregatesWithTheOldEstimationRounding() = runBlocking {
        val rolls = ArrayList<InventoryItemEntity>()
        // A normal full roll.
        rolls += insertRoll(brand = "A", type = "PLA", subtype = "Basic", color = "白", weight = 1000, remaining = 1000, price = 2500)
        // Half-cent boundary: 1 cent × 500 g / 1000 g = 0.5 cent.
        rolls += insertRoll(brand = "A", type = "PLA", subtype = "Basic", color = "白", weight = 1000, remaining = 500, price = 1, status = MaterialStatus.IN_USE)
        // Second half-cent in another group: 0.5 + 0.5 = 1 cent only when summed before rounding.
        rolls += insertRoll(brand = "B", type = "PETG", subtype = "Matte", color = "黑", weight = 1000, remaining = 500, price = 1, status = MaterialStatus.IN_USE)
        // Zero weight: skipped by valuation, still counted as a roll.
        rolls += insertRoll(brand = "B", type = "PETG", subtype = "Matte", color = "黑", weight = 0, remaining = 0, price = 9999, status = MaterialStatus.USED_UP)
        // Used-up roll.
        rolls += insertRoll(brand = "C", type = "PLA", subtype = "", color = "金", weight = 500, remaining = 0, price = 1234, status = MaterialStatus.USED_UP)
        rolls += insertRoll(brand = "C", type = "PLA", subtype = "", color = "金", weight = 500, remaining = 123, price = 7, status = MaterialStatus.IN_USE)
        // Discarded rolls: excluded from every global number even though remainingGrams is kept in the row.
        rolls += insertRoll(brand = "D", type = "PLA", subtype = "Basic", color = "废弃色", weight = 1000, remaining = 900, price = 100_000, status = MaterialStatus.DISCARDED)
        rolls += insertRoll(brand = "A", type = "PLA", subtype = "Basic", color = "白", weight = 1000, remaining = 1000, price = 99_999, status = MaterialStatus.DISCARDED)
        rolls += insertRoll(brand = "E", type = "PLA", subtype = "Basic", color = "散盘色", weight = 500, remaining = 200, price = 333, status = MaterialStatus.LOOSE)

        val active = rolls.filter { MaterialStatus.fromStorage(it.status) != MaterialStatus.DISCARDED }
        val expectedScaled = active.sumOf { InventoryQueryRules.scaledValueForRoll(it.unitPriceCents, it.remainingGrams, it.unitWeightGrams) }
        val expectedCents = InventoryQueryRules.roundScaledToCents(expectedScaled)
        val expectedTypes = active.map { listOf(it.brandName, it.typeName, it.subtypeName, it.colorName, it.unitWeightGrams.toString()) }.toSet().size

        val stats = repository.loadInventoryStats()
        assertEquals(active.size, stats.rollCount)
        assertEquals(active.sumOf { it.remainingGrams }, stats.remainingGrams)
        assertEquals(expectedTypes, stats.typeCount)
        assertEquals(expectedScaled, stats.scaledValueCents)
        assertEquals(expectedCents, InventoryQueryRules.roundScaledToCents(stats.scaledValueCents))
        // Sanity: the two 0.5-cent rolls contribute exactly 1 cent between them.
        assertTrue(expectedCents >= 2500L)

        // Stats are identical no matter what the current page searches/filters.
        val noFilter = repository.loadInventoryStats()
        val p1 = page(InventoryCriteria(status = MaterialStatus.IN_USE))
        val p2 = page(InventoryCriteria(rawQuery = "不存在", status = MaterialStatus.DISCARDED))
        assertEquals(noFilter, p1.stats)
        assertEquals(noFilter, p2.stats)
        assertEquals(0, p2.totals.rollCount)
        assertEquals(0, p2.totals.groupCount)
        assertTrue(p2.groups.isEmpty())
    }

    // ------------------------------------------------------------------
    // Roll pagination inside one big group
    // ------------------------------------------------------------------

    @Test
    fun rollPagesInsideOneLargeGroupAreBoundedKeysetPagesWithCompleteEntities() = runBlocking {
        val group = InventoryGroupKey("大组品牌", "PLA", "Basic", "橙", 1000)
        val expectedInUse = ArrayList<String>()
        val all = ArrayList<InventoryItemEntity>()
        repeat(205) { i ->
            // createdAt ties every few rolls; id is the deterministic tie-breaker.
            val createdAt = 10_000L + (i / 4)
            val status = if (i % 3 == 0) MaterialStatus.IN_USE else MaterialStatus.UNOPENED
            val remaining = if (status == MaterialStatus.IN_USE) 400 + (i % 50) else 1000
            val entity = insertRoll(
                brand = group.brandName, type = group.typeName, subtype = group.subtypeName, color = group.colorName,
                weight = group.unitWeightGrams, remaining = remaining, price = 1800 + i, status = status,
                ticket = "BIG-%03d".format(i), note = "note-$i", createdAt = createdAt, id = "grp-roll-%03d".format(i)
            )
            all += entity
            if (status == MaterialStatus.IN_USE) expectedInUse += entity.id
        }
        val sortedAll = all.sortedWith(compareBy<InventoryItemEntity> { it.createdAt }.thenBy { it.id })

        val allCriteria = InventoryCriteria(status = null)
        val firstPage = repository.loadGroupRolls(group, null, null, null, InventoryQueryRules.ROLL_PAGE_SIZE + 1)
        assertEquals(InventoryQueryRules.ROLL_PAGE_SIZE + 1, firstPage.size)
        val walked = allRollPages(group, allCriteria)
        assertEquals(205, walked.size)
        assertEquals(sortedAll.map { it.id }, walked.map { it.id })
        assertEquals(205, walked.map { it.id }.toSet().size)
        // Complete entities for details/edit (not a narrow projection).
        assertEquals("BIG-120", walked.first { it.id == "grp-roll-120" }.ticketNo)
        assertEquals("note-120", walked.first { it.id == "grp-roll-120" }.note)
        assertEquals(1800 + 120, walked.first { it.id == "grp-roll-120" }.unitPriceCents)

        // Group header is SQL over the whole group, not the first page's 80/81 rolls.
        val summary = page(allCriteria).groups.single { it.key == group }
        assertEquals(205, summary.rollCount)
        assertEquals(all.sumOf { it.remainingGrams }, summary.remainingGrams)
        assertEquals(205, page(allCriteria).totals.rollCount)

        // Filtered roll pages: only IN_USE rolls, same keyset semantics.
        val inUseCriteria = InventoryCriteria(status = MaterialStatus.IN_USE)
        val inUseSummary = page(inUseCriteria).groups.single { it.key == group }
        assertEquals(expectedInUse.size, inUseSummary.rollCount)
        assertEquals(all.filter { it.status == MaterialStatus.IN_USE.storageValue }.sumOf { it.remainingGrams }, inUseSummary.remainingGrams)
        val inUseWalked = allRollPages(group, inUseCriteria)
        assertEquals(expectedInUse, inUseWalked.map { it.id })
        assertTrue(inUseWalked.all { it.status == MaterialStatus.IN_USE.storageValue })
        // Limits are honoured for any requested page size.
        val tiny = repository.loadGroupRolls(group, null, null, null, 3)
        assertEquals(3, tiny.size)
        val afterTiny = repository.loadGroupRolls(group, null, null, RollCursor(tiny.last().createdAt, tiny.last().id), 3)
        assertEquals(3, afterTiny.size)
        assertTrue(afterTiny.none { next -> tiny.any { it.id == next.id } })
    }

    // ------------------------------------------------------------------
    // Whole-group deletion: full scope + existing optimistic protections
    // ------------------------------------------------------------------

    @Test
    fun groupDeletionScopeIsFullGroupAndProtectionsUseFreshCountsAndSpoolIds() = runBlocking {
        val key = InventoryGroupKey("删除品牌", "PLA", "Basic", "黑", 1000)
        val r1 = insertRoll(brand = key.brandName, type = key.typeName, subtype = key.subtypeName, color = key.colorName,
            status = MaterialStatus.IN_USE, remaining = 800)
        val r2 = insertRoll(brand = key.brandName, type = key.typeName, subtype = key.subtypeName, color = key.colorName,
            status = MaterialStatus.UNOPENED, remaining = 1000)
        val r3 = insertRoll(brand = key.brandName, type = key.typeName, subtype = key.subtypeName, color = key.colorName,
            status = MaterialStatus.IN_USE, remaining = 900)
        val r4 = insertRoll(brand = key.brandName, type = key.typeName, subtype = key.subtypeName, color = key.colorName,
            status = MaterialStatus.IN_USE, remaining = 700)

        suspend fun bindNew(rollId: String): Long {
            val number = spools.addSpool(typeId, detachable = true)
            val spoolId = rawLong("SELECT id FROM spool WHERE number = ?", number)
            spools.bind(rollId, spoolId)
            return spoolId
        }
        val spoolA = bindNew(r1.id)
        val spoolB = bindNew(r2.id)
        val spoolC = bindNew(r3.id)
        // Hidden roll becomes DISCARDED after binding; it keeps its spool binding.
        repository.updateStatus(r3.id, MaterialStatus.DISCARDED, "测试废弃")

        // Current UI filter IN_USE only shows 3 rolls: r1, r3(excluded as discarded), r4 => 2 shown.
        val criteria = InventoryCriteria(status = MaterialStatus.IN_USE)
        val filteredRow = page(criteria).groups.single { it.key == key }
        assertEquals(2, filteredRow.rollCount)
        assertEquals(800 + 700, filteredRow.remainingGrams)

        // The deletion snapshot is independent of the filter: all 4 rolls, all 3 bound spools.
        val snapshot = repository.loadGroupDeletionSnapshot(key, criteria.statusFilter, criteria.searchPattern)
        assertEquals(4, snapshot.totalRollCount)
        assertEquals(2, snapshot.matchingRollCount)
        assertEquals(listOf(spoolA, spoolB, spoolC).sorted(), snapshot.boundSpoolIds.sorted())
        assertEquals(2, InventoryQueryRules.hiddenRollCount(snapshot.totalRollCount, snapshot.matchingRollCount))

        // 1) The old bug (expected = filtered visible count) must be rejected and delete nothing.
        val oldBug = runCatching {
            repository.deleteGroup(
                key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams,
                expectedRollCount = filteredRow.rollCount,
                expectedSpoolIds = snapshot.boundSpoolIds.toSet(),
                deleteSpools = true
            )
        }.exceptionOrNull()
        assertTrue(oldBug is IllegalArgumentException)
        assertEquals(4, dao.groupIds(key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams).size)
        assertNotNull(database.spoolDao().findSpool(spoolA))

        // 2) A stale/incomplete spool id set must be rejected before anything is deleted.
        val wrongSpools = runCatching {
            repository.deleteGroup(
                key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams,
                expectedRollCount = 4,
                expectedSpoolIds = setOf(spoolA, spoolB),
                deleteSpools = true
            )
        }.exceptionOrNull()
        assertTrue(wrongSpools is IllegalArgumentException)
        assertTrue(wrongSpools!!.message!!.contains("料盘绑定"))
        assertEquals(4, dao.groupIds(key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams).size)
        assertEquals(3, listOf(spoolA, spoolB, spoolC).count { database.spoolDao().findSpool(it) != null })

        // 3) A wrong roll count (e.g. one roll added concurrently) is rejected.
        val extra = insertRoll(brand = key.brandName, type = key.typeName, subtype = key.subtypeName, color = key.colorName,
            status = MaterialStatus.IN_USE, remaining = 500)
        val staleCount = runCatching {
            repository.deleteGroup(
                key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams,
                expectedRollCount = 4,
                expectedSpoolIds = snapshot.boundSpoolIds.toSet(),
                deleteSpools = false
            )
        }.exceptionOrNull()
        assertTrue(staleCount is IllegalArgumentException)
        assertTrue(staleCount!!.message!!.contains("分组卷数"))
        assertNotNull(dao.find(extra.id))

        // 4) Fresh snapshot includes the new unbound roll; the confirmed full scope succeeds.
        val fresh = repository.loadGroupDeletionSnapshot(key, criteria.statusFilter, criteria.searchPattern)
        assertEquals(5, fresh.totalRollCount)
        assertEquals(3, fresh.matchingRollCount)
        val deleted = repository.deleteGroup(
            key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams,
            expectedRollCount = fresh.totalRollCount,
            expectedSpoolIds = fresh.boundSpoolIds.toSet(),
            deleteSpools = false
        )
        assertEquals(5, deleted)
        assertTrue(dao.groupIds(key.brandName, key.typeName, key.subtypeName, key.colorName, key.unitWeightGrams).isEmpty())
        // deleteSpools = false: all 3 spools kept, detached, detachable ones available again.
        for (id in listOf(spoolA, spoolB, spoolC)) {
            val spool = database.spoolDao().findSpool(id)
            assertNotNull(spool)
            assertEquals(null, spool!!.itemId)
            assertFalse(spool.exhausted)
        }
        // 5) Deleting the group with deleteSpools = true also removes the bound spools.
        val key2 = InventoryGroupKey("删除品牌二", "PLA", "Basic", "白", 1000)
        val roll = insertRoll(brand = key2.brandName, type = key2.typeName, subtype = key2.subtypeName, color = key2.colorName,
            status = MaterialStatus.IN_USE, remaining = 300)
        val spoolNumber = spools.addSpool(typeId, detachable = false)
        val spoolId = rawLong("SELECT id FROM spool WHERE number = ?", spoolNumber)
        spools.bind(roll.id, spoolId)
        val scope2 = repository.loadGroupDeletionSnapshot(key2, null, null)
        assertEquals(1, scope2.totalRollCount)
        assertEquals(listOf(spoolId), scope2.boundSpoolIds)
        assertEquals(
            1,
            repository.deleteGroup(
                key2.brandName, key2.typeName, key2.subtypeName, key2.colorName, key2.unitWeightGrams,
                expectedRollCount = scope2.totalRollCount,
                expectedSpoolIds = scope2.boundSpoolIds.toSet(),
                deleteSpools = true
            )
        )
        assertNull(database.spoolDao().findSpool(spoolId))
    }

    // ------------------------------------------------------------------
    // Revision triggers for the spool family
    // ------------------------------------------------------------------

    @Test
    fun spoolSpoolTypeAndSpoolSequenceWritesBumpRevisionWithoutSchemaChanges() = runBlocking {
        // Schema 16 (v16 adds the append-only stock_event ledger; stock_event
        // INSERTs bump data_revision too); these trigger checks only need the
        // production callbacks installed on open.
        assertEquals(16, database.openHelper.readableDatabase.version)
        val triggerNames = database.openHelper.readableDatabase.query(
            "SELECT name FROM sqlite_master WHERE type = 'trigger' AND name LIKE 'trg_revision_%' ORDER BY name"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        for (table in listOf("inventory_item", "consumption_log", "purchase_record", "spool", "spool_type", "spool_sequence", "stock_event")) {
            for (suffix in listOf("ai", "au", "ad")) {
                assertTrue("missing revision trigger for $table $suffix", "trg_revision_${table}_$suffix" in triggerNames)
            }
        }

        // --- spool: INSERT / UPDATE / DELETE (no inventory_item, log or purchase writes involved) ---
        val spoolDao = database.spoolDao()
        var newSpoolId = 0L
        assertRevisionBumped("spool INSERT") {
            spoolDao.insertSpool(SpoolEntity(number = "RAW-001", typeId = typeId, detachable = true))
            newSpoolId = rawLong("SELECT id FROM spool WHERE number = ?", "RAW-001")
        }
        assertRevisionBumped("spool UPDATE (bind/exhaust fields)") {
            val spool = spoolDao.findSpool(newSpoolId)!!
            spoolDao.updateSpool(spool.copy(exhausted = true))
        }
        assertRevisionBumped("spool DELETE") {
            spoolDao.deleteSpool(newSpoolId)
        }

        // --- spool_type: INSERT / UPDATE / DELETE ---
        var tempTypeId = 0L
        assertRevisionBumped("spool_type INSERT") {
            spools.saveType(null, "临时类型", "TMP", detachable = true)
            tempTypeId = spools.types.first().single { it.code == "TMP" }.id
        }
        assertRevisionBumped("spool_type UPDATE (rename/code)") {
            spools.saveType(tempTypeId, "临时类型改名", "TMQ", detachable = false)
        }
        assertRevisionBumped("spool_type DELETE") {
            spools.deleteType(tempTypeId)
        }

        // --- spool_sequence: INSERT and UPDATE (REPLACE) ---
        assertRevisionBumped("spool_sequence INSERT") {
            spoolDao.saveSequence(SpoolSequenceEntity("SEQ", 5L))
        }
        assertRevisionBumped("spool_sequence UPDATE") {
            spoolDao.saveSequence(SpoolSequenceEntity("SEQ", 6L))
        }

        // --- end-to-end binding / release through the repository writes ---
        val roll = insertRoll(status = MaterialStatus.UNOPENED, remaining = 1000)
        val number = spools.addSpool(typeId, detachable = true)
        val spoolId = rawLong("SELECT id FROM spool WHERE number = ?", number)
        assertRevisionBumped("bind spool to roll via SpoolRepository") {
            spools.bind(roll.id, spoolId)
        }
        assertEquals(roll.id, spoolDao.findSpool(spoolId)!!.itemId)
        assertRevisionBumped("release spool via SpoolRepository") {
            spools.release(spoolId, roll.id, MaterialStatus.DISCARDED, "读路径测试退绑")
        }
        assertNull(spoolDao.findSpool(spoolId)!!.itemId)
        // Renaming the bound spool's type also bumps (search by type name/code must refresh).
        val boundRoll = insertRoll(status = MaterialStatus.UNOPENED, remaining = 1000)
        val boundNumber = spools.addSpool(typeId, detachable = true)
        val boundSpoolId = rawLong("SELECT id FROM spool WHERE number = ?", boundNumber)
        spools.bind(boundRoll.id, boundSpoolId)
        assertRevisionBumped("rename spool type while spools exist") {
            spools.saveType(typeId, "读路径料盘改名", "IRQ", detachable = true)
        }
        val renamedCriteria = InventoryCriteria(rawQuery = "读路径料盘改名", status = null)
        // Only the still-bound roll matches via its spool's new type name; the
        // released spool is no longer joined to any roll.
        assertEquals(1, page(renamedCriteria).totals.rollCount)
        assertEquals(listOf(boundRoll.id), allRollPages(
            page(renamedCriteria).groups.single().key, renamedCriteria
        ).map { it.id })
    }

    // ------------------------------------------------------------------
    // Bounded spool tab + idle spool picker
    // ------------------------------------------------------------------

    @Test
    fun spoolTabPagesAreBoundedAndFilteredInSqlWithGlobalBuckets() = runBlocking {
        spools.saveType(null, "空盘测试", "EMP", detachable = true)
        val empTypeId = spools.types.first().single { it.code == "EMP" }.id
        val spoolDao = database.spoolDao()
        // 70 idle (5 of them type EMP), 30 bound to rolls, 30 exhausted. 130 total.
        val numbers = ArrayList<String>()
        for (i in 0 until 130) {
            val number = "SP-%03d".format(i)
            numbers += number
            spoolDao.insertSpool(
                SpoolEntity(
                    number = number,
                    typeId = if (i in 0 until 5) empTypeId else typeId,
                    detachable = true,
                    itemId = null,
                    exhausted = false
                )
            )
        }
        // Bind 30 rolls to spools 70..99.
        val boundTickets = ArrayList<String>()
        for (i in 70 until 100) {
            val roll = insertRoll(ticket = "SPL-T-%03d".format(i), status = MaterialStatus.IN_USE, remaining = 500)
            boundTickets += roll.ticketNo
            val spoolId = rawLong("SELECT id FROM spool WHERE number = ?", "SP-%03d".format(i))
            spoolDao.updateSpool(spoolDao.findSpool(spoolId)!!.copy(itemId = roll.id))
        }
        // Exhaust 30 spools 100..129.
        for (i in 100 until 130) {
            val spoolId = rawLong("SELECT id FROM spool WHERE number = ?", "SP-%03d".format(i))
            spoolDao.updateSpool(spoolDao.findSpool(spoolId)!!.copy(exhausted = true))
        }

        val all = SpoolCriteria()
        val first = repository.loadSpoolPage(all, null, InventoryQueryRules.SPOOL_PAGE_SIZE)
        assertEquals(InventoryQueryRules.SPOOL_PAGE_SIZE, first.spools.size)
        assertEquals(130, first.totalMatching)
        assertEquals(70, first.totals.available)
        assertEquals(30, first.totals.bound)
        assertEquals(30, first.totals.exhausted)
        assertEquals(listOf("空盘测试", "读路径料盘"), first.typeOptions)
        // Newest id first, like the old observeSpools query.
        val expectedFirstIds = (130 downTo 11).map { rawLong("SELECT id FROM spool WHERE number = ?", "SP-%03d".format(it - 1)) }
        assertEquals(expectedFirstIds, first.spools.map { it.spool.id })
        val second = repository.loadSpoolPage(all, first.spools.last().spool.id, InventoryQueryRules.SPOOL_PAGE_SIZE)
        assertEquals(10, second.spools.size)
        val ids = first.spools.map { it.spool.id } + second.spools.map { it.spool.id }
        assertEquals(130, ids.size)
        assertEquals(130, ids.toSet().size)
        assertTrue(first.spools.none { it.spool.id in second.spools.map { s -> s.spool.id } })
        // SpoolRecord projection is complete (type name/code + bound material info).
        val boundRecord = (first.spools + second.spools).first { it.spool.itemId != null }
        assertNotNull(boundRecord.materialTicketNo)
        assertEquals("读路径料盘", boundRecord.typeName)
        assertEquals("IRD", boundRecord.typeCode)

        // Status buckets.
        for ((status, expectedCount) in listOf(
            SpoolStatusFilter.AVAILABLE to 70,
            SpoolStatusFilter.BOUND to 30,
            SpoolStatusFilter.EXHAUSTED to 30
        )) {
            val criteria = all.copy(status = status)
            val snapshot = repository.loadSpoolPage(criteria, null, 200)
            assertEquals("rows for $status", expectedCount, snapshot.spools.size)
            assertEquals("total for $status", expectedCount, snapshot.totalMatching)
            snapshot.spools.forEach { record ->
                val matches = when (status) {
                    SpoolStatusFilter.AVAILABLE -> record.spool.itemId == null && !record.spool.exhausted
                    SpoolStatusFilter.BOUND -> record.spool.itemId != null && !record.spool.exhausted
                    SpoolStatusFilter.EXHAUSTED -> record.spool.exhausted
                }
                assertTrue("status mismatch for ${record.number}: $status", matches)
            }
            // Header buckets stay global regardless of the filter.
            assertEquals(70, snapshot.totals.available)
            assertEquals(30, snapshot.totals.bound)
            assertEquals(30, snapshot.totals.exhausted)
        }

        // Type filter.
        val byType = all.copy(typeName = "空盘测试")
        val empPage = repository.loadSpoolPage(byType, null, 200)
        assertEquals(5, empPage.totalMatching)
        assertTrue(empPage.spools.all { it.typeName == "空盘测试" && it.spool.itemId == null && !it.spool.exhausted })
        assertEquals(5, repository.loadSpoolPage(byType.copy(status = SpoolStatusFilter.AVAILABLE), null, 200).totalMatching)
        assertEquals(0, repository.loadSpoolPage(byType.copy(status = SpoolStatusFilter.BOUND), null, 200).totalMatching)

        // Server-side search: spool number, type name, type code, status label, bound material ticket.
        assertEquals(1, repository.loadSpoolPage(all.copy(query = "SP-125"), null, 200).totalMatching)
        assertEquals(5, repository.loadSpoolPage(all.copy(query = "空盘测试"), null, 200).totalMatching)
        assertEquals(125, repository.loadSpoolPage(all.copy(query = "IRD"), null, 200).totalMatching)
        assertEquals(30, repository.loadSpoolPage(all.copy(query = "已用尽"), null, 200).totalMatching)
        assertEquals(1, repository.loadSpoolPage(all.copy(query = "SPL-T-077"), null, 200).totalMatching)
        assertEquals(1, repository.loadSpoolPage(all.copy(query = "SPL-T-077"), first.spools.first().spool.id, 50).totalMatching)
        // A search that matches nothing (only on a later page) still reports the full matching count.
        val late = repository.loadSpoolPage(all.copy(query = "SP-005"), null, 1)
        assertEquals(1, late.totalMatching)
        assertEquals(1, late.spools.size)
        assertEquals("SP-005", late.spools.single().number)

        // Detail lookup by id is independent of the loaded page.
        val someRecord = first.spools.first()
        assertEquals(someRecord.number, repository.loadSpoolDetail(someRecord.spool.id)!!.number)
        assertNull(repository.loadSpoolDetail(999_999L))

        // --- idle-spool picker (AVAILABLE only) with its own keyset pagination + search ---
        val pickerFirst = repository.loadAvailableSpools(null, null, InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE)
        assertEquals(InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE, pickerFirst.spools.size)
        assertEquals(70, pickerFirst.totalCount)
        assertTrue(pickerFirst.spools.all { it.isAvailable })
        val pickerSecond = repository.loadAvailableSpools(null, pickerFirst.spools.last().spool.id, InventoryQueryRules.SPOOL_PICKER_PAGE_SIZE)
        assertEquals(20, pickerSecond.spools.size)
        assertEquals(70, (pickerFirst.spools + pickerSecond.spools).map { it.spool.id }.toSet().size)
        val byCode = repository.loadAvailableSpools(InventoryQueryRules.likePattern("EMP"), null, 10)
        assertEquals(5, byCode.totalCount)
        assertEquals(5, byCode.spools.size)
        assertTrue(byCode.spools.all { it.typeCode == "EMP" })
        val byNumber = repository.loadAvailableSpools(InventoryQueryRules.likePattern("SP-069"), null, 10)
        assertEquals(listOf("SP-069"), byNumber.spools.map { it.number })
        // Bound / exhausted spools never appear in the picker even when their number matches.
        assertEquals(0, repository.loadAvailableSpools(InventoryQueryRules.likePattern("SP-100"), null, 10).totalCount)
        assertEquals(0, repository.loadAvailableSpools(InventoryQueryRules.likePattern("SPL-T-"), null, 10).totalCount)
    }

    @Test
    fun spoolSearchTreatsPercentUnderscoreAndBangLiterally() = runBlocking {
        val spoolDao = database.spoolDao()
        for (number in listOf("A%B-1", "A_B-2", "AXB-3", "A!B-4", "A%B%_!-5")) {
            spoolDao.insertSpool(SpoolEntity(number = number, typeId = typeId, detachable = true))
        }
        suspend fun matching(query: String): List<String> =
            repository.loadSpoolPage(SpoolCriteria(query = query), null, 50).spools.map { it.number }.sorted()

        assertEquals(listOf("A%B%_!-5", "A%B-1"), matching("A%B"))
        assertEquals(listOf("A%B%_!-5", "A%B-1"), matching("%"))
        assertEquals(listOf("A_B-2"), matching("A_B"))
        assertEquals(listOf("A%B%_!-5", "A_B-2"), matching("_"))
        assertEquals(listOf("A!B-4", "A%B%_!-5"), matching("!"))
        assertEquals(listOf("A!B-4"), matching("A!B"))
        assertEquals(listOf("A%B%_!-5"), matching("B%_!"))
        // Empty / blank searches mean "no search text" and match every spool.
        assertEquals(5, matching("   ").size)

        val available = repository.loadAvailableSpools(InventoryQueryRules.likePattern("A%B"), null, 50)
        assertEquals(listOf("A%B%_!-5", "A%B-1"), available.spools.map { it.number }.sorted())
    }
}
