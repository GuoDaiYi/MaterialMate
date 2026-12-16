package com.materialmate.app.data.backup

import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.repository.RollColorRows
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.StockEventLedger
import com.materialmate.app.domain.StockLedgerEntry
import com.materialmate.app.domain.StockLedgerProjection
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.time.ZoneId

/**
 * Pure-JVM tests for the historical backup upgrade path: strict v13/v14/v15
 * profile validation, dictionary-id backfill, roll_color reconstruction,
 * opening stock-event generation, archive/payload integration and all
 * security gates that must remain intact.
 */
class LegacyBackupMigratorTest {

    @get:Rule
    val temporaryFolder = TemporaryFolder()

    @After
    fun noTempPlaintextLeftBehind() {
        // The archive reader must never leave a decrypted payload behind.
        assertEquals(0, tempDirectory.listFiles()?.size ?: 0)
    }

    private val tempDirectory: File by lazy { temporaryFolder.newFolder("legacy-decrypted") }

    private val utc = ZoneId.of("UTC")

    // ------------------------------------------------------------ helpers

    private fun textAt(row: List<BackupValue>, index: Int): String =
        (row[index] as BackupValue.TextValue).value

    private fun longAt(row: List<BackupValue>, index: Int): Long =
        (row[index] as BackupValue.IntegerValue).value

    private fun nullableLongAt(row: List<BackupValue>, index: Int): Long? = when (val value = row[index]) {
        BackupValue.Null -> null
        is BackupValue.IntegerValue -> value.value
        else -> throw AssertionError("expected INTEGER/NULL at $index, got ${value::class.simpleName}")
    }

    private fun rows(snapshot: BackupSnapshot, table: String): List<List<BackupValue>> =
        snapshot.table(table)?.rows ?: throw AssertionError("missing table $table")

    private fun idsOf(row: List<BackupValue>, start: Int): List<Long?> =
        listOf(nullableLongAt(row, start), nullableLongAt(row, start + 1), nullableLongAt(row, start + 2))

    private fun inventoryIds(snapshot: BackupSnapshot): Map<String, List<Long?>> =
        rows(snapshot, "inventory_item").associate { row ->
            textAt(row, 0) to idsOf(row, 18)
        }

    private fun logIds(snapshot: BackupSnapshot): Map<Long, List<Long?>> =
        rows(snapshot, "consumption_log").associate { row ->
            longAt(row, 0) to idsOf(row, 14)
        }

    private fun purchaseIds(snapshot: BackupSnapshot): Map<String, List<Long?>> =
        rows(snapshot, "purchase_record").associate { row ->
            textAt(row, 0) to idsOf(row, 11)
        }

    private fun rollColorTuple(row: List<BackupValue>): List<Any?> =
        listOf(textAt(row, 0), longAt(row, 1), textAt(row, 2), textAt(row, 3), nullableLongAt(row, 4))

    private fun plain(row: List<BackupValue>): List<Any?> = row.map { value ->
        when (value) {
            BackupValue.Null -> null
            is BackupValue.IntegerValue -> value.value
            is BackupValue.RealValue -> value.value
            is BackupValue.TextValue -> value.value
            is BackupValue.BlobValue -> value.value.toList()
        }
    }

    private fun eventTuple(row: List<BackupValue>): Map<String, Any?> = mapOf(
        "id" to longAt(row, 0),
        "itemId" to textAt(row, 1),
        "ticketNo" to textAt(row, 2),
        "eventType" to textAt(row, 3),
        "occurredAt" to longAt(row, 4),
        "businessDate" to textAt(row, 5),
        "deltaGrams" to longAt(row, 6),
        "remainingAfter" to longAt(row, 7),
        "statusAfter" to textAt(row, 8),
        "unitWeightGrams" to longAt(row, 9),
        "unitPriceCents" to longAt(row, 10),
        "brandName" to textAt(row, 11),
        "typeName" to textAt(row, 12),
        "subtypeName" to textAt(row, 13),
        "brandId" to nullableLongAt(row, 14),
        "typeId" to nullableLongAt(row, 15),
        "subtypeId" to nullableLongAt(row, 16),
        "colorName" to textAt(row, 17),
        "colorHex" to textAt(row, 18),
        "colorHexes" to textAt(row, 19),
        "note" to textAt(row, 20),
        "detail" to textAt(row, 21),
        "referenceLogId" to nullableLongAt(row, 22)
    )

    private fun assertMatchesCurrentShape(upgraded: BackupSnapshot) {
        upgraded.validate()
        assertEquals(16, upgraded.schemaVersion)
        val currentColumns = BackupTestData.currentTableColumns()
        assertEquals(LogicalBackupTableOrder.names, upgraded.tables.map { it.name })
        assertEquals(13, upgraded.tables.size)
        assertEquals(LogicalBackupTableOrder.names.toSet(), currentColumns.keys)
        for (name in LogicalBackupTableOrder.names) {
            val table = upgraded.table(name)!!
            val expectedColumns = currentColumns.getValue(name)
            assertEquals("table name", name, table.name)
            assertEquals("columns of $name", expectedColumns, table.columns)
            assertTrue("rows of $name must respect the payload cap", table.rows.size <= BackupPayload.MAX_ROWS_PER_TABLE)
            for (row in table.rows) assertEquals("row width of $name", expectedColumns.size, row.size)
        }
    }

    /** Reconciles the upgraded stock ledger with the pure domain rules. */
    private fun assertLedgerReconciles(upgraded: BackupSnapshot) {
        val projections = rows(upgraded, "inventory_item").map { row ->
            StockLedgerProjection(itemId = textAt(row, 0), remainingGrams = longAt(row, 9).toInt(), status = textAt(row, 13))
        }
        val entries = rows(upgraded, "stock_event").map { row ->
            StockLedgerEntry(
                id = longAt(row, 0),
                itemId = textAt(row, 1),
                eventType = textAt(row, 3),
                deltaGrams = longAt(row, 6).toInt(),
                remainingAfter = longAt(row, 7).toInt(),
                statusAfter = textAt(row, 8)
            )
        }
        val verification = StockEventLedger.verify(projections, entries)
        assertTrue("upgraded ledger must reconcile: ${verification.mismatches}", verification.ok)
        assertEquals(projections.size, verification.activeItems)
        assertEquals(0, verification.deletedItems)
        assertEquals("exactly one opening event per remaining roll", projections.size, verification.eventCount)
        for (projection in projections) {
            val sum = entries.filter { it.itemId == projection.itemId }.sumOf { it.deltaGrams.toLong() }
            assertEquals("SUM(deltaGrams) == remaining for ${projection.itemId}", projection.remainingGrams.toLong(), sum)
        }
    }

