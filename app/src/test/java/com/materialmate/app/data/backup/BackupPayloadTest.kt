package com.materialmate.app.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer

/** JVM checks for the typed binary payload codec (no Android classes). */
class BackupPayloadTest {

    @Test
    fun payloadRoundTripsAllSqliteStorageClassesAndColumnMetadata() {
        val snapshot = BackupTestData.typedSnapshot()
        val bytes = BackupPayload.encode(snapshot)
        val restored = BackupPayload.read(ByteArrayInputStream(bytes), BackupTestData.SCHEMA)
        assertEquals(snapshot, restored)
        assertEquals(snapshot.schemaVersion, restored.schemaVersion)
        // Column names, declared types and their order are preserved verbatim.
        assertEquals(
            listOf("id" to "TEXT", "name" to "TEXT", "qty" to "INTEGER", "weight" to "REAL", "note" to "TEXT", "payload" to "BLOB"),
            restored.table("sample")!!.columns.map { it.name to it.declaredType }
        )
        // Spot-check the exact values that went in, including NULL and the empty blob.
        val rows = restored.table("sample")!!.rows
        assertEquals(3, rows.size)
        assertEquals(BackupValue.Null, rows[0][4])
        assertEquals(BackupValue.TextValue("拓竹 PLA 中文 🙂"), rows[0][1])
        assertEquals(BackupValue.IntegerValue(Long.MAX_VALUE), rows[1][2])
        assertEquals(BackupValue.IntegerValue(Long.MIN_VALUE), rows[2][2])
        assertTrue((rows[1][5] as BackupValue.BlobValue).value.isEmpty())
    }

    @Test
    fun payloadSupportsEmptyTablesAndThirteenTableShape() {
        val snapshot = BackupTestData.emptyLibrarySnapshot()
        val restored = BackupPayload.read(ByteArrayInputStream(BackupPayload.encode(snapshot)), BackupTestData.SCHEMA)
        assertEquals(snapshot, restored)
        assertEquals(13, restored.tables.size)
        assertEquals(
            listOf(
                "brand", "material_type", "material_subtype", "color_label", "weight_preset", "spool_type",
                "inventory_item", "roll_color", "spool", "spool_sequence", "consumption_log", "purchase_record",
                "stock_event"
            ),
            restored.tables.map { it.name }
        )
        assertTrue(restored.tables.all { it.rows.isEmpty() })
        assertTrue(restored.tables.none { it.name == "usage_daily" || it.name == "data_revision" })
    }

    @Test
    fun payloadRoundTripsThirteenTablesWithStockEventRowsIdsAndNulls() {
        val snapshot = BackupTestData.librarySnapshotWithStockEvents()
        snapshot.validate()
        val bytes = BackupPayload.encode(snapshot)
        val restored = BackupPayload.read(ByteArrayInputStream(bytes), expectedSchemaVersion = 16)
        assertEquals(snapshot, restored)
        assertEquals(13, restored.tables.size)
        val events = restored.table("stock_event")!!
        assertEquals(23, events.columns.size)
        assertEquals(3, events.rows.size)
        // Explicit ledger ids and full ledger history travel as INTEGER values
        // (not coerced strings/reals); nullable audit snapshots stay NULL.
        assertEquals(1L, (events.rows[0][0] as BackupValue.IntegerValue).value)
        assertEquals("roll-a", (events.rows[0][1] as BackupValue.TextValue).value)
        assertEquals("INBOUND", (events.rows[0][3] as BackupValue.TextValue).value)
        assertEquals(1_797_000_000_000L, (events.rows[0][4] as BackupValue.IntegerValue).value)
        assertEquals(BackupValue.Null, events.rows[0][22])
        assertEquals("NOTE", (events.rows[1][3] as BackupValue.TextValue).value)
        assertEquals(0L, (events.rows[1][6] as BackupValue.IntegerValue).value)
        assertEquals(-1000L, (events.rows[2][6] as BackupValue.IntegerValue).value)
        assertEquals(0L, (events.rows[2][7] as BackupValue.IntegerValue).value)
        assertEquals("DELETED", (events.rows[2][8] as BackupValue.TextValue).value)
        assertEquals(42L, (events.rows[2][22] as BackupValue.IntegerValue).value)
        // The remaining twelve tables stay empty in this fixture.
        assertTrue(restored.tables.filter { it.name != "stock_event" }.all { it.rows.isEmpty() })
    }

