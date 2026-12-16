package com.materialmate.app.data.repository

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.backup.BackupManager
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.dao.InventoryGroupSummaryRow
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import com.materialmate.app.data.local.entity.RollColorEntity
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.InventoryGroupKey
import com.materialmate.app.domain.SpecKey
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.time.LocalDate

/**
 * Device-side checks for schema v15 stable dictionary identity.
 *
 * Brand / type / subtype are linked by dictionary primary key on inventory,
 * consumption ledger and purchase rows. The tests prove that:
 * - writes (addBatch, updateMaterial, CONSUME / ADJUST / REMOVE ledger rows)
 *   resolve ids inside the write transaction, with trim + NOCASE matching,
 *   empty subtype → null and unknown names → null (snapshot text is kept);
 * - renaming a dictionary row updates every snapshot linked by id (inventory /
 *   ledger / purchase) and id-authoritative reads follow immediately without
 *   duplicate groups;
 * - when snapshots are deliberately made stale, the core reads still return
 *   the current dictionary names by id: inventory group summaries, keyset
 *   pagination, search, group rolls, consume quick-pick options + filters,
 *   stats price specs, bucket history and colour detail;
 * - deleting a dictionary row (repository or direct SQL DELETE) clears only the
 *   foreign key ids, keeps snapshot names for history and leaves roll_color
 *   untouched;
 * - logical backup / restore copies every id column verbatim (including nulls)
 *   and the restored foreign keys still enforce ON DELETE SET NULL.
 */
@RunWith(AndroidJUnit4::class)
class StableDictionaryIdentityTest {

    private lateinit var context: android.content.Context
    private lateinit var database: AppDatabase
    private lateinit var spools: SpoolRepository
    private lateinit var inventory: InventoryRepository
    private lateinit var dictionary: DictionaryRepository
    private lateinit var stats: StatsRepository
    private lateinit var consume: ConsumeQueryRepository

    private val opened = mutableListOf<AppDatabase>()
    private lateinit var workDir: File
    private var spoolTypeId: Long = 0L
    private lateinit var today: LocalDate
    private lateinit var inboundDate: LocalDate

    @Before
    fun setUp() = runBlocking {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        workDir = File(context.cacheDir, "stable-dict-test-${System.nanoTime()}").apply { mkdirs() }
        database = AppDatabase.buildInMemory(context).also { opened += it }
        spools = SpoolRepository(database)
        inventory = InventoryRepository(database.inventoryDao(), database.consumptionLogDao(), database, spools)
        dictionary = DictionaryRepository(database.dictionaryDao(), database.inventoryDao(), database.spoolDao(), database)
        stats = StatsRepository(database.statsDao())
        consume = ConsumeQueryRepository(database)
        today = LocalDate.now()
        inboundDate = today.minusDays(1)
        spools.saveType(null, "身份测试料盘", "IDT", detachable = true)
        spoolTypeId = spools.types.first().single { it.code == "IDT" }.id
    }

    @After
    fun tearDown() {
        opened.forEach { runCatching { it.close() } }
        opened.clear()
        workDir.deleteRecursively()
    }

    // ------------------------------------------------------------------ helpers

    private data class RawLog(
        val id: Long,
        val kind: String,
        val brandName: String,
        val typeName: String,
        val subtypeName: String,
        val colorName: String,
        val triple: DictionaryIdentity
    )

    private fun InventoryItemEntity.identity() = DictionaryIdentity(brandId, typeId, subtypeId)
    private fun PurchaseRecordEntity.identity() = DictionaryIdentity(brandId, typeId, subtypeId)

    private suspend fun brandId(name: String): Long =
        database.dictionaryDao().getBrands().single { it.name == name }.id

    private suspend fun typeId(name: String): Long =
        database.dictionaryDao().getTypes().single { it.name == name }.id

    private suspend fun subtypeId(name: String): Long =
        database.dictionaryDao().getSubtypes().single { it.name == name }.id

    private suspend fun colorId(name: String): Long =
        database.dictionaryDao().getColors().single { it.name == name }.id

    private suspend fun addRolls(
        brand: String = "拓竹",
        brandCode: String = "",
        type: String = "PLA",
        subtype: String = "Basic",
        colorName: String = "红",
        colorHex: String = "#E53935",
        weight: Int = 1000,
        count: Int = 1,
        pricePerRollCents: Int = 2500,
        withSpools: Boolean = false,
        note: String = ""
    ): List<InventoryItemEntity> {
        val assignments: List<SpoolAssignment> = if (withSpools) {
            List(count) { SpoolAssignment.New(spoolTypeId, detachable = true) }
        } else {
            List(count) { SpoolAssignment.None }
        }
        val tickets = inventory.addBatch(
            brandName = brand,
            brandCode = brandCode,
            typeName = type,
            subtypeName = subtype,
            colorName = colorName,
            colorCode = "",
            colorHex = colorHex,
            colorHexes = colorHex,
            unitWeightGrams = weight,
            rollCount = count,
            totalPriceCents = pricePerRollCents.toLong() * count,
            inboundDate = inboundDate,
            note = note,
            spoolAssignments = assignments
        ).getOrThrow()
        return tickets.map { database.inventoryDao().findByTicket(it)!! }
    }

    private fun itemTriple(id: String): DictionaryIdentity =
        database.openHelper.readableDatabase.query(
            "SELECT brandId, typeId, subtypeId FROM inventory_item WHERE id = ?", arrayOf<Any?>(id)
        ).use { cursor ->
            assertTrue("inventory row $id not found", cursor.moveToFirst())
            DictionaryIdentity(
                if (cursor.isNull(0)) null else cursor.getLong(0),
                if (cursor.isNull(1)) null else cursor.getLong(1),
                if (cursor.isNull(2)) null else cursor.getLong(2)
            )
        }

    private fun latestLog(itemId: String): RawLog =
        database.openHelper.readableDatabase.query(
            "SELECT id, kind, brandName, typeName, subtypeName, colorName, brandId, typeId, subtypeId " +
                "FROM consumption_log WHERE itemId = ? ORDER BY id DESC LIMIT 1",
            arrayOf<Any?>(itemId)
        ).use { cursor ->
            assertTrue("no ledger row for $itemId", cursor.moveToFirst())
            RawLog(
                id = cursor.getLong(0),
                kind = cursor.getString(1),
                brandName = cursor.getString(2),
                typeName = cursor.getString(3),
                subtypeName = cursor.getString(4),
                colorName = cursor.getString(5),
                triple = DictionaryIdentity(
                    if (cursor.isNull(6)) null else cursor.getLong(6),
                    if (cursor.isNull(7)) null else cursor.getLong(7),
                    if (cursor.isNull(8)) null else cursor.getLong(8)
                )
            )
        }