    // ------------------------------------------------------------ happy paths

    @Test
    fun schema13UpgradesToCurrentProfileBackfillsIdsAndRebuildsRollColorsAndOpeningEvents() {
        val legacy = BackupTestData.legacyShowcaseSnapshot(13)
        assertEquals(11, legacy.tables.size)
        assertNull(legacy.table("roll_color"))
        assertNull(legacy.table("stock_event"))
        for (table in listOf("inventory_item", "consumption_log", "purchase_record")) {
            assertTrue("${table} had no id columns in v13", legacy.table(table)!!.columns.none { it.name in setOf("brandId", "typeId", "subtypeId") })
        }

        val upgraded = LegacyBackupMigrator.upgrade(legacy, utc)
        assertMatchesCurrentShape(upgraded)
        assertEquals(LogicalBackupTableOrder.names, upgraded.tables.map { it.name })

        // Every dictionary / spool row is carried over verbatim and in order.
        for (name in listOf("brand", "material_type", "material_subtype", "color_label", "weight_preset", "spool_type", "spool", "spool_sequence")) {
            assertEquals("$name rows must be preserved", legacy.table(name)!!.rows, upgraded.table(name)!!.rows)
        }
        assertNull(upgraded.table("usage_daily"))
        assertNull(upgraded.table("data_revision"))

        // Inventory rows preserve all their old values (including padded raw names/notes/status).
        val oldInventory = rows(legacy, "inventory_item")
        val newInventory = rows(upgraded, "inventory_item")
        assertEquals(5, newInventory.size)
        for (index in oldInventory.indices) {
            assertEquals("old inventory prefix row $index", oldInventory[index], newInventory[index].take(18))
            assertEquals(21, newInventory[index].size)
        }

        // Trimmed + case-insensitive dictionary resolution; unknown/blank -> NULL.
        assertEquals(
            mapOf(
                "roll-red" to listOf(1L, 10L, 100L),
                "roll-multi" to listOf(1L, 10L, 300L),
                "roll-custom" to listOf(1L, 10L, 100L),
                "roll-unknown" to listOf(null, 10L, null),
                "roll-discarded" to listOf(2L, 20L, 200L)
            ),
            inventoryIds(upgraded)
        )
        // Original snapshot text is kept verbatim; only the new id columns were appended.
        assertEquals("未知品牌", textAt(newInventory[3], 2))
        assertEquals(" pla ", textAt(newInventory[3], 3))
        assertEquals("三绿 ", textAt(newInventory[4], 2))
        assertEquals(" petg ", textAt(newInventory[4], 3))
        assertEquals("DISCARDED", textAt(newInventory[4], 13))

        // Consumption logs: all old columns/rows kept; deleted-only roll history stays history.
        val newLogs = rows(upgraded, "consumption_log")
        val oldLogs = rows(legacy, "consumption_log")
        assertEquals(4, newLogs.size)
        for (index in oldLogs.indices) {
            assertEquals("old consumption_log prefix row $index", oldLogs[index], newLogs[index].take(14))
            assertEquals(17, newLogs[index].size)
        }
        assertEquals(
            mapOf(
                1L to listOf(1L, 10L, 100L),
                2L to listOf(1L, 10L, 300L),
                3L to listOf(2L, 20L, 200L),
                4L to listOf(null, 10L, 100L) // unknown old brand, known PLA/Basic
            ),
            logIds(upgraded)
        )
        assertEquals("roll-deleted-history", textAt(newLogs[3], 1))

        // Purchase records: all old columns/rows kept; unknown brand and blank subtype -> NULL.
        val newPurchases = rows(upgraded, "purchase_record")
        val oldPurchases = rows(legacy, "purchase_record")
        assertEquals(3, newPurchases.size)
        for (index in oldPurchases.indices) {
            assertEquals("old purchase_record prefix row $index", oldPurchases[index], newPurchases[index].take(11))
            assertEquals(14, newPurchases[index].size)
        }
        assertEquals(
            mapOf(
                "PO-1" to listOf(1L, 10L, 100L),
                "PO-2" to listOf(2L, 20L, 200L),
                "PO-3" to listOf(null, 10L, null)
            ),
            purchaseIds(upgraded)
        )

        // v13 roll_color rebuilt from colorName / colorHexes / colorHex in component order.
        assertEquals(
            listOf(
                listOf<Any?>("roll-red", 0L, "红", "#E53935", 1000L),
                listOf<Any?>("roll-multi", 0L, "红", "#E53935", 1000L),
                listOf<Any?>("roll-multi", 1L, "金", "#D4AF37", 1001L),
                listOf<Any?>("roll-custom", 0L, "梦蓝", "#123456", null),
                listOf<Any?>("roll-unknown", 0L, "红", "#E53935", 1000L),
                listOf<Any?>("roll-unknown", 1L, "金", "#D4AF37", 1001L),
                listOf<Any?>("roll-unknown", 2L, "白", "#FFFFFF", null),
                listOf<Any?>("roll-discarded", 0L, "蓝", "#2F6FED", 1002L)
            ),
            rows(upgraded, "roll_color").map(::rollColorTuple)
        )

        // Opening stock_event: one per existing roll, no fabricated active/deleted events.
        val events = rows(upgraded, "stock_event")
        assertEquals(5, events.size)
        for ((index, row) in events.withIndex()) {
            val event = eventTuple(row)
            assertEquals((index + 1).toLong(), event["id"])
            assertEquals("OPENING", event["eventType"])
            assertEquals("历史备份迁移期初余额", event["detail"])
            assertNull(event["referenceLogId"])
            assertEquals(event["deltaGrams"], event["remainingAfter"])
            assertNull(event["itemId"]?.let { id -> events.drop(index + 1).firstOrNull { textAt(it, 1) == id } })
        }
        assertTrue(events.none { textAt(it, 1) == "roll-deleted-history" })

        val expectedDatesUtc = mapOf(
            "roll-red" to "2026-01-05",
            "roll-multi" to "2026-01-06",
            "roll-custom" to "2026-01-07",
            "roll-unknown" to "2026-01-08",
            "roll-discarded" to "2026-01-09"
        )
        val expectedIds = mapOf(
            "roll-red" to listOf(1L, 10L, 100L),
            "roll-multi" to listOf(1L, 10L, 300L),
            "roll-custom" to listOf(1L, 10L, 100L),
            "roll-unknown" to listOf(null, 10L, null),
            "roll-discarded" to listOf(2L, 20L, 200L)
        )
        for ((index, row) in events.withIndex()) {
            val inventory = newInventory[index]
            val event = eventTuple(row)
            val itemId = textAt(inventory, 0)
            assertEquals(itemId, event["itemId"])
            assertEquals(textAt(inventory, 1), event["ticketNo"])
            assertEquals(longAt(inventory, 15), event["occurredAt"])
            assertEquals(expectedDatesUtc.getValue(itemId), event["businessDate"])
            assertEquals(longAt(inventory, 9), event["deltaGrams"])
            assertEquals(longAt(inventory, 9), event["remainingAfter"])
            assertEquals(textAt(inventory, 13), event["statusAfter"])
            assertEquals(longAt(inventory, 8), event["unitWeightGrams"])
            assertEquals(longAt(inventory, 10), event["unitPriceCents"])
            assertEquals(textAt(inventory, 2), event["brandName"])
            assertEquals(textAt(inventory, 3), event["typeName"])
            assertEquals(textAt(inventory, 4), event["subtypeName"])
            assertEquals(expectedIds.getValue(itemId), listOf(event["brandId"], event["typeId"], event["subtypeId"]))
            assertEquals(textAt(inventory, 5), event["colorName"])
            assertEquals(textAt(inventory, 6), event["colorHex"])
            assertEquals(textAt(inventory, 7), event["colorHexes"])
            assertEquals(textAt(inventory, 12), event["note"])
        }

        // Exact full row checks for representative events (single, custom, unknown, discarded).
        assertEquals(
            listOf<Any?>(
                1L, "roll-red", "BAM-PLA-RD-001", "OPENING", 1_767_614_400_000L, "2026-01-05",
                800L, 800L, "IN_STOCK", 1000L, 2500L, "拓竹", "PLA", "Basic", 1L, 10L, 100L,
                "红", "#E53935", "#E53935", "首批备注", "历史备份迁移期初余额", null
            ),
            plain(events[0])
        )
        assertEquals(
            listOf<Any?>(
                2L, "roll-multi", "BAM-PLA-RDGD-002", "OPENING", 1_767_700_800_000L, "2026-01-06",
                450L, 450L, "IN_STOCK", 500L, 1200L, "拓竹", "PLA", "Silk", 1L, 10L, 300L,
                "红/金", "#E53935", "#E53935|#D4AF37", "多色丝绸", "历史备份迁移期初余额", null
            ),
            plain(events[1])
        )
        assertEquals(
            listOf<Any?>(
                4L, "roll-unknown", "UNK-004", "OPENING", 1_767_873_600_000L, "2026-01-08",
                0L, 0L, "USED_UP", 300L, 0L, "未知品牌", " pla ", "  ", null, 10L, null,
                "红/金/白", "#E53935", "#E53935|#D4AF37|#FFFFFF", "未知品牌零余量", "历史备份迁移期初余额", null
            ),
            plain(events[3])
        )
        assertEquals(
            listOf<Any?>(
                5L, "roll-discarded", "SUN-PETG-BU-005", "OPENING", 1_767_960_000_000L, "2026-01-09",
                350L, 350L, "DISCARDED", 600L, 2000L, "三绿 ", " petg ", "Matte", 2L, 20L, 200L,
                "蓝", "#2F6FED", "#2F6FED", "已废弃保留余量", "历史备份迁移期初余额", null
            ),
            plain(events[4])
        )

        assertLedgerReconciles(upgraded)
    }

