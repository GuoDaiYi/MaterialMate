package com.materialmate.app.data.backup

import android.database.Cursor
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.local.StockEventSchema

/**
 * Logical SQLite snapshot/restore for the thirteen user-data tables.
 *
 * Excluded on purpose:
 * - `usage_daily`: derived rollup rebuilt by the existing
 *   `trg_usage_daily_ai` trigger from the restored `consumption_log` rows.
 * - `data_revision`: local change counter; a restore bumps it so observers
 *   (Stats, dictionary flows) refresh even when the backup has no ledger rows.
 *
 * The schema declares foreign keys on `spool.typeId → spool_type.id`,
 * `spool.itemId → inventory_item.id`, `roll_color.itemId → inventory_item.id`
 * (cascade), `roll_color.colorLabelId → color_label.id` (set null) and, since
 * schema v15, `brandId` / `typeId` / `subtypeId` on `inventory_item`,
 * `consumption_log` and `purchase_record` → `brand.id` / `material_type.id` /
 * `material_subtype.id` (set null); the ledger also references
 * `inventory_item.id` logically. [TABLES_IN_ORDER]
 * therefore lists parents before children: the three dictionaries come first
 * (so restored dictionary ids exist before any referencing row is inserted),
 * and `roll_color` is exported/restored immediately after its parent
 * `inventory_item` and after `color_label`.
 * Deletes run in the reverse order, inserts in this order, so the restored
 * parent/child references pass `PRAGMA foreign_key_check`.
 *
 * Schema v16 adds `stock_event` (append-only stock ledger) as the last table:
 * it has no foreign keys, so it is inserted after every parent it audits and
 * cleared first on restore. Reading it for export is a plain SELECT and never
 * fires the append-only guards. Restore, however, must DELETE the old ledger;
 * the BEFORE UPDATE / DELETE guards (`StockEventSchema`) would abort that, so
 * [restore] temporarily drops both guards inside its own transaction, clears
 * and re-inserts all tables (keeping explicit `stock_event.id` values), then
 * recreates the guards with [StockEventSchema.ensure] BEFORE committing. SQLite
 * DDL is transactional: any failure rolls back the drops, the old ledger and
 * its original guards together, so every committed database (including one
 * whose restore failed halfway) still rejects UPDATE / DELETE on `stock_event`.
 *
 * Columns are read live from `PRAGMA table_info` for each table, so the v15
 * nullable id columns are captured and restored without a hard-coded column
 * list (null stays null, ids are inserted verbatim).
 */
object LogicalBackup {

    /** Parent-before-child insert order; also the exact set of exported tables. */
    val TABLES_IN_ORDER: List<String> = listOf(
        "brand",
        "material_type",
        "material_subtype",
        "color_label",
        "weight_preset",
        "spool_type",
        "inventory_item",
        "roll_color",
        "spool",
        "spool_sequence",
        "consumption_log",
        "purchase_record",
        "stock_event"
    )

    /** SQL-maintained tables that must never be exported or restored row-by-row. */
    val DERIVED_TABLES: List<String> = listOf("usage_daily", "data_revision")

    /** SQLite / Room bookkeeping tables that are not user data. */
    private val INTERNAL_TABLES = setOf(
        "room_master_table",
        "android_metadata",
        "room_table_modification_log"
    )

    /**
     * Reads all user tables in a consistent logical snapshot.
     *
     * Callers must run this inside a Room transaction (`AppDatabase.runInTransaction`)
     * so the multi-table read is one consistent snapshot and concurrent writers
     * (which use the single Room transaction thread) cannot interleave.
     *
     * @throws BackupException.UnsupportedDatabase if the live schema has user
     *   tables that are not covered by this backup version (fail loud rather
     *   than silently dropping data).
     */
    fun capture(db: SupportSQLiteDatabase): BackupSnapshot {
        ensureSupportedTables(db)
        val tables = TABLES_IN_ORDER.map { name -> readTable(db, name) }
        return BackupSnapshot(schemaVersion = db.version, tables = tables)
    }

