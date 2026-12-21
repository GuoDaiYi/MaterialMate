package com.materialmate.app.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.local.dao.ConsumptionLogDao
import com.materialmate.app.data.local.dao.DictionaryDao
import com.materialmate.app.data.local.dao.InventoryDao
import com.materialmate.app.data.local.dao.RollColorDao
import com.materialmate.app.data.local.dao.SpoolDao
import com.materialmate.app.data.local.dao.StatsDao
import com.materialmate.app.data.local.dao.StockEventDao
import com.materialmate.app.data.local.entity.BrandEntity
import com.materialmate.app.data.local.entity.ColorLabelEntity
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.DataRevisionEntity
import com.materialmate.app.data.local.entity.DailyUsageEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.MaterialSubtypeEntity
import com.materialmate.app.data.local.entity.MaterialTypeEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import com.materialmate.app.data.local.entity.RollColorEntity
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.data.local.entity.SpoolSequenceEntity
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import com.materialmate.app.data.local.entity.StockEventEntity
import com.materialmate.app.data.local.entity.WeightPresetEntity

/**
 * MaterialMate Room database, schema version 16.
 *
 * ## Migration policy
 *
 * User data is never discarded by a schema upgrade. The builder registers real
 * `Migration` objects for every released/legacy schema and has no destructive
 * fallback: an unknown old version fails loudly instead of silently recreating
 * an empty database.
 *
 * - v1 → v12: the complete historical chain of the released v4.5 app is
 *   restored in [LegacyMigrations.kt] (`MIGRATION_1_2` … `MIGRATION_11_12`),
 *   behaviour-for-behaviour. An installation on any version 1..12 therefore
 *   walks the original chain up to v12.
 * - v12 → v16, v13 → v16, v14 → v16, v15 → v16: all four legacy starts enter
 *   [LegacySchemaUpgrader], which rebuilds the tables to the exact exported v16
 *   schema inside Room's transaction, preserving rows/ids and filling the new
 *   structures (dictionary ids, `roll_color`, `businessDate`, `usage_daily`,
 *   opening `stock_event` rows). The unpublished v13/v14/v15 development
 *   schemas are supported too; an old v12 (v4.5) database composes
 *   1→…→12→16.
 *
 * ## Schema history
 *
 * - v13 (internal v5.0–5.2): optimistic `version`, frozen `businessDate`,
 *   revision + daily usage tables.
 * - v14: normalised `roll_color` child table (one row per colour component).
 * - v15: nullable indexed `brandId` / `typeId` / `subtypeId` columns with
 *   `ON DELETE SET NULL` foreign keys on inventory, logs and purchase rows.
 * - v16: append-only `stock_event` ledger ([StockEventEntity]): one immutable
 *   audit row per inventory write, written in the same transaction as the
 *   `inventory_item` projection. UPDATE / DELETE are rejected by SQLite BEFORE
 *   triggers installed by [StockEventSchema.ensure]; INSERT also bumps
 *   `data_revision`. Rows migrated from pre-v16 databases record their current
 *   balance as a single `MIGRATED_OPENING` event.
 */
@Database(
    entities = [
        InventoryItemEntity::class,
        RollColorEntity::class,
        BrandEntity::class,
        MaterialTypeEntity::class,
        MaterialSubtypeEntity::class,
        ColorLabelEntity::class,
        WeightPresetEntity::class,
        SpoolTypeEntity::class,
        SpoolEntity::class,
        SpoolSequenceEntity::class,
        ConsumptionLogEntity::class,
        PurchaseRecordEntity::class,
        DataRevisionEntity::class,
        DailyUsageEntity::class,
        StockEventEntity::class
    ],
    version = 16,
    exportSchema = true
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun inventoryDao(): InventoryDao

    abstract fun rollColorDao(): RollColorDao

    abstract fun dictionaryDao(): DictionaryDao

    abstract fun spoolDao(): SpoolDao

    abstract fun consumptionLogDao(): ConsumptionLogDao

    abstract fun statsDao(): StatsDao

    abstract fun stockEventDao(): StockEventDao

    companion object {

        internal const val DEFAULT_DATABASE_NAME = "materialmate.db"

        private fun callback(): Callback = object : Callback() {
            override fun onCreate(db: SupportSQLiteDatabase) {
                super.onCreate(db)
                SeedData.statements.forEach(db::execSQL)
                RevisionSchema.ensure(db)
                StockEventSchema.ensure(db)
            }

            override fun onOpen(db: SupportSQLiteDatabase) {
                super.onOpen(db)
                // no-op for an already-installed schema; also initialises
                // revision support in development databases created by tools.
                RevisionSchema.ensure(db)
                StockEventSchema.ensure(db)
            }
        }

        /**
         * @param databaseName injectable only so migration instrumentation tests
         * can open an isolated legacy file; production always uses the default.
         */
        fun build(
            context: Context,
            databaseName: String = DEFAULT_DATABASE_NAME
        ): AppDatabase =
            Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, databaseName)
                .addMigrations(*ALL_MIGRATIONS.toTypedArray())
                .addCallback(callback())
                .build()

        /** Used by repository instrumentation tests. */
        fun buildInMemory(context: Context): AppDatabase =
            Room.inMemoryDatabaseBuilder(context.applicationContext, AppDatabase::class.java)
                .addCallback(callback())
                .build()
    }
}