    private fun rawLong(sql: String, vararg args: Any?): Long =
        database.openHelper.readableDatabase.query(sql, args).use { cursor ->
            assertTrue("query returned no rows: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun rawLong(db: AppDatabase, sql: String, vararg args: Any?): Long =
        db.openHelper.readableDatabase.query(sql, args).use { cursor ->
            assertTrue("query returned no rows: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun rawRows(db: AppDatabase, sql: String, vararg args: Any?): List<List<String?>> =
        db.openHelper.readableDatabase.query(sql, args).use { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add((0 until cursor.columnCount).map { index ->
                        if (cursor.isNull(index)) null else cursor.getString(index)
                    })
                }
            }
        }

    private fun logTriple(db: AppDatabase, logId: Long): DictionaryIdentity =
        db.openHelper.readableDatabase.query(
            "SELECT brandId, typeId, subtypeId FROM consumption_log WHERE id = ?", arrayOf<Any?>(logId)
        ).use { cursor ->
            assertTrue("ledger row $logId not found", cursor.moveToFirst())
            DictionaryIdentity(
                if (cursor.isNull(0)) null else cursor.getLong(0),
                if (cursor.isNull(1)) null else cursor.getLong(1),
                if (cursor.isNull(2)) null else cursor.getLong(2)
            )
        }

    private fun itemTriple(db: AppDatabase, id: String): DictionaryIdentity =
        db.openHelper.readableDatabase.query(
            "SELECT brandId, typeId, subtypeId FROM inventory_item WHERE id = ?", arrayOf<Any?>(id)
        ).use { cursor ->
            assertTrue("inventory row $id not found", cursor.moveToFirst())
            DictionaryIdentity(
                if (cursor.isNull(0)) null else cursor.getLong(0),
                if (cursor.isNull(1)) null else cursor.getLong(1),
                if (cursor.isNull(2)) null else cursor.getLong(2)
            )
        }

    private fun assertNoForeignKeyViolations(db: AppDatabase = database) {
        db.openHelper.readableDatabase.query("PRAGMA foreign_key_check").use { cursor ->
            val violations = buildList {
                while (cursor.moveToNext()) add(cursor.getString(0) ?: "?")
            }
            assertTrue("PRAGMA foreign_key_check reported $violations", violations.isEmpty())
        }
    }

    /** Snapshot corruption through raw SQL, inside a real Room transaction on the writable connection. */
    private fun directExec(sql: String, vararg args: Any?) {
        database.runInTransaction(Runnable {
            database.openHelper.writableDatabase.execSQL(sql, args)
        })
    }

    private suspend fun allGroupPages(limit: Int = 2): List<InventoryGroupSummaryRow> {
        val result = ArrayList<InventoryGroupSummaryRow>()
        var after: InventoryGroupKey? = null
        var guard = 0
        while (true) {
            check(guard++ < 100)
            val snapshot = inventory.loadInventoryPage(statusFilter = null, pattern = null, after = after, limit = limit)
            if (snapshot.groups.isEmpty()) break
            result += snapshot.groups
            after = snapshot.groups.last().key
            if (snapshot.groups.size < limit) break
        }
        return result
    }

    // ------------------------------------------------------------------ 1. writes

    @Test
    fun addBatchUpdateMaterialAndLogChangeResolveDictionaryIds() = runBlocking {
        val tuo = brandId("拓竹")
        val sanlu = brandId("三绿")
        val jayo = brandId("JAYO")
        val pla = typeId("PLA")
        val petg = typeId("PETG")
        val basic = subtypeId("Basic")
        val silk = subtypeId("Silk")
        val red = colorId("红")
        val blue = colorId("蓝")

        // 1) Multi-roll batch: every inventory row and its single purchase record carry the resolved ids.
        val firstBatch = addRolls(count = 2, withSpools = true)
        assertEquals(2, firstBatch.size)
        firstBatch.forEach { item ->
            assertEquals(DictionaryIdentity(tuo, pla, basic), item.identity())
            assertEquals("拓竹", item.brandName)
            assertEquals("PLA", item.typeName)
            assertEquals("Basic", item.subtypeName)
        }
        val firstPurchase = database.statsDao().allPurchases().single { it.id == firstBatch.first().id }
        assertEquals(DictionaryIdentity(tuo, pla, basic), firstPurchase.identity())
        assertEquals(2, firstPurchase.rolls)
        assertEquals("拓竹", firstPurchase.brandName)
        assertEquals("PLA", firstPurchase.typeName)
        assertEquals("Basic", firstPurchase.subtypeName)
        // roll_color keeps its normalised label ids (v14 behaviour untouched).
        assertEquals(listOf(red, red), firstBatch.flatMap { database.rollColorDao().forItem(it.id) }.map { it.colorLabelId })

        // 2) CONSUME ledger row written from the inventory item carries its ids.
        val consumed = firstBatch[0]
        val consumeLogId = inventory.updateRoll(
            consumed.id, remainingGrams = 700, note = "身份测试消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = consumed.version
        )!!
        val consumeLog = latestLog(consumed.id)
        assertEquals(consumeLogId, consumeLog.id)
        assertEquals("CONSUME", consumeLog.kind)
        assertEquals(DictionaryIdentity(tuo, pla, basic), consumeLog.triple)
        assertEquals("拓竹", consumeLog.brandName)
        assertEquals("PLA", consumeLog.typeName)
        assertEquals("Basic", consumeLog.subtypeName)
        assertEquals("红", consumeLog.colorName)

        // 3) updateMaterial re-resolves brand / type / subtype (and colour) and logs with the new identity.
        inventory.updateMaterial(
            consumed.id,
            MaterialInfo(
                brandName = "三绿", brandCode = "SUN", typeName = "PETG", subtypeName = "Silk",
                colorName = "蓝", colorCode = "BU", colorHex = "#2F6FED", colorHexes = "#2F6FED",
                unitWeightGrams = 600, unitPriceCents = 1800, inboundDate = inboundDate.toString(), note = "改规格"
            )
        )
        val afterEdit = database.inventoryDao().find(consumed.id)!!
        assertEquals(DictionaryIdentity(sanlu, petg, silk), afterEdit.identity())
        assertEquals("三绿", afterEdit.brandName)
        assertEquals("PETG", afterEdit.typeName)
        assertEquals("Silk", afterEdit.subtypeName)
        assertEquals("蓝", afterEdit.colorName)
        assertEquals("#2F6FED", afterEdit.colorHex)
        assertEquals(600, afterEdit.remainingGrams)
        assertEquals(
            listOf(RollColorEntity(consumed.id, 0, "蓝", "#2F6FED", blue)),
            database.rollColorDao().forItem(consumed.id)
        )
        val adjust = latestLog(consumed.id)
        assertEquals("ADJUST", adjust.kind)
        assertEquals(DictionaryIdentity(sanlu, petg, silk), adjust.triple)
        assertEquals("三绿", adjust.brandName)
        assertEquals("PETG", adjust.typeName)
        assertEquals("Silk", adjust.subtypeName)
        assertEquals("蓝", adjust.colorName)
        // The original purchase record keeps its own (original) identity; only the edited roll moved.
        val purchaseAfterEdit = database.statsDao().allPurchases().single { it.id == consumed.id }
        assertEquals(DictionaryIdentity(tuo, pla, basic), purchaseAfterEdit.identity())
        assertEquals("拓竹", purchaseAfterEdit.brandName)
        assertEquals("PLA", purchaseAfterEdit.typeName)
        assertEquals("Basic", purchaseAfterEdit.subtypeName)
        assertEquals(DictionaryIdentity(tuo, pla, basic), database.inventoryDao().find(firstBatch[1].id)!!.identity())
        // The earlier CONSUME row keeps the original ids; the edit's ADJUST row carries the new ones.
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId = ? AND typeId = ?", consumed.id, tuo, pla))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId = ? AND typeId = ? AND subtypeId = ?", consumed.id, sanlu, petg, silk))

        // 4) Unknown names resolve to null ids; the snapshot text is kept and a later ledger row still writes.
        inventory.updateMaterial(
            consumed.id,
            MaterialInfo(
                brandName = "未知品牌", brandCode = "UNK", typeName = "未知种类", subtypeName = "未知子项",
                colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
                unitWeightGrams = 600, unitPriceCents = 1800, inboundDate = inboundDate.toString(), note = "未知"
            )
        )
        val unknownEdited = database.inventoryDao().find(consumed.id)!!
        assertEquals(DictionaryIdentity(null, null, null), unknownEdited.identity())
        assertEquals("未知品牌", unknownEdited.brandName)
        assertEquals("未知种类", unknownEdited.typeName)
        assertEquals("未知子项", unknownEdited.subtypeName)
        assertEquals(listOf(red), database.rollColorDao().forItem(consumed.id).map { it.colorLabelId })
        val unknownConsumeId = inventory.updateRoll(
            consumed.id, remainingGrams = 500, note = "未知消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = unknownEdited.version
        )!!
        val unknownLog = latestLog(consumed.id)
        assertEquals(unknownConsumeId, unknownLog.id)
        assertEquals("CONSUME", unknownLog.kind)
        assertEquals(DictionaryIdentity(null, null, null), unknownLog.triple)
        assertEquals("未知品牌", unknownLog.brandName)
        assertEquals("未知种类", unknownLog.typeName)
        assertEquals("未知子项", unknownLog.subtypeName)
        // Nothing was fabricated in the dictionaries.
        assertTrue(database.dictionaryDao().getBrands().none { it.name == "未知品牌" })
        assertTrue(database.dictionaryDao().getTypes().none { it.name == "未知种类" })
        assertTrue(database.dictionaryDao().getSubtypes().none { it.name == "未知子项" })
        assertNoForeignKeyViolations()

        // 5) Trim + ASCII case-insensitive lookup (same as the NOCASE unique indexes); stored spelling is kept.
        val cased = addRolls(
            brand = "  jayo ", brandCode = "JAO", type = " plA ", subtype = " basic ", count = 1
        ).single()
        assertEquals(DictionaryIdentity(jayo, pla, basic), cased.identity())
        assertEquals("  jayo ", cased.brandName)
        assertEquals(" plA ", cased.typeName)
        assertEquals(" basic ", cased.subtypeName)
        assertEquals(DictionaryIdentity(jayo, pla, basic), database.statsDao().allPurchases().single { it.id == cased.id }.identity())
        // Reads use the dictionary's own spelling through the ids.
        val casedPage = inventory.loadInventoryPage(statusFilter = null, pattern = "%JAYO%", after = null, limit = 50)
        assertEquals(1, casedPage.totals.rollCount)
        assertEquals(1, casedPage.groups.size)
        val casedGroup = casedPage.groups.single()
        assertEquals(listOf("JAYO", "PLA", "Basic"), listOf(casedGroup.brandName, casedGroup.typeName, casedGroup.subtypeName))

        // 6) Blank subtype → null id; unknown brand/type/subtype → null ids, batch still succeeds.
        val blankSubtype = addRolls(subtype = "").single()
        assertEquals(DictionaryIdentity(tuo, pla, null), blankSubtype.identity())
        assertEquals("", blankSubtype.subtypeName)
        val unknownBatch = addRolls(brand = "未知品牌", brandCode = "UNK", type = "未知种类", subtype = "未知子项").single()
        assertEquals(DictionaryIdentity(null, null, null), unknownBatch.identity())
        assertEquals("未知品牌", unknownBatch.brandName)
        assertEquals("未知种类", unknownBatch.typeName)
        assertEquals("未知子项", unknownBatch.subtypeName)
        val unknownPurchase = database.statsDao().allPurchases().single { it.id == unknownBatch.id }
        assertEquals(DictionaryIdentity(null, null, null), unknownPurchase.identity())
        assertEquals("未知品牌", unknownPurchase.brandName)
        assertEquals("未知种类", unknownPurchase.typeName)
        assertEquals("未知子项", unknownPurchase.subtypeName)
        // Partially known names resolve per dimension.
        val mixed = addRolls(type = "自定义改性料", subtype = "自定义子项").single()
        assertEquals(DictionaryIdentity(tuo, null, null), mixed.identity())
        assertEquals(DictionaryIdentity(tuo, null, null), database.statsDao().allPurchases().single { it.id == mixed.id }.identity())
        // Unknown rows stay visible/groupable through their snapshot names.
        val unknownGroups = inventory.loadInventoryPage(statusFilter = null, pattern = "%未知品牌%", after = null, limit = 100)
        // The edited roll (weight 600) and the unknown batch roll (weight 1000) stay two groups.
        assertEquals(2, unknownGroups.groups.size)
        assertEquals(2, unknownGroups.totals.rollCount)
        assertTrue(unknownGroups.groups.all { it.rollCount == 1 })
        assertTrue(unknownGroups.groups.all { it.brandName == "未知品牌" && it.typeName == "未知种类" && it.subtypeName == "未知子项" })
        assertNoForeignKeyViolations()
    }

