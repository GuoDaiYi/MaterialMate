package com.materialmate.app.data.backup

import android.content.Context
import android.database.sqlite.SQLiteException
import android.net.Uri
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.StockEventEntity
import com.materialmate.app.data.repository.ConsumeFilter
import com.materialmate.app.data.repository.ConsumeQueryRepository
import com.materialmate.app.data.repository.InventoryRepository
import com.materialmate.app.data.repository.SpoolAssignment
import com.materialmate.app.data.repository.SpoolRepository
import com.materialmate.app.data.repository.StatsRepository
import com.materialmate.app.data.repository.StockEventRepository
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.StatsRange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.delay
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
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.nio.ByteBuffer
import java.time.LocalDate
import java.util.concurrent.Callable
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/**
 * Device-side end-to-end checks of the encrypted backup pipeline on real
 * SQLite/Room databases built with the production callbacks (schema v16:
 * thirteen exported tables, revision + usage_daily triggers and the two
 * append-only `stock_event` guards):
 *
 * - export → import into a fresh database (with pre-existing "old" data) restores
 *   every user table, drops the old data, regenerates `usage_daily` and keeps
 *   StatsRepository working; Room flows are invalidated;
 * - wrong passphrase / tampered bytes / truncated file / non-backup / wrong
 *   schema all fail without touching the existing database;
 * - a SQLite constraint failure inside the restore transaction rolls back
 *   completely (old rows, rollups and revision are unchanged);
 * - an export racing a still-open writer transaction waits for it and only
 *   sees the fully committed state (no half-written snapshot).
 */
@RunWith(AndroidJUnit4::class)
class BackupRestoreInstrumentedTest {

    private lateinit var context: Context
    private lateinit var workDir: File
    private val opened = mutableListOf<AppDatabase>()

    private val password = "correct-horse-battery-2026"

    @Before
    fun setUp() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        workDir = File(context.cacheDir, "mmbackup-test-${System.nanoTime()}").apply { mkdirs() }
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

        /** Reads the same logical snapshot the exporter uses. */
        fun snapshot(): BackupSnapshot =
            db.runInTransaction(Callable { LogicalBackup.capture(db.openHelper.writableDatabase) })