    @Test
    fun stockEventRowWidthAndColumnMetadataCorruptionAreRejected() {
        val valid = BackupTestData.librarySnapshotWithStockEvents()
        // A stock_event row that lost a value (wrong width) is rejected by the
        // existing structural validation before any archive is written.
        val shortRow = valid.copy(
            tables = valid.tables.map { table ->
                if (table.name == "stock_event") table.copy(rows = table.rows.map { it.dropLast(1) }) else table
            }
        )
        assertThrows(IllegalArgumentException::class.java) { shortRow.validate() }
        assertThrows(IllegalArgumentException::class.java) { BackupPayload.encode(shortRow) }
        // A row with an extra value is likewise rejected.
        val wideRow = valid.copy(
            tables = valid.tables.map { table ->
                if (table.name == "stock_event") table.copy(rows = table.rows.map { it + BackupValue.Null }) else table
            }
        )
        assertThrows(IllegalArgumentException::class.java) { wideRow.validate() }
        // Altered column metadata (declared type) is carried as data here; the
        // live-schema comparison in LogicalBackup.restore rejects it (device test).
        val alteredMetadata = valid.copy(
            tables = valid.tables.map { table ->
                if (table.name == "stock_event") {
                    table.copy(columns = table.columns.map { if (it.name == "deltaGrams") it.copy(declaredType = "TEXT") else it })
                } else {
                    table
                }
            }
        )
        alteredMetadata.validate()
        val restored = BackupPayload.read(ByteArrayInputStream(BackupPayload.encode(alteredMetadata)), expectedSchemaVersion = 16)
        assertEquals("TEXT", restored.table("stock_event")!!.columns.first { it.name == "deltaGrams" }.declaredType)
    }

    @Test
    fun payloadSchemaVersionMustMatchExpected() {
        // Historical schema 15 payloads are accepted by the current v16 app
        // (authenticated legacy profiles are upgraded; detailed coverage lives
        // in LegacyBackupMigratorTest). Here a schema-15 payload with a
        // non-historical table shape is authenticated-then-rejected as Corrupted.
        val legacyBytes = BackupPayload.encode(BackupTestData.typedSnapshot(schemaVersion = 15))
        assertThrows(BackupException.Corrupted::class.java) {
            BackupPayload.read(ByteArrayInputStream(legacyBytes), expectedSchemaVersion = 16)
        }
        // Without an expectation the payload still decodes verbatim (used for inspection).
        assertEquals(15, BackupPayload.read(ByteArrayInputStream(legacyBytes)).schemaVersion)
        assertEquals(BackupTestData.typedSnapshot(schemaVersion = 15), BackupPayload.read(ByteArrayInputStream(legacyBytes)))

        // Payloads below the supported range or newer than the app stay SchemaMismatch.
        val tooOldBytes = BackupPayload.encode(BackupTestData.typedSnapshot(schemaVersion = 12))
        val tooOld = assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupPayload.read(ByteArrayInputStream(tooOldBytes), expectedSchemaVersion = 16)
        }
        assertEquals(12, tooOld.backupSchema)
        assertEquals(16, tooOld.currentSchema)