    @Test
    fun schema14KeepsStoredRollColorRowsAndResolvesIdsLikeSchema13() {
        val legacy13 = BackupTestData.legacyShowcaseSnapshot(13)
        val legacy14 = BackupTestData.legacyShowcaseSnapshot(14)
        assertEquals(12, legacy14.tables.size)
        assertNotNull(legacy14.table("roll_color"))
        assertNull(legacy14.table("stock_event"))
        // Stored v14 rows deliberately include unresolved (null) labels.
        assertTrue(rollColorTuple(rows(legacy14, "roll_color")[2]).contains(null))

        val upgraded = LegacyBackupMigrator.upgrade(legacy14, utc)
        val upgraded13 = LegacyBackupMigrator.upgrade(legacy13, utc)
        assertMatchesCurrentShape(upgraded)

        // Stored roll_color rows are preserved verbatim: no re-resolution of null labels.
        assertEquals(rows(legacy14, "roll_color"), rows(upgraded, "roll_color"))
        assertEquals(null, nullableLongAt(rows(upgraded, "roll_color")[2], 4))

        // v14 had no id columns, so ids are name-resolved exactly like v13.
        assertEquals(inventoryIds(upgraded13), inventoryIds(upgraded))
        assertEquals(logIds(upgraded13), logIds(upgraded))
        assertEquals(purchaseIds(upgraded13), purchaseIds(upgraded))
        assertEquals(
            mapOf(
                "roll-red" to listOf(1L, 10L, 100L),
                "roll-multi" to listOf(1L, 10L, 300L),
                "roll-custom" to listOf(1L, 10L, 100L),
                "roll-unknown" to listOf(null, 10L, null),
                "roll-discarded" to listOf(2L, 20L, 200L)
            ),
            inventoryIds(upgraded)
        )
        // Opening events are derived only from inventory + resolved ids, so identical to v13 here.
        assertEquals(rows(upgraded13, "stock_event"), rows(upgraded, "stock_event"))
        assertEquals(8, rows(upgraded, "roll_color").size)
        assertLedgerReconciles(upgraded)
    }