/**
 * Every registered migration, ascending by (start, end):
 * 1→2→…→12 historical chain, then the direct legacy-schema upgrades to v16.
 * Kept as one list so `AppDatabase.build` and migration tests cannot drift.
 */
internal val ALL_MIGRATIONS: List<Migration> = listOf(
    MIGRATION_1_2,
    MIGRATION_2_3,
    MIGRATION_3_4,
    MIGRATION_4_5,
    MIGRATION_5_6,
    MIGRATION_6_7,
    MIGRATION_7_8,
    MIGRATION_8_9,
    MIGRATION_9_10,
    MIGRATION_10_11,
    MIGRATION_11_12,
    MIGRATION_12_16,
    MIGRATION_13_16,
    MIGRATION_14_16,
    MIGRATION_15_16
)

/**
 * A single-row revision table plus triggers. The UI's stats flow subscribes to
 * `data_revision` only; it never materialises inventory, log or purchase tables
 * just to know that something changed.
 */
internal object RevisionSchema {
    /**
     * Every table whose change must invalidate the inventory / stats read
     * models. The spool family is included because binding, releasing,
     * exhausting or renaming a spool/type changes what the inventory page
     * shows (spool chips, search by spool number/type, available-spool lists)
     * even when inventory_item itself is untouched. These are plain
     * `CREATE TRIGGER IF NOT EXISTS` additions on open; no schema bump.
     */
    private val bumpedTables = listOf(
        "inventory_item",
        "roll_color",
        "consumption_log",
        "purchase_record",
        "spool",
        "spool_type",
        "spool_sequence",
        "stock_event"
    )

    private fun counted(row: String): String =
        "$row.kind IN ('CONSUME', 'ADJUST') AND $row.gramsDelta < 0 AND $row.businessDate <> ''"

    private fun cost(row: String): String =
        "CAST(ROUND((-${row}.gramsDelta) * 1.0 * ${row}.unitPriceCents / " +
            "(CASE WHEN ${row}.unitWeightGrams <= 0 THEN 1 ELSE ${row}.unitWeightGrams END)) AS INTEGER)"

    private val dailyTriggerNames = listOf(
        "trg_usage_daily_ai",
        "trg_usage_daily_ad",
        "trg_usage_daily_au"
    )

    private val expectedTriggerNames: List<String> = bumpedTables.flatMap { table ->
        listOf("ai", "au", "ad").map { suffix -> "trg_revision_${table}_$suffix" }
    } + dailyTriggerNames + StockEventSchema.GUARD_TRIGGERS

    /**
     * One sqlite_master lookup replaces ~29 `CREATE TRIGGER IF NOT EXISTS`
     * statements on every app open once the schema is up to date. If any
     * trigger is missing (legacy/development DB) all of them are re-ensured
     * exactly as before.
     */
    private fun hasAllTriggers(db: SupportSQLiteDatabase): Boolean {
        val placeholders = expectedTriggerNames.joinToString(",") { "?" }
        db.query(
            "SELECT COUNT(*) FROM sqlite_master WHERE type = 'trigger' AND name IN ($placeholders)",
            expectedTriggerNames.toTypedArray()
        ).use { cursor ->
            return cursor.moveToFirst() && cursor.getInt(0) == expectedTriggerNames.size
        }
    }

    fun ensure(db: SupportSQLiteDatabase) {
        db.execSQL("INSERT OR IGNORE INTO `data_revision` (`id`, `revision`) VALUES (1, 0)")
        if (hasAllTriggers(db)) return
        for (table in bumpedTables) {
            for ((suffix, event) in listOf("ai" to "INSERT", "au" to "UPDATE", "ad" to "DELETE")) {
                val trigger = "trg_revision_${table}_$suffix"
                db.execSQL(
                    "CREATE TRIGGER IF NOT EXISTS `$trigger` AFTER $event ON `$table` " +
                        "BEGIN UPDATE `data_revision` SET `revision` = `revision` + 1 WHERE `id` = 1; END"
                )
            }
        }
        installDailyRollupTriggers(db)
        installStockEventGuards(db)
    }

