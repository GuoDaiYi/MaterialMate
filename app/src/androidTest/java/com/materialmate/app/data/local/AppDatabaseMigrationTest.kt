package com.materialmate.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.LegacySchemaFixture.InventorySeed
import com.materialmate.app.data.local.LegacySchemaFixture.LogSeed
import com.materialmate.app.data.local.LegacySchemaFixture.PurchaseSeed
import com.materialmate.app.data.repository.DictionaryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StockEventRepository
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.StockEventType
import androidx.sqlite.db.SupportSQLiteDatabase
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
import java.io.File
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

/**
 * Device-side, end-to-end migration tests for the real Room upgrade path.
 *
 * Each test builds a raw legacy database file with the DDL of that old app
 * version, sets `PRAGMA user_version`, closes it and then opens the SAME file
 * through [AppDatabase.build]. That exercises the registered migration path,
 * Room's migration transaction, v16 schema validation, identity hash update and
 * the onOpen callbacks — not a hand-invoked helper.
 *
 * Starts covered: v11 (historical chain entry 11→12→16), v12 (released v4.5),
 * v13, v14, v15 (unpublished v5 development schemas). A pure registration test
 * proves the full 1→12 chain is present and every start version reaches 16.
 */
@RunWith(AndroidJUnit4::class)
class AppDatabaseMigrationTest {