        suspend fun usageRows(): List<Triple<String, Long, Long>> =
            db.statsDao().dailyUsage("0000-01-01", "9999-12-31")
                .map { Triple(it.businessDate, it.grams, it.costCents) }
    }

    private fun newInstance(): Instance = Instance()

    private suspend fun Instance.addRolls(
        brandName: String,
        brandCode: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorCode: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        rollCount: Int,
        totalPriceCents: Long,
        note: String = "",
        spoolTypeId: Long? = null
    ): List<String> {
        val assignments: List<SpoolAssignment> = if (spoolTypeId != null) {
            // Every roll gets its own fresh spool; consuming material through the
            // repository requires a bound spool (business rule of the app).
            List(rollCount) { SpoolAssignment.New(spoolTypeId, true) }
        } else {
            List(rollCount) { SpoolAssignment.None }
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
            unitWeightGrams = unitWeightGrams,
            rollCount = rollCount,
            totalPriceCents = totalPriceCents,
            inboundDate = LocalDate.now(),
            note = note,
            spoolAssignments = assignments
        ).getOrThrow()
        return tickets.map { ticket -> db.inventoryDao().findByTicket(ticket)!!.id }
    }

    /**
     * Realistic source dataset:
     * - roll A: 拓竹/PLA/Basic/红, 1000 g, 2500 分, bound to a fresh spool type; consumed
     *   200 g then corrected to 300 g → 300 g / 750 分 counted today;
     * - batch B: 三绿/PETG/Matte/蓝 ×2 rolls, 500 g each, 6600 分 total; first roll
     *   consumed 50 g → 50 g / 330 分 counted today;
     * - two purchase records (from addBatch), a dictionary + spool + spool_sequence rows.
     * `usage_daily` today = 350 g / 1080 分.
     */
    private suspend fun Instance.seedShowcase() {
        spools.saveType(null, "备份测试料盘", "BKT", detachable = true)
        val typeId = spools.types.first().single { it.code == "BKT" }.id
        val rollA = addRolls(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 1, totalPriceCents = 2500, note = "首批备注",
            spoolTypeId = typeId
        ).single()
        val rollsB = addRolls(
            brandName = "三绿", brandCode = "SUN", typeName = "PETG", subtypeName = "Matte",
            colorName = "蓝", colorCode = "BU", colorHex = "#2F6FED", colorHexes = "#2F6FED",
            unitWeightGrams = 500, rollCount = 2, totalPriceCents = 6600, note = "双卷\n备注 \"引号\"",
            spoolTypeId = typeId
        )

        val itemA = db.inventoryDao().find(rollA)!!
        val logA = inventory.updateRoll(
            id = rollA, remainingGrams = 800, note = "首次消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = itemA.version
        )!!
        inventory.adjustConsume(
            logId = logA, newGrams = 300,
            expectedVersion = db.inventoryDao().find(rollA)!!.version
        )
        val itemB = db.inventoryDao().find(rollsB[0])!!
        inventory.updateRoll(
            id = rollsB[0], remainingGrams = 450, note = "第二卷消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = itemB.version
        )
    }

    /**
     * Pre-existing target data that an import must completely replace:
     * one JAYO roll (750 g, 1999 分) consumed to 600 g → `usage_daily` has a row
     * of 150 g / 400 分 for today, plus its own inventory/ledger/purchase rows.
     */
    private suspend fun Instance.addInterferenceData(): String {
        spools.saveType(null, "旧料盘", "OLD", detachable = true)
        val oldTypeId = spools.types.first().single { it.code == "OLD" }.id
        val rollId = addRolls(
            brandName = "JAYO", brandCode = "JAO", typeName = "PLA", subtypeName = "Basic",
            colorName = "黑", colorCode = "BK", colorHex = "#1E1E1E", colorHexes = "#1E1E1E",
            unitWeightGrams = 750, rollCount = 1, totalPriceCents = 1999, note = "应被覆盖的旧数据",
            spoolTypeId = oldTypeId
        ).single()
        val item = db.inventoryDao().find(rollId)!!
        inventory.updateRoll(
            id = rollId, remainingGrams = 600, note = "旧的消耗",
            logKind = ConsumptionKind.CONSUME, expectedVersion = item.version
        )
        return rollId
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

    private fun scalar(db: SupportSQLiteDatabase, sql: String): Long =
        db.query(sql).use { cursor ->
            assertTrue("query returned no rows: $sql", cursor.moveToFirst())
            cursor.getLong(0)
        }

    private fun assertLogicalForeignKeys(instance: Instance) {
        val db = instance.db.openHelper.readableDatabase
        val fkViolations = mutableListOf<String>()
        db.query("PRAGMA foreign_key_check").use { cursor ->
            while (cursor.moveToNext()) fkViolations.add(cursor.getString(0) ?: "?")
        }
        assertTrue("PRAGMA foreign_key_check reported $fkViolations", fkViolations.isEmpty())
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
        assertEquals(
            "consumption_log.itemId must reference an existing inventory_item",
            0L,
            scalar(db, "SELECT COUNT(*) FROM consumption_log l WHERE NOT EXISTS (SELECT 1 FROM inventory_item i WHERE i.id = l.itemId)")
        )
        assertEquals(
            "every roll_color row must reference an existing inventory_item",
            0L,
            scalar(db, "SELECT COUNT(*) FROM roll_color rc WHERE NOT EXISTS (SELECT 1 FROM inventory_item i WHERE i.id = rc.itemId)")
        )
        assertEquals(
            "roll_color.colorLabelId must reference an existing color_label when set",
            0L,
            scalar(db, "SELECT COUNT(*) FROM roll_color rc WHERE rc.colorLabelId IS NOT NULL AND NOT EXISTS (SELECT 1 FROM color_label c WHERE c.id = rc.colorLabelId)")
        )
        // Schema v15 stable dictionary ids: every non-null reference must point
        // at an existing dictionary row after restore (or any other write).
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

    private fun file(name: String, bytes: ByteArray): File =
        File(workDir, name).also { it.writeBytes(bytes) }

    // ------------------------------------------------- v16 stock ledger helpers

    /** The two append-only guards that must be installed on every open / successful restore / rollback. */
    private val ledgerGuardNames = listOf("trg_stock_event_no_update", "trg_stock_event_no_delete")

    private fun installedLedgerGuards(db: SupportSQLiteDatabase): List<String> =
        db.query(
            "SELECT name FROM sqlite_master WHERE type = 'trigger' AND name IN " +
                "('trg_stock_event_no_update', 'trg_stock_event_no_delete') ORDER BY name"
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }

    private fun assertLedgerGuards(db: SupportSQLiteDatabase) {
        assertEquals(ledgerGuardNames.sorted(), installedLedgerGuards(db))
    }

    /**
     * Direct SQL UPDATE / DELETE on a restored ledger row must be aborted by the
     * rebuilt BEFORE triggers, leaving the protected row intact.
     */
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

    // ---------------------------------------------------------------- tests

    @Test
    fun exportThenImportIntoFreshDatabaseRestoresAllTablesStatsAndInvalidatesFlows() = runBlocking {
        val source = newInstance()
        source.seedShowcase()
        val today = LocalDate.now()

        val expected = source.snapshot()
        assertEquals(16, expected.schemaVersion)
        assertEquals(LogicalBackup.TABLES_IN_ORDER, expected.tables.map { it.name })
        assertEquals(13, LogicalBackup.TABLES_IN_ORDER.size)
        // Derived tables are never exported.
        assertNull(expected.table("usage_daily"))
        assertNull(expected.table("data_revision"))
        assertEquals(3, expected.rowCount("inventory_item"))
        // One normalised colour row per single-colour roll in the showcase.
        assertEquals(3, expected.rowCount("roll_color"))
        assertEquals(5, expected.rowCount("brand")) // dictionary seeds only; addBatch never edits dictionaries
        assertEquals(15, expected.rowCount("color_label"))
        assertEquals(6, expected.rowCount("spool_type")) // 5 seeds + "备份测试料盘"
        assertEquals(3, expected.rowCount("spool")) // one fresh spool for each of the three rolls
        assertEquals(2, expected.rowCount("consumption_log"))
        assertEquals(2, expected.rowCount("purchase_record"))
        // Schema v16 append-only stock ledger in insertion (id) order: both
        // batches are inbound before any consumption, then roll A's consume, its
        // ADJUST correction and roll B's consume.
        assertEquals(listOf("INBOUND", "INBOUND", "INBOUND", "CONSUME", "ADJUST", "CONSUME"),
            expected.table("stock_event")!!.rows.map { (it[3] as BackupValue.TextValue).value })
        assertEquals(6, expected.rowCount("stock_event"))
        // Source rollup is trigger-maintained: today = 300 g/750 分 + 50 g/330 分.
        assertEquals(listOf(Triple(today.toString(), 350L, 1080L)), source.usageRows())
        val sourceHome = source.stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(350L, sourceHome.todayGrams)
        assertEquals(1080L, sourceHome.todayCostCents)
        assertEquals(350L, sourceHome.trend.totalUsageGrams)
        assertEquals(1080L, sourceHome.trend.totalUsageCostCents)

        val sourceRevisionBeforeExport = source.db.statsDao().currentRevision()
        val file = File(workDir, "showcase.mmbak")
        val exported = source.backup.exportTo(file, password.toCharArray()).getOrThrow()
        // Exporting is read-only: it neither changes user rows nor bumps the revision.
        assertEquals(sourceRevisionBeforeExport, source.db.statsDao().currentRevision())
        assertSnapshotsEqual(expected, source.snapshot())
        assertEquals(16, exported.schemaVersion)
        assertEquals(3, exported.count("inventory_item"))
        assertEquals(2, exported.count("consumption_log"))
        assertTrue("archive must contain header + ciphertext + 16-byte tag", file.length() > BackupFormat.HEADER_SIZE + 16)

        // Header is plaintext but authenticated; check its documented fields.
        val header = FileInputStream(file).use { input -> BackupHeader.parse(readHeaderBytes(input)) }
        assertEquals(BackupFormat.FORMAT_VERSION, header.formatVersion)
        assertEquals(16, header.schemaVersion)
        assertEquals(BackupFormat.KDF_PBKDF2_HMAC_SHA256, header.kdfId)
        assertEquals(120_000, header.iterations)
        assertEquals(16, header.salt.size)
        assertEquals(BackupFormat.CIPHER_AES_256_GCM, header.cipherId)
        assertEquals(12, header.iv.size)

        // Neither the passphrase nor plaintext rows appear in the file.
        val archiveBytes = file.readBytes()
        assertFalse(contains(archiveBytes, password.toByteArray(Charsets.UTF_8)))
        assertFalse(contains(archiveBytes, "首批备注".toByteArray(Charsets.UTF_8)))
        assertFalse(contains(archiveBytes, "拓竹".toByteArray(Charsets.UTF_8)))
        assertFalse(contains(archiveBytes, "MMPL".toByteArray(Charsets.UTF_8)))
        assertNoTempPlaintext()

        // Target already holds unrelated data and a rollup row of its own.
        val target = newInstance()
        val interferenceRollId = target.addInterferenceData()
        // An extra dictionary row that the restored backup does not contain;
        // the observed brands flow must drop it after the import invalidates Room.
        target.db.dictionaryDao().insertBrand(BrandEntity(name = "干扰品牌", code = "INT", sortOrder = 99))
        val staleUsage = target.usageRows()
        assertEquals(1, staleUsage.size)
        assertEquals(150L, staleUsage.single().second)
        assertNotNull(target.db.inventoryDao().find(interferenceRollId))
        val targetRevisionBefore = target.db.statsDao().currentRevision()!!

        // Observe Room flows BEFORE the import so the test proves invalidation
        // actually re-queries them (not just that a one-shot read sees new data).
        val revisionChannel = Channel<Long>(Channel.UNLIMITED)
        val brandChannel = Channel<List<BrandEntity>>(Channel.UNLIMITED)
        val revisionCollector = launch(Dispatchers.IO) {
            target.stats.observeRevision().collect { revisionChannel.send(it) }
        }
        val brandCollector = launch(Dispatchers.IO) {
            target.db.dictionaryDao().observeBrands().collect { brandChannel.send(it) }
        }
        val firstRevision = withTimeout(5_000) { revisionChannel.receive() }
        assertEquals(targetRevisionBefore, firstRevision)
        val brandsBefore = withTimeout(5_000) { brandChannel.receive() }
        assertEquals(6, brandsBefore.size)
        assertTrue(brandsBefore.any { it.name == "干扰品牌" })

        val restored = target.backup.importFrom(file, password.toCharArray()).getOrThrow()
        assertEquals(exported, restored)

        // 1) every user table was replaced with exactly the backup's rows.
        val actual = target.snapshot()
        assertSnapshotsEqual(expected, actual)
        // Schema v16: the append-only stock ledger (explicit ids + full history)
        // travelled verbatim, its guards are installed again and both databases
        // reconcile SUM(deltaGrams) against the live projection.
        assertEquals(6, actual.rowCount("stock_event"))
        assertEquals(source.db.stockEventDao().all(), target.db.stockEventDao().all())
        assertLedgerGuards(target.db.openHelper.readableDatabase)
        assertTrue("source ledger must reconcile", StockEventRepository(source.db).verify().ok)
        assertTrue("restored ledger must reconcile", StockEventRepository(target.db).verify().ok)
        // 2) the previous target data is gone.
        assertNull(target.db.inventoryDao().find(interferenceRollId))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM brand WHERE name = '干扰品牌' OR code = 'INT'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM spool_type WHERE code = 'OLD' OR name = '旧料盘'"))
        assertEquals(1L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM spool_type WHERE code = 'BKT'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM inventory_item WHERE note = '应被覆盖的旧数据'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM consumption_log WHERE detail = '旧的消耗'"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM purchase_record WHERE brandName = 'JAYO'"))
        // roll_color travelled with the backup and the old roll's colour row is gone.
        assertEquals(3L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM roll_color"))
        assertEquals(0L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM roll_color WHERE name = '黑'"))
        // Schema v15: every restored inventory / ledger / purchase row kept its
        // brand / type / subtype dictionary ids (all showcase names are seeded
        // dictionary entries, so none of them may come back null).
        val restoredDb = target.db.openHelper.readableDatabase
        for (table in listOf("inventory_item", "consumption_log", "purchase_record")) {
            assertEquals(
                "$table must carry restored dictionary ids",
                0L,
                scalar(restoredDb, "SELECT COUNT(*) FROM $table WHERE brandId IS NULL OR typeId IS NULL OR subtypeId IS NULL")
            )
            val idColumnIndexes = listOf("brandId", "typeId", "subtypeId").map { column ->
                expected.table(table)!!.columns.indexOfFirst { it.name == column }.also {
                    assertTrue("$table must expose $column in the live schema", it >= 0)
                }
            }
            fun idTriples(snapshot: BackupSnapshot): Map<List<BackupValue>, Int> =
                snapshot.table(table)!!.rows.map { row -> idColumnIndexes.map { row[it] } }.groupingBy { it }.eachCount()
            assertEquals("$table ids must match the source snapshot", idTriples(expected), idTriples(target.snapshot()))
        }
        assertEquals(
            "every restored roll_color row references its dictionary label by id",
            0L,
            scalar(
                target.db.openHelper.readableDatabase,
                "SELECT COUNT(*) FROM roll_color rc JOIN color_label c ON c.id = rc.colorLabelId " +
                    "WHERE c.name <> rc.name OR c.hex <> rc.hex"
            )
        )
        // 3) usage_daily was cleared and regenerated by the existing insert trigger.
        assertEquals(listOf(Triple(today.toString(), 350L, 1080L)), target.usageRows())
        assertEquals(source.usageRows(), target.usageRows())
        // 4) StatsRepository works against the restored database unchanged.
        val targetHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, today)
        assertEquals(sourceHome.todayGrams, targetHome.todayGrams)
        assertEquals(sourceHome.todayCostCents, targetHome.todayCostCents)
        assertEquals(sourceHome.trend.totalUsageGrams, targetHome.trend.totalUsageGrams)
        assertEquals(sourceHome.trend.totalUsageCostCents, targetHome.trend.totalUsageCostCents)
        assertEquals(sourceHome.trend.buckets.size, targetHome.trend.buckets.size)
        val bucket = targetHome.trend.buckets.last()
        val detail = target.stats.loadBucketUsage(bucket)
        assertEquals(350L, detail.usageGrams)
        assertEquals(1080L, detail.usageCostCents)
        assertEquals(2, detail.rows.size)
        val color = target.stats.loadColorDetail("红")
        assertNotNull(color)
        assertEquals(700L, color!!.remainingGrams)
        assertTrue("red stock comes from roll_color after restore", targetHome.trend.colorStocks.any { it.name == "红" && it.remainingGrams == 700L })
        assertTrue("blue stock comes from roll_color after restore", targetHome.trend.colorStocks.any { it.name == "蓝" && it.remainingGrams == 950L })
        assertTrue("interference colour row must be gone", targetHome.trend.colorStocks.none { it.name == "黑" })
        // 5) logical foreign keys are intact.
        assertLogicalForeignKeys(target)
        // 6) revision is local, monotonic and bumped (not restored from the backup).
        val revisionAfter = target.db.statsDao().currentRevision()!!
        assertTrue("revision must advance across a restore", revisionAfter > firstRevision)
        // 7) Room InvalidationTracker refreshed the flows observed since before the restore.
        var latestRevision = firstRevision
        withTimeout(5_000) { while (latestRevision <= firstRevision) latestRevision = revisionChannel.receive() }
        assertEquals(revisionAfter, latestRevision)
        var brandsAfter = brandsBefore
        withTimeout(5_000) {
            while (brandsAfter.any { it.name == "干扰品牌" }) {
                brandsAfter = brandChannel.receive()
            }
        }
        assertEquals(5, brandsAfter.size)
        revisionCollector.cancelAndJoin()
        brandCollector.cancelAndJoin()

        // 8) The restored database is fully usable: it can be exported again and
        //    that second-generation backup restores identically in a third DB.
        assertNoTempPlaintext()
        val secondFile = File(workDir, "showcase-second.mmbak")
        target.backup.exportTo(secondFile, password.toCharArray()).getOrThrow()
        val third = newInstance()
        third.backup.importFrom(secondFile, password.toCharArray()).getOrThrow()
        assertSnapshotsEqual(expected, third.snapshot())
        assertEquals(source.usageRows(), third.usageRows())
        assertLogicalForeignKeys(third)
    }

    @Test
    fun wrongPasswordTamperedTruncatedAndForeignFilesNeverModifyExistingData() = runBlocking {
        val source = newInstance()
        source.seedShowcase()
        val validFile = File(workDir, "valid.mmbak")
        source.backup.exportTo(validFile, password.toCharArray()).getOrThrow()
        val validBytes = validFile.readBytes()

        val target = newInstance()
        val interferenceId = target.addInterferenceData()
        val baseline = target.snapshot()
        val baselineRevision = target.db.statsDao().currentRevision()
        val baselineUsage = target.usageRows()

        suspend fun assertUntouched(label: String, result: Result<BackupSummary>, verify: (Throwable) -> Unit) {
            val error = result.exceptionOrNull()
            assertNotNull("$label must fail", error)
            assertTrue("$label must surface a BackupException, got $error", error is BackupException)
            verify(error!!)
            assertFalse("$label must not claim success", result.isSuccess)
            assertSnapshotsEqual(baseline, target.snapshot())
            assertEquals("$label must not bump the revision", baselineRevision, target.db.statsDao().currentRevision())
            assertEquals("$label must not change usage_daily", baselineUsage, target.usageRows())
            assertNoTempPlaintext()
        }

        // 1) wrong passphrase of valid length → generic authentication failure.
        assertUntouched(
            "wrong passphrase",
            target.backup.importFrom(validFile, "wrong-horse-battery-2026".toCharArray())
        ) { assertTrue(it is BackupException.WrongPasswordOrTampered) }

        // 2) too-short passphrase is rejected before any I/O.
        assertUntouched("short passphrase", target.backup.importFrom(validFile, "short".toCharArray())) {
            assertTrue(it is BackupException.PasswordTooShort)
        }

        // 3) tampered ciphertext body.
        assertUntouched(
            "tampered ciphertext",
            target.backup.importFrom(
                file("tampered-body.mmbak", validBytes.copyOf().also { it[BackupFormat.HEADER_SIZE + 20] = (it[BackupFormat.HEADER_SIZE + 20].toInt() xor 1).toByte() }),
                password.toCharArray()
            )
        ) { assertTrue(it is BackupException.WrongPasswordOrTampered) }

        // 4) tampered GCM tag (last byte).
        assertUntouched(
            "tampered tag",
            target.backup.importFrom(
                file("tampered-tag.mmbak", validBytes.copyOf().also { it[it.size - 1] = (it[it.size - 1].toInt() xor 1).toByte() }),
                password.toCharArray()
            )
        ) { assertTrue(it is BackupException.WrongPasswordOrTampered) }

        // 5) tampered salt / IV inside the authenticated header.
        assertUntouched(
            "tampered salt",
            target.backup.importFrom(
                file("tampered-salt.mmbak", validBytes.copyOf().also { it[20] = (it[20].toInt() xor 1).toByte() }),
                password.toCharArray()
            )
        ) { assertTrue(it is BackupException.WrongPasswordOrTampered) }
        assertUntouched(
            "tampered iv",
            target.backup.importFrom(
                file("tampered-iv.mmbak", validBytes.copyOf().also { it[38] = (it[38].toInt() xor 1).toByte() }),
                password.toCharArray()
            )
        ) { assertTrue(it is BackupException.WrongPasswordOrTampered) }

        // 6) tampered schema version in the header → explicit version error.
        assertUntouched(
            "tampered schema header",
            target.backup.importFrom(
                file("tampered-schema.mmbak", validBytes.copyOf().also { ByteBuffer.wrap(it).putInt(10, 17) }),
                password.toCharArray()
            )
        ) { error ->
            assertTrue(error is BackupException.SchemaMismatch)
            assertTrue(error.message!!.contains("v17"))
            assertTrue(error.message!!.contains("v16"))
        }

        // 7) truncated ciphertext / header-only file.
        assertUntouched("truncated file", target.backup.importFrom(file("truncated.mmbak", validBytes.copyOf(validBytes.size - 5)), password.toCharArray())) {
            assertTrue(it is BackupException.WrongPasswordOrTampered)
        }
        assertUntouched("header only", target.backup.importFrom(file("header-only.mmbak", validBytes.copyOf(BackupFormat.HEADER_SIZE)), password.toCharArray())) {
            assertTrue(it is BackupException.WrongPasswordOrTampered)
        }

        // 8) a non-backup file selected through the "any file" picker.
        assertUntouched("plain text file", target.backup.importFrom(file("notes.txt", "definitely not an mmbak file".toByteArray()), password.toCharArray())) {
            assertTrue(it is BackupException.NotABackupFile)
        }

        // 9) genuinely encrypted archives produced outside the supported range
        //    (schema 12 below the oldest migrated backup, schema 17 newer than
        //    this app) are both rejected before decrypt. Historical schemas
        //    13–15 are accepted and upgraded only after GCM authentication
        //    (end-to-end coverage in LegacyBackupRestoreTest).
        val oldSchema = File(workDir, "schema12.mmbak")
        FileOutputStream(oldSchema).use { out ->
            BackupArchive.write(source.snapshot().copy(schemaVersion = 12), password.toCharArray(), out)
        }
        assertUntouched("archive for schema 12", target.backup.importFrom(oldSchema, password.toCharArray())) {
            assertTrue(it is BackupException.SchemaMismatch)
            assertTrue(it.message!!.contains("v12"))
            assertTrue(it.message!!.contains("v16"))
            assertEquals(12, (it as BackupException.SchemaMismatch).backupSchema)
            assertEquals(16, it.currentSchema)
        }
        val foreignSchema = File(workDir, "schema17.mmbak")
        FileOutputStream(foreignSchema).use { out ->
            BackupArchive.write(source.snapshot().copy(schemaVersion = 17), password.toCharArray(), out)
        }
        assertUntouched("archive for schema 17", target.backup.importFrom(foreignSchema, password.toCharArray())) {
            assertTrue(it is BackupException.SchemaMismatch)
            assertEquals(17, (it as BackupException.SchemaMismatch).backupSchema)
            assertEquals(16, it.currentSchema)
        }

        // 10) authentic archive whose logical structure does not match the live schema.
        val good = source.snapshot()
        val missingTable = File(workDir, "missing-table.mmbak")
        FileOutputStream(missingTable).use { out ->
            BackupArchive.write(good.copy(tables = good.tables.drop(1)), password.toCharArray(), out)
        }
        assertUntouched("archive missing a table", target.backup.importFrom(missingTable, password.toCharArray())) {
            assertTrue(it is BackupException.Corrupted)
        }
        val wrongColumns = File(workDir, "wrong-columns.mmbak")
        FileOutputStream(wrongColumns).use { out ->
            val renamed = good.tables.map { table ->
                if (table.name == "brand") table.copy(columns = table.columns.map { if (it.name == "sortOrder") it.copy(declaredType = "TEXT") else it }) else table
            }
            BackupArchive.write(good.copy(tables = renamed), password.toCharArray(), out)
        }
        assertUntouched("archive with altered column metadata", target.backup.importFrom(wrongColumns, password.toCharArray())) {
            assertTrue(it is BackupException.Corrupted)
        }

        // 11) Sanity: the untouched original data is still fully usable and the
        //     valid archive still imports successfully afterwards.
        assertLogicalForeignKeys(target)
        assertNotNull(target.db.inventoryDao().find(interferenceId))
        val success = target.backup.importFrom(validFile, password.toCharArray()).getOrThrow()
        assertEquals(3, success.count("inventory_item"))
        // Revision is local state and not part of the snapshot; all user tables must match.
        assertSnapshotsEqual(expected = good, actual = target.snapshot())
        assertNull(target.db.inventoryDao().find(interferenceId))
    }

    @Test
    fun constraintFailureInsideRestoreTransactionRollsBackEverything() = runBlocking {
        val source = newInstance()
        source.seedShowcase()

        val target = newInstance()
        val sentinelRollId = target.addInterferenceData()
        val baseline = target.snapshot()
        val baselineRevision = target.db.statsDao().currentRevision()
        val baselineUsage = target.usageRows()
        val baselineHome = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        val baselineRollColors = target.db.rollColorDao().all()
        assertEquals(1, baselineRollColors.size)
        assertEquals("黑", baselineRollColors.single().name)

        // Structurally valid snapshot that violates a SQLite constraint halfway:
        // a duplicate primary key in `brand`. `brand` is inserted FIRST, after
        // all old rows of every table have already been deleted inside the
        // transaction, so only a real rollback can restore the old data.
        val good = source.snapshot()
        val brands = good.table("brand")!!
        val duplicateBrand = good.copy(
            tables = good.tables.map { table ->
                if (table.name == "brand") table.copy(rows = brands.rows + listOf(brands.rows.first())) else table
            }
        )
        val brokenFile = File(workDir, "duplicate-primary-key.mmbak")
        FileOutputStream(brokenFile).use { out ->
            BackupArchive.write(duplicateBrand, password.toCharArray(), out)
        }

        val result = target.backup.importFrom(brokenFile, password.toCharArray())
        val error = result.exceptionOrNull()
        assertTrue("expected RestoreFailed, got $error", error is BackupException.RestoreFailed)
        assertTrue("rollback should be reported to the user", error!!.message!!.contains("回滚"))
        assertNull(result.getOrNull())

        // Everything is exactly as it was before the failed import.
        assertSnapshotsEqual(baseline, target.snapshot())
        assertEquals(baselineRevision, target.db.statsDao().currentRevision())
        assertEquals(baselineUsage, target.usageRows())
        assertEquals("failed restore must roll back roll_color", baselineRollColors, target.db.rollColorDao().all())
        val homeAfter = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertEquals(baselineHome.todayGrams, homeAfter.todayGrams)
        assertEquals(baselineHome.todayCostCents, homeAfter.todayCostCents)
        assertLogicalForeignKeys(target)
        // v16: the mid-restore constraint failure rolled back the guard DROP as
        // well: the old append-only ledger and both BEFORE triggers are intact.
        assertEquals("failed restore must roll back stock_event", baseline.table("stock_event")!!.rows, target.snapshot().table("stock_event")!!.rows)
        assertLedgerGuards(target.db.openHelper.readableDatabase)
        val survivingEventId = (baseline.table("stock_event")!!.rows.first()[0] as BackupValue.IntegerValue).value
        assertStockEventRowImmutable(target.db.openHelper.readableDatabase, survivingEventId)
        assertTrue(StockEventRepository(target.db).verify().ok)
        assertNoTempPlaintext()

        // The same database is still writable and exportable afterwards; the
        // sentinel roll still carries the state that existed before the failed import.
        val sentinelAfter = target.db.inventoryDao().find(sentinelRollId)
        assertNotNull(sentinelAfter)
        assertEquals(600, sentinelAfter!!.remainingGrams)
        val afterFile = File(workDir, "after-rollback.mmbak")
        target.backup.exportTo(afterFile, password.toCharArray()).getOrThrow()
        val reimported = newInstance()
        reimported.backup.importFrom(afterFile, password.toCharArray()).getOrThrow()
        assertSnapshotsEqual(baseline, reimported.snapshot())
    }

    @Test
    fun exportWaitingOnAnOpenWriteTransactionOnlySeesCommittedState() = runBlocking {
        val source = newInstance()
        val rollId = source.addRolls(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 1, totalPriceCents = 2500, note = "并发测试"
        ).single()
        val today = LocalDate.now().toString()
        assertEquals(1000, source.db.inventoryDao().find(rollId)!!.remainingGrams)

        // A writer holds the Room/SQLite transaction open: both the stock update
        // and the ledger insert are written but NOT committed yet.
        val writerEntered = CountDownLatch(1)
        val releaseWriter = CountDownLatch(1)
        val writer = async(Dispatchers.IO) {
            source.db.runInTransaction(Runnable {
                val db = source.db.openHelper.writableDatabase
                db.execSQL(
                    "UPDATE inventory_item SET remainingGrams = ?, status = ?, version = version + 1 WHERE id = ?",
                    arrayOf<Any?>(900, "IN_USE", rollId)
                )
                db.execSQL(
                    "INSERT INTO consumption_log (itemId, occurredAt, kind, gramsDelta, remainingAfter, " +
                        "unitWeightGrams, unitPriceCents, brandName, typeName, subtypeName, colorName, detail, businessDate) " +
                        "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    arrayOf<Any?>(rollId, System.currentTimeMillis(), "CONSUME", -100, 900, 1000, 2500, "拓竹", "PLA", "Basic", "红", "并发写入", today)
                )
                writerEntered.countDown()
                releaseWriter.await(10, TimeUnit.SECONDS)
            })
        }
        assertTrue("writer transaction did not start", writerEntered.await(5, TimeUnit.SECONDS))

        val exportFile = File(workDir, "concurrent.mmbak")
        val exportDeferred = async(Dispatchers.IO) {
            source.backup.exportTo(exportFile, password.toCharArray())
        }
        // Give the export coroutine ample time to reach the Room transaction.
        // It must block behind the open write transaction instead of reading
        // the half-applied state (updated stock WITHOUT its ledger row).
        delay(500)
        assertFalse(
            "export completed while the writer transaction was still open — it may have read uncommitted/half state",
            exportDeferred.isCompleted
        )
        assertFalse("no partial file may be published before the snapshot is read", exportFile.exists())

        releaseWriter.countDown()
        writer.await()
        val summary = exportDeferred.await().getOrThrow()
        assertEquals(1, summary.count("inventory_item"))
        assertEquals(1, summary.count("consumption_log"))

        // Import the concurrent backup into a fresh instance: both writes from
        // the writer transaction are present, never only one of them.
        val target = newInstance()
        target.backup.importFrom(exportFile, password.toCharArray()).getOrThrow()
        val restoredItem = target.db.inventoryDao().find(rollId)!!
        assertEquals(
            "roll_color is restored together with the concurrently written inventory",
            listOf("红"),
            target.db.rollColorDao().forItem(rollId).map { it.name }
        )
        val logs = target.db.consumptionLogDao().all()
        assertEquals(900, restoredItem.remainingGrams)
        assertEquals(1L, restoredItem.version)
        assertEquals(1, logs.size)
        assertEquals(-100, logs.single().gramsDelta)
        assertEquals(900, logs.single().remainingAfter)
        assertEquals(restoredItem.remainingGrams, 1000 + logs.single().gramsDelta)
        // usage_daily was regenerated on import: 100 g → 250 分.
        assertEquals(listOf(Triple(today, 100L, 250L)), target.usageRows())
        assertLogicalForeignKeys(target)
    }

    @Test
    fun rollColorRowsIncludingMultiColorAndCustomColorsTravelWithBackup() = runBlocking {
        val source = newInstance()
        val redId = source.addRolls(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorCode = "RD", colorHex = "#E53935", colorHexes = "#E53935",
            unitWeightGrams = 1000, rollCount = 1, totalPriceCents = 2500
        ).single()
        val multiId = source.addRolls(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Silk",
            colorName = "红/金", colorCode = "", colorHex = "#E53935", colorHexes = "#E53935|#D4AF37",
            unitWeightGrams = 500, rollCount = 1, totalPriceCents = 1200
        ).single()
        val customId = source.addRolls(
            brandName = "拓竹", brandCode = "BAM", typeName = "PLA", subtypeName = "Basic",
            colorName = "梦蓝", colorCode = "", colorHex = "#123456", colorHexes = "#123456",
            unitWeightGrams = 800, rollCount = 1, totalPriceCents = 1600
        ).single()

        val colors = source.db.dictionaryDao().getColors()
        val redLabelId = colors.single { it.name == "红" }.id
        val goldLabelId = colors.single { it.name == "金" }.id
        // 1 (红) + 2 (红/金) + 1 (custom 梦蓝) rows in the normalised child table.
        assertEquals(4, source.snapshot().rowCount("roll_color"))

        val file = File(workDir, "roll-colors.mmbak")
        val exported = source.backup.exportTo(file, password.toCharArray()).getOrThrow()
        assertEquals(16, exported.schemaVersion)
        assertEquals(4, exported.count("roll_color"))
        assertEquals(3, exported.count("inventory_item"))

        val target = newInstance()
        target.addInterferenceData()
        target.backup.importFrom(file, password.toCharArray()).getOrThrow()
        assertSnapshotsEqual(source.snapshot(), target.snapshot())
        assertLogicalForeignKeys(target)

        val restored = target.db.rollColorDao()
        assertEquals(4, restored.all().size)
        val redRows = restored.forItem(redId)
        assertEquals(listOf(0), redRows.map { it.position })
        assertEquals(listOf("红"), redRows.map { it.name })
        assertEquals(listOf("#E53935"), redRows.map { it.hex })
        assertEquals(listOf(redLabelId), redRows.map { it.colorLabelId })

        val multiRows = restored.forItem(multiId)
        assertEquals(listOf(0, 1), multiRows.map { it.position })
        assertEquals(listOf("红", "金"), multiRows.map { it.name })
        assertEquals(listOf("#E53935", "#D4AF37"), multiRows.map { it.hex })
        assertEquals(listOf(redLabelId, goldLabelId), multiRows.map { it.colorLabelId })

        val customRow = restored.forItem(customId).single()
        assertEquals(0, customRow.position)
        assertEquals("梦蓝", customRow.name)
        assertEquals("#123456", customRow.hex)
        assertNull("custom colours stay unlinked after restore", customRow.colorLabelId)

        // Colour stock is rebuilt from the restored roll_color rows: single-colour
        // rolls count, the 红/金 roll contributes to no colour stock.
        val home = target.stats.loadHome(StatsRange.LAST_7_DAYS, LocalDate.now())
        assertEquals(setOf("红", "梦蓝"), home.trend.colorStocks.map { it.name }.toSet())
        assertEquals(1000L, home.trend.colorStocks.single { it.name == "红" }.remainingGrams)
        assertEquals(800L, home.trend.colorStocks.single { it.name == "梦蓝" }.remainingGrams)
        assertNull("multi-colour roll is not part of 金 stock", target.stats.loadColorDetail("金"))
        val redDetail = target.stats.loadColorDetail("红")
        assertNotNull(redDetail)
        assertEquals(1, redDetail!!.rolls)
        assertEquals(listOf(redId), redDetail.items.map { it.itemId })

        // The consume quick-pick also reads roll_color: multi-colour stays one
        // group with both swatches and exact-match filter semantics.
        val consume = ConsumeQueryRepository(target.db)
        val options = consume.colorOptions(ConsumeFilter())
        assertEquals(mapOf("红" to 1, "红/金" to 1, "梦蓝" to 1), options.associate { it.label to it.count })
        assertEquals(listOf("#E53935", "#D4AF37"), options.single { it.label == "红/金" }.hexes)
        assertEquals(listOf("#123456"), options.single { it.label == "梦蓝" }.hexes)
        assertEquals(1, consume.countCandidates(ConsumeFilter(color = "红/金")))
        assertEquals(0, consume.countCandidates(ConsumeFilter(color = "金")))
        assertEquals(redId, consume.candidateRolls(ConsumeFilter(color = "红"), 100).single().item.id)
    }

    @Test
    fun importFromFileUriReadsThroughContentResolverLikeOpenDocument() = runBlocking {
        val source = newInstance()
        source.seedShowcase()
        val file = File(workDir, "uri-source.mmbak")
        source.backup.exportTo(file, password.toCharArray()).getOrThrow()

        val target = newInstance()
        target.addInterferenceData()
        // OpenDocument hands us a content URI; file:// URIs go through the same
        // ContentResolver.openInputStream code path used by BackupManager.importFrom(uri).
        val result = target.backup.importFrom(Uri.fromFile(file), password.toCharArray())
        val summary = result.getOrThrow()
        assertEquals(3, summary.count("inventory_item"))
        assertSnapshotsEqual(source.snapshot(), target.snapshot())
        assertEquals(source.usageRows(), target.usageRows())
        assertNoTempPlaintext()
    }

    // ------------------------------------------------- v16 ledger backup tests

    @Test
    fun stockEventLedgerSurvivesRestoreRebuildsGuardsAndRejectsTamperedEventRows() = runBlocking {
        val source = newInstance()
        source.seedShowcase()
        val good = source.snapshot()
        val expectedEvents = source.db.stockEventDao().all()
        assertEquals(13, good.tables.size)
        assertEquals(6, expectedEvents.size)
        assertEquals(
            listOf("INBOUND", "INBOUND", "INBOUND", "CONSUME", "ADJUST", "CONSUME"),
            expectedEvents.map { it.eventType }
        )
        assertEquals(listOf(1000, 500, 500, -200, -100, -50), expectedEvents.map { it.deltaGrams })
        assertEquals(listOf(1000, 500, 500, 800, 700, 450), expectedEvents.map { it.remainingAfter })
        assertTrue(StockEventRepository(source.db).verify().ok)
        assertLedgerGuards(source.db.openHelper.readableDatabase)

        val file = File(workDir, "ledger.mmbak")
        val exported = source.backup.exportTo(file, password.toCharArray()).getOrThrow()
        assertEquals(16, exported.schemaVersion)
        assertEquals(6, exported.count("stock_event"))

        // The target already has its own ledger (one INBOUND + one CONSUME). Clearing
        // it during import must work although BEFORE DELETE aborts outside restore.
        val target = newInstance()
        val interferenceRollId = target.addInterferenceData()
        assertEquals(2, target.db.stockEventDao().count())
        target.backup.importFrom(file, password.toCharArray()).getOrThrow()

        // Row-by-row equality incl. explicit id, itemId, type, delta, remaining,
        // status, occurredAt / businessDate, snapshots and referenceLogId.
        val restoredEvents = target.db.stockEventDao().all()
        assertEquals(expectedEvents, restoredEvents)
        assertEquals(
            expectedEvents.map { listOf(it.id, it.itemId, it.eventType, it.deltaGrams, it.remainingAfter, it.occurredAt) },
            restoredEvents.map { listOf(it.id, it.itemId, it.eventType, it.deltaGrams, it.remainingAfter, it.occurredAt) }
        )
        assertNull(target.db.inventoryDao().find(interferenceRollId))
        assertTrue("old target ledger events must be gone", restoredEvents.none { it.itemId == interferenceRollId })
        assertEquals(6L, scalar(target.db.openHelper.readableDatabase, "SELECT COUNT(*) FROM stock_event"))
        assertTrue(StockEventRepository(target.db).verify().ok)

        // Both guards exist again after the restore; direct UPDATE / DELETE are
        // aborted and every restored row is still intact.
        val restoredDb = target.db.openHelper.readableDatabase
        assertLedgerGuards(restoredDb)
        for (event in restoredEvents) assertStockEventRowImmutable(restoredDb, event.id)
        assertEquals(expectedEvents, target.db.stockEventDao().all())

        // The restored database is still appendable: a new NOTE event for an active
        // roll gets the next autoincrement id (describing its current projection),
        // and AUTOINCREMENT keeps counting past the restored explicit ids.
        val ledger = StockEventRepository(target.db)
        val nextId = restoredEvents.maxOf { it.id } + 1
        val rollId = restoredEvents.first { it.eventType == "CONSUME" }.itemId
        val liveItem = target.db.inventoryDao().find(rollId)!!
        val appendedAt = System.currentTimeMillis()
        val appendedId = target.db.stockEventDao().insert(
            StockEventEntity(
                itemId = liveItem.id,
                ticketNo = liveItem.ticketNo,
                eventType = "NOTE",
                occurredAt = appendedAt,
                businessDate = LocalDate.now().toString(),
                deltaGrams = 0,
                remainingAfter = liveItem.remainingGrams,
                statusAfter = liveItem.status,
                unitWeightGrams = liveItem.unitWeightGrams,
                unitPriceCents = liveItem.unitPriceCents,
                brandName = liveItem.brandName,
                typeName = liveItem.typeName,
                subtypeName = liveItem.subtypeName,
                brandId = liveItem.brandId,
                typeId = liveItem.typeId,
                subtypeId = liveItem.subtypeId,
                colorName = liveItem.colorName,
                colorHex = liveItem.colorHex,
                colorHexes = liveItem.colorHexes,
                note = liveItem.note,
                detail = "恢复后追加"
            )
        )
        assertEquals(nextId, appendedId)
        val appended = ledger.latestEvent(rollId)!!
        assertEquals("NOTE", appended.eventType)
        assertEquals("恢复后追加", appended.detail)
        assertEquals(liveItem.remainingGrams, appended.remainingAfter)
        assertEquals(liveItem.status, appended.statusAfter)
        assertEquals(7, ledger.count())
        val ghostIn = target.db.stockEventDao().insert(
            StockEventEntity(
                itemId = "post-restore-history",
                eventType = "INBOUND",
                occurredAt = appendedAt,
                businessDate = LocalDate.now().toString(),
                deltaGrams = 10,
                remainingAfter = 10,
                statusAfter = "UNOPENED"
            )
        )
        assertEquals(nextId + 1, ghostIn)
        val ghostOut = target.db.stockEventDao().insert(
            StockEventEntity(
                itemId = "post-restore-history",
                eventType = "DELETE",
                occurredAt = appendedAt,
                businessDate = LocalDate.now().toString(),
                deltaGrams = -10,
                remainingAfter = 0,
                statusAfter = "DELETED"
            )
        )
        assertEquals(nextId + 2, ghostOut)
        val appendedVerification = ledger.verify()
        assertTrue(
            "ledger must stay reconciled after post-restore appends: ${appendedVerification.mismatches}",
            appendedVerification.ok
        )

        // Malicious / damaged ledger payloads are rejected by the EXISTING payload
        // machinery before the live database is touched:
        // 1) a stock_event row with the wrong width fails structural validation.
        val shortRow = good.copy(
            tables = good.tables.map { table ->
                if (table.name == "stock_event") table.copy(rows = table.rows.map { it.dropLast(1) }) else table
            }
        )
        assertTrue(
            "row width mismatch must be rejected by snapshot validation",
            runCatching { shortRow.validate() }.exceptionOrNull() is IllegalArgumentException
        )
        assertTrue(
            "row width mismatch must be rejected before encryption",
            runCatching { BackupPayload.encode(shortRow) }.exceptionOrNull() is IllegalArgumentException
        )
        val wideRow = good.copy(
            tables = good.tables.map { table ->
                if (table.name == "stock_event") table.copy(rows = table.rows + listOf(table.rows.first() + BackupValue.Null)) else table
            }
        )
        assertTrue(runCatching { wideRow.validate() }.exceptionOrNull() is IllegalArgumentException)

        // 2) an authentic archive whose stock_event column metadata (declared type)
        //    was tampered with is rejected by LogicalBackup.restore's live-schema
        //    comparison; the target snapshot, revision and guards stay untouched.
        val baseline = target.snapshot()
        val baselineRevision = target.db.statsDao().currentRevision()
        val alteredLedgerColumns = good.copy(
            tables = good.tables.map { table ->
                if (table.name == "stock_event") {
                    table.copy(columns = table.columns.map { if (it.name == "deltaGrams") it.copy(declaredType = "TEXT") else it })
                } else {
                    table
                }
            }
        )
        val tamperedFile = File(workDir, "tampered-stock-event-columns.mmbak")
        FileOutputStream(tamperedFile).use { out ->
            BackupArchive.write(alteredLedgerColumns, password.toCharArray(), out)
        }
        val tamperedResult = target.backup.importFrom(tamperedFile, password.toCharArray())
        val tamperedError = tamperedResult.exceptionOrNull()
        assertTrue(
            "tampered event metadata must be rejected as Corrupted, got $tamperedError",
            tamperedError is BackupException.Corrupted
        )
        assertSnapshotsEqual(baseline, target.snapshot())
        assertEquals(baselineRevision, target.db.statsDao().currentRevision())
        assertLedgerGuards(target.db.openHelper.readableDatabase)
        assertStockEventRowImmutable(target.db.openHelper.readableDatabase, appendedId)
    }
}
