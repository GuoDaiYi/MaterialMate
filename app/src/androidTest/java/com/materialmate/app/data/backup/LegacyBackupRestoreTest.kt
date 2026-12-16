package com.materialmate.app.data.backup

import android.content.Context
import android.database.sqlite.SQLiteException
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.data.repository.StockEventRepository
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.ConsumptionKind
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.time.LocalDate
import java.util.concurrent.Callable

/**
 * Device-side end-to-end checks of historical encrypted backup import on the
 * real schema-16 Room database (in-memory, production callbacks, triggers and
 * append-only stock_event guards).
 *
 * Fixtures are derived from a genuine current database snapshot taken after
 * repository writes (dictionary seeds, multi-colour and custom-colour rolls,
 * consumption logs, purchase records, bound spools and a deleted roll with
 * retained history), then structurally downgraded to the exact historical
 * payload profiles v13/v14/v15 and encrypted by [BackupArchive] with the
 * matching legacy header schema. Import therefore exercises the same code
 * path as a real user importing a v5.1/v5.2/v5.3/v6.0 backup:
 *
 * header gate → GCM/AAD authentication → payload parse → legacy profile
 * validation → upgrade to schema 16 → LogicalBackup.restore inside a Room
 * transaction (guards dropped/restored, usage_daily rebuilt by triggers).
 */
@RunWith(AndroidJUnit4::class)
class LegacyBackupRestoreTest {