    private lateinit var context: Context
    private val opened = mutableListOf<AppDatabase>()
    private val databaseNames = mutableListOf<String>()

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
    }

    @After
    fun tearDown() {
        for (database in opened) runCatching { database.close() }
        opened.clear()
        for (name in databaseNames) {
            val file = context.getDatabasePath(name)
            for (suffix in listOf("", "-wal", "-shm", "-journal")) {
                runCatching { File(file.path + suffix).delete() }
            }
        }
        databaseNames.clear()
    }

    // =====================================================================
    // Registration / migration graph
    // =====================================================================

    @Test
    fun migrationGraph_registersFull1to12ChainAndEveryLegacyStartReaches16() {
        // The restored historical chain: 1→2→…→11→12 (one step per start).
        for (start in 1..11) {
            val step = ALL_MIGRATIONS.singleOrNull { it.startVersion == start }
            assertNotNull("missing historical migration starting at v$start", step)
            assertEquals("historical v$start migration must end at ${start + 1}", start + 1, step!!.endVersion)
        }
        // Every legacy schema that the current app may meet has a direct path
        // to v16: the v12 finalizer (also used after the old chain) and the
        // unpublished v13/v14/v15 development schemas.
        for (start in listOf(12, 13, 14, 15)) {
            val step = ALL_MIGRATIONS.singleOrNull { it.startVersion == start }
            assertNotNull("missing legacy upgrader from v$start", step)
            assertEquals(16, step!!.endVersion)
        }
        assertTrue(
            "the historical chain must be registered as individual 1→2..11→12 migrations",
            listOf(1, 4, 8, 11).all { start ->
                ALL_MIGRATIONS.single { it.startVersion == start }.endVersion == start + 1
            }
        )

        // Follow the registered graph from every old start version: it must be
        // acyclic, strictly increasing and always terminate at 16. This is the
        // same lookup Room performs to compose a migration path.
        for (start in 1..15) {
            var current = start
            val visited = HashSet<Int>()
            while (current != 16) {
                assertTrue("migration cycle at v$current from start v$start", visited.add(current))
                val step = ALL_MIGRATIONS.singleOrNull { it.startVersion == current }
                assertNotNull("no registered migration from v$current", step)
                assertTrue("non-increasing migration from v$current", step!!.endVersion > current)
                current = step.endVersion
            }
            assertEquals("start v$start must reach v16", 16, current)
        }
        assertEquals(15, ALL_MIGRATIONS.size)
    }

    // =====================================================================
    // v12 (released v4.5) full data
    // =====================================================================

    @Test
    fun v12_fullHistoryData_migratesToV16_preservingAllUserData() = runBlocking {
        val name = newDbName("v12-full")
        val t1 = epochAt(2026, 1, 5, 10, 3)
        val t2 = epochAt(2026, 1, 6, 9, 37)
        val day1 = BusinessDates.dayStringOf(t1)
        val day2 = BusinessDates.dayStringOf(t2)

        val legacy = LegacySchemaFixture.open(dbFile(name), 12)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            legacy.execSQL(
                "INSERT INTO `color_label` (`id`, `name`, `hex`, `code`, `sortOrder`) VALUES " +
                    "(16, '自定义渐变', '#123456', 'CUS1', 15)"
            )
            // (a) multi-colour Silk roll, partially consumed, with spool registered
            LegacySchemaFixture.insertInventory(
                legacy, 12,
                InventorySeed(
                    id = "roll-silk", ticketNo = "T-SILK-001", subtypeName = "Silk",
                    colorName = "粉/金", colorHex = "#F06292", colorHexes = "#F06292|#D4AF37",
                    remainingGrams = 640, unitPriceCents = 9000, note = "多色丝绸\n第二行备注",
                    status = "IN_USE", createdAt = t1 - 1000, spoolRegistered = 1
                )
            )
            // (b) custom brand + custom colour from user dictionaries, unknown
            //     subtype and zero remaining
            LegacySchemaFixture.insertInventory(
                legacy, 12,
                InventorySeed(
                    id = "roll-custom", ticketNo = "T-CUSTOM-002", brandName = "旧版自定义品牌",
                    subtypeName = "定制子项", colorName = "自定义渐变", colorHex = "#123456",
                    colorHexes = "#123456", unitWeightGrams = 500, remainingGrams = 0,
                    unitPriceCents = 1234, inboundDate = "2026-01-03", note = "自定义项",
                    status = "USED_UP", discardReason = "", createdAt = t1 + 5
                )
            )
            // (c) PETG roll with blank subtype and a bound spool
            LegacySchemaFixture.insertInventory(
                legacy, 12,
                InventorySeed(
                    id = "roll-bound", ticketNo = "T-BOUND-003", typeName = "PETG", subtypeName = "",
                    remainingGrams = 1000, unitPriceCents = 5000, inboundDate = "2026-01-04",
                    note = "已绑定料盘", status = "UNOPENED", createdAt = t1 + 10, spoolRegistered = 1
                )
            )
            // (d) completely unknown brand/type/subtype/colour names -> null ids
            LegacySchemaFixture.insertInventory(
                legacy, 12,
                InventorySeed(
                    id = "roll-unknown", ticketNo = "T-UNKNOWN-004", brandName = "未收录品牌",
                    typeName = "未知材料", subtypeName = "未知子项", colorName = "神秘色",
                    colorHex = "#ABCDEF", colorHexes = "#ABCDEF", remainingGrams = 777,
                    unitPriceCents = 100, inboundDate = "2026-01-05", status = "LOOSE",
                    createdAt = t1 + 15
                )
            )

            val logs = listOf(
                LogSeed(
                    id = 1, itemId = "roll-silk", occurredAt = t1, kind = "CONSUME", gramsDelta = -60,
                    remainingAfter = 940, unitPriceCents = 9000, subtypeName = "Silk",
                    colorName = "粉/金", detail = "首次消耗"
                ),
                LogSeed(
                    id = 2, itemId = "roll-silk", occurredAt = t2, kind = "ADJUST", gramsDelta = -100,
                    remainingAfter = 840, unitPriceCents = 9000, subtypeName = "Silk",
                    colorName = "粉/金", detail = "手动调整-100"
                ),
                LogSeed(
                    id = 3, itemId = "roll-silk", occurredAt = t2, kind = "ADJUST", gramsDelta = 30,
                    remainingAfter = 870, unitPriceCents = 9000, subtypeName = "Silk",
                    colorName = "粉/金", detail = "补充30"
                ),
                // history of a roll that was already deleted before migration
                LogSeed(
                    id = 4, itemId = "roll-deleted", occurredAt = t1, kind = "CONSUME", gramsDelta = -200,
                    remainingAfter = 800, unitPriceCents = 2500, brandName = "三绿", colorName = "蓝",
                    detail = "已删卷历史消耗"
                ),
                LogSeed(
                    id = 5, itemId = "roll-deleted", occurredAt = t2, kind = "REMOVE", gramsDelta = -800,
                    remainingAfter = 0, unitPriceCents = 2500, brandName = "三绿", colorName = "蓝",
                    detail = "已删卷删除"
                ),
                LogSeed(
                    id = 6, itemId = "roll-custom", occurredAt = t2, kind = "CONSUME", gramsDelta = -100,
                    remainingAfter = 0, unitWeightGrams = 500, unitPriceCents = 1234,
                    brandName = "旧版自定义品牌", subtypeName = "定制子项", colorName = "自定义渐变",
                    detail = "自定义项消耗"
                )
            )
            for (log in logs) LegacySchemaFixture.insertLog(legacy, 12, log)

            LegacySchemaFixture.insertPurchase(
                legacy, 12,
                PurchaseSeed(
                    id = "purchase-1", inboundDate = "2026-01-02", recordedAt = t1 - 1000,
                    subtypeName = "Silk", colorName = "粉/金", unitWeightGrams = 1000, rolls = 2,
                    amountCents = 18000, imported = 1
                )
            )
            LegacySchemaFixture.insertSpool(legacy, 1, "OLD-0001", 1, 1, "roll-bound", 0)
            LegacySchemaFixture.insertSpool(legacy, 2, "OLD-0002", 6, 0, null, 1)
            LegacySchemaFixture.insertSpoolSequence(legacy, "BAM", 1)
            LegacySchemaFixture.insertSpoolSequence(legacy, "OLD", 2)
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        val dict = database.dictionaryDao()
        val brands = dict.getBrands()
        val types = dict.getTypes()
        val subtypes = dict.getSubtypes()
        val colors = dict.getColors()
        val weights = dict.getWeights()
        val silkId = subtypes.single { it.name == "Silk" }.id
        val pinkId = colors.single { it.name == "粉" }.id
        val goldId = colors.single { it.name == "金" }.id
        val redId = colors.single { it.name == "红" }.id
        val customColorId = colors.single { it.name == "自定义渐变" }.id

        // Dictionaries: old custom rows/ids kept, current defaults completed.
        assertEquals(listOf("Basic", "Matte", "Marble", "Silk"), subtypes.map { it.name })
        assertEquals(listOf("PLA", "PETG"), types.map { it.name })
        assertEquals(listOf(1L, 2L, 3L), weights.map { it.id }.sorted())
        assertEquals(listOf(500, 1000, 2000), weights.map { it.grams }.sorted())
        assertEquals(listOf(0, 1, 2), weights.map { it.sortOrder }.sorted())
        assertEquals(6L, brands.single { it.name == "旧版自定义品牌" }.id)
        assertEquals("CUS", brands.single { it.id == 6L }.code)
        assertEquals("自定义渐变", colors.single { it.id == customColorId }.name)
        assertEquals(16L, customColorId)
        assertTrue(brands.any { it.name == "拓竹" && it.id == 1L })
        assertTrue(collectionsDistinct(brands.map { it.name }) && collectionsDistinct(brands.map { it.code }))
        assertTrue(collectionsDistinct(colors.map { it.name }) && collectionsDistinct(colors.map { it.code }))
        assertTrue(subtypes.any { it.name == "Silk" })

        // ---------------------------------------------------------- inventory
        assertEquals(4L, db.countRows("inventory_item"))
        val silk = database.inventoryDao().find("roll-silk")!!
        assertEquals("T-SILK-001", silk.ticketNo)
        assertEquals("拓竹", silk.brandName)
        assertEquals("PLA", silk.typeName)
        assertEquals("Silk", silk.subtypeName)
        assertEquals("粉/金", silk.colorName)
        assertEquals("#F06292", silk.colorHex)
        assertEquals("#F06292|#D4AF37", silk.colorHexes)
        assertEquals(1000, silk.unitWeightGrams)
        assertEquals(640, silk.remainingGrams)
        assertEquals(9000, silk.unitPriceCents)
        assertEquals("2026-01-02", silk.inboundDate)
        assertEquals("多色丝绸\n第二行备注", silk.note)
        assertEquals("IN_USE", silk.status)
        assertEquals("", silk.discardReason)
        assertEquals(t1 - 1000, silk.createdAt)
        assertTrue(silk.spoolRegistered)
        assertEquals(0L, silk.version)
        assertEquals(1L, silk.brandId)
        assertEquals(1L, silk.typeId)
        assertEquals(silkId, silk.subtypeId)

        val custom = database.inventoryDao().find("roll-custom")!!
        assertEquals("T-CUSTOM-002", custom.ticketNo)
        assertEquals("旧版自定义品牌", custom.brandName)
        assertEquals(6L, custom.brandId)
        assertEquals(1L, custom.typeId)
        assertNull("unknown subtype name must stay null, not fabricate a dictionary row", custom.subtypeId)
        assertEquals("定制子项", custom.subtypeName)
        assertEquals("自定义渐变", custom.colorName)
        assertEquals(customColorId, colors.single { it.name == "自定义渐变" }.id)
        assertEquals(500, custom.unitWeightGrams)
        assertEquals(0, custom.remainingGrams)
        assertEquals("USED_UP", custom.status)
        assertEquals("自定义项", custom.note)
        assertEquals(t1 + 5, custom.createdAt)

        val bound = database.inventoryDao().find("roll-bound")!!
        assertEquals("PETG", bound.typeName)
        assertEquals("", bound.subtypeName)
        assertNull("blank subtype resolves to null", bound.subtypeId)
        assertEquals(1L, bound.brandId)
        assertEquals(2L, bound.typeId)
        assertEquals(1000, bound.remainingGrams)
        assertEquals("UNOPENED", bound.status)
        assertTrue(bound.spoolRegistered)
        assertEquals("已绑定料盘", bound.note)

        val unknown = database.inventoryDao().find("roll-unknown")!!
        assertEquals("未收录品牌", unknown.brandName)
        assertEquals("未知材料", unknown.typeName)
        assertEquals("未知子项", unknown.subtypeName)
        assertEquals("神秘色", unknown.colorName)
        assertEquals(777, unknown.remainingGrams)
        assertEquals("LOOSE", unknown.status)
        assertNull(unknown.brandId)
        assertNull(unknown.typeId)
        assertNull(unknown.subtypeId)

        // ------------------------------------------------------ consumption_log
        val logRows = database.consumptionLogDao().all().sortedBy { it.id }
        assertEquals(listOf(1L, 2L, 3L, 4L, 5L, 6L), logRows.map { it.id })
        val log1 = logRows.single { it.id == 1L }
        assertEquals("roll-silk", log1.itemId)
        assertEquals(t1, log1.occurredAt)
        assertEquals("CONSUME", log1.kind)
        assertEquals(-60, log1.gramsDelta)
        assertEquals(940, log1.remainingAfter)
        assertEquals(1000, log1.unitWeightGrams)
        assertEquals(9000, log1.unitPriceCents)
        assertEquals("拓竹", log1.brandName)
        assertEquals("PLA", log1.typeName)
        assertEquals("Silk", log1.subtypeName)
        assertEquals("粉/金", log1.colorName)
        assertEquals("首次消耗", log1.detail)
        assertEquals(day1, log1.businessDate)
        assertEquals(1L, log1.brandId)
        assertEquals(1L, log1.typeId)
        assertEquals(silkId, log1.subtypeId)

        val log2 = logRows.single { it.id == 2L }
        assertEquals(t2, log2.occurredAt)
        assertEquals("ADJUST", log2.kind)
        assertEquals(-100, log2.gramsDelta)
        assertEquals(840, log2.remainingAfter)
        assertEquals(9000, log2.unitPriceCents)
        assertEquals("手动调整-100", log2.detail)
        assertEquals(day2, log2.businessDate)
        assertEquals(1L, log2.brandId)
        assertEquals(silkId, log2.subtypeId)

        val log3 = logRows.single { it.id == 3L }
        assertEquals(30, log3.gramsDelta)
        assertEquals("补充30", log3.detail)
        assertEquals(day2, log3.businessDate)
        assertEquals(silkId, log3.subtypeId)

        val log4 = logRows.single { it.id == 4L }
        assertEquals("roll-deleted", log4.itemId)
        assertEquals(-200, log4.gramsDelta)
        assertEquals(800, log4.remainingAfter)
        assertEquals("已删卷历史消耗", log4.detail)
        assertEquals(day1, log4.businessDate)
        assertEquals(2L, log4.brandId)
        assertEquals(1L, log4.typeId)
        assertEquals(1L, log4.subtypeId)

        val log5 = logRows.single { it.id == 5L }
        assertEquals("roll-deleted", log5.itemId)
        assertEquals("REMOVE", log5.kind)
        assertEquals(-800, log5.gramsDelta)
        assertEquals(0, log5.remainingAfter)
        assertEquals("已删卷删除", log5.detail)
        assertEquals(day2, log5.businessDate)

        val log6 = logRows.single { it.id == 6L }
        assertEquals("roll-custom", log6.itemId)
        assertEquals(-100, log6.gramsDelta)
        assertEquals(0, log6.remainingAfter)
        assertEquals(500, log6.unitWeightGrams)
        assertEquals(1234, log6.unitPriceCents)
        assertEquals("旧版自定义品牌", log6.brandName)
        assertEquals("定制子项", log6.subtypeName)
        assertEquals("自定义渐变", log6.colorName)
        assertEquals("自定义项消耗", log6.detail)
        assertEquals(day2, log6.businessDate)
        assertEquals(6L, log6.brandId)
        assertEquals(1L, log6.typeId)
        assertNull(log6.subtypeId)

        // ---------------------------------------------------------- usage_daily
        // Recomputed from ALL counted logs (incl. history of deleted rolls):
        // day1 = 60 g @ 9000/1000 (540) + 200 g @ 2500/1000 (500) = 260 g / 1040
        // day2 = 100 g @ 9000/1000 (900) + 100 g @ 1234/500 (ROUND 246.8 = 247) = 200 g / 1147
        val usage = db.usageByDate()
        assertEquals(setOf(day1, day2), usage.keys)
        assertEquals(UsageRow(260L, 1040L), usage[day1])
        assertEquals(UsageRow(200L, 1147L), usage[day2])

        // ---------------------------------------------------------- roll_color
        val rcDao = database.rollColorDao()
        assertEquals(5L, db.countRows("roll_color"))
        val silkColors = rcDao.forItem("roll-silk")
        assertEquals(listOf(0, 1), silkColors.map { it.position })
        assertEquals(listOf("粉", "金"), silkColors.map { it.name })
        assertEquals(listOf("#F06292", "#D4AF37"), silkColors.map { it.hex })
        assertEquals(listOf(pinkId, goldId), silkColors.map { it.colorLabelId })
        val customColors = rcDao.forItem("roll-custom")
        assertEquals(1, customColors.size)
        assertEquals(0, customColors.single().position)
        assertEquals("自定义渐变", customColors.single().name)
        assertEquals("#123456", customColors.single().hex)
        assertEquals(customColorId, customColors.single().colorLabelId)
        val boundColors = rcDao.forItem("roll-bound")
        assertEquals(1, boundColors.size)
        assertEquals("红", boundColors.single().name)
        assertEquals("#E53935", boundColors.single().hex)
        assertEquals(redId, boundColors.single().colorLabelId)
        val unknownColors = rcDao.forItem("roll-unknown")
        assertEquals(1, unknownColors.size)
        assertEquals("神秘色", unknownColors.single().name)
        assertEquals("#ABCDEF", unknownColors.single().hex)
        assertNull(unknownColors.single().colorLabelId)

        // ------------------------------------------------------ purchase_record
        val purchases = database.consumptionLogDao().observePurchases().first()
        assertEquals(1, purchases.size)
        val purchase = purchases.single()
        assertEquals("purchase-1", purchase.id)
        assertEquals("2026-01-02", purchase.inboundDate)
        assertEquals(t1 - 1000, purchase.recordedAt)
        assertEquals("拓竹", purchase.brandName)
        assertEquals("PLA", purchase.typeName)
        assertEquals("Silk", purchase.subtypeName)
        assertEquals("粉/金", purchase.colorName)
        assertEquals(1000, purchase.unitWeightGrams)
        assertEquals(2, purchase.rolls)
        assertEquals(18000L, purchase.amountCents)
        assertTrue(purchase.imported)
        assertEquals(1L, purchase.brandId)
        assertEquals(1L, purchase.typeId)
        assertEquals(silkId, purchase.subtypeId)

        // ---------------------------------------------------- spool / spool_type
        assertEquals(6L, db.countRows("spool_type"))
        val spools = database.spoolDao()
        val firstSpool = spools.findSpool(1L)!!
        assertEquals("OLD-0001", firstSpool.number)
        assertEquals(1L, firstSpool.typeId)
        assertTrue(firstSpool.detachable)
        assertEquals("roll-bound", firstSpool.itemId)
        assertFalse(firstSpool.exhausted)
        val secondSpool = spools.findSpool(2L)!!
        assertEquals("OLD-0002", secondSpool.number)
        assertEquals(6L, secondSpool.typeId)
        assertFalse(secondSpool.detachable)
        assertNull(secondSpool.itemId)
        assertTrue(secondSpool.exhausted)
        assertEquals(1L, db.queryLongOrNull("SELECT `lastNumber` FROM `spool_sequence` WHERE `code` = 'BAM'"))
        assertEquals(2L, db.queryLongOrNull("SELECT `lastNumber` FROM `spool_sequence` WHERE `code` = 'OLD'"))
        assertEquals("旧版料盘", spools.findType(6L)!!.name)

        // ---------------------------------------------------------- stock_event
        val eventDao = database.stockEventDao()
        val activeIds = listOf("roll-silk", "roll-custom", "roll-bound", "roll-unknown")
        assertEquals(4, eventDao.count())
        for (id in activeIds) assertOpeningMatchesInventory(database, id)
        assertTrue(
            "a roll deleted before v16 must not receive fabricated active events",
            eventDao.forItem("roll-deleted").isEmpty()
        )
        val verification = StockEventRepository(database).verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
        assertEquals(4, verification.activeItems)
        assertEquals(0, verification.deletedItems)
        assertEquals(4, verification.eventCount)

        // Revision counter initialised, not bumped by the rebuild itself.
        assertEquals(1L, db.queryLongOrNull("SELECT COUNT(*) FROM `data_revision` WHERE `id` = 1"))
        assertEquals(0L, db.requireRevision())
    }

    // =====================================================================
    // Repository read/write + triggers on a migrated v12 database
    // =====================================================================

    @Test
    fun v12_migratedDatabase_acceptsRepositoryWritesAndKeepsTriggersWorking() = runBlocking {
        val name = newDbName("v12-repo")
        val legacy = LegacySchemaFixture.open(dbFile(name), 12)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            LegacySchemaFixture.insertInventory(
                legacy, 12,
                InventorySeed(
                    id = "roll-live", ticketNo = "V12-LIVE-001", remainingGrams = 1000,
                    unitPriceCents = 2500, status = "UNOPENED", spoolRegistered = 1
                )
            )
            LegacySchemaFixture.insertSpool(legacy, 1, "LIVE-0001", 1, 1, "roll-live", 0)
            LegacySchemaFixture.insertSpoolSequence(legacy, "BAM", 1)
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        val validation = StockEventRepository(database).verify()
        assertTrue(validation.mismatches.toString(), validation.ok)

        val spools = SpoolRepository(database)
        val inventory = InventoryRepository(
            database.inventoryDao(), database.consumptionLogDao(), database, spools
        )
        val dictionary = DictionaryRepository(
            database.dictionaryDao(), database.inventoryDao(), database.spoolDao(), database
        )

        // ---- Repository writes: dictionary insert + spool sequence bump ----
        val addBrand = dictionary.addBrand("迁移后品牌", "MIG")
        assertTrue("addBrand failed: ${addBrand.exceptionOrNull()}", addBrand.isSuccess)
        val newBrand = database.dictionaryDao().getBrands().single { it.name == "迁移后品牌" }
        val revisionBeforeSpool = db.requireRevision()
        val newSpoolNumber = spools.addSpool(1L, detachable = true)
        assertTrue(
            "new spool must continue the migrated sequence, got $newSpoolNumber",
            newSpoolNumber.startsWith("BAM-")
        )
        assertTrue(
            "spool / spool_sequence writes must bump data_revision",
            db.requireRevision() > revisionBeforeSpool
        )

        // ---- Repository write #2: new roll via the current v16 write path ----
        val addBatch = inventory.addBatch(
            brandName = "迁移后品牌", brandCode = "MIG", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 1, totalPriceCents = 3000,
            inboundDate = LocalDate.now(), note = "迁移后新增"
        )
        assertTrue("addBatch failed: ${addBatch.exceptionOrNull()}", addBatch.isSuccess)
        val ticket = addBatch.getOrThrow().single()
        val newRoll = database.inventoryDao().findByTicket(ticket)
        assertEquals("迁移后品牌", newRoll.brandName)
        assertEquals(newBrand.id, newRoll.brandId)
        assertEquals(database.dictionaryDao().getTypes().single { it.name == "PLA" }.id, newRoll.typeId)
        assertEquals(database.dictionaryDao().getSubtypes().single { it.name == "Basic" }.id, newRoll.subtypeId)
        assertEquals(1, database.rollColorDao().forItem(newRoll.id).size)
        assertEquals("红", database.rollColorDao().forItem(newRoll.id).single().name)
        assertEquals(
            database.dictionaryDao().getColors().single { it.name == "红" }.id,
            database.rollColorDao().forItem(newRoll.id).single().colorLabelId
        )
        val newRollEvents = database.stockEventDao().forItem(newRoll.id)
        assertEquals(listOf("INBOUND"), newRollEvents.map { it.eventType })
        assertEquals(1000, newRollEvents.single().deltaGrams)
        assertTrue("new repository write must keep ledger reconciled", StockEventRepository(database).verify().ok)

        // ---- Repository write #3: consume on a migrated roll -> log, ledger row,
        //      usage_daily trigger and revision bump all happen in one transaction.
        val logId = inventory.updateRoll(
            "roll-live", 900, "迁移后消耗", logKind = ConsumptionKind.CONSUME
        )
        assertNotNull("migrated roll must accept a real consume", logId)
        val updated = database.inventoryDao().find("roll-live")!!
        assertEquals(900, updated.remainingGrams)
        val consumeLog = database.consumptionLogDao().findById(logId!!)!!
        assertEquals("CONSUME", consumeLog.kind)
        assertEquals(-100, consumeLog.gramsDelta)
        assertEquals(BusinessDates.dayStringOf(consumeLog.occurredAt), consumeLog.businessDate)
        assertEquals(1L, consumeLog.brandId)
        assertEquals(1L, consumeLog.typeId)
        assertEquals(1L, consumeLog.subtypeId)
        assertEquals(2500, consumeLog.unitPriceCents)
        val todayUsage = db.usageByDate()[consumeLog.businessDate]
        assertNotNull("usage_daily trigger must have rolled up the new consume", todayUsage)
        assertEquals(100L, todayUsage!!.grams)
        assertEquals(250L, todayUsage.costCents)
        val liveEvents = database.stockEventDao().forItem("roll-live")
        assertEquals(listOf("MIGRATED_OPENING", "CONSUME"), liveEvents.map { it.eventType })
        assertEquals(1000 + (-100), liveEvents.sumOf { it.deltaGrams })
        val liveLatest = liveEvents.last()
        assertEquals(900, liveLatest.remainingAfter)
        assertEquals(updated.status, liveLatest.statusAfter)
        assertEquals(logId, liveLatest.referenceLogId)
        assertTrue("ledger must still verify after a repository consume", StockEventRepository(database).verify().ok)

        // ---- SQLite append-only guards (installed by the migration) ----
        val firstEvent = database.stockEventDao().all().first()
        var updateRejected = false
        try {
            db.execSQL("UPDATE `stock_event` SET `detail` = 'tampered' WHERE `id` = ${firstEvent.id}")
        } catch (error: SQLiteException) {
            updateRejected = true
        }
        assertTrue("migration must install the stock_event UPDATE guard", updateRejected)
        var deleteRejected = false
        try {
            db.execSQL("DELETE FROM `stock_event` WHERE `id` = ${firstEvent.id}")
        } catch (error: SQLiteException) {
            deleteRejected = true
        }
        assertTrue("migration must install the stock_event DELETE guard", deleteRejected)
        assertEquals(
            "rejected writes must not alter the immutable ledger row",
            firstEvent.detail,
            database.stockEventDao().all().first { it.id == firstEvent.id }.detail
        )
    }

    // =====================================================================
    // v13 development schema: new columns/tables, no roll_color / ids / events
    // =====================================================================

    @Test
    fun v13_keepsVersionAndRevision_backfillsDates_rewritesStaleUsage_andReplacesOldTriggers() = runBlocking {
        val name = newDbName("v13")
        val t1 = epochAt(2026, 2, 3, 11, 15)
        val t2 = epochAt(2026, 2, 3, 15, 40)
        val t3 = epochAt(2026, 2, 10, 9, 5)
        val day13 = BusinessDates.dayStringOf(t1)

        val legacy = LegacySchemaFixture.open(dbFile(name), 13)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            LegacySchemaFixture.insertInventory(
                legacy, 13,
                InventorySeed(
                    id = "v13-roll", ticketNo = "V13-001", typeName = "PETG", subtypeName = "Silk",
                    remainingGrams = 880, unitPriceCents = 4000, status = "IN_USE",
                    version = 7L, createdAt = t1 - 1000
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 13,
                LogSeed(
                    id = 1, itemId = "v13-roll", occurredAt = t1, kind = "CONSUME", gramsDelta = -80,
                    remainingAfter = 920, unitWeightGrams = 1000, unitPriceCents = 3000,
                    subtypeName = "Silk", businessDate = ""
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 13,
                LogSeed(
                    id = 2, itemId = "v13-roll", occurredAt = t2, kind = "ADJUST", gramsDelta = -50,
                    remainingAfter = 870, unitWeightGrams = 500, unitPriceCents = 2000,
                    subtypeName = "Silk", businessDate = ""
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 13,
                LogSeed(
                    id = 3, itemId = "v13-roll", occurredAt = t3, kind = "CONSUME", gramsDelta = -25,
                    remainingAfter = 855, unitWeightGrams = 1000, unitPriceCents = 4000,
                    subtypeName = "Silk", businessDate = "2026-02-10"
                )
            )
            legacy.execSQL("INSERT INTO `data_revision` (`id`, `revision`) VALUES (1, 42)")
            // Deliberately stale rollup rows from the old trigger era; the
            // migration must recompute usage_daily from the logs instead.
            legacy.execSQL(
                "INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`) VALUES " +
                    "('$day13', 99999, 99999), ('2020-01-01', 1, 1)"
            )
            // Old trigger bodies with the SAME NAMES as current triggers: if the
            // migration kept them (IF NOT EXISTS without dropping), the +1000
            // revision / no-op usage behavior would leak through.
            legacy.execSQL(
                "CREATE TRIGGER `trg_revision_inventory_item_ai` AFTER INSERT ON `inventory_item` " +
                    "BEGIN UPDATE `data_revision` SET `revision` = `revision` + 1000 WHERE `id` = 1; END"
            )
            legacy.execSQL(
                "CREATE TRIGGER `trg_usage_daily_ai` AFTER INSERT ON `consumption_log` " +
                    "BEGIN UPDATE `usage_daily` SET `grams` = 1 WHERE 1 = 0; END"
            )
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        val roll = database.inventoryDao().find("v13-roll")!!
        assertEquals(7L, roll.version)
        assertEquals(880, roll.remainingGrams)
        assertEquals(4000, roll.unitPriceCents)
        assertEquals(1L, roll.brandId)
        assertEquals(2L, roll.typeId)
        val silkId = database.dictionaryDao().getSubtypes().single { it.name == "Silk" }.id
        assertEquals(silkId, roll.subtypeId)
        assertTrue("v13 lacked roll_color: rows must be generated", database.rollColorDao().forItem("v13-roll").size == 1)
        assertEquals("红", database.rollColorDao().forItem("v13-roll").single().name)

        val logs = database.consumptionLogDao().all().sortedBy { it.id }
        assertEquals(3, logs.size)
        assertEquals(day13, logs.single { it.id == 1L }.businessDate)
        assertEquals(day13, logs.single { it.id == 2L }.businessDate)
        assertEquals("2026-02-10", logs.single { it.id == 3L }.businessDate)
        for (log in logs) {
            assertEquals("拓竹", log.brandName)
            assertEquals(1L, log.brandId)
            assertEquals(1L, log.typeId)
            assertEquals(silkId, log.subtypeId)
            assertEquals("", log.detail)
        }

        // Rebuilt from logs, not copied from the stale old table:
        // day13 = 80 g * 3000/1000 (240) + 50 g * 2000/500 (200) = 130 g / 440
        // 2026-02-10 = 25 g * 4000/1000 = 25 g / 100
        val usage = db.usageByDate()
        assertEquals(setOf(day13, "2026-02-10"), usage.keys)
        assertEquals(UsageRow(130L, 440L), usage[day13])
        assertEquals(UsageRow(25L, 100L), usage["2026-02-10"])
        assertNull("stale old usage rows must not survive", usage["2020-01-01"])

        // Existing revision counter preserved; old triggers replaced, not stacked.
        assertEquals(42L, db.queryLongOrNull("SELECT `revision` FROM `data_revision` WHERE `id` = 1"))
        val revisionTriggerSql = db.queryStrings(
            "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'trigger' AND `name` = 'trg_revision_inventory_item_ai'"
        ).single()
        assertFalse("old +1000 revision trigger must be replaced", revisionTriggerSql.contains("1000"))
        val usageTriggerSql = db.queryStrings(
            "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'trigger' AND `name` = 'trg_usage_daily_ai'"
        ).single()
        assertFalse("old no-op usage trigger must be replaced", usageTriggerSql.contains("WHERE 1 = 0"))

        // Probe the freshly installed triggers: one raw counted log insert must
        // bump the revision exactly once and roll up the new day in usage_daily.
        db.execSQL(
            "INSERT INTO `consumption_log` (`itemId`, `occurredAt`, `kind`, `gramsDelta`, " +
                "`remainingAfter`, `unitWeightGrams`, `unitPriceCents`, `brandName`, `typeName`, " +
                "`subtypeName`, `colorName`, `detail`, `businessDate`) VALUES " +
                "('v13-roll', $t3, 'CONSUME', -10, 870, 1000, 4000, '拓竹', 'PLA', 'Basic', '红', 'trigger probe', '2026-02-11')"
        )
        assertEquals(43L, db.queryLongOrNull("SELECT `revision` FROM `data_revision` WHERE `id` = 1"))
        assertEquals(UsageRow(10L, 40L), db.usageByDate()["2026-02-11"])

        val events = database.stockEventDao().forItem("v13-roll")
        assertEquals(1, events.size)
        assertEquals(StockEventType.MIGRATED_OPENING.storageValue, events.single().eventType)
        assertEquals(880, events.single().deltaGrams)
        assertTrue(StockEventRepository(database).verify().ok)
    }

    // =====================================================================
    // v14: roll_color table exists; existing rows preserved, missing generated
    // =====================================================================

    @Test
    fun v14_preservesExistingRollColorRows_andGeneratesMissingComponents() = runBlocking {
        val name = newDbName("v14")
        val t1 = epochAt(2026, 3, 2, 10, 20)
        val legacy = LegacySchemaFixture.open(dbFile(name), 14)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            LegacySchemaFixture.insertInventory(
                legacy, 14,
                InventorySeed(
                    id = "v14-kept", ticketNo = "V14-KEPT", colorName = "蓝", colorHex = "#2F6FED",
                    colorHexes = "#2F6FED", remainingGrams = 600, unitPriceCents = 3300,
                    status = "IN_USE", version = 3L, createdAt = t1 - 1000
                )
            )
            LegacySchemaFixture.insertInventory(
                legacy, 14,
                InventorySeed(
                    id = "v14-generated", ticketNo = "V14-GEN", brandName = "三绿", subtypeName = "Matte",
                    colorName = "红/金", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
                    remainingGrams = 700, version = 2L, createdAt = t1
                )
            )
            // Deliberately NOT matching the snapshot columns: proves existing
            // v14 normalised rows are preserved rather than regenerated.
            LegacySchemaFixture.insertRollColor(legacy, "v14-kept", 0, "旧组件A", "#111111", null)
            LegacySchemaFixture.insertRollColor(legacy, "v14-kept", 1, "旧组件B", "#222222", 6L)
            // v14-generated has no component rows at all -> must be generated.
            LegacySchemaFixture.insertLog(
                legacy, 14,
                LogSeed(
                    id = 1, itemId = "v14-kept", occurredAt = t1, kind = "CONSUME", gramsDelta = -40,
                    remainingAfter = 560, unitWeightGrams = 1000, unitPriceCents = 3300,
                    colorName = "蓝", businessDate = "", detail = ""
                )
            )
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        val kept = database.inventoryDao().find("v14-kept")!!
        assertEquals(3L, kept.version)
        assertEquals("蓝", kept.colorName)
        assertEquals("#2F6FED", kept.colorHex)
        assertEquals(600, kept.remainingGrams)
        assertEquals(3300, kept.unitPriceCents)
        assertEquals(1L, kept.brandId)
        assertEquals(1L, kept.typeId)
        assertEquals(database.dictionaryDao().getSubtypes().single { it.name == "Basic" }.id, kept.subtypeId)

        val generated = database.inventoryDao().find("v14-generated")!!
        assertEquals(2L, generated.version)
        assertEquals(2L, generated.brandId)
        assertEquals(1L, generated.typeId)
        assertEquals(database.dictionaryDao().getSubtypes().single { it.name == "Matte" }.id, generated.subtypeId)

        val keptColors = database.rollColorDao().forItem("v14-kept")
        assertEquals(2, keptColors.size)
        assertEquals(listOf(0, 1), keptColors.map { it.position })
        assertEquals(listOf("旧组件A", "旧组件B"), keptColors.map { it.name })
        assertEquals(listOf("#111111", "#222222"), keptColors.map { it.hex })
        assertNull(keptColors[0].colorLabelId)
        assertEquals(6L, keptColors[1].colorLabelId)

        val colors = database.dictionaryDao().getColors()
        val redId = colors.single { it.name == "红" }.id
        val goldId = colors.single { it.name == "金" }.id
        val genColors = database.rollColorDao().forItem("v14-generated")
        assertEquals(listOf(0, 1), genColors.map { it.position })
        assertEquals(listOf("红", "金"), genColors.map { it.name })
        assertEquals(listOf("#E53935", "#D4AF37"), genColors.map { it.hex })
        assertEquals(listOf(redId, goldId), genColors.map { it.colorLabelId })
        assertEquals(4L, db.countRows("roll_color"))

        val log = database.consumptionLogDao().all().single()
        assertEquals("", log.detail)
        assertEquals(BusinessDates.dayStringOf(t1), log.businessDate)
        assertEquals(1L, log.brandId)
        assertEquals(1L, log.typeId)
        assertEquals(kept.subtypeId, log.subtypeId)
        assertEquals("蓝", log.colorName)
        assertEquals(UsageRow(40L, 132L), db.usageByDate()[BusinessDates.dayStringOf(t1)])

        assertEquals(2, database.stockEventDao().count())
        assertOpeningMatchesInventory(database, "v14-kept")
        assertOpeningMatchesInventory(database, "v14-generated")
        val verification = StockEventRepository(database).verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
    }

    // =====================================================================
    // v15: dictionary id columns present (valid / null / dangling)
    // =====================================================================

    @Test
    fun v15_keepsValidIds_fillsNullsAndDanglingByTrimmedCaseInsensitiveName() = runBlocking {
        val name = newDbName("v15")
        val t1 = epochAt(2026, 4, 1, 9, 10)
        val t2 = epochAt(2026, 4, 2, 9, 20)
        val day1 = BusinessDates.dayStringOf(t1)
        val day2 = BusinessDates.dayStringOf(t2)

        val legacy = LegacySchemaFixture.open(dbFile(name), 15)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            // valid ids are authoritative and preserved
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "v15-known", ticketNo = "V15-KNOWN", brandName = "拓竹", brandId = 1L,
                    typeName = "PETG", typeId = 2L, subtypeName = "Marble", subtypeId = 3L,
                    remainingGrams = 500, unitPriceCents = 5000, status = "IN_USE", version = 5L,
                    createdAt = t1 - 1000
                )
            )
            // all three ids null -> resolved from names, NOCASE/trim aware
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "v15-null", ticketNo = "V15-NULL", brandName = " 三绿 ", brandId = null,
                    typeName = "pla", typeId = null, subtypeName = "basic", subtypeId = null,
                    colorName = "蓝", colorHex = "#2F6FED", colorHexes = "#2F6FED",
                    remainingGrams = 800, unitPriceCents = 3000, version = 1L, createdAt = t1
                )
            )
            // dangling brandId + null subtype -> name fallback / unknown stays null
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "v15-dangling", ticketNo = "V15-DANGLING", brandName = "拓竹", brandId = 999L,
                    typeName = "PLA", typeId = 1L, subtypeName = "", subtypeId = null,
                    colorName = "金", colorHex = "#D4AF37", colorHexes = "#D4AF37",
                    remainingGrams = 900, unitPriceCents = 4000, version = 0L, createdAt = t1 + 5
                )
            )

            LegacySchemaFixture.insertLog(
                legacy, 15,
                LogSeed(
                    id = 1, itemId = "v15-known", occurredAt = t1, kind = "CONSUME", gramsDelta = -100,
                    remainingAfter = 400, unitWeightGrams = 1000, unitPriceCents = 5000,
                    brandName = "拓竹", typeName = "PETG", subtypeName = "Marble", colorName = "红",
                    detail = "旧流水", businessDate = "2026-04-01",
                    brandId = 1L, typeId = 2L, subtypeId = 3L
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 15,
                LogSeed(
                    id = 2, itemId = "v15-null", occurredAt = t2, kind = "CONSUME", gramsDelta = -20,
                    remainingAfter = 780, unitWeightGrams = 1000, unitPriceCents = 3000,
                    brandName = " 三绿 ", typeName = "pla", subtypeName = "basic", colorName = "蓝",
                    detail = "null ids", businessDate = "",
                    brandId = null, typeId = null, subtypeId = null
                )
            )
            LegacySchemaFixture.insertPurchase(
                legacy, 15,
                PurchaseSeed(
                    id = "v15-purchase", brandName = " 三绿 ", brandId = null, typeName = "PETG",
                    typeId = 2L, subtypeName = "basic", subtypeId = null, colorName = "蓝",
                    unitWeightGrams = 1000, rolls = 2, amountCents = 10000, imported = 1
                )
            )
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        // valid ids kept
        val known = database.inventoryDao().find("v15-known")!!
        assertEquals(1L, known.brandId)
        assertEquals(2L, known.typeId)
        assertEquals(3L, known.subtypeId)
        assertEquals("Marble", known.subtypeName)
        assertEquals(5L, known.version)
        assertEquals(500, known.remainingGrams)

        // null ids filled from trimmed, case-insensitive names; snapshots unchanged
        val nulls = database.inventoryDao().find("v15-null")!!
        assertEquals(" 三绿 ", nulls.brandName)
        assertEquals("pla", nulls.typeName)
        assertEquals("basic", nulls.subtypeName)
        assertEquals(2L, nulls.brandId)
        assertEquals(1L, nulls.typeId)
        assertEquals(1L, nulls.subtypeId)
        assertEquals(1L, nulls.version)

        // dangling brandId falls back to the matching name; null subtype stays null
        val dangling = database.inventoryDao().find("v15-dangling")!!
        assertEquals(1L, dangling.brandId)
        assertEquals(1L, dangling.typeId)
        assertNull(dangling.subtypeId)
        assertEquals("", dangling.subtypeName)
        assertEquals(0L, dangling.version)

        // roll_color table existed (empty) -> generated like the current write path
        val colors = database.dictionaryDao().getColors()
        val redId = colors.single { it.name == "红" }.id
        val blueId = colors.single { it.name == "蓝" }.id
        val goldId = colors.single { it.name == "金" }.id
        assertEquals(listOf(redId), database.rollColorDao().forItem("v15-known").map { it.colorLabelId })
        assertEquals(listOf(blueId), database.rollColorDao().forItem("v15-null").map { it.colorLabelId })
        assertEquals(listOf(goldId), database.rollColorDao().forItem("v15-dangling").map { it.colorLabelId })
        assertEquals(3L, db.countRows("roll_color"))

        val logs = database.consumptionLogDao().all().sortedBy { it.id }
        val log1 = logs.single { it.id == 1L }
        assertEquals("2026-04-01", log1.businessDate)
        assertEquals("旧流水", log1.detail)
        assertEquals(1L, log1.brandId)
        assertEquals(2L, log1.typeId)
        assertEquals(3L, log1.subtypeId)
        assertEquals("Marble", log1.subtypeName)
        assertEquals(-100, log1.gramsDelta)
        assertEquals(400, log1.remainingAfter)

        val log2 = logs.single { it.id == 2L }
        assertEquals(day2, log2.businessDate)
        assertEquals("null ids", log2.detail)
        assertEquals(" 三绿 ", log2.brandName)
        assertEquals(2L, log2.brandId)
        assertEquals(1L, log2.typeId)
        assertEquals(1L, log2.subtypeId)
        assertEquals(-20, log2.gramsDelta)
        assertEquals(780, log2.remainingAfter)

        val purchase = database.consumptionLogDao().observePurchases().first().single()
        assertEquals("v15-purchase", purchase.id)
        assertEquals(" 三绿 ", purchase.brandName)
        assertEquals(2L, purchase.brandId)
        assertEquals(2L, purchase.typeId)
        assertEquals(1L, purchase.subtypeId)
        assertEquals("basic", purchase.subtypeName)
        assertEquals(2, purchase.rolls)
        assertEquals(10000L, purchase.amountCents)

        val usage = db.usageByDate()
        assertEquals(setOf(day1, day2), usage.keys)
        assertEquals(UsageRow(100L, 500L), usage[day1])
        assertEquals(UsageRow(20L, 60L), usage[day2])

        assertEquals(3, database.stockEventDao().count())
        for (id in listOf("v15-known", "v15-null", "v15-dangling")) assertOpeningMatchesInventory(database, id)
        val verification = StockEventRepository(database).verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
    }

    // =====================================================================
    // v11: old historical chain entry (11→12 adds detail + purchase backfill)
    // =====================================================================

    @Test
    fun v11_entersHistoricalChain_thenMigratesToV16() = runBlocking {
        val name = newDbName("v11-chain")
        val t1 = epochAt(2026, 1, 20, 8, 0)
        val day1 = BusinessDates.dayStringOf(t1)
        val legacy = LegacySchemaFixture.open(dbFile(name), 11)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            LegacySchemaFixture.insertInventory(
                legacy, 11,
                InventorySeed(
                    id = "v11-roll", ticketNo = "V11-ROLL-001", brandName = "三绿", typeName = "PLA",
                    subtypeName = "Silk", colorName = "蓝", colorHex = "#2F6FED", colorHexes = "#2F6FED",
                    remainingGrams = 880, unitPriceCents = 3600, inboundDate = "2026-01-10",
                    note = "v11 note", status = "IN_USE", createdAt = t1 - 10_000, spoolRegistered = 1
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 11,
                LogSeed(
                    id = 7, itemId = "v11-roll", occurredAt = t1, kind = "CONSUME", gramsDelta = -120,
                    remainingAfter = 880, unitWeightGrams = 1000, unitPriceCents = 3600,
                    brandName = "三绿", typeName = "PLA", subtypeName = "Silk", colorName = "蓝"
                )
            )
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        val dict = database.dictionaryDao()
        val silkId = dict.getSubtypes().single { it.name == "Silk" }.id
        val roll = database.inventoryDao().find("v11-roll")!!
        assertEquals("V11-ROLL-001", roll.ticketNo)
        assertEquals("v11 note", roll.note)
        assertEquals(880, roll.remainingGrams)
        assertEquals(3600, roll.unitPriceCents)
        assertEquals(0L, roll.version)
        assertEquals(2L, roll.brandId)
        assertEquals(1L, roll.typeId)
        assertEquals(silkId, roll.subtypeId)
        assertTrue(roll.spoolRegistered)

        // 11→12 adds detail with its old default; 12→16 backfills businessDate/ids.
        val log = database.consumptionLogDao().all().single()
        assertEquals(7L, log.id)
        assertEquals("", log.detail)
        assertEquals(day1, log.businessDate)
        assertEquals(-120, log.gramsDelta)
        assertEquals(880, log.remainingAfter)
        assertEquals(2L, log.brandId)
        assertEquals(1L, log.typeId)
        assertEquals(silkId, log.subtypeId)

        // 11→12 creates purchase_record from inventory; 12→16 resolves ids.
        val purchase = database.consumptionLogDao().observePurchases().first().single()
        assertEquals("v11-roll", purchase.id)
        assertEquals("2026-01-10", purchase.inboundDate)
        assertEquals(t1 - 10_000, purchase.recordedAt)
        assertEquals("三绿", purchase.brandName)
        assertEquals("PLA", purchase.typeName)
        assertEquals("Silk", purchase.subtypeName)
        assertEquals("蓝", purchase.colorName)
        assertEquals(1000, purchase.unitWeightGrams)
        assertEquals(1, purchase.rolls)
        assertEquals(3600L, purchase.amountCents)
        assertTrue(purchase.imported)
        assertEquals(2L, purchase.brandId)
        assertEquals(1L, purchase.typeId)
        assertEquals(silkId, purchase.subtypeId)

        // 1000 g * 3600/1000 * 120 g = 432 cost for the 120 g consumption.
        assertEquals(UsageRow(120L, 432L), db.usageByDate()[day1])
        assertEquals(1, database.rollColorDao().forItem("v11-roll").size)
        assertEquals("蓝", database.rollColorDao().forItem("v11-roll").single().name)

        assertOpeningMatchesInventory(database, "v11-roll")
        val verification = StockEventRepository(database).verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
    }

    // =====================================================================
    // Deterministic conflict handling on v15 (no unique dictionary indexes yet)
    // =====================================================================

    @Test
    fun v15_duplicateNamesCodesTicketsAndWeights_areCanonicalisedWithoutCrashingOrLosingInventory() = runBlocking {
        val name = newDbName("v15-conflicts")
        val t1 = epochAt(2026, 5, 1, 10, 0)
        val day1 = BusinessDates.dayStringOf(t1)
        val legacy = LegacySchemaFixture.open(dbFile(name), 15)
        try {
            LegacySchemaFixture.seedBaseDictionaries(legacy)
            // duplicate brand name (id7 vs canonical id4 JAYO) + duplicate codes
            // of two distinct new brands (id8 keeps BRD, id9 must be disambiguated)
            legacy.execSQL(
                "INSERT INTO `brand` (`id`, `name`, `code`, `sortOrder`) VALUES " +
                    "(7, 'JAYO', 'J2', 6), (8, '品牌甲', 'BRD', 7), (9, '品牌乙', 'BRD', 8)"
            )
            // duplicate type name differing only by ASCII case -> merged into id1
            legacy.execSQL("INSERT INTO `material_type` (`id`, `name`, `sortOrder`) VALUES (3, 'pla', 2)")
            legacy.execSQL("INSERT INTO `material_subtype` (`id`, `name`, `sortOrder`) VALUES (4, 'basic', 3)")
            // duplicate colour name (id16 -> canonical id8 red) + duplicate codes
            // of distinct new colours (id17 keeps RD? no: RD belongs to id8, so both
            // id17 and id18 are suffixed deterministically by their own row id)
            legacy.execSQL(
                "INSERT INTO `color_label` (`id`, `name`, `hex`, `code`, `sortOrder`) VALUES " +
                    "(16, '红', '#AA0000', 'RD2', 15), (17, '品牌色X', '#ABC123', 'RD', 16), " +
                    "(18, '品牌色Y', '#ABC123', 'rd', 17)"
            )
            // duplicate weight presets (grams already present as id1 / id2)
            legacy.execSQL("INSERT INTO `weight_preset` (`id`, `grams`, `sortOrder`) VALUES (4, 1000, 9), (5, 500, 9)")

            // Reference the duplicate dictionary ids from existing columns; all
            // must be remapped to the canonical row. Tickets: dup-b is a second
            // DUP-T (must become DUP-T-DUP3 because DUP-T-DUP2 already exists as
            // an original ticket and dup-c must keep it untouched).
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "dup-a", ticketNo = "DUP-T", brandName = "JAYO", brandId = 7L,
                    typeName = "PLA", typeId = 3L, subtypeName = "Basic", subtypeId = 4L,
                    colorName = "红", remainingGrams = 900, unitPriceCents = 3000,
                    status = "IN_USE", version = 2L
                )
            )
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "dup-b", ticketNo = "DUP-T", brandName = "品牌乙", brandId = 9L,
                    typeName = "PLA", typeId = 1L, subtypeName = "Basic", subtypeId = 1L,
                    colorName = "品牌色Y", colorHex = "#ABC123", colorHexes = "#ABC123",
                    remainingGrams = 800, unitPriceCents = 2500, version = 4L
                )
            )
            LegacySchemaFixture.insertInventory(
                legacy, 15,
                InventorySeed(
                    id = "dup-c", ticketNo = "DUP-T-DUP2", brandName = "JAYO", brandId = null,
                    typeName = "pla", typeId = null, subtypeName = "Basic", subtypeId = null,
                    colorName = "品牌色X", colorHex = "#ABC123", colorHexes = "#ABC123",
                    remainingGrams = 700, unitPriceCents = 2000, version = 6L
                )
            )
            // Existing roll_color rows referencing a merged colour id (16 -> 8)
            // and a null label that can be repaired by name ("红" -> 8).
            LegacySchemaFixture.insertRollColor(legacy, "dup-a", 0, "红", "#E53935", 16L)
            LegacySchemaFixture.insertRollColor(legacy, "dup-c", 0, "红", "#E53935", null)
            // dup-b has no row -> generated from its snapshot with colour id18.

            LegacySchemaFixture.insertLog(
                legacy, 15,
                LogSeed(
                    id = 1, itemId = "dup-a", occurredAt = t1, kind = "CONSUME", gramsDelta = -50,
                    remainingAfter = 850, unitWeightGrams = 1000, unitPriceCents = 3000,
                    brandName = "JAYO", typeName = "PLA", subtypeName = "Basic", colorName = "红",
                    detail = "重复引用测试", businessDate = "2026-05-01",
                    brandId = 7L, typeId = 3L, subtypeId = 4L
                )
            )
            LegacySchemaFixture.insertLog(
                legacy, 15,
                LogSeed(
                    id = 2, itemId = "roll-deleted", occurredAt = t1, kind = "REMOVE", gramsDelta = -100,
                    remainingAfter = 0, unitWeightGrams = 1000, unitPriceCents = 2500,
                    brandName = "品牌乙", typeName = "pla", subtypeName = "Basic", colorName = "品牌色X",
                    detail = "已删卷冲突历史", businessDate = "",
                    brandId = 9L, typeId = null, subtypeId = null
                )
            )
            LegacySchemaFixture.insertPurchase(
                legacy, 15,
                PurchaseSeed(
                    id = "dup-purchase", brandName = "品牌乙", brandId = 9L, typeName = "pla",
                    typeId = null, subtypeName = "Basic", subtypeId = null, colorName = "品牌色X",
                    unitWeightGrams = 1000, rolls = 3, amountCents = 9000, imported = 1
                )
            )
        } finally {
            legacy.close()
        }

        val database = openRoom(name)
        val db = database.openHelper.writableDatabase
        assertV16Schema(database)

        // ------------------------------------------------------ dictionaries
        val dict = database.dictionaryDao()
        val brands = dict.getBrands()
        assertEquals(8, brands.size) // 6 seeded + 品牌甲 + 品牌乙; duplicate JAYO merged
        assertEquals(listOf(4L), brands.filter { it.name.equals("JAYO", ignoreCase = true) }.map { it.id })
        assertEquals("JAO", brands.single { it.id == 4L }.code)
        assertEquals("BRD", brands.single { it.id == 8L }.code)
        assertEquals("品牌甲", brands.single { it.id == 8L }.name)
        assertEquals("BRD#9", brands.single { it.id == 9L }.code)
        assertEquals("品牌乙", brands.single { it.id == 9L }.name)
        assertTrue("every brand code must be unique for the new unique index", collectionsDistinct(brands.map { it.code }))
        assertTrue(collectionsDistinct(brands.map { it.name }))

        val types = dict.getTypes()
        assertEquals(listOf(1L, 2L), types.map { it.id }.sorted())
        assertEquals(listOf("PLA", "PETG"), types.map { it.name })

        val subtypes = dict.getSubtypes()
        // The original rows keep their ids 1..3; the duplicate "basic" id4 is
        // merged into id1 and the newly repaired Silk gets a fresh auto id
        // (its exact value depends on SQLite AUTOINCREMENT allocation for the
        // ignored default attempts, so only "fresh, larger than 3" is asserted).
        assertEquals(4, subtypes.size)
        assertEquals(listOf(1L, 2L, 3L), subtypes.filter { it.name != "Silk" }.map { it.id }.sorted())
        assertEquals(listOf("Basic", "Matte", "Marble", "Silk"), subtypes.map { it.name })
        assertEquals(1L, subtypes.single { it.name == "Basic" }.id)
        assertEquals(1, subtypes.count { it.name.equals("basic", ignoreCase = true) })
        assertTrue(subtypes.single { it.name == "Silk" }.id > 3L)

        val colors = dict.getColors()
        assertEquals(17, colors.size) // 15 seeded + 品牌色X + 品牌色Y; duplicate 红/16 merged
        assertEquals("红", colors.single { it.id == 8L }.name)
        assertEquals("#E53935", colors.single { it.id == 8L }.hex)
        assertTrue(colors.none { it.id == 16L })
        assertEquals("RD#17", colors.single { it.id == 17L }.code)
        assertEquals("rd#18", colors.single { it.id == 18L }.code)
        assertTrue("every colour code must be unique for the new unique index", collectionsDistinct(colors.map { it.code }))
        assertTrue(collectionsDistinct(colors.map { it.name }))
        assertEquals("#ABC123", colors.single { it.id == 17L }.hex)

        val weights = dict.getWeights()
        assertEquals(listOf(1L, 2L, 3L), weights.map { it.id }.sorted())
        assertEquals(listOf(500, 1000, 2000), weights.map { it.grams }.sorted())

        // ---------------------------------------------------------- inventory
        assertEquals(3L, db.countRows("inventory_item"))
        val dupA = database.inventoryDao().find("dup-a")!!
        assertEquals("DUP-T", dupA.ticketNo)
        assertEquals(4L, dupA.brandId) // duplicate brand id7 -> canonical JAYO id4
        assertEquals(1L, dupA.typeId) // duplicate type id3 -> canonical PLA id1
        assertEquals(1L, dupA.subtypeId) // duplicate subtype id4 -> canonical Basic id1
        assertEquals(2L, dupA.version)
        assertEquals(900, dupA.remainingGrams)
        assertEquals(3000, dupA.unitPriceCents)

        val dupB = database.inventoryDao().find("dup-b")!!
        assertEquals("DUP-T-DUP3", dupB.ticketNo)
        assertEquals(9L, dupB.brandId) // distinct row kept with its id, only code changed
        assertEquals(1L, dupB.typeId)
        assertEquals(1L, dupB.subtypeId)
        assertEquals("品牌乙", dupB.brandName)
        assertEquals(4L, dupB.version)

        val dupC = database.inventoryDao().find("dup-c")!!
        assertEquals("DUP-T-DUP2", dupC.ticketNo) // original value preserved
        assertEquals(4L, dupC.brandId) // null + trimmed/NOCASE name 'JAYO' -> id4
        assertEquals(1L, dupC.typeId) // null + 'pla' -> id1
        assertEquals(1L, dupC.subtypeId) // null + 'Basic' -> id1
        assertEquals("JAYO", dupC.brandName) // snapshot text untouched by resolution
        assertEquals(6L, dupC.version)
        assertEquals(
            listOf("DUP-T", "DUP-T-DUP2", "DUP-T-DUP3"),
            db.queryStrings("SELECT `ticketNo` FROM `inventory_item` ORDER BY `ticketNo`")
        )

        // ---------------------------------------------------------- roll_color
        assertEquals(3L, db.countRows("roll_color"))
        val rcDao = database.rollColorDao()
        val colorsA = rcDao.forItem("dup-a").single()
        assertEquals("红", colorsA.name)
        assertEquals("#E53935", colorsA.hex)
        assertEquals(8L, colorsA.colorLabelId) // merged duplicate id16 -> canonical red id8
        val colorsB = rcDao.forItem("dup-b").single()
        assertEquals("品牌色Y", colorsB.name)
        assertEquals("#ABC123", colorsB.hex)
        assertEquals(18L, colorsB.colorLabelId) // newly generated row resolves distinct kept color
        val colorsC = rcDao.forItem("dup-c").single()
        assertEquals("红", colorsC.name)
        assertEquals("#E53935", colorsC.hex)
        assertEquals(8L, colorsC.colorLabelId) // existing null label repaired by component name

        // ------------------------------------------------------ log / purchase
        val logs = database.consumptionLogDao().all().sortedBy { it.id }
        assertEquals(2, logs.size)
        val log1 = logs.single { it.id == 1L }
        assertEquals("2026-05-01", log1.businessDate)
        assertEquals("重复引用测试", log1.detail)
        assertEquals(4L, log1.brandId) // old id7 remapped to canonical JAYO
        assertEquals(1L, log1.typeId)
        assertEquals(1L, log1.subtypeId)
        assertEquals(-50, log1.gramsDelta)
        assertEquals(850, log1.remainingAfter)
        val log2 = logs.single { it.id == 2L }
        assertEquals("roll-deleted", log2.itemId)
        assertEquals(day1, log2.businessDate)
        assertEquals("已删卷冲突历史", log2.detail)
        assertEquals(9L, log2.brandId) // kept distinct brand id9
        assertEquals(1L, log2.typeId) // null + 'pla'
        assertEquals(1L, log2.subtypeId) // null + 'Basic'
        assertEquals("REMOVE", log2.kind)
        assertEquals(-100, log2.gramsDelta)

        val purchase = database.consumptionLogDao().observePurchases().first().single()
        assertEquals("dup-purchase", purchase.id)
        assertEquals(9L, purchase.brandId)
        assertEquals(1L, purchase.typeId)
        assertEquals(1L, purchase.subtypeId)
        assertEquals("pla", purchase.typeName)
        assertEquals("Basic", purchase.subtypeName)
        assertEquals(3, purchase.rolls)
        assertEquals(9000L, purchase.amountCents)

        // Only the CONSUME counts; the REMOVE of the deleted roll does not.
        assertEquals(UsageRow(50L, 150L), db.usageByDate()[day1])

        // ---------------------------------------------------------- stock_event
        assertEquals(3, database.stockEventDao().count())
        for (id in listOf("dup-a", "dup-b", "dup-c")) assertOpeningMatchesInventory(database, id)
        assertTrue(database.stockEventDao().forItem("roll-deleted").isEmpty())
        val verification = StockEventRepository(database).verify()
        assertTrue(verification.mismatches.toString(), verification.ok)
    }

    // =====================================================================
    // Assertion helpers
    // =====================================================================

    private suspend fun assertOpeningMatchesInventory(database: AppDatabase, itemId: String) {
        val item = database.inventoryDao().find(itemId)
        assertNotNull("inventory row $itemId must exist", item)
        val events = database.stockEventDao().forItem(itemId)
        assertEquals("each migrated active roll gets exactly one opening event ($itemId)", 1, events.size)
        val event = events.single()
        assertEquals(StockEventType.MIGRATED_OPENING.storageValue, event.eventType)
        assertEquals(StockEventType.MIGRATED_OPENING, StockEventType.fromStorage(event.eventType))
        assertEquals(item!!.ticketNo, event.ticketNo)
        assertEquals(item.remainingGrams, event.deltaGrams)
        assertEquals(item.remainingGrams, event.remainingAfter)
        assertEquals(item.status, event.statusAfter)
        assertEquals(item.unitWeightGrams, event.unitWeightGrams)
        assertEquals(item.unitPriceCents, event.unitPriceCents)
        assertEquals(item.brandName, event.brandName)
        assertEquals(item.typeName, event.typeName)
        assertEquals(item.subtypeName, event.subtypeName)
        assertEquals(item.brandId, event.brandId)
        assertEquals(item.typeId, event.typeId)
        assertEquals(item.subtypeId, event.subtypeId)
        assertEquals(item.colorName, event.colorName)
        assertEquals(item.colorHex, event.colorHex)
        assertEquals(item.colorHexes, event.colorHexes)
        assertEquals(item.note, event.note)
        assertEquals("从旧版本迁移的期初余额", event.detail)
        assertNull(event.referenceLogId)
        assertTrue("opening occurredAt must use migration time millis", event.occurredAt > 1_600_000_000_000L)
        assertEquals("opening businessDate must be the local day of occurredAt", BusinessDates.dayStringOf(event.occurredAt), event.businessDate)
        assertTrue("opening id must be autoincremented", event.id > 0L)
    }

    /** Room's own open already validated the schema; these are explicit raw checks. */
    private fun assertV16Schema(database: AppDatabase) {
        val db = database.openHelper.writableDatabase
        assertEquals("PRAGMA user_version after migration", 16, db.version)

        // No staging/legacy table may survive the rebuild: only the 15 schema
        // tables (+ Room's / SQLite's own bookkeeping tables) may remain.
        val leftoverStaging = db.queryStrings(
            "SELECT `name` FROM `sqlite_master` WHERE `type` = 'table' AND `name` LIKE '_mm_v16_old_%'"
        )
        assertTrue("legacy staging tables were not dropped: $leftoverStaging", leftoverStaging.isEmpty())
        val applicationTables = db.queryStrings(
            "SELECT `name` FROM `sqlite_master` WHERE `type` = 'table' AND `name` NOT LIKE 'sqlite_%' " +
                "AND `name` NOT IN ('room_master_table', 'android_metadata')"
        ).toSet()
        assertEquals(
            "exactly the v16 application tables must exist after migration",
            setOf(
                "inventory_item", "roll_color", "brand", "material_type", "material_subtype", "color_label",
                "weight_preset", "spool_type", "spool", "spool_sequence", "consumption_log", "purchase_record",
                "data_revision", "usage_daily", "stock_event"
            ),
            applicationTables
        )

        // exact target index sets (names + implicit unique flag via sqlite_master)
        assertEquals(
            setOf(
                "index_inventory_item_createdAt", "index_inventory_item_group",
                "index_inventory_item_type_status", "index_inventory_item_ticketNo",
                "index_inventory_item_brandId", "index_inventory_item_typeId", "index_inventory_item_subtypeId"
            ),
            db.indexNames("inventory_item")
        )
        assertEquals(
            setOf("index_roll_color_itemId", "index_roll_color_colorLabelId"),
            db.indexNames("roll_color")
        )
        assertEquals(setOf("index_brand_name", "index_brand_code"), db.indexNames("brand"))
        assertEquals(setOf("index_material_type_name"), db.indexNames("material_type"))
        assertEquals(setOf("index_material_subtype_name"), db.indexNames("material_subtype"))
        assertEquals(setOf("index_color_label_name", "index_color_label_code"), db.indexNames("color_label"))
        assertEquals(setOf("index_weight_preset_grams"), db.indexNames("weight_preset"))
        assertEquals(setOf("index_spool_type_name", "index_spool_type_code"), db.indexNames("spool_type"))
        assertEquals(
            setOf("index_spool_typeId", "index_spool_number", "index_spool_itemId"),
            db.indexNames("spool")
        )
        assertEquals(
            setOf(
                "index_consumption_log_itemId", "index_consumption_log_occurredAt",
                "index_consumption_log_item_time", "index_consumption_log_time_id",
                "index_consumption_log_day_kind", "index_consumption_log_kind_time",
                "index_consumption_log_brandId", "index_consumption_log_typeId",
                "index_consumption_log_subtypeId"
            ),
            db.indexNames("consumption_log")
        )
        assertEquals(
            setOf(
                "index_purchase_record_date", "index_purchase_record_spec_date",
                "index_purchase_record_brandId", "index_purchase_record_typeId",
                "index_purchase_record_subtypeId"
            ),
            db.indexNames("purchase_record")
        )
        assertEquals(
            setOf(
                "index_stock_event_item_id", "index_stock_event_occurredAt",
                "index_stock_event_eventType", "index_stock_event_referenceLogId"
            ),
            db.indexNames("stock_event")
        )

        // Unique ticket index is real: duplicate ticket rows cannot coexist after migration.
        assertTrue(
            db.queryStrings(
                "SELECT `sql` FROM `sqlite_master` WHERE `type` = 'index' AND `name` = 'index_inventory_item_ticketNo'"
            ).single().contains("UNIQUE")
        )

        // Foreign keys: target definitions present (SQLite reports 3 per table) and
        // the complete database passes PRAGMA foreign_key_check.
        assertEquals(3, db.foreignKeyCount("inventory_item"))
        assertEquals(2, db.foreignKeyCount("roll_color"))
        assertEquals(3, db.foreignKeyCount("consumption_log"))
        assertEquals(3, db.foreignKeyCount("purchase_record"))
        assertEquals(2, db.foreignKeyCount("spool"))
        db.assertForeignKeysClean()

        // All current triggers installed exactly once (no old duplicates).
        val triggers = db.queryStrings("SELECT `name` FROM `sqlite_master` WHERE `type` = 'trigger'")
        assertEquals("trigger count after migration", 29, triggers.size)
        assertEquals("trigger names after migration", triggers.toSet().size, triggers.size)
        val expectedTriggers = buildSet {
            val tables = listOf(
                "inventory_item", "roll_color", "consumption_log", "purchase_record",
                "spool", "spool_type", "spool_sequence", "stock_event"
            )
            for (table in tables) for (suffix in listOf("ai", "au", "ad")) add("trg_revision_${table}_$suffix")
            addAll(listOf("trg_usage_daily_ai", "trg_usage_daily_ad", "trg_usage_daily_au"))
            addAll(StockEventSchema.GUARD_TRIGGERS)
        }
        assertEquals(expectedTriggers, triggers.toSet())
    }

    // ---------------------------------------------------------- tiny helpers

    private fun newDbName(prefix: String): String {
        val name = "migration-$prefix-${System.nanoTime()}.db"
        databaseNames += name
        return name
    }

    private fun dbFile(name: String): File {
        val file = context.getDatabasePath(name)
        file.parentFile?.mkdirs()
        return file
    }

    private fun openRoom(name: String): AppDatabase {
        val database = AppDatabase.build(context, name)
        opened += database
        // Force the real open → migration → validation → onOpen path now.
        database.openHelper.writableDatabase
        return database
    }

    private fun epochAt(year: Int, month: Int, day: Int, hour: Int, minute: Int): Long =
        LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
}