    /**
     * Replaces all user data with [snapshot] in one SQLite transaction.
     *
     * Order inside the transaction:
     * 0. temporarily drop the two `stock_event` append-only guards (v16); they
     *    are recreated by `StockEventSchema.ensure` before the commit;
     * 1. delete children → parents (the old `stock_event` ledger first), then
     *    clear `usage_daily` (removes rollup
     *    rows left over from the old data, including any that the delete
     *    triggers touched);
     * 2. insert parents → children; the insert triggers rebuild `usage_daily`
     *    and bump `data_revision`; `stock_event` rows keep their explicit ids
     *    (the ledger is replayed by itemId + id) and pass the still-installed
     *    INSERT triggers;
     * 3. recreate the guards with `StockEventSchema.ensure`, then bump
     *    `data_revision` once explicitly so even an all-empty backup notifies
     *    Room observers.
     *
     * Any failure (constraint violation, I/O error, cancellation) rolls the
     * whole transaction back, leaving the previous data untouched. Safe to
     * call inside `AppDatabase.runInTransaction` (nested savepoint), which is
     * what [BackupManager] does so Room's InvalidationTracker is refreshed.
     */
    fun restore(db: SupportSQLiteDatabase, snapshot: BackupSnapshot) {
        val currentVersion = db.version
        if (snapshot.schemaVersion != currentVersion) {
            throw BackupException.SchemaMismatch(snapshot.schemaVersion, currentVersion)
        }
        ensureSupportedTables(db)

        // Validate the complete structure against the live database BEFORE any write.
        val expectedColumns: Map<String, List<BackupColumn>> =
            TABLES_IN_ORDER.associateWith { name -> readColumns(db, name) }
        val snapshotTables = HashMap<String, BackupTable>(snapshot.tables.size)
        for (table in snapshot.tables) {
            if (snapshotTables.put(table.name, table) != null) {
                throw BackupException.Corrupted("备份中存在重复的数据表 ${table.name}")
            }
        }
        if (snapshotTables.keys != expectedColumns.keys) {
            throw BackupException.Corrupted("备份的表清单与当前数据库不一致")
        }
        for (name in TABLES_IN_ORDER) {
            val table = snapshotTables.getValue(name)
            if (table.columns != expectedColumns.getValue(name)) {
                throw BackupException.Corrupted("数据表 $name 的列结构与当前数据库不一致")
            }
            if (table.rows.size > BackupPayload.MAX_ROWS_PER_TABLE) {
                throw BackupException.Corrupted("数据表 $name 的行数超出支持上限")
            }
            for (row in table.rows) {
                if (row.size != table.columns.size) {
                    throw BackupException.Corrupted("数据表 $name 存在列数不一致的行")
                }
            }
        }

        db.beginTransaction()
        try {
            // v16: the old stock_event ledger can only be cleared while its
            // immutability guards are absent. They are recreated below before
            // setTransactionSuccessful; a rollback reverts both the DROP and the
            // deletes/inserts because SQLite DDL is transactional.
            StockEventSchema.dropGuards(db)
            for (name in TABLES_IN_ORDER.asReversed()) db.execSQL("DELETE FROM ${quote(name)}")
            // Old rollups (and zero rows created by the delete triggers above)
            // are discarded; the consumption_log insert trigger regenerates them.
            db.execSQL("DELETE FROM `usage_daily`")

            db.execSQL("INSERT OR IGNORE INTO `data_revision` (`id`, `revision`) VALUES (1, 0)")
            for (name in TABLES_IN_ORDER) {
                insertRows(db, name, expectedColumns.getValue(name), snapshotTables.getValue(name).rows)
            }
            // Restore the append-only protection before the transaction can commit.
            StockEventSchema.ensure(db)
            db.execSQL("UPDATE `data_revision` SET `revision` = `revision` + 1 WHERE `id` = 1")
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** Fails loudly if the live database has user tables outside the known backup set. */
    private fun ensureSupportedTables(db: SupportSQLiteDatabase) {
        val actual = queryNames(
            db,
            "SELECT name FROM sqlite_master WHERE type = 'table' AND name NOT LIKE 'sqlite_%'"
        )
        val known = TABLES_IN_ORDER.toSet() + DERIVED_TABLES.toSet() + INTERNAL_TABLES
        val unknown = actual.filterNot { it in known }
        if (unknown.isNotEmpty()) {
            throw BackupException.UnsupportedDatabase("存在未纳入备份的数据表：${unknown.joinToString("、")}")
        }
        val missing = TABLES_IN_ORDER.filterNot { it in actual }
        if (missing.isNotEmpty()) {
            throw BackupException.UnsupportedDatabase("缺少预期的数据表：${missing.joinToString("、")}")
        }
    }

    private fun readColumns(db: SupportSQLiteDatabase, table: String): List<BackupColumn> {
        val columns = ArrayList<BackupColumn>()
        db.query("PRAGMA table_info(${quote(table)})").use { cursor ->
            val nameIndex = cursor.getColumnIndexOrThrow("name")
            val typeIndex = cursor.getColumnIndexOrThrow("type")
            while (cursor.moveToNext()) {
                columns.add(BackupColumn(cursor.getString(nameIndex), cursor.getString(typeIndex) ?: ""))
            }
        }
        if (columns.isEmpty()) throw BackupException.UnsupportedDatabase("数据表 $table 不存在")
        return columns
    }

    private fun readTable(db: SupportSQLiteDatabase, table: String): BackupTable {
        val columns = readColumns(db, table)
        val rows = ArrayList<List<BackupValue>>()
        db.query("SELECT * FROM ${quote(table)}").use { cursor ->
            if (cursor.columnCount != columns.size) {
                throw BackupException.UnsupportedDatabase("数据表 $table 的列结构与预期不一致")
            }
            while (cursor.moveToNext()) {
                if (rows.size >= BackupPayload.MAX_ROWS_PER_TABLE) {
                    throw BackupException.FileTooLarge(BackupFormat.MAX_BACKUP_BYTES)
                }
                val row = ArrayList<BackupValue>(columns.size)
                for (index in 0 until columns.size) {
                    row.add(readValue(cursor, index))
                }
                rows.add(row)
            }
        }
        return BackupTable(table, columns, rows)
    }

    private fun readValue(cursor: Cursor, index: Int): BackupValue = when (cursor.getType(index)) {
        Cursor.FIELD_TYPE_NULL -> BackupValue.Null
        Cursor.FIELD_TYPE_INTEGER -> BackupValue.IntegerValue(cursor.getLong(index))
        Cursor.FIELD_TYPE_FLOAT -> BackupValue.RealValue(cursor.getDouble(index))
        Cursor.FIELD_TYPE_STRING -> BackupValue.TextValue(cursor.getString(index) ?: "")
        Cursor.FIELD_TYPE_BLOB -> BackupValue.BlobValue(cursor.getBlob(index) ?: ByteArray(0))
        else -> throw BackupException.UnsupportedDatabase("数据表列包含不支持的值类型")
    }

    /**
     * Inserts rows with bound parameters. Table and column identifiers come
     * from the live schema (never from the backup file); only values come from
     * the authenticated snapshot.
     */
    private fun insertRows(
        db: SupportSQLiteDatabase,
        table: String,
        columns: List<BackupColumn>,
        rows: List<List<BackupValue>>
    ) {
        if (rows.isEmpty()) return
        val columnList = columns.joinToString(", ") { quote(it.name) }
        val placeholders = columns.joinToString(", ") { "?" }
        val statement = db.compileStatement("INSERT INTO ${quote(table)} ($columnList) VALUES ($placeholders)")
        try {
            for (row in rows) {
                statement.clearBindings()
                for (index in columns.indices) {
                    val position = index + 1
                    when (val value = row[index]) {
                        BackupValue.Null -> statement.bindNull(position)
                        is BackupValue.IntegerValue -> statement.bindLong(position, value.value)
                        is BackupValue.RealValue -> statement.bindDouble(position, value.value)
                        is BackupValue.TextValue -> statement.bindString(position, value.value)
                        is BackupValue.BlobValue -> statement.bindBlob(position, value.value)
                    }
                }
                statement.executeInsert()
            }
        } finally {
            statement.close()
        }
    }

    private fun queryNames(db: SupportSQLiteDatabase, sql: String): List<String> {
        val names = ArrayList<String>()
        db.query(sql).use { cursor ->
            while (cursor.moveToNext()) names.add(cursor.getString(0) ?: "")
        }
        return names
    }

    /** Quotes an SQLite identifier for the fixed schema names handled here. */
    private fun quote(identifier: String): String = "\"" + identifier.replace("\"", "\"\"") + "\""
}