    @Test
    fun schema15PreservesStoredIdsAndNullsWithoutReResolvingOrBackfillingRollColors() {
        val legacy = BackupTestData.legacyShowcaseSnapshot(15)
        assertEquals(12, legacy.tables.size)
        assertNull(legacy.table("stock_event"))

        val upgraded = LegacyBackupMigrator.upgrade(legacy, utc)
        assertMatchesCurrentShape(upgraded)

        // Existing rows/columns are already current-shaped; nothing is re-resolved.
        assertEquals(rows(legacy, "inventory_item"), rows(upgraded, "inventory_item"))
        assertEquals(rows(legacy, "consumption_log"), rows(upgraded, "consumption_log"))
        assertEquals(rows(legacy, "purchase_record"), rows(upgraded, "purchase_record"))
        assertEquals(rows(legacy, "roll_color"), rows(upgraded, "roll_color"))
        for (name in listOf("brand", "material_type", "material_subtype", "color_label", "weight_preset", "spool_type", "spool", "spool_sequence")) {
            assertEquals(legacy.table(name)!!.rows, upgraded.table(name)!!.rows)
        }

        // Null stored ids stay NULL even where the snapshot name matches a dictionary row.
        assertEquals(
            mapOf(
                "roll-red" to listOf(1L, 10L, null), // subtypeId null despite subtypeName "Basic"
                "roll-multi" to listOf(1L, 10L, 300L),
                "roll-custom" to listOf(null, 10L, 100L), // brandId null despite "拓竹"
                "roll-unknown" to listOf(null, 10L, null),
                "roll-discarded" to listOf(2L, 20L, 200L)
            ),
            inventoryIds(upgraded)
        )
        assertEquals(
            mapOf(
                1L to listOf(1L, 10L, 100L),
                2L to listOf(1L, 10L, 300L),
                3L to listOf(2L, 20L, 200L),
                4L to listOf(null, 10L, null)
            ),
            logIds(upgraded)
        )
        assertEquals(
            mapOf(
                "PO-1" to listOf(1L, 10L, 100L),
                "PO-2" to listOf(2L, 20L, 200L),
                "PO-3" to listOf(null, null, null)
            ),
            purchaseIds(upgraded)
        )

        // Opening events copy the v15 inventory ids (incl. deliberate nulls) verbatim.
        val events = rows(upgraded, "stock_event")
        assertEquals(5, events.size)
        assertEquals(
            listOf(
                listOf(1L, 10L, null),
                listOf(1L, 10L, 300L),
                listOf(null, 10L, 100L),
                listOf(null, 10L, null),
                listOf(2L, 20L, 200L)
            ),
            events.map { listOf(nullableLongAt(it, 14), nullableLongAt(it, 15), nullableLongAt(it, 16)) }
        )
        assertTrue(events.all { textAt(it, 3) == "OPENING" })
        assertTrue(events.none { textAt(it, 1) == "roll-deleted-history" })
        assertLedgerReconciles(upgraded)
    }

    @Test
    fun emptyLegacySnapshotsOfEverySupportedVersionUpgradeToThirteenEmptyCurrentTables() {
        for (version in listOf(13, 14, 15)) {
            val upgraded = LegacyBackupMigrator.upgrade(BackupTestData.legacyEmptySnapshot(version), utc)
            assertMatchesCurrentShape(upgraded)
            assertTrue(upgraded.tables.all { it.rows.isEmpty() })
            assertTrue(upgraded.tables.none { it.name == "usage_daily" || it.name == "data_revision" })
        }
    }

    @Test
    fun schema13GeneratedRollColorsFollowTheCanonicalRollColorRowsMapping() {
        // Cross-check tricky color strings against the production normaliser.
        val base = BackupTestData.legacyShowcaseSnapshot(13)
        val inventoryCols = base.table("inventory_item")!!.columns
        val template = rows(base, "inventory_item")[2] // unused custom row, will be replaced
        fun inventoryRow(id: String, colorName: String, colorHex: String, colorHexes: String): List<BackupValue> =
            template.toMutableList().also {
                it[0] = BackupValue.TextValue(id)
                it[1] = BackupValue.TextValue("T-$id")
                it[5] = BackupValue.TextValue(colorName)
                it[6] = BackupValue.TextValue(colorHex)
                it[7] = BackupValue.TextValue(colorHexes)
            }

        val cases = listOf(
            Triple(" 红 / 金 ", "#E53935", "#E53935|#D4AF37"),
            Triple("红", "#E53935", ""),          // legacy blank hexes falls back to colorHex
            Triple("梦蓝", "#123456", "#123456"), // custom color unlinked
            Triple("", "", ""),                   // no color info -> no rows
            Triple("红", "#E53935", "#E53935|#D4AF37"), // hex list longer than names
            Triple("  红  ", "", "  ")            // blank hexes -> colorHex ""
        )
        val testRows = cases.mapIndexed { index, (name, hex, hexes) -> inventoryRow("c-$index", name, hex, hexes) }
        val legacy = base.copy(
            tables = base.tables.map { table ->
                if (table.name == "inventory_item") BackupTable(table.name, inventoryCols, testRows) else table
            }
        )
        val upgraded = LegacyBackupMigrator.upgrade(legacy, utc)
        val labelIds = mapOf("红" to 1000L, "金" to 1001L, "蓝" to 1002L, "white" to 1003L)
        val expected = cases.flatMapIndexed { index, (name, hex, hexes) ->
            RollColorRows.build("c-$index", name, hexes, hex, labelIds).map {
                listOf<Any?>(it.itemId, it.position.toLong(), it.name, it.hex, it.colorLabelId)
            }
        }
        val generated = rows(upgraded, "roll_color").map(::rollColorTuple)
        assertEquals(expected, generated)
        // Spot-check semantics: 3rd case (hex list longer than names) creates two rows.
        assertEquals(
            listOf(
                listOf<Any?>("c-4", 0L, "红", "#E53935", 1000L),
                listOf<Any?>("c-4", 1L, "#D4AF37", "#D4AF37", null)
            ),
            generated.filter { it[0] == "c-4" }
        )
        // Blank colour yields no roll_color rows, and every inventory still gets one opening event.
        assertTrue(generated.none { it[0] == "c-3" })
        assertEquals(cases.size, rows(upgraded, "stock_event").size)
        assertLedgerReconciles(upgraded)
    }