// =====================================================================
// Raw SQLite inspection helpers for assertions
// =====================================================================

private data class UsageRow(val grams: Long, val costCents: Long)

private fun collectionsDistinct(values: List<String>): Boolean = values.toSet().size == values.size

private fun SupportSQLiteDatabase.queryStrings(sql: String): List<String> {
    val out = ArrayList<String>()
    query(sql).use { cursor ->
        while (cursor.moveToNext()) out += cursor.getString(0) ?: ""
    }
    return out
}

private fun SupportSQLiteDatabase.queryLongOrNull(sql: String): Long? =
    query(sql).use { cursor ->
        if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }

private fun SupportSQLiteDatabase.requireRevision(): Long =
    queryLongOrNull("SELECT `revision` FROM `data_revision` WHERE `id` = 1")
        ?: throw AssertionError("data_revision seed row id=1 is missing")

private fun SupportSQLiteDatabase.countRows(table: String): Long =
    queryLongOrNull("SELECT COUNT(*) FROM `$table`")
        ?: throw AssertionError("COUNT(*) for $table returned nothing")

private fun SupportSQLiteDatabase.usageByDate(): Map<String, UsageRow> {
    val out = HashMap<String, UsageRow>()
    query("SELECT `businessDate`, `grams`, `costCents` FROM `usage_daily`").use { cursor ->
        while (cursor.moveToNext()) {
            out[cursor.getString(0)] = UsageRow(cursor.getLong(1), cursor.getLong(2))
        }
    }
    return out
}

private fun SupportSQLiteDatabase.indexNames(table: String): Set<String> {
    val out = HashSet<String>()
    query("PRAGMA index_list(`$table`)").use { cursor ->
        val nameIndex = cursor.getColumnIndex("name")
        while (cursor.moveToNext()) {
            val name = cursor.getString(nameIndex)
            if (name != null && !name.startsWith("sqlite_autoindex_")) out += name
        }
    }
    return out
}

private fun SupportSQLiteDatabase.foreignKeyCount(table: String): Int {
    var count = 0
    query("PRAGMA foreign_key_list(`$table`)").use { cursor ->
        while (cursor.moveToNext()) count++
    }
    return count
}

private fun SupportSQLiteDatabase.assertForeignKeysClean() {
    query("PRAGMA foreign_key_check").use { cursor ->
        if (cursor.moveToFirst()) {
            val table = cursor.getString(0)
            val rowId = cursor.getLong(1)
            val parent = cursor.getString(2)
            throw AssertionError("foreign key violation after migration: table=$table rowid=$rowId parent=$parent")
        }
    }
}