    /**
     * Schema v16: the append-only stock ledger's immutability guards. `stock_event`
     * is deliberately part of [bumpedTables] as well, so an INSERT bumps
     * `data_revision` like every other ledger write; its UPDATE / DELETE
     * revision triggers never fire because the BEFORE guards abort first.
     */
    private fun installStockEventGuards(db: SupportSQLiteDatabase) = StockEventSchema.ensure(db)

    /**
     * Keeps `usage_daily` exact in the same transaction as any ledger mutation.
     * Handles inserts, edits (quantity, kind, price, weight or business day)
     * and deletes/undo, without recomputing historical days from raw logs.
     */
    private fun installDailyRollupTriggers(db: SupportSQLiteDatabase) {
        val countedNew = counted("NEW")
        val countedOld = counted("OLD")
        val costNew = cost("NEW")
        val costOld = cost("OLD")

        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_usage_daily_ai` AFTER INSERT ON `consumption_log` " +
                "WHEN $countedNew BEGIN " +
                "INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`) " +
                "SELECT NEW.`businessDate`, 0, 0 WHERE NOT EXISTS " +
                "(SELECT 1 FROM `usage_daily` WHERE `businessDate` = NEW.`businessDate`); " +
                "UPDATE `usage_daily` SET `grams` = `grams` + (-NEW.`gramsDelta`), " +
                "`costCents` = `costCents` + ($costNew) " +
                "WHERE `businessDate` = NEW.`businessDate`; END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_usage_daily_ad` AFTER DELETE ON `consumption_log` " +
                "WHEN $countedOld BEGIN " +
                "INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`) " +
                "SELECT OLD.`businessDate`, 0, 0 WHERE NOT EXISTS " +
                "(SELECT 1 FROM `usage_daily` WHERE `businessDate` = OLD.`businessDate`); " +
                "UPDATE `usage_daily` SET `grams` = MAX(0, `grams` + OLD.`gramsDelta`), " +
                "`costCents` = MAX(0, `costCents` - ($costOld)) " +
                "WHERE `businessDate` = OLD.`businessDate`; END"
        )
        db.execSQL(
            "CREATE TRIGGER IF NOT EXISTS `trg_usage_daily_au` AFTER UPDATE ON `consumption_log` BEGIN " +
                "INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`) " +
                "SELECT OLD.`businessDate`, 0, 0 WHERE OLD.`businessDate` <> '' AND NOT EXISTS " +
                "(SELECT 1 FROM `usage_daily` WHERE `businessDate` = OLD.`businessDate`); " +
                "UPDATE `usage_daily` SET " +
                "`grams` = MAX(0, `grams` + CASE WHEN $countedOld THEN OLD.`gramsDelta` ELSE 0 END), " +
                "`costCents` = MAX(0, `costCents` - CASE WHEN $countedOld THEN ($costOld) ELSE 0 END) " +
                "WHERE `businessDate` = OLD.`businessDate` AND OLD.`businessDate` <> ''; " +
                "INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`) " +
                "SELECT NEW.`businessDate`, 0, 0 WHERE NEW.`businessDate` <> '' AND NOT EXISTS " +
                "(SELECT 1 FROM `usage_daily` WHERE `businessDate` = NEW.`businessDate`); " +
                "UPDATE `usage_daily` SET " +
                "`grams` = `grams` + CASE WHEN $countedNew THEN (-NEW.`gramsDelta`) ELSE 0 END, " +
                "`costCents` = `costCents` + CASE WHEN $countedNew THEN ($costNew) ELSE 0 END " +
                "WHERE `businessDate` = NEW.`businessDate` AND NEW.`businessDate` <> ''; END"
        )
    }
}

internal object SeedData {

    /** Fresh-install defaults (base rows also used by historical migration 8→9). */
    val spoolTypes = """
        INSERT INTO `spool_type` (`name`, `code`, `detachableByDefault`) VALUES
        ('拓竹原厂', 'BAM', 1), ('三绿原厂', 'SUN', 1), ('爱乐酷原厂', 'ELE', 1),
        ('JAYO原厂', 'JAO', 1), ('Kexcelled原厂', 'KED', 1)
    """.trimIndent()