    // ------------------------------------------------------------------ 2. rename + id authority

    @Test
    fun renameFollowsIdsUpdatesSnapshotsAndIdReadsStayAuthoritativeWhenSnapshotsGoStale() = runBlocking {
        val tuo = brandId("拓竹")
        val sanlu = brandId("三绿")
        val pla = typeId("PLA")
        val petg = typeId("PETG")
        val basic = subtypeId("Basic")
        val silk = subtypeId("Silk")
        val matte = subtypeId("Matte")
        val red = colorId("红")
        val blue = colorId("蓝")

        // Four rolls across three brand/spec combinations; two are consumed today.
        val a = addRolls(colorName = "红", colorHex = "#E53935", weight = 1000, pricePerRollCents = 2500, withSpools = true).single()
        val b = addRolls(subtype = "Silk", colorName = "红", colorHex = "#E53935", weight = 500, pricePerRollCents = 1200, withSpools = true).single()
        val c = addRolls(type = "PETG", subtype = "Matte", colorName = "蓝", colorHex = "#2F6FED", weight = 800, pricePerRollCents = 2000, withSpools = true).single()
        val d = addRolls(brand = "三绿", brandCode = "SUN", type = "PLA", subtype = "Basic", colorName = "红", colorHex = "#E53935", weight = 1000, pricePerRollCents = 2300, withSpools = true).single()
        inventory.updateRoll(a.id, remainingGrams = 700, note = "消耗A", logKind = ConsumptionKind.CONSUME, expectedVersion = a.version)!!
        inventory.updateRoll(c.id, remainingGrams = 600, note = "消耗C", logKind = ConsumptionKind.CONSUME, expectedVersion = c.version)!!
        val rollColorsBefore = database.rollColorDao().all().sortedWith(compareBy({ it.itemId }, { it.position }))
        assertEquals(4, rollColorsBefore.size)

        // Rename all three dictionary dimensions. oldName arguments are only
        // kept for source compatibility; the implementation is id-driven.
        dictionary.renameBrand(tuo, oldName = "拓竹", rawName = "竹拓", rawCode = "BAM").getOrThrow()
        dictionary.renameType(pla, oldName = "PLA", rawName = "PLA+").getOrThrow()
        dictionary.renameSubtype(basic, oldName = "Basic", rawName = "标准").getOrThrow()

        // Snapshots in all three tables follow the dictionary id.
        val aNow = database.inventoryDao().find(a.id)!!
        val bNow = database.inventoryDao().find(b.id)!!
        val cNow = database.inventoryDao().find(c.id)!!
        val dNow = database.inventoryDao().find(d.id)!!
        assertEquals(listOf("竹拓", "PLA+", "标准"), listOf(aNow.brandName, aNow.typeName, aNow.subtypeName))
        assertEquals(listOf("竹拓", "PLA+", "Silk"), listOf(bNow.brandName, bNow.typeName, bNow.subtypeName))
        assertEquals(listOf("竹拓", "PETG", "Matte"), listOf(cNow.brandName, cNow.typeName, cNow.subtypeName))
        assertEquals(listOf("三绿", "PLA+", "标准"), listOf(dNow.brandName, dNow.typeName, dNow.subtypeName))
        assertEquals(DictionaryIdentity(tuo, pla, basic), aNow.identity())
        assertEquals(DictionaryIdentity(tuo, pla, silk), bNow.identity())
        assertEquals(DictionaryIdentity(tuo, petg, matte), cNow.identity())
        assertEquals(DictionaryIdentity(sanlu, pla, basic), dNow.identity())
        assertTrue("dictionary renames bump the inventory version", aNow.version > a.version)

        val logA = latestLog(a.id)
        assertEquals(listOf("竹拓", "PLA+", "标准"), listOf(logA.brandName, logA.typeName, logA.subtypeName))
        assertEquals(DictionaryIdentity(tuo, pla, basic), logA.triple)
        val logC = latestLog(c.id)
        assertEquals(listOf("竹拓", "PETG", "Matte"), listOf(logC.brandName, logC.typeName, logC.subtypeName))
        assertEquals(DictionaryIdentity(tuo, petg, matte), logC.triple)
        val purchases = database.statsDao().allPurchases().associateBy { it.id }
        assertEquals(listOf("竹拓", "PLA+", "标准"), purchases.getValue(a.id).let { listOf(it.brandName, it.typeName, it.subtypeName) })
        assertEquals(listOf("竹拓", "PLA+", "Silk"), purchases.getValue(b.id).let { listOf(it.brandName, it.typeName, it.subtypeName) })
        assertEquals(listOf("竹拓", "PETG", "Matte"), purchases.getValue(c.id).let { listOf(it.brandName, it.typeName, it.subtypeName) })
        assertEquals(listOf("三绿", "PLA+", "标准"), purchases.getValue(d.id).let { listOf(it.brandName, it.typeName, it.subtypeName) })
        assertEquals(DictionaryIdentity(tuo, pla, basic), purchases.getValue(a.id).identity())
        // roll_color rows and their label ids are untouched by brand/type/subtype renames.
        assertEquals(rollColorsBefore, database.rollColorDao().all().sortedWith(compareBy({ it.itemId }, { it.position })))
        assertEquals(listOf(red), database.rollColorDao().forItem(a.id).map { it.colorLabelId })
        assertEquals(listOf(blue), database.rollColorDao().forItem(c.id).map { it.colorLabelId })

        val expectedKeys = setOf(
            InventoryGroupKey("竹拓", "PLA+", "标准", "红", 1000),
            InventoryGroupKey("竹拓", "PLA+", "Silk", "红", 500),
            InventoryGroupKey("竹拓", "PETG", "Matte", "蓝", 800),
            InventoryGroupKey("三绿", "PLA+", "标准", "红", 1000)
        )
        val expectedPriceSpecs = setOf(
            SpecKey("竹拓", "PLA+", "标准", 1000),
            SpecKey("竹拓", "PLA+", "Silk", 500),
            SpecKey("竹拓", "PETG", "Matte", 800),
            SpecKey("三绿", "PLA+", "标准", 1000)
        )
        val expectedRedSpecs = setOf(
            "竹拓 · PLA+ 标准 · 1 kg",
            "竹拓 · PLA+ Silk · 0.5 kg",
            "三绿 · PLA+ 标准 · 1 kg"
        )
        val expectedBrandOptions = mapOf("竹拓" to 3, "三绿" to 1)
        val expectedTypeOptions = mapOf("PLA+" to 3, "PETG" to 1)

        suspend fun assertIdAuthoritativeReads(staleSnapshots: Boolean) {
            val label = if (staleSnapshots) "stale snapshots" else "after rename"
            // Inventory group summaries, totals and keyset pagination.
            val page = inventory.loadInventoryPage(statusFilter = null, pattern = null, after = null, limit = 50)
            assertEquals("$label: group keys", expectedKeys, page.groups.map { it.key }.toSet())
            assertEquals("$label: no duplicate groups", 4, page.groups.size)
            assertEquals("$label: groupCount", 4, page.totals.groupCount)
            assertEquals("$label: rollCount", 4, page.totals.rollCount)
            assertEquals("$label: stats typeCount", 4, page.stats.typeCount)
            val walked = allGroupPages(limit = 2)
            assertEquals("$label: keyset pages", 4, walked.size)
            assertEquals("$label: pages do not drop/duplicate groups", expectedKeys, walked.map { it.key }.toSet())
            // Search matches the current dictionary names, never the stale text.
            assertEquals("$label: search new brand", 3, inventory.loadInventoryPage(null, "%竹拓%", null, 50).totals.rollCount)
            assertEquals("$label: search old brand", 0, inventory.loadInventoryPage(null, "%拓竹%", null, 50).totals.rollCount)
            assertEquals("$label: search new type", 3, inventory.loadInventoryPage(null, "%PLA+%", null, 50).totals.rollCount)
            assertEquals("$label: search new subtype", 2, inventory.loadInventoryPage(null, "%标准%", null, 50).totals.rollCount)
            assertEquals("$label: old type search finds nothing", 0, inventory.loadInventoryPage(null, "%旧种类快照%", null, 50).totals.rollCount)
            assertEquals("$label: stale brand text is not searchable", 0, inventory.loadInventoryPage(null, "%旧品牌快照%", null, 50).totals.rollCount)
            // Rolls inside an expanded group: matched by id, returned with current names.
            val groupA = inventory.loadGroupRolls(
                InventoryGroupKey("竹拓", "PLA+", "标准", "红", 1000),
                statusFilter = null, pattern = null, after = null, limit = 10
            )
            assertEquals("$label: groupRolls", listOf(a.id), groupA.map { it.id })
            assertEquals("$label: roll brandName", "竹拓", groupA.single().brandName)
            assertEquals("$label: roll typeName", "PLA+", groupA.single().typeName)
            assertEquals("$label: roll subtypeName", "标准", groupA.single().subtypeName)
            assertEquals(DictionaryIdentity(tuo, pla, basic), groupA.single().identity())
            val scope = inventory.loadGroupDeletionSnapshot(
                InventoryGroupKey("竹拓", "PLA+", "标准", "红", 1000), statusFilter = null, pattern = null
            )
            assertEquals("$label: deletion scope", 1, scope.totalRollCount)
            assertEquals(1, scope.matchingRollCount)
            assertEquals(1, inventory.loadGroupDeletionSnapshot(
                InventoryGroupKey("三绿", "PLA+", "标准", "红", 1000), statusFilter = null, pattern = null
            ).totalRollCount)
            // Settings / usage counts by name and by id.
            assertEquals("$label: countByBrand", 3, dictionary.countByBrand("竹拓"))
            assertEquals("$label: countByBrand old", 0, dictionary.countByBrand("拓竹"))
            assertEquals("$label: countByType", 3, dictionary.countByType("PLA+"))
            assertEquals("$label: countByType old", 0, dictionary.countByType("PLA"))
            assertEquals("$label: countBySubtype", 2, dictionary.countBySubtype("标准"))
            assertEquals(3, dictionary.countByBrandId(tuo))
            assertEquals(3, dictionary.countByTypeId(pla))
            assertEquals(2, dictionary.countBySubtypeId(basic))
            // Consume quick-pick options and filters follow the dictionary ids.
            assertEquals("$label: brand options", expectedBrandOptions, consume.brandOptions(ConsumeFilter()).associate { it.label to it.count })
            assertEquals("$label: type options", expectedTypeOptions, consume.typeOptions(ConsumeFilter()).associate { it.label to it.count })
            assertEquals("$label: candidates by new brand", 3, consume.countCandidates(ConsumeFilter(brand = "竹拓")))
            assertEquals("$label: old brand filter", 0, consume.countCandidates(ConsumeFilter(brand = "拓竹")))
            assertEquals("$label: candidates by new type", 3, consume.countCandidates(ConsumeFilter(typeName = "PLA+")))
            assertEquals("$label: old type filter", 0, consume.countCandidates(ConsumeFilter(typeName = "PLA")))
            val candidates = consume.candidateRolls(ConsumeFilter(brand = "竹拓", typeName = "PLA+"), 10)
            assertEquals("$label: consume roll order/data", listOf(a.id, b.id), candidates.map { it.item.id })
            assertEquals(listOf("竹拓", "竹拓"), candidates.map { it.item.brandName })
            assertEquals(listOf("PLA+", "PLA+"), candidates.map { it.item.typeName })
            assertEquals(listOf(basic, silk), candidates.map { it.item.subtypeId })
            // Stats: price specs, bucket history and colour detail.
            val home = stats.loadHome(StatsRange.LAST_7_DAYS, today)
            assertEquals("$label: price spec keys", expectedPriceSpecs, home.trend.priceSpecs.map { it.key }.toSet())
            assertEquals("$label: price spec count", 4, home.trend.priceSpecs.size)
            assertTrue("$label: no old/stale price label", home.trend.priceSpecs.none { it.displayName.contains("旧") || it.displayName.contains("拓竹") })
            val bucketDetail = stats.loadBucketUsage(home.trend.buckets.last())
            assertEquals("$label: usage rows", 2, bucketDetail.rows.size)
            assertTrue("$label: history A", bucketDetail.rows.any { it.material.startsWith("竹拓 · PLA+ 标准 ") })
            assertTrue("$label: history C", bucketDetail.rows.any { it.material.startsWith("竹拓 · PETG Matte ") })
            val redDetail = stats.loadColorDetail("红")
            assertNotNull("$label: red detail", redDetail)
            assertEquals("$label: colour detail specs", expectedRedSpecs, redDetail!!.specs.map { it.displayName }.toSet())
        }

        // First with snapshots synced by rename.
        assertIdAuthoritativeReads(staleSnapshots = false)
        val detailsAfterRename = stats.loadBucketUsage(stats.loadHome(StatsRange.LAST_7_DAYS, today).trend.buckets.last())
        assertTrue(detailsAfterRename.rows.all { it.material.startsWith("竹拓 · ") })

        // Deliberately make every stored snapshot stale while the ids stay valid.
        directExec("UPDATE inventory_item SET brandName = '旧品牌快照', typeName = '旧种类快照', subtypeName = '旧子项快照'")
        directExec("UPDATE consumption_log SET brandName = '旧流水快照', typeName = '旧流水种类', subtypeName = '旧流水子项'")
        directExec("UPDATE purchase_record SET brandName = '旧采购快照', typeName = '旧采购种类', subtypeName = '旧采购子项'")
        assertEquals("旧品牌快照", database.inventoryDao().find(a.id)!!.brandName)
        assertEquals(2L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE brandName = '旧流水快照'"))
        assertEquals(4L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE brandName = '旧采购快照'"))

        // Even then every id-authoritative read returns the current dictionary names.
        assertIdAuthoritativeReads(staleSnapshots = true)
        // The snapshot-only dumps still hold the (deliberately stale) historical text;
        // the dictionary ids themselves are untouched.
        assertEquals(DictionaryIdentity(tuo, pla, basic), itemTriple(a.id))
        assertEquals(DictionaryIdentity(tuo, petg, matte), itemTriple(c.id))
        assertNoForeignKeyViolations()
    }

    // ------------------------------------------------------------------ 3. delete

    @Test
    fun deletingDictionaryClearsOnlyForeignKeyIdsAndKeepsNamesAndRollColor() = runBlocking {
        val tuo = brandId("拓竹")
        val sanlu = brandId("三绿")
        val pla = typeId("PLA")
        val petg = typeId("PETG")
        val basic = subtypeId("Basic")
        val matte = subtypeId("Matte")
        val red = colorId("红")
        val blue = colorId("蓝")

        val ab = addRolls(count = 2, withSpools = true)
        val c = addRolls(
            brand = "三绿", brandCode = "SUN", type = "PETG", subtype = "Matte",
            colorName = "蓝", colorHex = "#2F6FED", weight = 800, pricePerRollCents = 2000, withSpools = true
        ).single()
        inventory.updateRoll(ab[0].id, remainingGrams = 800, note = "消耗A", logKind = ConsumptionKind.CONSUME, expectedVersion = ab[0].version)!!
        inventory.updateRoll(c.id, remainingGrams = 600, note = "消耗C", logKind = ConsumptionKind.CONSUME, expectedVersion = c.version)!!
        val purchaseAbId = ab.first().id
        assertEquals(
            listOf(red, red, blue),
            (ab + c).flatMap { item -> database.rollColorDao().forItem(item.id).map { it.colorLabelId } }
        )
        assertEquals(3, database.rollColorDao().all().size)
        assertEquals(1L, rawLong("PRAGMA foreign_keys"))

        // --- Delete brand 拓竹 through the repository.
        dictionary.deleteBrand(tuo)
        assertTrue(database.dictionaryDao().getBrands().none { it.id == tuo })
        val a = database.inventoryDao().find(ab[0].id)!!
        val b = database.inventoryDao().find(ab[1].id)!!
        assertEquals(DictionaryIdentity(null, pla, basic), a.identity())
        assertEquals(listOf("拓竹", "PLA", "Basic"), listOf(a.brandName, a.typeName, a.subtypeName))
        assertEquals(DictionaryIdentity(null, pla, basic), b.identity())
        assertEquals("拓竹", b.brandName)
        val cNow = database.inventoryDao().find(c.id)!!
        assertEquals(DictionaryIdentity(sanlu, petg, matte), cNow.identity())
        assertEquals(listOf("三绿", "PETG", "Matte"), listOf(cNow.brandName, cNow.typeName, cNow.subtypeName))
        // Ledger + purchase history keep the name snapshot, only brandId is cleared by SET NULL.
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId IS NULL AND brandName = '拓竹' AND typeId = ? AND subtypeId = ?", ab[0].id, pla, basic))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE id = ? AND brandId IS NULL AND brandName = '拓竹' AND typeId = ? AND subtypeId = ?", purchaseAbId, pla, basic))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId = ? AND brandName = '三绿'", c.id, sanlu))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE id = ? AND brandId = ?", c.id, sanlu))

        // History and reads keep working from the snapshots once the dictionary row is gone.
        assertEquals(mapOf("拓竹" to 2, "三绿" to 1), consume.brandOptions(ConsumeFilter()).associate { it.label to it.count })
        assertEquals(2, consume.countCandidates(ConsumeFilter(brand = "拓竹")))
        val pageAfterBrandDelete = inventory.loadInventoryPage(statusFilter = null, pattern = null, after = null, limit = 50)
        assertEquals(
            setOf(
                InventoryGroupKey("拓竹", "PLA", "Basic", "红", 1000),
                InventoryGroupKey("三绿", "PETG", "Matte", "蓝", 800)
            ),
            pageAfterBrandDelete.groups.map { it.key }.toSet()
        )
        assertEquals(3, pageAfterBrandDelete.totals.rollCount)
        assertEquals(2, pageAfterBrandDelete.totals.groupCount)
        assertEquals(2, pageAfterBrandDelete.groups.single { it.brandName == "拓竹" }.rollCount)
        val homeAfterBrandDelete = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(
            setOf(SpecKey("拓竹", "PLA", "Basic", 1000), SpecKey("三绿", "PETG", "Matte", 800)),
            homeAfterBrandDelete.trend.priceSpecs.map { it.key }.toSet()
        )
        assertNoForeignKeyViolations()

        // --- Delete type PLA through the repository.
        dictionary.deleteType(pla)
        assertTrue(database.dictionaryDao().getTypes().none { it.id == pla })
        val aAfterType = database.inventoryDao().find(ab[0].id)!!
        assertEquals(DictionaryIdentity(null, null, basic), aAfterType.identity())
        assertEquals(listOf("拓竹", "PLA", "Basic"), listOf(aAfterType.brandName, aAfterType.typeName, aAfterType.subtypeName))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND typeId IS NULL AND typeName = 'PLA' AND brandId IS NULL AND brandName = '拓竹'", ab[0].id))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE id = ? AND typeId IS NULL AND typeName = 'PLA' AND brandId IS NULL AND brandName = '拓竹'", purchaseAbId))
        // PETG is a different type row: its references are untouched.
        assertEquals(DictionaryIdentity(sanlu, petg, matte), database.inventoryDao().find(c.id)!!.identity())
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND typeId = ? AND typeName = 'PETG'", c.id, petg))
        assertNoForeignKeyViolations()

        // --- Delete subtype Basic with a direct SQL DELETE inside a Room transaction:
        //     SQLite's ON DELETE SET NULL must do the clearing (Room enables foreign keys).
        database.runInTransaction(Runnable {
            database.openHelper.writableDatabase.execSQL("DELETE FROM material_subtype WHERE id = ?", arrayOf<Any?>(basic))
        })
        assertTrue(database.dictionaryDao().getSubtypes().none { it.id == basic })
        val aFinal = database.inventoryDao().find(ab[0].id)!!
        assertEquals(DictionaryIdentity(null, null, null), aFinal.identity())
        assertEquals(listOf("拓竹", "PLA", "Basic"), listOf(aFinal.brandName, aFinal.typeName, aFinal.subtypeName))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId IS NULL AND typeId IS NULL AND subtypeId IS NULL AND brandName = '拓竹' AND typeName = 'PLA' AND subtypeName = 'Basic'", ab[0].id))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE id = ? AND brandId IS NULL AND typeId IS NULL AND subtypeId IS NULL AND brandName = '拓竹' AND typeName = 'PLA' AND subtypeName = 'Basic'", purchaseAbId))
        // Matte / 三绿 / PETG references survive every deletion above.
        assertEquals(DictionaryIdentity(sanlu, petg, matte), database.inventoryDao().find(c.id)!!.identity())
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId = ? AND typeId = ? AND subtypeId = ? AND subtypeName = 'Matte'", c.id, sanlu, petg, matte))
        assertEquals(1L, rawLong("SELECT COUNT(*) FROM purchase_record WHERE id = ? AND brandId = ? AND typeId = ? AND subtypeId = ?", c.id, sanlu, petg, matte))
        assertNoForeignKeyViolations()

        // roll_color is completely unaffected by brand / type / subtype deletion.
        assertEquals(3, database.rollColorDao().all().size)
        database.rollColorDao().all().forEach { assertNotNull("color label link must remain", it.colorLabelId) }
        assertEquals(listOf(red), database.rollColorDao().forItem(ab[0].id).map { it.colorLabelId })
        assertEquals(listOf(blue), database.rollColorDao().forItem(c.id).map { it.colorLabelId })

        // With no dictionary rows left, reads fall back to the kept snapshot names everywhere.
        assertEquals(mapOf("拓竹" to 2, "三绿" to 1), consume.brandOptions(ConsumeFilter()).associate { it.label to it.count })
        assertEquals(mapOf("PLA" to 2, "PETG" to 1), consume.typeOptions(ConsumeFilter()).associate { it.label to it.count })
        assertEquals(2, consume.countCandidates(ConsumeFilter(brand = "拓竹", typeName = "PLA")))
        assertEquals(2, consume.candidateRolls(ConsumeFilter(brand = "拓竹"), 10).size)
        val finalPage = inventory.loadInventoryPage(statusFilter = null, pattern = null, after = null, limit = 50)
        assertEquals(
            setOf(
                InventoryGroupKey("拓竹", "PLA", "Basic", "红", 1000),
                InventoryGroupKey("三绿", "PETG", "Matte", "蓝", 800)
            ),
            finalPage.groups.map { it.key }.toSet()
        )
        assertEquals(2, finalPage.groups.single { it.brandName == "拓竹" }.rollCount)
        val finalHome = stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(
            setOf(SpecKey("拓竹", "PLA", "Basic", 1000), SpecKey("三绿", "PETG", "Matte", 800)),
            finalHome.trend.priceSpecs.map { it.key }.toSet()
        )
        assertEquals(2, finalHome.trend.priceSpecs.size)
        val usage = stats.loadBucketUsage(finalHome.trend.buckets.last())
        assertEquals(2, usage.rows.size)
        assertTrue(usage.rows.any { it.material.startsWith("拓竹 · PLA Basic ") })
        assertTrue(usage.rows.any { it.material.startsWith("三绿 · PETG Matte ") })
        val redDetail = stats.loadColorDetail("红")
        assertNotNull(redDetail)
        assertEquals(setOf("拓竹 · PLA Basic · 1 kg"), redDetail!!.specs.map { it.displayName }.toSet())
        // Inventory rows, ledger rows and purchase records all still exist.
        assertEquals(3L, rawLong("SELECT COUNT(*) FROM inventory_item"))
        assertEquals(2, database.consumptionLogDao().all().size)
        assertEquals(2, database.statsDao().allPurchases().size)
        assertEquals(0, dictionary.countByBrandId(tuo))
        assertEquals(0, dictionary.countByTypeId(pla))
        assertEquals(0, dictionary.countBySubtypeId(basic))
    }

    // ------------------------------------------------------------------ 4. backup / restore

    @Test
    fun backupRestorePreservesDictionaryIdsRollColorsAndForeignKeys() = runBlocking {
        val tuo = brandId("拓竹")
        val sanlu = brandId("三绿")
        val pla = typeId("PLA")
        val petg = typeId("PETG")
        val basic = subtypeId("Basic")
        val matte = subtypeId("Matte")
        val red = colorId("红")
        val blue = colorId("蓝")

        val a = addRolls(withSpools = true).single()
        val b = addRolls(
            brand = "三绿", brandCode = "SUN", type = "PETG", subtype = "Matte",
            colorName = "蓝", colorHex = "#2F6FED", weight = 500, pricePerRollCents = 1600, withSpools = true
        ).single()
        val custom = addRolls(
            brand = "自研品牌", brandCode = "CUS", type = "自定义料", subtype = "",
            colorName = "红", weight = 750, pricePerRollCents = 1500
        ).single()
        val logA = inventory.updateRoll(a.id, remainingGrams = 700, note = "备份前消耗A", logKind = ConsumptionKind.CONSUME, expectedVersion = a.version)!!
        inventory.updateRoll(b.id, remainingGrams = 450, note = "备份前消耗B", logKind = ConsumptionKind.CONSUME, expectedVersion = b.version)!!

        assertEquals(DictionaryIdentity(tuo, pla, basic), database.inventoryDao().find(a.id)!!.identity())
        assertEquals(DictionaryIdentity(sanlu, petg, matte), database.inventoryDao().find(b.id)!!.identity())
        assertEquals(DictionaryIdentity(null, null, null), database.inventoryDao().find(custom.id)!!.identity())
        assertEquals(listOf(red), database.rollColorDao().forItem(a.id).map { it.colorLabelId })
        assertEquals(listOf(red), database.rollColorDao().forItem(custom.id).map { it.colorLabelId })
        assertEquals(listOf(blue), database.rollColorDao().forItem(b.id).map { it.colorLabelId })

        val password = "correct-horse-battery-2026"
        val exportFile = File(workDir, "stable-ids.mmbak")
        val sourceBackup = BackupManager(context, database, context.contentResolver, File(workDir, "src").apply { mkdirs() })
        val exported = sourceBackup.exportTo(exportFile, password.toCharArray()).getOrThrow()
        assertEquals(16, exported.schemaVersion)
        assertEquals(3, exported.count("inventory_item"))
        assertEquals(2, exported.count("consumption_log"))
        assertEquals(3, exported.count("purchase_record"))
        assertEquals(3, exported.count("roll_color"))

        val targetDb = AppDatabase.buildInMemory(context).also { opened += it }
        val targetBackup = BackupManager(context, targetDb, context.contentResolver, File(workDir, "dst").apply { mkdirs() })
        val imported = targetBackup.importFrom(exportFile, password.toCharArray()).getOrThrow()
        assertEquals(16, imported.schemaVersion)

        // 1) ID columns travel verbatim: known ids present, custom / unknown names stay null.
        val inventorySql = "SELECT id, brandId, typeId, subtypeId FROM inventory_item ORDER BY id"
        val logSql = "SELECT id, itemId, kind, brandId, typeId, subtypeId FROM consumption_log ORDER BY id"
        val purchaseSql = "SELECT id, brandId, typeId, subtypeId FROM purchase_record ORDER BY id"
        assertEquals(rawRows(database, inventorySql), rawRows(targetDb, inventorySql))
        assertEquals(rawRows(database, logSql), rawRows(targetDb, logSql))
        assertEquals(rawRows(database, purchaseSql), rawRows(targetDb, purchaseSql))
        assertEquals(3, rawRows(targetDb, inventorySql).size)
        assertEquals(2, rawRows(targetDb, logSql).size)
        assertEquals(3, rawRows(targetDb, purchaseSql).size)
        assertEquals("both consumed ledger rows restored with all three ids", 2, rawRows(targetDb, logSql).count { row -> row[3] != null && row[4] != null && row[5] != null })
        assertEquals("custom-name inventory row restored with null ids", 1, rawRows(targetDb, inventorySql).count { row -> row[1] == null && row[2] == null && row[3] == null })
        assertEquals(DictionaryIdentity(tuo, pla, basic), itemTriple(targetDb, a.id))
        assertEquals(DictionaryIdentity(sanlu, petg, matte), itemTriple(targetDb, b.id))
        assertEquals(DictionaryIdentity(null, null, null), itemTriple(targetDb, custom.id))
        assertEquals(DictionaryIdentity(tuo, pla, basic), logTriple(targetDb, logA))
        assertEquals(1, rawRows(targetDb, purchaseSql).count { it[0] == custom.id && it[1] == null && it[2] == null && it[3] == null })
        assertEquals(1, rawRows(targetDb, purchaseSql).count { it[0] == a.id && it[1] == tuo.toString() && it[2] == pla.toString() && it[3] == basic.toString() })
        assertTrue("known ids must not be null in the restored database", rawRows(targetDb, logSql).all { it[3] != null && it[4] != null && it[5] != null })

        // 2) roll_color and derived usage_daily survive; no FK violations.
        val order = compareBy<RollColorEntity>({ it.itemId }, { it.position })
        assertEquals(database.rollColorDao().all().sortedWith(order), targetDb.rollColorDao().all().sortedWith(order))
        val usageSql = "SELECT businessDate, grams, costCents FROM usage_daily ORDER BY businessDate"
        assertEquals(rawRows(database, usageSql), rawRows(targetDb, usageSql))
        assertTrue("usage_daily must be regenerated by the restore triggers", rawRows(targetDb, usageSql).isNotEmpty())
        assertNoForeignKeyViolations(targetDb)
        assertEquals(3, targetDb.rollColorDao().all().size)

        // 3) Restored ids drive reads immediately.
        val targetDictionary = DictionaryRepository(targetDb.dictionaryDao(), targetDb.inventoryDao(), targetDb.spoolDao(), targetDb)
        val targetConsume = ConsumeQueryRepository(targetDb)
        assertEquals(
            mapOf("拓竹" to 1, "三绿" to 1, "自研品牌" to 1),
            targetConsume.brandOptions(ConsumeFilter()).associate { it.label to it.count }
        )
        assertEquals(
            mapOf("PLA" to 1, "PETG" to 1, "自定义料" to 1),
            targetConsume.typeOptions(ConsumeFilter()).associate { it.label to it.count }
        )

        // 4) The restored foreign keys still enforce ON DELETE SET NULL: deleting 拓竹 in the
        //    restored database clears only its ids and keeps every snapshot name.
        targetDictionary.deleteBrand(tuo)
        val aInTarget = targetDb.inventoryDao().find(a.id)!!
        assertEquals(DictionaryIdentity(null, pla, basic), aInTarget.identity())
        assertEquals(listOf("拓竹", "PLA", "Basic"), listOf(aInTarget.brandName, aInTarget.typeName, aInTarget.subtypeName))
        val bInTarget = targetDb.inventoryDao().find(b.id)!!
        assertEquals(DictionaryIdentity(sanlu, petg, matte), bInTarget.identity())
        assertEquals(1L, rawLong(targetDb, "SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId IS NULL AND brandName = '拓竹' AND typeId = ? AND subtypeId = ?", a.id, pla, basic))
        assertEquals(1L, rawLong(targetDb, "SELECT COUNT(*) FROM purchase_record WHERE id = ? AND brandId IS NULL AND brandName = '拓竹' AND typeId = ? AND subtypeId = ?", a.id, pla, basic))
        assertEquals(1L, rawLong(targetDb, "SELECT COUNT(*) FROM consumption_log WHERE itemId = ? AND brandId = ? AND brandName = '三绿'", b.id, sanlu))
        assertEquals(DictionaryIdentity(null, null, null), itemTriple(targetDb, custom.id))
        assertNoForeignKeyViolations(targetDb)
        assertEquals(3, targetDb.rollColorDao().all().size)
        targetDb.rollColorDao().all().forEach { assertNotNull(it.colorLabelId) }
    }
}