    @Test
    fun openingEventBusinessDateUsesSuppliedZoneAndDefaultsToDeviceZone() {
        val base = BackupTestData.legacyShowcaseSnapshot(13)
        // 2026-01-05T23:30:00Z: UTC day is 2026-01-05, Asia/Shanghai day is 2026-01-06.
        val lateUtcMillis = 1_767_655_800_000L
        val legacy = base.copy(
            tables = base.tables.map { table ->
                if (table.name == "inventory_item") {
                    table.copy(rows = table.rows.map { row ->
                        row.toMutableList().also { it[15] = BackupValue.IntegerValue(lateUtcMillis) }
                    })
                } else {
                    table
                }
            }
        )
        val expectedUtcDay = BusinessDates.dayStringOf(lateUtcMillis, utc)
        assertEquals("2026-01-05", expectedUtcDay)

        val utcUpgrade = LegacyBackupMigrator.upgrade(legacy, utc)
        assertEquals(expectedUtcDay, textAt(rows(utcUpgrade, "stock_event").first(), 5))
        assertEquals(lateUtcMillis, longAt(rows(utcUpgrade, "stock_event").first(), 4))

        val shanghai = ZoneId.of("Asia/Shanghai")
        val shanghaiUpgrade = LegacyBackupMigrator.upgrade(legacy, shanghai)
        assertEquals(BusinessDates.dayStringOf(lateUtcMillis, shanghai), textAt(rows(shanghaiUpgrade, "stock_event").first(), 5))
        assertEquals("2026-01-06", textAt(rows(shanghaiUpgrade, "stock_event").first(), 5))

        // Default parameter matches the device zone exactly, like normal ledger writes.
        val defaultUpgrade = LegacyBackupMigrator.upgrade(legacy)
        assertEquals(
            BusinessDates.dayStringOf(lateUtcMillis),
            textAt(rows(defaultUpgrade, "stock_event").first(), 5)
        )
    }

    // ------------------------------------------------------------ negative profiles

    @Test
    fun upgradeRejectsNonLegacySchemasIncludingCurrentSchema16() {
        val base = BackupTestData.legacyShowcaseSnapshot(13)
        for (version in listOf(0, -1, 1, 12, 16, 17, 99)) {
            val error = assertThrows(BackupException.UnsupportedBackup::class.java) {
                LegacyBackupMigrator.upgrade(base.copy(schemaVersion = version), utc)
            }
            assertTrue(error.message!!.contains("v$version"))
        }
        // Schema 16 must go straight to the live restore validation path, never be "upgraded".
        assertThrows(BackupException.UnsupportedBackup::class.java) {
            LegacyBackupMigrator.upgrade(BackupTestData.emptyLibrarySnapshot(16), utc)
        }
    }

