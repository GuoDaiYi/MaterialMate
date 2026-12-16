package com.materialmate.app.data.backup

import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.EOFException
import java.io.InputStream
import java.io.OutputStream

/**
 * A single SQLite cell. Dynamic SQLite storage classes are preserved exactly,
 * so values round-trip without lossy type coercion.
 */
sealed class BackupValue {
    object Null : BackupValue()

    data class IntegerValue(val value: Long) : BackupValue()

    data class RealValue(val value: Double) : BackupValue()

    data class TextValue(val value: String) : BackupValue()

    class BlobValue(val value: ByteArray) : BackupValue() {
        override fun equals(other: Any?): Boolean = other is BlobValue && value.contentEquals(other.value)

        override fun hashCode(): Int = value.contentHashCode()

        override fun toString(): String = "BlobValue(${value.size} bytes)"
    }
}

/** Column name plus its declared SQLite type (from `PRAGMA table_info`), e.g. `remainingGrams`/`INTEGER`. */
data class BackupColumn(val name: String, val declaredType: String)

/** Rows keep the exact column order of [columns]. */
data class BackupTable(
    val name: String,
    val columns: List<BackupColumn>,
    val rows: List<List<BackupValue>>
)

/** Logical snapshot of the user data tables; derived tables are never part of it. */
data class BackupSnapshot(
    val schemaVersion: Int,
    val tables: List<BackupTable>
) {
    fun table(name: String): BackupTable? = tables.firstOrNull { it.name == name }

    fun rowCount(name: String): Int = table(name)?.rows?.size ?: 0

    val totalRows: Int get() = tables.sumOf { it.rows.size }

    /** Structural invariants; throws IllegalArgumentException on a malformed in-memory snapshot. */
    fun validate() {
        require(schemaVersion > 0) { "invalid schema version" }
        require(tables.size <= BackupPayload.MAX_TABLES) { "too many tables" }
        val tableNames = HashSet<String>()
        for (table in tables) {
            require(table.name.isNotEmpty() && tableNames.add(table.name)) { "duplicate or empty table name" }
            require(table.columns.isNotEmpty() && table.columns.size <= BackupPayload.MAX_COLUMNS) {
                "invalid column count for ${table.name}"
            }
            val columnNames = HashSet<String>()
            for (column in table.columns) {
                require(column.name.isNotEmpty() && columnNames.add(column.name)) {
                    "duplicate or empty column in ${table.name}"
                }
                require(column.declaredType.length <= BackupPayload.MAX_STRING_BYTES) {
                    "column type too long in ${table.name}"
                }
            }
            require(table.rows.size <= BackupPayload.MAX_ROWS_PER_TABLE) {
                "too many rows in ${table.name}"
            }
            for (row in table.rows) {
                require(row.size == table.columns.size) { "row width mismatch in ${table.name}" }
            }
        }
    }
}

/**
 * Binary encoding of a [BackupSnapshot]. Pure Kotlin/JVM, no JSON library (so
 * it runs in plain JVM unit tests and preserves SQLite types bit-for-bit).
 *
 * ```
 * payload := magic "MMPL" | int payloadVersion | int schemaVersion | int tableCount
 *            table* | endMarker
 * table   := string name | int columnCount | (string name | string declaredType)*
 *            (rowMarker value*)* | endMarker
 * value   := 0 (NULL) | 1 int64 | 2 float64 | 3 length-prefixed UTF-8 | 4 length-prefixed bytes
 * string  := int byteLength | UTF-8 bytes
 * ```
 *
 * All lengths and counts are bounded before allocation so a corrupted or
 * hostile payload fails with [BackupException.Corrupted] instead of OOM.
 */
object BackupPayload {

    private val MAGIC: ByteArray = byteArrayOf('M'.code.toByte(), 'M'.code.toByte(), 'P'.code.toByte(), 'L'.code.toByte())
    const val PAYLOAD_VERSION = 1

    const val MAX_TABLES = 64
    const val MAX_COLUMNS = 256
    const val MAX_ROWS_PER_TABLE = 200_000
    const val MAX_STRING_BYTES = 8 * 1024 * 1024
    const val MAX_BLOB_BYTES = 24 * 1024 * 1024