    private val spoolTypesEnsure = """
        INSERT OR IGNORE INTO `spool_type` (`name`, `code`, `detachableByDefault`) VALUES
        ('拓竹原厂', 'BAM', 1), ('三绿原厂', 'SUN', 1), ('爱乐酷原厂', 'ELE', 1),
        ('JAYO原厂', 'JAO', 1), ('Kexcelled原厂', 'KED', 1)
    """.trimIndent()

    val statements: List<String> = listOf(
        """
        INSERT INTO `brand` (`name`, `code`, `sortOrder`) VALUES
        ('拓竹', 'BAM', 0), ('三绿', 'SUN', 1), ('爱乐酷', 'ELE', 2), ('JAYO', 'JAO', 3), ('Kexcelled', 'KED', 4)
        """.trimIndent(),
        """
        INSERT INTO `material_type` (`name`, `sortOrder`) VALUES
        ('PLA', 0), ('PETG', 1)
        """.trimIndent(),
        """
        INSERT INTO `material_subtype` (`name`, `sortOrder`) VALUES
        ('Basic', 0), ('Matte', 1), ('Marble', 2), ('Silk', 3)
        """.trimIndent(),
        """
        INSERT INTO `color_label` (`name`, `hex`, `code`, `sortOrder`) VALUES
        ('白', '#FFFFFF', 'WH', 0),
        ('黑', '#1E1E1E', 'BK', 1),
        ('透明', '#00FFFFFF', 'CL', 2),
        ('金', '#D4AF37', 'GD', 3),
        ('银', '#B8C0C8', 'SR', 4),
        ('蓝', '#2F6FED', 'BU', 5),
        ('灰', '#9AA0A6', 'GY', 6),
        ('红', '#E53935', 'RD', 7),
        ('绿', '#43A047', 'GN', 8),
        ('橙', '#FB8C00', 'OG', 9),
        ('黄', '#FDD835', 'YE', 10),
        ('紫', '#8E24AA', 'VT', 11),
        ('粉', '#F06292', 'PK', 12),
        ('青', '#26C6DA', 'TQ', 13),
        ('棕', '#8D6E63', 'BN', 14)
        """.trimIndent(),
        """
        INSERT INTO `weight_preset` (`grams`, `sortOrder`) VALUES
        (1000, 0), (500, 1), (2000, 2)
        """.trimIndent(),
        spoolTypes
    )

    /**
     * Additive default repair used by the legacy → v16 upgrader AFTER the old
     * dictionaries were rebuilt: every missing current default is inserted with
     * `INSERT OR IGNORE`; existing rows (including user-renamed/custom ones)
     * are never updated or overwritten. In particular a fresh old v4.5 install
     * lacked the `Silk` subtype, while upgrading v1→v12 only had Basic/Silk.
     */
    val ensureStatements: List<String> = listOf(
        """
        INSERT OR IGNORE INTO `brand` (`name`, `code`, `sortOrder`) VALUES
        ('拓竹', 'BAM', 0), ('三绿', 'SUN', 1), ('爱乐酷', 'ELE', 2), ('JAYO', 'JAO', 3), ('Kexcelled', 'KED', 4)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO `material_type` (`name`, `sortOrder`) VALUES
        ('PLA', 0), ('PETG', 1)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO `material_subtype` (`name`, `sortOrder`) VALUES
        ('Basic', 0), ('Matte', 1), ('Marble', 2), ('Silk', 3)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO `color_label` (`name`, `hex`, `code`, `sortOrder`) VALUES
        ('白', '#FFFFFF', 'WH', 0),
        ('黑', '#1E1E1E', 'BK', 1),
        ('透明', '#00FFFFFF', 'CL', 2),
        ('金', '#D4AF37', 'GD', 3),
        ('银', '#B8C0C8', 'SR', 4),
        ('蓝', '#2F6FED', 'BU', 5),
        ('灰', '#9AA0A6', 'GY', 6),
        ('红', '#E53935', 'RD', 7),
        ('绿', '#43A047', 'GN', 8),
        ('橙', '#FB8C00', 'OG', 9),
        ('黄', '#FDD835', 'YE', 10),
        ('紫', '#8E24AA', 'VT', 11),
        ('粉', '#F06292', 'PK', 12),
        ('青', '#26C6DA', 'TQ', 13),
        ('棕', '#8D6E63', 'BN', 14)
        """.trimIndent(),
        """
        INSERT OR IGNORE INTO `weight_preset` (`grams`, `sortOrder`) VALUES
        (1000, 0), (500, 1), (2000, 2)
        """.trimIndent(),
        spoolTypesEnsure
    )
}