    @Test
    fun strictProfileRejectsMissingExtraReorderedAndSchemaConfusedTables() {
        val base = BackupTestData.legacyShowcaseSnapshot(13)

        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(base.copy(tables = base.tables.dropLast(1)), utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(
                base.copy(tables = base.tables + BackupTable("unknown_table", listOf(BackupColumn("id", "INTEGER")), emptyList())),
                utc
            )
        }
        // v13 must not smuggle roll_color / stock_event in early.
        val legacy14 = BackupTestData.legacyShowcaseSnapshot(14)
        val rollColor = legacy14.table("roll_color")!!
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(base.copy(tables = base.tables + rollColor), utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(
                base.copy(tables = base.tables + BackupTable("stock_event", BackupTestData.emptyLibrarySnapshot().table("stock_event")!!.columns, emptyList())),
                utc
            )
        }
        // Missing/extra tables for v14/v15 profiles too.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(legacy14.copy(tables = legacy14.tables.filter { it.name != "spool_sequence" }), utc)
        }
        val legacy15 = BackupTestData.legacyShowcaseSnapshot(15)
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(
                legacy15.copy(tables = legacy15.tables + BackupTable("legacy_extra", listOf(BackupColumn("id", "INTEGER")), emptyList())),
                utc
            )
        }
        // Reordered tables deviate from the historical profile.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(base.copy(tables = listOf(base.tables[1], base.tables[0]) + base.tables.drop(2)), utc)
        }
        // Claiming v15 while carrying v13 columns is rejected.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(base.copy(schemaVersion = 15), utc)
        }
        // Claiming v13 while carrying v15 columns is rejected.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(legacy15.copy(schemaVersion = 13), utc)
        }
        // Duplicate table names are rejected as a structural mismatch.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(base.copy(tables = base.tables.map { if (it.name == "spool_sequence") base.tables.first() else it }), utc)
        }
    }

    @Test
    fun strictProfileRejectsWrongMissingExtraOrReorderedColumnsAndDeclaredTypes() {
        fun withTable(snapshot: BackupSnapshot, name: String, transform: (BackupTable) -> BackupTable): BackupSnapshot =
            snapshot.copy(tables = snapshot.tables.map { if (it.name == name) transform(it) else it })

        val base = BackupTestData.legacyShowcaseSnapshot(13)

        // Renamed column.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "brand") { table ->
                table.copy(columns = table.columns.map { if (it.name == "sortOrder") it.copy(name = "order") else it })
            }, utc)
        }
        // Missing column.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "brand") { it.copy(columns = it.columns.dropLast(1)) }, utc)
        }
        // Extra column (even if rows do not carry it).
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "brand") { it.copy(columns = it.columns + BackupColumn("extra", "TEXT")) }, utc)
        }
        // Reordered columns.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "inventory_item") { table ->
                table.copy(columns = table.columns.toMutableList().also { list ->
                    val first = list[0]
                    list[0] = list[1]
                    list[1] = first
                })
            }, utc)
        }
        // Wrong declared type with the same column name.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "brand") { table ->
                table.copy(columns = table.columns.map { if (it.name == "id") it.copy(declaredType = "TEXT") else it })
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "inventory_item") { table ->
                table.copy(columns = table.columns.map { if (it.name == "remainingGrams") it.copy(declaredType = "INTEGER ") else it })
            }, utc)
        }
        // roll_color is rejected in v13 and its column shape is strict in v14/v15.
        val legacy14 = BackupTestData.legacyShowcaseSnapshot(14)
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(legacy14, "roll_color") { table ->
                table.copy(columns = table.columns.map { if (it.name == "colorLabelId") it.copy(declaredType = "TEXT") else it })
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(legacy14, "roll_color") { table ->
                table.copy(columns = table.columns.dropLast(1))
            }, utc)
        }
        // v13 has no brandId column; adding id columns to only one table breaks the profile.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withTable(base, "inventory_item") { table ->
                table.copy(columns = table.columns + BackupColumn("brandId", "INTEGER"))
            }, utc)
        }
    }

    @Test
    fun strictProfileRejectsRowWidthAndValueStorageClassAndNonNullNullViolations() {
        fun withRows(snapshot: BackupSnapshot, name: String, transform: (List<List<BackupValue>>) -> List<List<BackupValue>>): BackupSnapshot =
            snapshot.copy(tables = snapshot.tables.map { if (it.name == name) it.copy(rows = transform(it.rows)) else it })

        val base = BackupTestData.legacyShowcaseSnapshot(13)

        // Row width: short / wide.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                listOf(rows.first().dropLast(1)) + rows.drop(1)
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                listOf(rows.first() + BackupValue.Null) + rows.drop(1)
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "brand") { rows -> listOf(rows.first().dropLast(1)) }, utc)
        }

        // Storage class mismatches.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "brand") { rows ->
                listOf(listOf(BackupValue.TextValue("1"), rows[0][1], rows[0][2], rows[0][3]))
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[9] = BackupValue.TextValue("800") } else row
                }
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[2] = BackupValue.IntegerValue(1) } else row
                }
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[9] = BackupValue.RealValue(800.0) } else row
                }
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "spool") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[5] = BackupValue.TextValue("0") } else row
                }
            }, utc)
        }

        // NULL only allowed in legacy-nullable columns.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "brand") { rows ->
                listOf(listOf(rows[0][0], BackupValue.Null, rows[0][2], rows[0][3])) + rows.drop(1)
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "inventory_item") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[12] = BackupValue.Null } else row
                }
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(base, "spool") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[1] = BackupValue.Null } else row
                }
            }, utc)
        }

        // v15 dictionary ids are nullable; non-null columns in v15 are still strict.
        val legacy15 = BackupTestData.legacyShowcaseSnapshot(15)
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(legacy15, "inventory_item") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[18] = BackupValue.TextValue("1") } else row
                }
            }, utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withRows(legacy15, "purchase_record") { rows ->
                rows.mapIndexed { index, row ->
                    if (index == 0) row.toMutableList().also { it[11] = BackupValue.RealValue(1.0) } else row
                }
            }, utc)
        }
        // Legitimate nulls in nullable legacy columns are accepted and preserved.
        val modified14 = BackupTestData.legacyShowcaseSnapshot(14).let { snapshot ->
            snapshot.copy(tables = snapshot.tables.map { table ->
                if (table.name == "roll_color") {
                    table.copy(rows = table.rows.mapIndexed { index, row ->
                        if (index == 0) row.toMutableList().also { it[4] = BackupValue.Null } else row
                    })
                } else {
                    table
                }
            })
        }
        val upgraded14 = LegacyBackupMigrator.upgrade(modified14, utc)
        assertNull(nullableLongAt(rows(upgraded14, "roll_color")[0], 4))
        assertNull(nullableLongAt(rows(upgraded14, "spool")[1], 4))
    }

    @Test
    fun colorArityAboveThreeIsRejectedAndRowAmplificationIsBoundedByThePayloadLimit() {
        fun withFirstInventoryRow(snapshot: BackupSnapshot, colorName: String, colorHex: String, colorHexes: String): BackupSnapshot =
            snapshot.copy(tables = snapshot.tables.map { table ->
                if (table.name == "inventory_item") {
                    table.copy(rows = table.rows.mapIndexed { index, row ->
                        if (index == 0) {
                            row.toMutableList().also {
                                it[5] = BackupValue.TextValue(colorName)
                                it[6] = BackupValue.TextValue(colorHex)
                                it[7] = BackupValue.TextValue(colorHexes)
                            }
                        } else {
                            row
                        }
                    })
                } else {
                    table
                }
            })

        val base = BackupTestData.legacyShowcaseSnapshot(13)
        // Four names, or four hexes (even with one name), are outside the historical 1–3 color rule.
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withFirstInventoryRow(base, "红/金/蓝/白", "#E53935", "#1|#2|#3|#4"), utc)
        }
        assertThrows(BackupException.Corrupted::class.java) {
            LegacyBackupMigrator.upgrade(withFirstInventoryRow(base, "红", "#E53935", "#1|#2|#3|#4"), utc)
        }
        // Padding/empty components do not count; 3 real components remain accepted.
        val okay = LegacyBackupMigrator.upgrade(
            withFirstInventoryRow(base, " 红 // 金 /蓝/ ", "#E53935", " #1 | #2 || #3 | "),
            utc
        )
        assertEquals(3, rows(okay, "roll_color").count { textAt(it, 0) == "roll-red" })

        // 66,667 inventory rolls × 3 color components would need 200,001 roll_color rows,
        // above BackupPayload.MAX_ROWS_PER_TABLE (200,000): refuse instead of amplifying.
        val threeColorRow = rows(base, "inventory_item")[3] // "红/金/白"
        val amplified = base.copy(tables = base.tables.map { table ->
            if (table.name == "inventory_item") {
                table.copy(rows = List(66_667) { threeColorRow })
            } else {
                table
            }
        })
        val error = assertThrows(BackupException.FileTooLarge::class.java) {
            LegacyBackupMigrator.upgrade(amplified, utc)
        }
        assertEquals(BackupFormat.MAX_BACKUP_BYTES, error.limitBytes)
    }

    // ------------------------------------------------------------ archive / payload integration

    private fun writeEncrypted(snapshot: BackupSnapshot): ByteArray =
        ByteArrayOutputStream().also { out ->
            BackupArchive.write(snapshot, BackupTestData.passwordChars, out)
        }.toByteArray()

    private fun flip(bytes: ByteArray, index: Int): ByteArray = bytes.copyOf().also {
        it[index] = (it[index].toInt() xor 0x01).toByte()
    }

    /** Seals an arbitrary payload under a chosen header schema with valid GCM/AAD. */
    private fun sealRawPayload(payload: ByteArray, headerSchema: Int): ByteArray {
        val random = SecureRandom()
        val salt = ByteArray(BackupFormat.SALT_LENGTH).also(random::nextBytes)
        val iv = ByteArray(BackupFormat.IV_LENGTH).also(random::nextBytes)
        val header = BackupHeader(
            BackupFormat.FORMAT_VERSION, headerSchema, BackupFormat.KDF_PBKDF2_HMAC_SHA256,
            BackupFormat.DEFAULT_ITERATIONS, salt, BackupFormat.CIPHER_AES_256_GCM, iv
        )
        val headerBytes = header.encode()
        val key = BackupCrypto.deriveKey(BackupTestData.passwordChars, salt, BackupFormat.DEFAULT_ITERATIONS)
        val out = ByteArrayOutputStream()
        out.write(headerBytes)
        try {
            BackupCrypto.EncryptingSink(out, key, iv, headerBytes).use { it.write(payload) }
        } finally {
            key.fill(0)
        }
        return out.toByteArray()
    }

    @Test
    fun legacyArchives13To15AreAuthenticatedUpgradedAndReturnedAsSchema16() {
        for (version in listOf(13, 14, 15)) {
            val legacy = BackupTestData.legacyShowcaseSnapshot(version)
            val expected = LegacyBackupMigrator.upgrade(legacy) // default device zone, same as production read
            val archive = ByteArrayOutputStream().also { out ->
                val header = BackupArchive.write(legacy, BackupTestData.passwordChars, out)
                assertEquals(version, header.schemaVersion)
                assertEquals(BackupFormat.FORMAT_VERSION, header.formatVersion)
            }.toByteArray()

            // Header is still the historical version, authenticated as AAD.
            assertEquals(version, BackupHeader.parse(archive.copyOfRange(0, BackupFormat.HEADER_SIZE)).schemaVersion)

            val fromArchive = BackupArchive.read(
                ByteArrayInputStream(archive),
                BackupTestData.passwordChars,
                expectedSchemaVersion = 16,
                tempDirectory = tempDirectory
            )
            assertEquals(16, fromArchive.schemaVersion)
            assertEquals(expected, fromArchive)
            assertMatchesCurrentShape(fromArchive)
            assertLedgerReconciles(fromArchive)

            // Same payload read directly through the payload layer upgrades identically.
            val payloadBytes = BackupPayload.encode(legacy)
            val fromPayload = BackupPayload.read(ByteArrayInputStream(payloadBytes), expectedSchemaVersion = 16)
            assertEquals(16, fromPayload.schemaVersion)
            assertEquals(expected, fromPayload)
            // Without an expectation the raw legacy snapshot is decoded verbatim for inspection.
            val raw = BackupPayload.read(ByteArrayInputStream(payloadBytes))
            assertEquals(version, raw.schemaVersion)
            assertEquals(legacy, raw)
        }
        assertTrue("temp directory must be clean", tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun legacyArchiveStillRequiresCorrectPassphraseAndAuthenticatedHeader() {
        for (version in listOf(13, 14, 15)) {
            val archive = writeEncrypted(BackupTestData.legacyShowcaseSnapshot(version))
            val wrongPassword = "wrong-horse-battery-2026".toCharArray()
            val error = assertThrows(BackupException.WrongPasswordOrTampered::class.java) {
                BackupArchive.read(ByteArrayInputStream(archive), wrongPassword, 16, tempDirectory)
            }
            assertFalse(error.message!!.contains(String(wrongPassword)))
            assertFalse(error.message!!.contains(BackupTestData.PASSWORD))

            // Tampering the legacy header schema to another *accepted* schema must fail GCM AAD.
            for (tamperedSchema in listOf(13, 14, 15, 16) - version) {
                val tampered = archive.copyOf().also {
                    java.nio.ByteBuffer.wrap(it).putInt(10, tamperedSchema)
                }
                val tamperError = runCatching {
                    BackupArchive.read(ByteArrayInputStream(tampered), BackupTestData.passwordChars, 16, tempDirectory)
                }.exceptionOrNull()
                assertTrue(
                    "header schema $version->$tamperedSchema must fail authentication, got $tamperError",
                    tamperError is BackupException.WrongPasswordOrTampered
                )
            }
            // Tampering an arbitrary ciphertext byte / tag on a legacy archive still fails.
            assertThrows(BackupException.WrongPasswordOrTampered::class.java) {
                BackupArchive.read(ByteArrayInputStream(flip(archive, archive.size - 1)), BackupTestData.passwordChars, 16, tempDirectory)
            }
            assertThrows(BackupException.WrongPasswordOrTampered::class.java) {
                BackupArchive.read(ByteArrayInputStream(archive.copyOf(archive.size - 3)), BackupTestData.passwordChars, 16, tempDirectory)
            }
            // The untampered legacy archive still decrypts to the upgraded snapshot afterwards.
            val okay = BackupArchive.read(ByteArrayInputStream(archive), BackupTestData.passwordChars, 16, tempDirectory)
            assertEquals(LegacyBackupMigrator.upgrade(BackupTestData.legacyShowcaseSnapshot(version)), okay)
        }
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun headerAndPayloadSchemaVersionsMustAgreeEvenWhenBothAreAuthenticated() {
        val legacy13Payload = BackupPayload.encode(BackupTestData.legacyShowcaseSnapshot(13))
        val currentPayload = BackupPayload.encode(BackupTestData.emptyLibrarySnapshot(16))

        // Validly encrypted payload v13 behind a v16 header: must not upgrade/accept.
        val header16Payload13 = sealRawPayload(legacy13Payload, headerSchema = 16)
        val mismatchA = assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupArchive.read(ByteArrayInputStream(header16Payload13), BackupTestData.passwordChars, 16, tempDirectory)
        }
        assertEquals(13, mismatchA.backupSchema)
        assertEquals(16, mismatchA.currentSchema)

        // Validly encrypted payload v16 behind a v13 header: header != payload.
        val header13Payload16 = sealRawPayload(currentPayload, headerSchema = 13)
        val mismatchB = assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupArchive.read(ByteArrayInputStream(header13Payload16), BackupTestData.passwordChars, 16, tempDirectory)
        }
        assertEquals(16, mismatchB.backupSchema)
        assertEquals(13, mismatchB.currentSchema)

        // v14 header + v13 payload: both legacy but not equal to each other.
        val header14Payload13 = sealRawPayload(legacy13Payload, headerSchema = 14)
        assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupArchive.read(ByteArrayInputStream(header14Payload13), BackupTestData.passwordChars, 16, tempDirectory)
        }
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun schemasBelow13AndAbove16RemainRejectedForArchivesPayloadsAndHeaders() {
        val legacy = BackupTestData.legacyShowcaseSnapshot(13)
        for (version in listOf(1, 12, 17, 99)) {
            // Header gate rejects before any decryption.
            val headerError = assertThrows(BackupException.SchemaMismatch::class.java) {
                BackupHeader.parse(BackupHeader(BackupFormat.FORMAT_VERSION, version, BackupFormat.KDF_PBKDF2_HMAC_SHA256, BackupFormat.DEFAULT_ITERATIONS, ByteArray(16), BackupFormat.CIPHER_AES_256_GCM, ByteArray(12)).encode()).requireSchema(16)
            }
            assertEquals(version, headerError.backupSchema)
            assertEquals(16, headerError.currentSchema)

            // Archive written with that schema is rejected before authentication/upgrade.
            val archive = writeEncrypted(legacy.copy(schemaVersion = version))
            val archiveError = assertThrows(BackupException.SchemaMismatch::class.java) {
                BackupArchive.read(ByteArrayInputStream(archive), BackupTestData.passwordChars, 16, tempDirectory)
            }
            assertEquals(version, archiveError.backupSchema)
            assertEquals(16, archiveError.currentSchema)

            // Payload gate likewise.
            val payload = BackupPayload.encode(legacy.copy(schemaVersion = version))
            val payloadError = assertThrows(BackupException.SchemaMismatch::class.java) {
                BackupPayload.read(ByteArrayInputStream(payload), expectedSchemaVersion = 16)
            }
            assertEquals(version, payloadError.backupSchema)
            assertEquals(16, payloadError.currentSchema)
        }
        // The same versions are rejected for current-shaped payloads too (not only legacy-shaped ones).
        for (version in listOf(12, 17)) {
            assertThrows(BackupException.SchemaMismatch::class.java) {
                BackupArchive.read(
                    ByteArrayInputStream(writeEncrypted(BackupTestData.emptyLibrarySnapshot(version))),
                    BackupTestData.passwordChars,
                    16,
                    tempDirectory
                )
            }
        }
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun legacyArchiveWithMalformedProfileIsRejectedAsCorruptedAfterAuthentication() {
        val valid = BackupTestData.legacyShowcaseSnapshot(13)
        val malformed = valid.copy(
            tables = valid.tables.map { table ->
                if (table.name == "inventory_item") {
                    table.copy(rows = table.rows.map { row ->
                        row.toMutableList().also { it[9] = BackupValue.TextValue("not-an-integer") }
                    })
                } else {
                    table
                }
            }
        )
        val archive = writeEncrypted(malformed)
        val error = assertThrows(BackupException.Corrupted::class.java) {
            BackupArchive.read(ByteArrayInputStream(archive), BackupTestData.passwordChars, 16, tempDirectory)
        }
        assertFalse(error.message!!.contains("not-an-integer"))
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun legacyArchiveWithValidEncryptionButCorruptPayloadTailOrGarbageIsRejected() {
        val payload = BackupPayload.encode(BackupTestData.legacyShowcaseSnapshot(13))
        val trailing = sealRawPayload(payload + byteArrayOf(1, 2, 3), headerSchema = 13)
        assertThrows(BackupException.Corrupted::class.java) {
            BackupArchive.read(ByteArrayInputStream(trailing), BackupTestData.passwordChars, 16, tempDirectory)
        }
        val garbage = sealRawPayload("not a materialmate payload".toByteArray(), headerSchema = 13)
        assertThrows(BackupException.Corrupted::class.java) {
            BackupArchive.read(ByteArrayInputStream(garbage), BackupTestData.passwordChars, 16, tempDirectory)
        }
        assertTrue(tempDirectory.listFiles().orEmpty().isEmpty())
    }

    @Test
    fun currentSchema16SnapshotIsNeverPassedThroughLegacyMigrationByPayloadApi() {
        val current = BackupTestData.emptyLibrarySnapshot(16)
        val bytes = BackupPayload.encode(current)
        val read = BackupPayload.read(ByteArrayInputStream(bytes), expectedSchemaVersion = 16)
        assertEquals(current, read)
        // Even a schema-14-shaped snapshot labelled as 16 must not be migrated.
        val legacyShapedBut16 = BackupTestData.legacyShowcaseSnapshot(14).copy(schemaVersion = 16)
        val payload = BackupPayload.encode(legacyShapedBut16)
        val raw = BackupPayload.read(ByteArrayInputStream(payload), expectedSchemaVersion = 16)
        assertEquals(16, raw.schemaVersion)
        assertEquals(legacyShapedBut16, raw)
    }
}