    private const val TAG_NULL = 0
    private const val TAG_INTEGER = 1
    private const val TAG_REAL = 2
    private const val TAG_TEXT = 3
    private const val TAG_BLOB = 4

    private const val MARKER_END = 0
    private const val MARKER_ROW = 1

    /** Streams [snapshot] to [out]. Does not close [out]; flushes the buffered wrapper. */
    fun write(snapshot: BackupSnapshot, out: OutputStream) {
        snapshot.validate()
        val data = DataOutputStream(BufferedOutputStream(out, 16 * 1024))
        data.write(MAGIC)
        data.writeInt(PAYLOAD_VERSION)
        data.writeInt(snapshot.schemaVersion)
        data.writeInt(snapshot.tables.size)
        for (table in snapshot.tables) {
            writeString(data, table.name)
            data.writeInt(table.columns.size)
            for (column in table.columns) {
                writeString(data, column.name)
                writeString(data, column.declaredType)
            }
            for (row in table.rows) {
                data.writeByte(MARKER_ROW)
                for (value in row) writeValue(data, value)
            }
            data.writeByte(MARKER_END)
        }
        data.writeByte(MARKER_END)
        data.flush()
    }

    /** Serializes to a fresh byte array (convenience for tests / small payloads). */
    fun encode(snapshot: BackupSnapshot): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        write(snapshot, out)
        return out.toByteArray()
    }

    /**
     * Reads a payload from [input]. When [expectedSchemaVersion] is non-null,
     * a payload written for a different Room schema version is rejected with
     * [BackupException.SchemaMismatch] before any data is returned — except
     * that the current schema-16 application accepts historical payloads
     * (schemas 13–15), validates their legacy profile and returns the
     * upgraded schema-16 snapshot. With a null expectation the raw snapshot
     * is decoded verbatim for inspection.
     */
    fun read(input: InputStream, expectedSchemaVersion: Int? = null): BackupSnapshot {
        val raw = readRaw(input, expectedSchemaVersion)
        return if (expectedSchemaVersion != null &&
            expectedSchemaVersion == LegacyBackupMigrator.CURRENT_SCHEMA_VERSION &&
            LegacyBackupMigrator.isLegacySchema(raw.schemaVersion)
        ) {
            LegacyBackupMigrator.upgrade(raw)
        } else {
            raw
        }
    }

    /**
     * Decodes and structurally validates a payload without migrating it.
     * [requiredSchemaVersion] uses the same compatibility gate as [read]
     * (exact match, or legacy 13–15 when required is the current schema 16).
     */
    internal fun readRaw(input: InputStream, requiredSchemaVersion: Int?): BackupSnapshot {
        val data = DataInputStream(input)
        val snapshot = try {
            readSnapshot(data, requiredSchemaVersion)
        } catch (e: EOFException) {
            throw BackupException.Corrupted("备份数据不完整")
        }
        if (input.read() != -1) throw BackupException.Corrupted("备份数据末尾存在多余内容")
        return snapshot
    }

    private fun readSnapshot(data: DataInputStream, expectedSchemaVersion: Int?): BackupSnapshot {
        val magic = ByteArray(MAGIC.size)
        data.readFully(magic)
        if (!magic.contentEquals(MAGIC)) throw BackupException.Corrupted("备份数据标识不正确")

        val payloadVersion = data.readInt()
        if (payloadVersion != PAYLOAD_VERSION) {
            throw BackupException.UnsupportedBackup("备份数据版本 $payloadVersion 不受支持")
        }
        val schemaVersion = data.readInt()
        if (expectedSchemaVersion != null &&
            !LegacyBackupMigrator.isAcceptedSchema(schemaVersion, expectedSchemaVersion)
        ) {
            throw BackupException.SchemaMismatch(schemaVersion, expectedSchemaVersion)
        }
        if (schemaVersion <= 0) throw BackupException.Corrupted("备份数据版本无效")

        val tableCount = data.readInt()
        if (tableCount !in 0..MAX_TABLES) throw BackupException.Corrupted("数据表数量异常")
        val tables = ArrayList<BackupTable>(tableCount)
        val seenTables = HashSet<String>()
        repeat(tableCount) {
            val tableName = readString(data)
            if (tableName.isEmpty() || !seenTables.add(tableName)) {
                throw BackupException.Corrupted("数据表名称异常")
            }
            val columnCount = data.readInt()
            if (columnCount !in 1..MAX_COLUMNS) throw BackupException.Corrupted("列数量异常")
            val columns = ArrayList<BackupColumn>(columnCount)
            val seenColumns = HashSet<String>()
            repeat(columnCount) {
                val columnName = readString(data)
                val declaredType = readString(data)
                if (columnName.isEmpty() || !seenColumns.add(columnName)) {
                    throw BackupException.Corrupted("列名称异常")
                }
                columns.add(BackupColumn(columnName, declaredType))
            }
            val rows = ArrayList<List<BackupValue>>()
            while (true) {
                val marker = data.readUnsignedByte()
                when (marker) {
                    MARKER_END -> break
                    MARKER_ROW -> {
                        if (rows.size >= MAX_ROWS_PER_TABLE) {
                            throw BackupException.Corrupted("数据表 $tableName 的行数超出支持上限")
                        }
                        val row = ArrayList<BackupValue>(columnCount)
                        repeat(columnCount) { row.add(readValue(data)) }
                        rows.add(row)
                    }
                    else -> throw BackupException.Corrupted("未知的行标记（$marker）")
                }
            }
            tables.add(BackupTable(tableName, columns, rows))
        }
        val end = data.readUnsignedByte()
        if (end != MARKER_END) throw BackupException.Corrupted("数据表结束标记缺失")
        return BackupSnapshot(schemaVersion, tables).also { it.validate() }
    }

    private fun writeValue(data: DataOutputStream, value: BackupValue) {
        when (value) {
            BackupValue.Null -> data.writeByte(TAG_NULL)
            is BackupValue.IntegerValue -> {
                data.writeByte(TAG_INTEGER)
                data.writeLong(value.value)
            }
            is BackupValue.RealValue -> {
                data.writeByte(TAG_REAL)
                data.writeDouble(value.value)
            }
            is BackupValue.TextValue -> {
                data.writeByte(TAG_TEXT)
                writeString(data, value.value)
            }
            is BackupValue.BlobValue -> {
                data.writeByte(TAG_BLOB)
                if (value.value.size > MAX_BLOB_BYTES) {
                    throw BackupException.FileTooLarge(BackupFormat.MAX_BACKUP_BYTES)
                }
                data.writeInt(value.value.size)
                data.write(value.value)
            }
        }
    }

    private fun readValue(data: DataInputStream): BackupValue = when (val tag = data.readUnsignedByte()) {
        TAG_NULL -> BackupValue.Null
        TAG_INTEGER -> BackupValue.IntegerValue(data.readLong())
        TAG_REAL -> BackupValue.RealValue(data.readDouble())
        TAG_TEXT -> BackupValue.TextValue(readString(data))
        TAG_BLOB -> {
            val length = readLength(data, MAX_BLOB_BYTES)
            val bytes = ByteArray(length)
            data.readFully(bytes)
            BackupValue.BlobValue(bytes)
        }
        else -> throw BackupException.Corrupted("未知的值类型（$tag）")
    }

    private fun writeString(data: DataOutputStream, value: String) {
        val bytes = value.toByteArray(Charsets.UTF_8)
        if (bytes.size > MAX_STRING_BYTES) throw BackupException.FileTooLarge(BackupFormat.MAX_BACKUP_BYTES)
        data.writeInt(bytes.size)
        data.write(bytes)
    }

    private fun readString(data: DataInputStream): String {
        val length = readLength(data, MAX_STRING_BYTES)
        val bytes = ByteArray(length)
        data.readFully(bytes)
        return String(bytes, Charsets.UTF_8)
    }

    private fun readLength(data: DataInputStream, max: Int): Int {
        val length = data.readInt()
        if (length < 0 || length > max) throw BackupException.Corrupted("数据长度异常（$length）")
        return length
    }
}