    private lateinit var context: Context
    private lateinit var workDir: File
    private val opened = mutableListOf<AppDatabase>()
    private val password = "correct-horse-battery-2026"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        workDir = File(context.cacheDir, "mmbackup-legacy-${System.nanoTime()}").apply { mkdirs() }
    }

    @After
    fun tearDown() {
        opened.forEach { runCatching { it.close() } }
        opened.clear()
        workDir.deleteRecursively()
    }

    // ---------------------------------------------------------------- fixtures

    private inner class Instance {
        val db: AppDatabase = AppDatabase.buildInMemory(context).also { opened.add(it) }
        val spools = SpoolRepository(db)
        val inventory = InventoryRepository(db.inventoryDao(), db.consumptionLogDao(), db, spools)
        val stats = StatsRepository(db.statsDao())
        val backup = BackupManager(context, db, context.contentResolver, workDir)

        fun snapshot(): BackupSnapshot =
            db.runInTransaction(Callable { LogicalBackup.capture(db.openHelper.writableDatabase) })

        suspend fun usageRows(): List<Triple<String, Long, Long>> =
            db.statsDao().dailyUsage("0000-01-01", "9999-12-31")
                .map { Triple(it.businessDate, it.grams, it.costCents) }
    }

    private fun newInstance(): Instance = Instance()

    private class SourceIds(
        val redId: String,
        val multiId: String,
        val customId: String,
        val deletedId: String
    )

    private suspend fun Instance.addRoll(
        brandName: String,
        brandCode: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorCode: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        totalPriceCents: Long,
        note: String,
        spoolTypeId: Long
    ): String {
        val tickets = inventory.addBatch(
            brandName = brandName,
            brandCode = brandCode,
            typeName = typeName,
            subtypeName = subtypeName,
            colorName = colorName,
            colorCode = colorCode,
            colorHex = colorHex,
            colorHexes = colorHexes,
            unitWeightGrams = unitWeightGrams,
            rollCount = 1,
            totalPriceCents = totalPriceCents,
            inboundDate = LocalDate.now(),
            note = note,
            spoolAssignments = listOf(SpoolAssignment.New(spoolTypeId, true))
        ).getOrThrow()
        return db.inventoryDao().findByTicket(tickets.single())!!.id
    }

    /**
     * Real source database state used to derive the historical fixtures:
     * - red roll (拓竹/PLA/Basic/红) bound to a fresh spool, consumed 1000→800;
     * - multi-colour roll (拓竹/PLA/Silk/红/金) consumed 500→450;
     * - custom-colour roll (拓竹/PLA/Basic/梦蓝, not in color_label), untouched 800;
     * - doomed roll (三绿/PETG/Matte/蓝) deleted afterwards (its REMOVE log and
     *   purchase record remain as history while its inventory row is gone).
     */
    private suspend fun Instance.seedLegacySource(): SourceIds {
        spools.saveType(null, "历史料盘", "LEG", detachable = true)
        val typeId = spools.types.first().single { it.code == "LEG" }.id
        val redId = addRoll(
            "拓竹", "BAM", "PLA", "Basic", "红", "RD", "#E53935", "#E53935",
            1000, 2500, "旧红卷", typeId
        )
        val multiId = addRoll(
            "拓竹", "BAM", "PLA", "Silk", "红/金", "", "#E53935", "#E53935|#D4AF37",
            500, 1200, "旧多色卷", typeId
        )
        val customId = addRoll(
            "拓竹", "BAM", "PLA", "Basic", "梦蓝", "", "#123456", "#123456",
            800, 1600, "旧自定义色卷", typeId
        )
        val doomedId = addRoll(
            "三绿", "SUN", "PETG", "Matte", "蓝", "BU", "#2F6FED", "#2F6FED",
            600, 2000, "旧待删卷", typeId
        )

        val red = db.inventoryDao().find(redId)!!
        inventory.updateRoll(
            id = redId, remainingGrams = 800, note = "旧红卷消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = red.version
        )
        val multi = db.inventoryDao().find(multiId)!!
        inventory.updateRoll(
            id = multiId, remainingGrams = 450, note = "旧多色卷消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = multi.version
        )
        val doomedSpoolId = db.spoolDao().findByItem(doomedId)!!.id
        inventory.delete(doomedId, expectedSpoolIds = setOf(doomedSpoolId), deleteSpools = false)
        return SourceIds(redId, multiId, customId, doomedId)
    }

    /** Target database already holding unrelated data + its own ledger/rollups. */
    private suspend fun Instance.addInterferenceRoll(): String {
        spools.saveType(null, "旧料盘", "OLD", detachable = true)
        val oldTypeId = spools.types.first().single { it.code == "OLD" }.id
        val rollId = addRoll(
            "JAYO", "JAO", "PLA", "Basic", "黑", "BK", "#1E1E1E", "#1E1E1E",
            750, 1999, "应被覆盖的旧数据", oldTypeId
        )
        val item = db.inventoryDao().find(rollId)!!
        inventory.updateRoll(
            id = rollId, remainingGrams = 600, note = "旧的消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = item.version
        )
        return rollId
    }

    // ------------------------------------------------- historical downgrade

    private fun withoutDictionaryIds(table: BackupTable): BackupTable {
        val idNames = listOf("brandId", "typeId", "subtypeId")
        assertEquals(
            "expected nullable dictionary id columns at the end of ${table.name}",
            idNames,
            table.columns.takeLast(3).map { it.name }
        )
        return table.copy(
            columns = table.columns.dropLast(3),
            rows = table.rows.map { row ->
                assertEquals("row width of ${table.name}", table.columns.size, row.size)
                row.dropLast(3)
            }
        )
    }

    /** v15: twelve tables, current id columns and roll_color, no stock_event. */
    private fun legacy15Of(current: BackupSnapshot): BackupSnapshot = current.copy(
        schemaVersion = 15,
        tables = current.tables.filterNot { it.name == "stock_event" }
    )

    /** v14: v15 minus the three dictionary id columns, roll_color kept. */
    private fun legacy14Of(current: BackupSnapshot): BackupSnapshot = current.copy(
        schemaVersion = 14,
        tables = legacy15Of(current).tables.map { table ->
            if (table.name in setOf("inventory_item", "consumption_log", "purchase_record")) {
                withoutDictionaryIds(table)
            } else {
                table
            }
        }
    )

    /** v13: eleven tables, no roll_color (nor stock_event), no dictionary id columns. */
    private fun legacy13Of(current: BackupSnapshot): BackupSnapshot = current.copy(
        schemaVersion = 13,
        tables = legacy14Of(current).tables.filterNot { it.name == "roll_color" }
    )

    private fun BackupSnapshot.editInventoryRow(
        itemId: String,
        vararg edits: Pair<String, BackupValue>
    ): BackupSnapshot {
        val inventory = table("inventory_item")!!
        val indexes = edits.map { (column, _) ->
            inventory.columns.indexOfFirst { it.name == column }.also {
                require(it >= 0) { "inventory_item has no column $column" }
            }
        }
        return copy(tables = tables.map { table ->
            if (table.name != "inventory_item") {
                table
            } else {
                table.copy(rows = table.rows.map { row ->
                    if ((row[0] as BackupValue.TextValue).value != itemId) {
                        row
                    } else {
                        row.toMutableList().also { list ->
                            edits.forEachIndexed { index, (_, value) -> list[indexes[index]] = value }
                        }
                    }
                })
            }
        })
    }

    private fun writeLegacyArchive(name: String, snapshot: BackupSnapshot): File {
        val file = File(workDir, name)
        FileOutputStream(file).use { out ->
            BackupArchive.write(snapshot, password.toCharArray(), out)
        }
        val header = FileInputStream(file).use { input -> BackupHeader.parse(readHeaderBytes(input)) }
        assertEquals("archive header must carry the historical schema", snapshot.schemaVersion, header.schemaVersion)
        assertEquals(BackupFormat.FORMAT_VERSION, header.formatVersion)
        return file
    }

    // ---------------------------------------------------------------- helpers

    private fun assertSnapshotsEqual(expected: BackupSnapshot, actual: BackupSnapshot) {
        assertEquals("schemaVersion", expected.schemaVersion, actual.schemaVersion)
        assertEquals("table list/order", expected.tables.map { it.name }, actual.tables.map { it.name })
        for ((want, got) in expected.tables.zip(actual.tables)) {
            assertEquals("columns of ${want.name}", want.columns, got.columns)
            assertEquals("row count of ${want.name}", want.rows.size, got.rows.size)
            assertEquals(
                "rows of ${want.name}",
                want.rows.groupingBy { it }.eachCount(),
                got.rows.groupingBy { it }.eachCount()
            )
        }
    }

    private fun rowsOf(snapshot: BackupSnapshot, table: String): List<List<BackupValue>> =
        snapshot.table(table)?.rows ?: throw AssertionError("missing table $table")

    private fun textAt(row: List<BackupValue>, index: Int): String =
        (row[index] as BackupValue.TextValue).value

    private fun longAt(row: List<BackupValue>, index: Int): Long =
        (row[index] as BackupValue.IntegerValue).value

    private fun nullableLongAt(row: List<BackupValue>, index: Int): Long? = when (val value = row[index]) {
        BackupValue.Null -> null
        is BackupValue.IntegerValue -> value.value
        else -> throw AssertionError("expected INTEGER/NULL at $index, got ${value::class.simpleName}")
    }

    private fun scalar(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { cursor ->
            assertTrue("query returned no rows: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun readHeaderBytes(input: InputStream): ByteArray {
        val bytes = ByteArray(BackupFormat.HEADER_SIZE)
        var offset = 0
        while (offset < bytes.size) {
            val read = input.read(bytes, offset, bytes.size - offset)
            if (read < 0) break
            offset += read
        }
        return bytes.copyOf(offset)
    }

    private fun contains(haystack: ByteArray, needle: ByteArray): Boolean {
        if (needle.isEmpty() || needle.size > haystack.size) return false
        outer@ for (start in 0..haystack.size - needle.size) {
            for (i in needle.indices) if (haystack[start + i] != needle[i]) continue@outer
            return true
        }
        return false
    }

    private fun assertNoTempPlaintext() {
        val leftovers = workDir.listFiles()?.filter { it.name.startsWith("mmbak-restore-") } ?: emptyList()
        assertTrue("decrypted temp payload was not deleted: $leftovers", leftovers.isEmpty())
    }

    private val ledgerGuardNames = listOf("trg_stock_event_no_update", "trg_stock_event_no_delete")

    private fun assertLedgerGuards(db: SupportSQLiteDatabase) {
        val installed = db.query(
            "SELECT name FROM sqlite_master WHERE type = 'trigger' AND name IN " +
                "('trg_stock_event_no_update', 'trg_stock_event_no_delete') ORDER BY name"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        assertEquals(ledgerGuardNames.sorted(), installed)
    }

    /** Direct SQL UPDATE / DELETE on a ledger row must be aborted by the installed guards. */
    private fun assertStockEventRowImmutable(db: SupportSQLiteDatabase, protectedId: Long) {
        val updateError = runCatching {
            db.execSQL(
                "UPDATE stock_event SET deltaGrams = deltaGrams + 1, detail = 'tampered' WHERE id = ?",
                arrayOf<Any?>(protectedId)
            )
        }.exceptionOrNull()
        assertTrue("BEFORE UPDATE guard must abort, got $updateError", updateError is SQLiteException)
        val deleteError = runCatching {
            db.execSQL("DELETE FROM stock_event WHERE id = ?", arrayOf<Any?>(protectedId))
        }.exceptionOrNull()
        assertTrue("BEFORE DELETE guard must abort, got $deleteError", deleteError is SQLiteException)
        val untouched = db.query(
            "SELECT COUNT(*) FROM stock_event WHERE id = ? AND detail <> 'tampered'",
            arrayOf<Any?>(protectedId)
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            cursor.getInt(0)
        }
        assertEquals("guarded ledger row must be unchanged", 1, untouched)
    }

    private fun assertLogicalForeignKeys(instance: Instance) {
        val db = instance.db.openHelper.readableDatabase
        val fkViolations = mutableListOf<String>()
        db.query("PRAGMA foreign_key_check").use { cursor ->
            while (cursor.moveToNext()) fkViolations.add(cursor.getString(0) ?: "?")
        }
        assertTrue("PRAGMA foreign_key_check reported $fkViolations", fkViolations.isEmpty())
        assertEquals(
            "roll_color.itemId must reference an existing inventory_item",
            0L,
            scalar(db, "SELECT COUNT(*) FROM roll_color rc WHERE NOT EXISTS (SELECT 1 FROM inventory_item i WHERE i.id = rc.itemId)")
        )
        assertEquals(
            "roll_color.colorLabelId must reference an existing color_label when set",
            0L,
            scalar(db, "SELECT COUNT(*) FROM roll_color rc WHERE rc.colorLabelId IS NOT NULL AND NOT EXISTS (SELECT 1 FROM color_label c WHERE c.id = rc.colorLabelId)")
        )
        assertEquals(
            "spool.typeId must reference an existing spool_type",
            0L,
            scalar(db, "SELECT COUNT(*) FROM spool s WHERE NOT EXISTS (SELECT 1 FROM spool_type t WHERE t.id = s.typeId)")
        )
        assertEquals(
            "spool.itemId must reference an existing inventory_item when set",
            0L,
            scalar(db, "SELECT COUNT(*) FROM spool s WHERE s.itemId IS NOT NULL AND NOT EXISTS (SELECT 1 FROM inventory_item i WHERE i.id = s.itemId)")
        )
        for ((table, column, parent) in listOf(
            Triple("inventory_item", "brandId", "brand"),
            Triple("inventory_item", "typeId", "material_type"),
            Triple("inventory_item", "subtypeId", "material_subtype"),
            Triple("consumption_log", "brandId", "brand"),
            Triple("consumption_log", "typeId", "material_type"),
            Triple("consumption_log", "subtypeId", "material_subtype"),
            Triple("purchase_record", "brandId", "brand"),
            Triple("purchase_record", "typeId", "material_type"),
            Triple("purchase_record", "subtypeId", "material_subtype")
        )) {
            assertEquals(
                "$table.$column must reference an existing $parent row when set",
                0L,
                scalar(
                    db,
                    "SELECT COUNT(*) FROM $table c WHERE c.$column IS NOT NULL AND NOT EXISTS " +
                        "(SELECT 1 FROM $parent p WHERE p.id = c.$column)"
                )
            )
        }
    }

    // ---------------------------------------------------------------- v13

    @Test
    fun legacySchema13ArchiveRestoresUpgradesColorsIdsLedgerStatsAndFutureWrites() = runBlocking {
        val source = newInstance()
        val ids = source.seedLegacySource()
        val current = source.snapshot()
        assertEquals(16, current.schemaVersion)

        // Real historical v13 profile: 11 tables, no roll_color/stock_event, no ids.
        // One roll's old snapshot text names an unknown brand (-> null id, text kept).
        val old = legacy13Of(current).editInventoryRow(
            ids.customId,
            "brandName" to BackupValue.TextValue("未知品牌")
        )
        assertEquals(13, old.schemaVersion)
        assertEquals(11, old.tables.size)
        assertNull(old.table("roll_color"))
        assertNull(old.table("stock_event"))
        assertEquals(3, old.rowCount("inventory_item")) // red, multi and custom; the doomed roll was deleted
        assertEquals(3, old.rowCount("consumption_log")) // red consume, multi consume, deleted roll's REMOVE log
        assertEquals(4, old.rowCount("purchase_record"))

        val expected = LegacyBackupMigrator.upgrade(old)
        assertEquals(16, expected.schemaVersion)
        assertEquals(LogicalBackup.TABLES_IN_ORDER, expected.tables.map { it.name })
        assertEquals(4, expected.rowCount("roll_color")) // 1 red + 2 multi + 1 custom
        assertEquals(3, expected.rowCount("stock_event")) // only the three remaining rolls

        val file = writeLegacyArchive("schema13.mmbak", old)
        val archiveBytes = file.readBytes()
        assertFalse("passphrase must not appear in archive", contains(archiveBytes, password.toByteArray(Charsets.UTF_8)))
        assertFalse("custom colour text must stay encrypted", contains(archiveBytes, "梦蓝".toByteArray(Charsets.UTF_8)))
        assertFalse("payload magic must stay encrypted", contains(archiveBytes, "MMPL".toByteArray(Charsets.UTF_8)))

        val target = newInstance()
        val interferenceId = target.addInterferenceRoll()
        assertNotNull(target.db.inventoryDao().find(interferenceId))
        val targetUsageBefore = target.usageRows()
        assertTrue("target starts with its own usage row", targetUsageBefore.isNotEmpty())

        val summary = target.backup.importFrom(file, password.toCharArray()).getOrThrow()
        assertEquals(16, summary.schemaVersion)
        assertEquals(3, summary.count("inventory_item"))
        assertEquals(4, summary.count("roll_color"))
        assertEquals(3, summary.count("stock_event"))
        assertEquals(4, summary.count("purchase_record"))
        assertNoTempPlaintext()

        val actual = target.snapshot()
        assertSnapshotsEqual(expected, actual)
        // Old target data was completely replaced.
        assertNull(target.db.inventoryDao().find(interferenceId))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM brand WHERE code = 'OLD'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM inventory_item WHERE note = '应被覆盖的旧数据'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM roll_color WHERE name = '黑'"))

        val dao = target.db.dictionaryDao()
        val brandId = dao.getBrands().single { it.name == "拓竹" }.id
        val typeId = dao.getTypes().single { it.name == "PLA" }.id
        val basicId = dao.getSubtypes().single { it.name == "Basic" }.id
        val silkId = dao.getSubtypes().single { it.name == "Silk" }.id
        val redLabelId = dao.getColors().single { it.name == "红" }.id
        val goldLabelId = dao.getColors().single { it.name == "金" }.id

        // Inventory rows keep old values, resolved ids and the unknown-brand null.
        val red = target.db.inventoryDao().find(ids.redId)!!
        assertEquals(800, red.remainingGrams)
        assertEquals("红", red.colorName)
        assertEquals("#E53935", red.colorHex)
        // updateRoll(remaining = 800, note = "旧红卷消耗", CONSUME) overwrote the
        // inbound note; both inventory.note and the opening audit snapshot carry it.
        assertEquals("旧红卷消耗", red.note)
        assertEquals(brandId, red.brandId)
        assertEquals(typeId, red.typeId)
        assertEquals(basicId, red.subtypeId)
        val multi = target.db.inventoryDao().find(ids.multiId)!!
        assertEquals(450, multi.remainingGrams)
        assertEquals("红/金", multi.colorName)
        assertEquals("#E53935|#D4AF37", multi.colorHexes)
        assertEquals("旧多色卷消耗", multi.note)
        assertEquals(brandId, multi.brandId)
        assertEquals(typeId, multi.typeId)
        assertEquals(silkId, multi.subtypeId)
        val custom = target.db.inventoryDao().find(ids.customId)!!
        assertEquals(800, custom.remainingGrams)
        assertEquals("未知品牌", custom.brandName)
        assertEquals("旧自定义色卷", custom.note)
        assertNull("unknown brand must resolve to null", custom.brandId)
        assertEquals(typeId, custom.typeId)
        assertEquals(basicId, custom.subtypeId)
        assertNull(target.db.inventoryDao().find(ids.deletedId))

        // roll_color rebuilt from v13 color strings, incl. multi-colour and custom colour.
        val rollColors = target.db.rollColorDao().all()
        assertEquals(4, rollColors.size)
        val byItem = rollColors.groupBy { it.itemId }
        assertEquals(
            listOf(Triple(0, "红", "#E53935")),
            byItem.getValue(ids.redId).map { Triple(it.position, it.name, it.hex) }
        )
        assertEquals(redLabelId, byItem.getValue(ids.redId).single().colorLabelId)
        val multiRows = byItem.getValue(ids.multiId).sortedBy { it.position }
        assertEquals(listOf(0, 1), multiRows.map { it.position })
        assertEquals(listOf("红", "金"), multiRows.map { it.name })
        assertEquals(listOf("#E53935", "#D4AF37"), multiRows.map { it.hex })
        assertEquals(listOf(redLabelId, goldLabelId), multiRows.map { it.colorLabelId })
        val customRow = byItem.getValue(ids.customId).single()
        assertEquals(0, customRow.position)
        assertEquals("梦蓝", customRow.name)
        assertEquals("#123456", customRow.hex)
        assertNull("custom colour stays unlinked", customRow.colorLabelId)

        // Consumption history is fully retained (including the deleted roll's flow) and gains resolved ids.
        val logs = target.db.consumptionLogDao().all().associateBy { it.itemId }
        assertEquals(3, logs.size)
        val redLog = logs.getValue(ids.redId)
        assertEquals(-200, redLog.gramsDelta)
        assertEquals(800, redLog.remainingAfter)
        // The repository's CONSUME log stores the edited note on inventory_item
        // ("旧红卷消耗") while the consumption_log detail stays the default empty
        // string; migration must preserve both exactly as written.
        assertEquals("", redLog.detail)
        assertEquals(brandId, redLog.brandId)
        assertEquals(typeId, redLog.typeId)
        assertEquals(basicId, redLog.subtypeId)
        val multiLog = logs.getValue(ids.multiId)
        assertEquals(-50, multiLog.gramsDelta)
        assertEquals(silkId, multiLog.subtypeId)
        val deletedLog = logs.getValue(ids.deletedId)
        assertEquals("REMOVE", deletedLog.kind)
        assertNotNull(deletedLog.brandId)
        assertNotNull(deletedLog.typeId)
        assertNotNull(deletedLog.subtypeId)
        assertNull("deleted roll must not be resurrected", target.db.inventoryDao().find(ids.deletedId))

        // Purchase records keep all fields and resolved ids.
        val purchases = rowsOf(actual, "purchase_record")
        assertEquals(4, purchases.size)
        assertTrue(purchases.all { row -> (0..2).all { nullableLongAt(row, 11 + it) != null } })
        // The deleted roll's purchase record remains as history (PO id format is
        // generated by the repository, so identify it by its business columns).
        val deletedPurchase = purchases.single { row ->
            textAt(row, 3) == "三绿" && textAt(row, 4) == "PETG" && textAt(row, 5) == "Matte" &&
                textAt(row, 6) == "蓝" && longAt(row, 7) == 600L && longAt(row, 9) == 2000L
        }
        assertEquals("三绿", textAt(deletedPurchase, 3))

        // Opening stock_event rows reconcile with the live projection and copy the inventory audit data.
        val events = target.db.stockEventDao().all()
        assertEquals(3, events.size)
        assertEquals(listOf(1L, 2L, 3L), events.map { it.id })
        assertEquals(rowsOf(actual, "inventory_item").map { textAt(it, 0) }, events.map { it.itemId })
        assertTrue(events.none { it.itemId == ids.deletedId })
        for (event in events) {
            val item = target.db.inventoryDao().find(event.itemId)!!
            assertEquals("OPENING", event.eventType)
            assertEquals("历史备份迁移期初余额", event.detail)
            assertNull(event.referenceLogId)
            assertEquals(item.ticketNo, event.ticketNo)
            assertEquals(item.createdAt, event.occurredAt)
            assertEquals(BusinessDates.dayStringOf(item.createdAt), event.businessDate)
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
        }
        val customEvent = events.single { it.itemId == ids.customId }
        assertEquals("未知品牌", customEvent.brandName)
        assertNull(customEvent.brandId)
        assertEquals(800, customEvent.deltaGrams)
        assertEquals(800, customEvent.remainingAfter)
        val redEvent = events.single { it.itemId == ids.redId }
        assertEquals(800, redEvent.deltaGrams)
        assertEquals(800, redEvent.remainingAfter)
        assertEquals(red.status, redEvent.statusAfter)

        val ledger = StockEventRepository(target.db)
        val verification = ledger.verify()
        assertTrue("restored ledger must reconcile: ${verification.mismatches}", verification.ok)
        assertEquals(3, verification.activeItems)
        assertEquals(3, verification.eventCount)

        // Guards are back and old rows are immutable.
        val restoredDb = target.db.openHelper.readableDatabase
        assertLedgerGuards(restoredDb)
        for (event in events) assertStockEventRowImmutable(restoredDb, event.id)

        // usage_daily rebuilt from restored consumption_log by the existing insert trigger;
        // StatsRepository reads the restored data unchanged.
        assertEquals(source.usageRows(), target.usageRows())
        val today = LocalDate.now()
        val sourceHome = source.stats.loadHome(StatsRange.LAST_7_DAYS, today)
        val targetHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(sourceHome.todayGrams, targetHome.todayGrams)
        assertEquals(sourceHome.todayCostCents, targetHome.todayCostCents)
        assertEquals(sourceHome.trend.totalUsageGrams, targetHome.trend.totalUsageGrams)
        assertEquals(sourceHome.trend.totalUsageCostCents, targetHome.trend.totalUsageCostCents)
        assertTrue(
            "red stock comes from rebuilt roll_color: ${targetHome.trend.colorStocks}",
            targetHome.trend.colorStocks.any { it.name == "红" && it.remainingGrams == 800L }
        )
        assertTrue(
            "custom colour stock comes from rebuilt roll_color: ${targetHome.trend.colorStocks}",
            targetHome.trend.colorStocks.any { it.name == "梦蓝" && it.remainingGrams == 800L }
        )
        assertNull("multi-colour roll is not single-colour stock", targetHome.trend.colorStocks.firstOrNull { it.name == "金" })
        assertLogicalForeignKeys(target)

        // Future writes continue the restored ledger: consuming 100 g appends CONSUME
        // with the next id, real delta and reference to the new consumption log.
        val usageBefore = target.usageRows().sumOf { it.second }
        val liveRed = target.db.inventoryDao().find(ids.redId)!!
        val newLogId = target.inventory.updateRoll(
            id = ids.redId,
            remainingGrams = 700,
            note = "迁移后继续消耗",
            logKind = ConsumptionKind.CONSUME,
            expectedVersion = liveRed.version
        )
        assertNotNull(newLogId)
        val afterEvents = target.db.stockEventDao().all()
        assertEquals(4, afterEvents.size)
        val appended = afterEvents.maxByOrNull { it.id }!!
        assertEquals(4L, appended.id)
        assertEquals(ids.redId, appended.itemId)
        assertEquals("CONSUME", appended.eventType)
        assertEquals(-100, appended.deltaGrams)
        assertEquals(700, appended.remainingAfter)
        assertEquals(newLogId, appended.referenceLogId)
        assertEquals(700, target.db.inventoryDao().find(ids.redId)!!.remainingGrams)
        val afterVerification = ledger.verify()
        assertTrue("ledger must still reconcile after future writes: ${afterVerification.mismatches}", afterVerification.ok)
        assertEquals(4, afterVerification.eventCount)
        assertEquals(3, afterVerification.activeItems)
        assertEquals(usageBefore + 100L, target.usageRows().sumOf { it.second })
        assertLedgerGuards(restoredDb)
        assertStockEventRowImmutable(restoredDb, appended.id)
        assertLogicalForeignKeys(target)
        assertNoTempPlaintext()
    }

    // ---------------------------------------------------------------- v14

    @Test
    fun legacySchema14ArchiveRestoresStoredRollColorsAndResolvesDictionaryIds() = runBlocking {
        val source = newInstance()
        val ids = source.seedLegacySource()
        val current = source.snapshot()

        // Real historical v14 profile: 12 tables incl. roll_color, no ids, no stock_event.
        val old = legacy14Of(current)
        assertEquals(14, old.schemaVersion)
        assertEquals(12, old.tables.size)
        assertNotNull(old.table("roll_color"))
        assertNull(old.table("stock_event"))
        for (table in listOf("inventory_item", "consumption_log", "purchase_record")) {
            val names = old.table(table)!!.columns.map { it.name }
            assertTrue("$table had no id columns in v14", names.none { it in setOf("brandId", "typeId", "subtypeId") })
        }
        assertEquals(4, old.rowCount("roll_color"))
        val storedColors = rowsOf(old, "roll_color")

        val expected = LegacyBackupMigrator.upgrade(old)
        assertEquals(16, expected.schemaVersion)
        assertEquals(storedColors, rowsOf(expected, "roll_color"))

        val file = writeLegacyArchive("schema14.mmbak", old)
        val target = newInstance()
        val interferenceId = target.addInterferenceRoll()
        val summary = target.backup.importFrom(file, password.toCharArray()).getOrThrow()
        assertEquals(16, summary.schemaVersion)
        assertEquals(4, summary.count("roll_color"))
        assertEquals(3, summary.count("stock_event"))

        val actual = target.snapshot()
        assertSnapshotsEqual(expected, actual)
        assertNull(target.db.inventoryDao().find(interferenceId))
        assertEquals(actual.table("roll_color")!!.rows, storedColors)
        assertNoTempPlaintext()

        // Stored roll_color rows (incl. null custom label) survive verbatim.
        val rollColors = target.db.rollColorDao().all().groupBy { it.itemId }
        assertEquals(
            listOf(0 to "红"),
            rollColors.getValue(ids.redId).map { it.position to it.name }
        )
        assertEquals(
            listOf(0 to "红", 1 to "金"),
            rollColors.getValue(ids.multiId).sortedBy { it.position }.map { it.position to it.name }
        )
        assertEquals(
            listOf(0 to "梦蓝"),
            rollColors.getValue(ids.customId).map { it.position to it.name }
        )
        assertNull(rollColors.getValue(ids.customId).single().colorLabelId)

        val dao = target.db.dictionaryDao()
        val brandId = dao.getBrands().single { it.name == "拓竹" }.id
        val typeId = dao.getTypes().single { it.name == "PLA" }.id
        val basicId = dao.getSubtypes().single { it.name == "Basic" }.id
        val silkId = dao.getSubtypes().single { it.name == "Silk" }.id
        val redLabelId = dao.getColors().single { it.name == "红" }.id
        val goldLabelId = dao.getColors().single { it.name == "金" }.id
        assertEquals(redLabelId, rollColors.getValue(ids.redId).single().colorLabelId)
        assertEquals(
            listOf(redLabelId, goldLabelId),
            rollColors.getValue(ids.multiId).sortedBy { it.position }.map { it.colorLabelId }
        )

        // v14 had no ids: all three business tables gained resolved ids from snapshot names.
        val red = target.db.inventoryDao().find(ids.redId)!!
        assertEquals(brandId, red.brandId)
        assertEquals(typeId, red.typeId)
        assertEquals(basicId, red.subtypeId)
        val multi = target.db.inventoryDao().find(ids.multiId)!!
        assertEquals(brandId, multi.brandId)
        assertEquals(silkId, multi.subtypeId)
        val custom = target.db.inventoryDao().find(ids.customId)!!
        assertEquals("拓竹", custom.brandName)
        assertEquals(brandId, custom.brandId)
        assertEquals(typeId, custom.typeId)
        assertEquals(basicId, custom.subtypeId)

        val logs = target.db.consumptionLogDao().all().associateBy { it.itemId }
        assertEquals(3, logs.size)
        assertEquals(brandId, logs.getValue(ids.redId).brandId)
        assertEquals(basicId, logs.getValue(ids.redId).subtypeId)
        assertEquals(silkId, logs.getValue(ids.multiId).subtypeId)
        val deletedLog = logs.getValue(ids.deletedId)
        assertEquals("REMOVE", deletedLog.kind)
        assertNotNull(deletedLog.brandId)
        assertNotNull(deletedLog.typeId)
        assertNotNull(deletedLog.subtypeId)

        val purchases = rowsOf(actual, "purchase_record")
        assertEquals(4, purchases.size)
        assertTrue(purchases.all { row -> (0..2).all { nullableLongAt(row, 11 + it) != null } })
        val multiPurchase = purchases.single { textAt(it, 3) == "拓竹" && textAt(it, 5) == "Silk" }
        assertEquals(silkId, nullableLongAt(multiPurchase, 13))

        // Opening events exist only for the three active rolls, copy resolved ids and reconcile.
        val events = target.db.stockEventDao().all()
        assertEquals(3, events.size)
        assertTrue(events.none { it.itemId == ids.deletedId })
        assertTrue(events.all { it.eventType == "OPENING" })
        assertTrue(events.all { it.brandId == brandId && it.typeId == typeId })
        assertEquals(basicId, events.single { it.itemId == ids.redId }.subtypeId)
        assertEquals(basicId, events.single { it.itemId == ids.customId }.subtypeId)
        assertEquals("#E53935", events.single { it.itemId == ids.multiId }.colorHex)
        assertEquals("#E53935|#D4AF37", events.single { it.itemId == ids.multiId }.colorHexes)
        val ledger = StockEventRepository(target.db)
        val verification = ledger.verify()
        assertTrue("v14 restored ledger must reconcile: ${verification.mismatches}", verification.ok)

        val db = target.db.openHelper.readableDatabase
        assertLedgerGuards(db)
        for (event in events) assertStockEventRowImmutable(db, event.id)
        assertEquals(source.usageRows(), target.usageRows())
        val targetHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertTrue(targetHome.trend.colorStocks.any { it.name == "红" && it.remainingGrams == 800L })
        assertTrue(targetHome.trend.colorStocks.any { it.name == "梦蓝" && it.remainingGrams == 800L })
        assertLogicalForeignKeys(target)
        assertNoTempPlaintext()
    }

    // ---------------------------------------------------------------- v15

    @Test
    fun legacySchema15ArchivePreservesStoredIdsAndNullsAndAppendsOpeningEvents() = runBlocking {
        val source = newInstance()
        val ids = source.seedLegacySource()
        val current = source.snapshot()
        val dao = source.db.dictionaryDao()
        val brandId = dao.getBrands().single { it.name == "拓竹" }.id
        val typeId = dao.getTypes().single { it.name == "PLA" }.id
        val basicId = dao.getSubtypes().single { it.name == "Basic" }.id
        val silkId = dao.getSubtypes().single { it.name == "Silk" }.id

        // Real historical v15 profile: 12 tables with nullable id columns and
        // roll_color, no stock_event. Deliberately null ids on known names must
        // survive verbatim (never re-resolved): custom.brandId and red.subtypeId.
        val old = legacy15Of(current)
            .editInventoryRow(ids.customId, "brandId" to BackupValue.Null)
            .editInventoryRow(ids.redId, "subtypeId" to BackupValue.Null)
        assertEquals(15, old.schemaVersion)
        assertEquals(12, old.tables.size)
        assertNull(old.table("stock_event"))
        assertNotNull(old.table("roll_color"))
        val storedColors = rowsOf(old, "roll_color")

        val expected = LegacyBackupMigrator.upgrade(old)
        assertEquals(16, expected.schemaVersion)
        // v15 rows and ids are carried over unchanged; only stock_event is appended.
        assertEquals(rowsOf(old, "inventory_item"), rowsOf(expected, "inventory_item"))
        assertEquals(rowsOf(old, "consumption_log"), rowsOf(expected, "consumption_log"))
        assertEquals(rowsOf(old, "purchase_record"), rowsOf(expected, "purchase_record"))
        assertEquals(storedColors, rowsOf(expected, "roll_color"))

        val file = writeLegacyArchive("schema15.mmbak", old)
        val target = newInstance()
        val interferenceId = target.addInterferenceRoll()
        val summary = target.backup.importFrom(file, password.toCharArray()).getOrThrow()
        assertEquals(16, summary.schemaVersion)
        assertEquals(3, summary.count("inventory_item"))
        assertEquals(4, summary.count("roll_color"))
        assertEquals(3, summary.count("stock_event"))

        val actual = target.snapshot()
        assertSnapshotsEqual(expected, actual)
        assertNull(target.db.inventoryDao().find(interferenceId))
        assertEquals(storedColors, actual.table("roll_color")!!.rows)
        assertEquals(rowsOf(old, "consumption_log"), rowsOf(actual, "consumption_log"))
        assertEquals(rowsOf(old, "purchase_record"), rowsOf(actual, "purchase_record"))
        assertNoTempPlaintext()

        // Stored ids and nulls are preserved, not re-resolved by name.
        val red = target.db.inventoryDao().find(ids.redId)!!
        assertEquals("Basic", red.subtypeName)
        assertEquals(brandId, red.brandId)
        assertEquals(typeId, red.typeId)
        assertNull("stored null subtypeId must not be re-resolved", red.subtypeId)
        val multi = target.db.inventoryDao().find(ids.multiId)!!
        assertEquals(brandId, multi.brandId)
        assertEquals(silkId, multi.subtypeId)
        val custom = target.db.inventoryDao().find(ids.customId)!!
        assertEquals("拓竹", custom.brandName)
        assertNull("stored null brandId must not be re-resolved", custom.brandId)
        assertEquals(typeId, custom.typeId)
        assertEquals(basicId, custom.subtypeId)

        // Stored roll_color rows keep their exact labels.
        val rollColors = target.db.rollColorDao().all().groupBy { it.itemId }
        assertEquals(
            listOf(0 to "红", 1 to "金"),
            rollColors.getValue(ids.multiId).sortedBy { it.position }.map { it.position to it.name }
        )
        assertNull(rollColors.getValue(ids.customId).single().colorLabelId)

        // Opening events copy the stored inventory ids (including the deliberate nulls).
        val events = target.db.stockEventDao().all()
        assertEquals(3, events.size)
        assertEquals(rowsOf(actual, "inventory_item").map { textAt(it, 0) }, events.map { it.itemId })
        assertTrue(events.none { it.itemId == ids.deletedId })
        assertTrue(events.all { it.eventType == "OPENING" && it.detail == "历史备份迁移期初余额" && it.referenceLogId == null })
        val redEvent = events.single { it.itemId == ids.redId }
        assertEquals(brandId, redEvent.brandId)
        assertEquals(typeId, redEvent.typeId)
        assertNull(redEvent.subtypeId)
        assertEquals("Basic", redEvent.subtypeName)
        assertEquals(800, redEvent.deltaGrams)
        assertEquals(800, redEvent.remainingAfter)
        val customEvent = events.single { it.itemId == ids.customId }
        assertNull(customEvent.brandId)
        assertEquals("拓竹", customEvent.brandName)
        assertEquals(typeId, customEvent.typeId)
        assertEquals(basicId, customEvent.subtypeId)
        assertEquals(800, customEvent.deltaGrams)
        assertEquals(800, customEvent.remainingAfter)
        for (event in events) {
            val item = target.db.inventoryDao().find(event.itemId)!!
            assertEquals(item.createdAt, event.occurredAt)
            assertEquals(BusinessDates.dayStringOf(item.createdAt), event.businessDate)
            assertEquals(item.status, event.statusAfter)
            assertEquals(item.unitWeightGrams, event.unitWeightGrams)
            assertEquals(item.unitPriceCents, event.unitPriceCents)
            assertEquals(item.remainingGrams, event.remainingAfter)
            assertEquals(item.remainingGrams, event.deltaGrams)
            assertEquals(item.colorName, event.colorName)
            assertEquals(item.colorHex, event.colorHex)
            assertEquals(item.colorHexes, event.colorHexes)
            assertEquals(item.note, event.note)
            assertEquals(item.ticketNo, event.ticketNo)
        }
        val ledger = StockEventRepository(target.db)
        val verification = ledger.verify()
        assertTrue("v15 restored ledger must reconcile: ${verification.mismatches}", verification.ok)
        assertEquals(3, verification.activeItems)
        assertEquals(3, verification.eventCount)

        val db = target.db.openHelper.readableDatabase
        assertLedgerGuards(db)
        for (event in events) assertStockEventRowImmutable(db, event.id)
        assertEquals(source.usageRows(), target.usageRows())
        val targetHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertTrue(targetHome.trend.colorStocks.any { it.name == "红" && it.remainingGrams == 800L })
        assertTrue(targetHome.trend.colorStocks.any { it.name == "梦蓝" && it.remainingGrams == 800L })
        assertLogicalForeignKeys(target)
        assertNoTempPlaintext()
    }

    // ---------------------------------------------------------------- rollback

    @Test
    fun failedLegacyImportRollsBackTargetDataLedgerRollupsAndGuards() = runBlocking {
        val source = newInstance()
        source.seedLegacySource()
        val old = legacy13Of(source.snapshot())
        val brand = old.table("brand")!!
        // Structurally valid v13 profile, but the second duplicate brand row violates
        // the live PRIMARY KEY after all old rows have already been deleted inside
        // the restore transaction: only a real rollback can restore the old state.
        val broken = old.copy(
            tables = old.tables.map { table ->
                if (table.name == "brand") table.copy(rows = table.rows + listOf(table.rows.first())) else table
            }
        )
        val file = writeLegacyArchive("schema13-duplicate-brand.mmbak", broken)

        val target = newInstance()
        val interferenceId = target.addInterferenceRoll()
        val baseline = target.snapshot()
        val baselineRevision = target.db.statsDao().currentRevision()
        val baselineUsage = target.usageRows()
        val baselineLedger = target.db.stockEventDao().all()
        val baselineColors = target.db.rollColorDao().all()
        val baselineHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertTrue("target fixture has its own ledger", baselineLedger.isNotEmpty())

        val result = target.backup.importFrom(file, password.toCharArray())
        val error = result.exceptionOrNull()
        assertTrue("expected RestoreFailed, got $error", error is BackupException.RestoreFailed)
        assertTrue("rollback should be reported to the user", error!!.message!!.contains("回滚"))
        assertNull(result.getOrNull())

        // Everything is exactly as before the failed legacy import.
        assertSnapshotsEqual(baseline, target.snapshot())
        assertEquals(baselineRevision, target.db.statsDao().currentRevision())
        assertEquals(baselineUsage, target.usageRows())
        assertEquals(baselineLedger, target.db.stockEventDao().all())
        assertEquals(baselineColors, target.db.rollColorDao().all())
        assertNotNull(target.db.inventoryDao().find(interferenceId))
        val afterHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertEquals(baselineHome.todayGrams, afterHome.todayGrams)
        assertEquals(baselineHome.todayCostCents, afterHome.todayCostCents)

        // The mid-restore failure rolled back the guard DROP as well: old ledger
        // rows and both append-only BEFORE triggers remain intact.
        val db = target.db.openHelper.readableDatabase
        assertLedgerGuards(db)
        for (event in baselineLedger) assertStockEventRowImmutable(db, event.id)
        assertTrue(StockEventRepository(target.db).verify().ok)
        assertLogicalForeignKeys(target)
        assertNoTempPlaintext()

        // The target database is still usable and exportable afterwards.
        val afterFile = File(workDir, "after-legacy-rollback.mmbak")
        target.backup.exportTo(afterFile, password.toCharArray()).getOrThrow()
        val reimported = newInstance()
        reimported.backup.importFrom(afterFile, password.toCharArray()).getOrThrow()
        assertSnapshotsEqual(baseline, reimported.snapshot())
        assertNoTempPlaintext()
    }
}