        val newerBytes = BackupPayload.encode(BackupTestData.typedSnapshot(schemaVersion = 17))
        val newer = assertThrows(BackupException.SchemaMismatch::class.java) {
            BackupPayload.read(ByteArrayInputStream(newerBytes), expectedSchemaVersion = 16)
        }
        assertEquals(17, newer.backupSchema)
        assertEquals(16, newer.currentSchema)
        // The current schema 16 payload is accepted.
        assertEquals(
            16,
            BackupPayload.read(ByteArrayInputStream(BackupPayload.encode(BackupTestData.typedSnapshot(schemaVersion = 16))), expectedSchemaVersion = 16).schemaVersion
        )
    }

    @Test
    fun payloadRejectsBadMagicAndUnsupportedPayloadVersion() {
        val bytes = BackupPayload.encode(BackupTestData.typedSnapshot())
        val badMagic = bytes.copyOf().also { it[0] = (it[0].toInt() xor 1).toByte() }
        assertThrows(BackupException.Corrupted::class.java) { BackupPayload.read(ByteArrayInputStream(badMagic)) }
        val newVersion = bytes.copyOf().also { ByteBuffer.wrap(it).putInt(4, BackupPayload.PAYLOAD_VERSION + 1) }
        assertThrows(BackupException.UnsupportedBackup::class.java) { BackupPayload.read(ByteArrayInputStream(newVersion)) }
    }

    @Test
    fun everyTruncatedPayloadLengthFails() {
        val bytes = BackupPayload.encode(BackupTestData.typedSnapshot())
        for (length in 0 until bytes.size) {
            val error = runCatching { BackupPayload.read(ByteArrayInputStream(bytes.copyOf(length)), BackupTestData.SCHEMA) }.exceptionOrNull()
            assertTrue("payload truncated to $length must fail, got $error", error is BackupException)
        }
    }

    @Test
    fun trailingDataAfterPayloadIsRejected() {
        val bytes = BackupPayload.encode(BackupTestData.typedSnapshot())
        val error = runCatching {
            BackupPayload.read(ByteArrayInputStream(bytes + byteArrayOf(0)), BackupTestData.SCHEMA)
        }.exceptionOrNull()
        assertTrue(error is BackupException.Corrupted)
    }

    @Test
    fun corruptValueTagsAndOversizedLengthPrefixesAreRejectedBeforeAllocation() {
        val out = java.io.ByteArrayOutputStream()
        val data = java.io.DataOutputStream(out)
        data.write("MMPL".toByteArray())
        data.writeInt(BackupPayload.PAYLOAD_VERSION)
        data.writeInt(BackupTestData.SCHEMA)
        data.writeInt(1) // one table
        data.writeInt(Int.MAX_VALUE) // absurd table-name length
        val error = runCatching {
            BackupPayload.read(ByteArrayInputStream(out.toByteArray()), BackupTestData.SCHEMA)
        }.exceptionOrNull()
        assertTrue("huge length must be rejected, got $error", error is BackupException.Corrupted)

        // Unknown column value tag inside an otherwise well-formed table.
        val unknownTag = java.io.ByteArrayOutputStream()
        val writer = java.io.DataOutputStream(unknownTag)
        writer.write("MMPL".toByteArray())
        writer.writeInt(BackupPayload.PAYLOAD_VERSION)
        writer.writeInt(BackupTestData.SCHEMA)
        writer.writeInt(1) // one table
        writer.writeInt(1); writer.write("t".toByteArray()) // table name
        writer.writeInt(1) // one column
        writer.writeInt(2); writer.write("id".toByteArray())
        writer.writeInt(4); writer.write("TEXT".toByteArray())
        writer.writeByte(1) // row marker
        writer.writeByte(9) // unknown value tag
        val tagError = runCatching {
            BackupPayload.read(ByteArrayInputStream(unknownTag.toByteArray()), BackupTestData.SCHEMA)
        }.exceptionOrNull()
        assertTrue("unknown value tag must be rejected, got $tagError", tagError is BackupException.Corrupted)
    }

    @Test
    fun snapshotValidationRejectsStructuralCorruption() {
        val valid = BackupTestData.typedSnapshot()
        valid.validate()

        val wrongWidth = valid.copy(
            tables = valid.tables.map { if (it.name == "sample") it.copy(rows = it.rows + listOf(listOf(BackupValue.Null))) else it }
        )
        assertThrows(IllegalArgumentException::class.java) { wrongWidth.validate() }

        val duplicateTable = valid.copy(tables = valid.tables + valid.tables.first())
        assertThrows(IllegalArgumentException::class.java) { duplicateTable.validate() }

        val noColumns = valid.copy(tables = listOf(BackupTable("x", emptyList(), emptyList())))
        assertThrows(IllegalArgumentException::class.java) { noColumns.validate() }

        val badSchema = valid.copy(schemaVersion = 0)
        assertThrows(IllegalArgumentException::class.java) { badSchema.validate() }
    }

    @Test
    fun blobValueUsesContentEquality() {
        assertEquals(BackupValue.BlobValue(byteArrayOf(1, 2, 3)), BackupValue.BlobValue(byteArrayOf(1, 2, 3)))
        assertNotEquals(BackupValue.BlobValue(byteArrayOf(1, 2, 3)), BackupValue.BlobValue(byteArrayOf(1, 2, 4)))
        assertEquals(BackupValue.TextValue("a"), BackupValue.TextValue("a"))
        assertFalse(BackupValue.TextValue("a") == BackupValue.TextValue("b"))
    }
}
