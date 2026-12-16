package com.materialmate.app.data.local

import android.database.sqlite.SQLiteDatabase
import java.io.File

/**
 * Raw-SQL construction of legacy MaterialMate database files for migration
 * tests. No room-testing dependency is needed: a plain [SQLiteDatabase] is
 * created with the DDL the old app version produced and `PRAGMA user_version`
 * is set to that schema version. Closing it and opening the same file through
 * [AppDatabase.build] exercises the real Room `onUpgrade` path, migration
 * transaction, post-migration schema validation, identity hash update and
 * `onOpen` callbacks.
 *
 * Supported starts: v11 (old chain entry: 11→12 then the new upgrader), v12
 * (released v4.5), v13/v14/v15 (unpublished v5 development schemas).
 *
 * The DDL below mirrors the legacy entity definitions / old migration chain:
 * - v11 = v12 minus `consumption_log.detail` and minus `purchase_record`;
 * - v12 = the released v4.5 schema (BINARY dictionaries without unique
 *   indexes, plain inventory with no indices and no `version`/IDs);
 * - v13 = v12 tables + current new columns (`inventory.version`,
 *   `consumption_log.businessDate`) + `data_revision` + `usage_daily`;
 * - v14 = v13 + `roll_color`;
 * - v15 = v14 + nullable `brandId`/`typeId`/`subtypeId` + FKs + their indexes.
 */
internal object LegacySchemaFixture {

    // --------------------------------------------------------------- seeds

    data class InventorySeed(
        val id: String,
        val ticketNo: String,
        val brandName: String = "拓竹",
        val typeName: String = "PLA",
        val subtypeName: String = "Basic",
        val colorName: String = "红",
        val colorHex: String = "#E53935",
        val colorHexes: String = "#E53935",
        val unitWeightGrams: Int = 1000,
        val remainingGrams: Int = 1000,
        val unitPriceCents: Int = 2500,
        val inboundDate: String = "2026-01-02",
        val note: String = "",
        val status: String = "UNOPENED",
        val discardReason: String = "",
        val createdAt: Long = 1_767_312_000_000L,
        val spoolRegistered: Int = 0,
        val version: Long = 0L,
        val brandId: Long? = null,
        val typeId: Long? = null,
        val subtypeId: Long? = null
    )

    data class LogSeed(
        val id: Long,
        val itemId: String,
        val occurredAt: Long,
        val kind: String,
        val gramsDelta: Int,
        val remainingAfter: Int,
        val unitWeightGrams: Int = 1000,
        val unitPriceCents: Int = 2500,
        val brandName: String = "拓竹",
        val typeName: String = "PLA",
        val subtypeName: String = "Basic",
        val colorName: String = "红",
        val detail: String = "",
        val businessDate: String = "",
        val brandId: Long? = null,
        val typeId: Long? = null,
        val subtypeId: Long? = null
    )

    data class PurchaseSeed(
        val id: String,
        val inboundDate: String = "2026-01-02",
        val recordedAt: Long = 1_767_312_000_000L,
        val brandName: String = "拓竹",
        val typeName: String = "PLA",
        val subtypeName: String = "Basic",
        val colorName: String = "红",
        val unitWeightGrams: Int = 1000,
        val rolls: Int = 1,
        val amountCents: Long = 2500L,
        val imported: Int = 1,
        val brandId: Long? = null,
        val typeId: Long? = null,
        val subtypeId: Long? = null
    )

    // ------------------------------------------------------------ open/create

    fun open(file: File, version: Int): SQLiteDatabase {
        require(version in 11..15) { "fixture supports legacy versions 11..15, got $version" }
        file.parentFile?.mkdirs()
        for (suffix in listOf("", "-wal", "-shm", "-journal")) File(file.path + suffix).delete()
        val db = SQLiteDatabase.openOrCreateDatabase(file, null)
        schemaStatements(version).forEach(db::execSQL)
        // The old app had a v1..vN user_version; Room compares it to 16 and
        // composes the registered migration path for that exact start version.
        db.execSQL("PRAGMA user_version = $version")
        return db
    }

    private fun schemaStatements(version: Int): List<String> {
        val statements = ArrayList<String>()
        statements += inventoryDdl(version)
        statements += brandDdl
        statements += materialTypeDdl
        statements += materialSubtypeDdl
        statements += colorLabelDdl
        statements += weightPresetDdl
        statements += spoolTypeDdl
        statements += spoolTypeIndexes
        statements += spoolDdl
        statements += spoolIndexes
        statements += spoolSequenceDdl
        statements += consumptionLogDdl(version)
        statements += consumptionLogIndexes(version)
        if (version >= 12) {
            statements += purchaseRecordDdl(version)
            statements += purchaseIndexes(version)
        }
        if (version >= 13) {
            statements += dataRevisionDdl
            statements += usageDailyDdl
            // Deliberately no inventory indexes (and in particular no unique
            // ticket index) on the old development schemas: the current unique
            // index is new in v16, so legacy data may contain duplicate ticket
            // numbers. The migration has to reconcile them itself.
        }
        if (version >= 14) {
            statements += rollColorDdl
            statements += rollColorIndexes
        }
        return statements
    }

    // ---------------------------------------------------------------- table DDL

    private fun inventoryDdl(version: Int): String {
        val base = "`id` TEXT NOT NULL, `ticketNo` TEXT NOT NULL, `brandName` TEXT NOT NULL, " +
            "`typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL DEFAULT '', `colorName` TEXT NOT NULL, " +
            "`colorHex` TEXT NOT NULL, `colorHexes` TEXT NOT NULL DEFAULT '', `unitWeightGrams` INTEGER NOT NULL, " +
            "`remainingGrams` INTEGER NOT NULL, `unitPriceCents` INTEGER NOT NULL, `inboundDate` TEXT NOT NULL, " +
            "`note` TEXT NOT NULL, `status` TEXT NOT NULL DEFAULT 'IN_STOCK', " +
            "`discardReason` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL, " +
            "`spoolRegistered` INTEGER NOT NULL DEFAULT 0"
        return when {
            version <= 12 -> "CREATE TABLE `inventory_item` ($base, PRIMARY KEY(`id`))"
            version <= 14 -> "CREATE TABLE `inventory_item` ($base, `version` INTEGER NOT NULL DEFAULT 0, PRIMARY KEY(`id`))"
            else -> "CREATE TABLE `inventory_item` ($base, `version` INTEGER NOT NULL DEFAULT 0, " +
                "`brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, `subtypeId` INTEGER DEFAULT NULL, " +
                "PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
        }
    }

    private val brandDdl =
        "CREATE TABLE `brand` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
            "`code` TEXT NOT NULL DEFAULT '', `sortOrder` INTEGER NOT NULL)"
    private val materialTypeDdl =
        "CREATE TABLE `material_type` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)"
    private val materialSubtypeDdl =
        "CREATE TABLE `material_subtype` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)"
    private val colorLabelDdl =
        "CREATE TABLE `color_label` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL, " +
            "`hex` TEXT NOT NULL, `code` TEXT NOT NULL DEFAULT '', `sortOrder` INTEGER NOT NULL)"
    private val weightPresetDdl =
        "CREATE TABLE `weight_preset` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `grams` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)"

    private val spoolTypeDdl =
        "CREATE TABLE `spool_type` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, " +
            "`code` TEXT NOT NULL COLLATE NOCASE, `detachableByDefault` INTEGER NOT NULL)"
    private val spoolTypeIndexes = listOf(
        "CREATE UNIQUE INDEX `index_spool_type_name` ON `spool_type` (`name`)",
        "CREATE UNIQUE INDEX `index_spool_type_code` ON `spool_type` (`code`)"
    )
    private val spoolDdl =
        "CREATE TABLE `spool` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, " +
            "`typeId` INTEGER NOT NULL, `detachable` INTEGER NOT NULL, `itemId` TEXT, `exhausted` INTEGER NOT NULL, " +
            "FOREIGN KEY(`typeId`) REFERENCES `spool_type`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION, " +
            "FOREIGN KEY(`itemId`) REFERENCES `inventory_item`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
    private val spoolIndexes = listOf(
        "CREATE INDEX `index_spool_typeId` ON `spool` (`typeId`)",
        "CREATE UNIQUE INDEX `index_spool_number` ON `spool` (`number`)",
        "CREATE UNIQUE INDEX `index_spool_itemId` ON `spool` (`itemId`)"
    )
    private val spoolSequenceDdl =
        "CREATE TABLE `spool_sequence` (`code` TEXT NOT NULL, `lastNumber` INTEGER NOT NULL, PRIMARY KEY(`code`))"

    private fun consumptionLogDdl(version: Int): String {
        val base = "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, " +
            "`kind` TEXT NOT NULL, `gramsDelta` INTEGER NOT NULL, `remainingAfter` INTEGER NOT NULL, " +
            "`unitWeightGrams` INTEGER NOT NULL, `unitPriceCents` INTEGER NOT NULL, `brandName` TEXT NOT NULL, " +
            "`typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL, `colorName` TEXT NOT NULL"
        return when {
            version <= 11 -> "CREATE TABLE `consumption_log` ($base)"
            version == 12 -> "CREATE TABLE `consumption_log` ($base, `detail` TEXT NOT NULL DEFAULT '')"
            version <= 14 -> "CREATE TABLE `consumption_log` ($base, `detail` TEXT NOT NULL DEFAULT '', " +
                "`businessDate` TEXT NOT NULL DEFAULT '')"
            else -> "CREATE TABLE `consumption_log` ($base, `detail` TEXT NOT NULL DEFAULT '', " +
                "`businessDate` TEXT NOT NULL DEFAULT '', `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, " +
                "`subtypeId` INTEGER DEFAULT NULL, " +
                "FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
        }
    }

    private fun consumptionLogIndexes(version: Int): List<String> {
        val base = listOf(
            "CREATE INDEX `index_consumption_log_itemId` ON `consumption_log` (`itemId`)",
            "CREATE INDEX `index_consumption_log_occurredAt` ON `consumption_log` (`occurredAt`)"
        )
        if (version <= 12) return base
        val expanded = base + listOf(
            "CREATE INDEX `index_consumption_log_item_time` ON `consumption_log` (`itemId`, `occurredAt`, `id`)",
            "CREATE INDEX `index_consumption_log_time_id` ON `consumption_log` (`occurredAt`, `id`)",
            "CREATE INDEX `index_consumption_log_day_kind` ON `consumption_log` (`businessDate`, `kind`)",
            "CREATE INDEX `index_consumption_log_kind_time` ON `consumption_log` (`kind`, `occurredAt`, `id`)"
        )
        return if (version >= 15) expanded + listOf(
            "CREATE INDEX `index_consumption_log_brandId` ON `consumption_log` (`brandId`)",
            "CREATE INDEX `index_consumption_log_typeId` ON `consumption_log` (`typeId`)",
            "CREATE INDEX `index_consumption_log_subtypeId` ON `consumption_log` (`subtypeId`)"
        ) else expanded
    }

    private fun purchaseRecordDdl(version: Int): String {
        val base = "`id` TEXT NOT NULL, `inboundDate` TEXT NOT NULL, `recordedAt` INTEGER NOT NULL, " +
            "`brandName` TEXT NOT NULL, `typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL, `colorName` TEXT NOT NULL, " +
            "`unitWeightGrams` INTEGER NOT NULL, `rolls` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, " +
            "`imported` INTEGER NOT NULL"
        return if (version <= 14) {
            "CREATE TABLE `purchase_record` ($base, PRIMARY KEY(`id`))"
        } else {
            "CREATE TABLE `purchase_record` ($base, `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, " +
                "`subtypeId` INTEGER DEFAULT NULL, PRIMARY KEY(`id`), " +
                "FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL, " +
                "FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
        }
    }

    private fun purchaseIndexes(version: Int): List<String> {
        if (version <= 12) return emptyList()
        val base = listOf(
            "CREATE INDEX `index_purchase_record_date` ON `purchase_record` (`inboundDate`, `recordedAt`)",
            "CREATE INDEX `index_purchase_record_spec_date` ON `purchase_record` (`brandName`, `typeName`, `subtypeName`, `unitWeightGrams`, `inboundDate`)"
        )
        return if (version >= 15) base + listOf(
            "CREATE INDEX `index_purchase_record_brandId` ON `purchase_record` (`brandId`)",
            "CREATE INDEX `index_purchase_record_typeId` ON `purchase_record` (`typeId`)",
            "CREATE INDEX `index_purchase_record_subtypeId` ON `purchase_record` (`subtypeId`)"
        ) else base
    }

    private val rollColorDdl =
        "CREATE TABLE `roll_color` (`itemId` TEXT NOT NULL, `position` INTEGER NOT NULL, `name` TEXT NOT NULL, " +
            "`hex` TEXT NOT NULL, `colorLabelId` INTEGER, PRIMARY KEY(`itemId`, `position`), " +
            "FOREIGN KEY(`itemId`) REFERENCES `inventory_item`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE, " +
            "FOREIGN KEY(`colorLabelId`) REFERENCES `color_label`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
    private val rollColorIndexes = listOf(
        "CREATE INDEX `index_roll_color_itemId` ON `roll_color` (`itemId`)",
        "CREATE INDEX `index_roll_color_colorLabelId` ON `roll_color` (`colorLabelId`)"
    )
    private val dataRevisionDdl =
        "CREATE TABLE `data_revision` (`id` INTEGER NOT NULL, `revision` INTEGER NOT NULL, PRIMARY KEY(`id`))"
    private val usageDailyDdl =
        "CREATE TABLE `usage_daily` (`businessDate` TEXT NOT NULL, `grams` INTEGER NOT NULL, `costCents` INTEGER NOT NULL, PRIMARY KEY(`businessDate`))"

    // ----------------------------------------------------------- seed helpers

    /**
     * Fresh v4.5 defaults plus one custom brand, one custom spool type and a
     * custom colour. Notably the loyal v4.5 install seeded only Basic / Matte /
     * Marble subtypes — no Silk; the upgrader must add it without overwriting
     * anything below. Dictionary ids 1..6 are intentional so tests can assert
     * exact id preservation and reference remapping.
     */
    fun seedBaseDictionaries(db: SQLiteDatabase) {
        db.execSQL(
            "INSERT INTO `brand` (`id`, `name`, `code`, `sortOrder`) VALUES " +
                "(1, '拓竹', 'BAM', 0), (2, '三绿', 'SUN', 1), (3, '爱乐酷', 'ELE', 2), " +
                "(4, 'JAYO', 'JAO', 3), (5, 'Kexcelled', 'KED', 4), (6, '旧版自定义品牌', 'CUS', 5)"
        )
        db.execSQL(
            "INSERT INTO `material_type` (`id`, `name`, `sortOrder`) VALUES (1, 'PLA', 0), (2, 'PETG', 1)"
        )
        db.execSQL(
            "INSERT INTO `material_subtype` (`id`, `name`, `sortOrder`) VALUES " +
                "(1, 'Basic', 0), (2, 'Matte', 1), (3, 'Marble', 2)"
        )
        db.execSQL(
            "INSERT INTO `color_label` (`id`, `name`, `hex`, `code`, `sortOrder`) VALUES " +
                "(1, '白', '#FFFFFF', 'WH', 0), (2, '黑', '#1E1E1E', 'BK', 1), " +
                "(3, '透明', '#00FFFFFF', 'CL', 2), (4, '金', '#D4AF37', 'GD', 3), " +
                "(5, '银', '#B8C0C8', 'SR', 4), (6, '蓝', '#2F6FED', 'BU', 5), " +
                "(7, '灰', '#9AA0A6', 'GY', 6), (8, '红', '#E53935', 'RD', 7), " +
                "(9, '绿', '#43A047', 'GN', 8), (10, '橙', '#FB8C00', 'OG', 9), " +
                "(11, '黄', '#FDD835', 'YE', 10), (12, '紫', '#8E24AA', 'VT', 11), " +
                "(13, '粉', '#F06292', 'PK', 12), (14, '青', '#26C6DA', 'TQ', 13), " +
                "(15, '棕', '#8D6E63', 'BN', 14)"
        )
        db.execSQL(
            "INSERT INTO `weight_preset` (`id`, `grams`, `sortOrder`) VALUES " +
                "(1, 1000, 0), (2, 500, 1), (3, 2000, 2)"
        )
        db.execSQL(
            "INSERT INTO `spool_type` (`id`, `name`, `code`, `detachableByDefault`) VALUES " +
                "(1, '拓竹原厂', 'BAM', 1), (2, '三绿原厂', 'SUN', 1), (3, '爱乐酷原厂', 'ELE', 1), " +
                "(4, 'JAYO原厂', 'JAO', 1), (5, 'Kexcelled原厂', 'KED', 1), (6, '旧版料盘', 'OLD', 0)"
        )
    }

    fun insertInventory(db: SQLiteDatabase, version: Int, row: InventorySeed) {
        val cols = ArrayList<String>()
        val vals = ArrayList<String>()
        fun text(col: String, value: String) { cols += col; vals += literal(value) }
        fun int(col: String, value: Number) { cols += col; vals += value.toString() }
        text("id", row.id); text("ticketNo", row.ticketNo); text("brandName", row.brandName)
        text("typeName", row.typeName); text("subtypeName", row.subtypeName); text("colorName", row.colorName)
        text("colorHex", row.colorHex); text("colorHexes", row.colorHexes)
        int("unitWeightGrams", row.unitWeightGrams); int("remainingGrams", row.remainingGrams)
        int("unitPriceCents", row.unitPriceCents); text("inboundDate", row.inboundDate); text("note", row.note)
        text("status", row.status); text("discardReason", row.discardReason); int("createdAt", row.createdAt)
        int("spoolRegistered", row.spoolRegistered)
        if (version >= 13) int("version", row.version)
        if (version >= 15) {
            cols += listOf("brandId", "typeId", "subtypeId")
            vals += listOf(row.brandId, row.typeId, row.subtypeId).map { it?.toString() ?: "NULL" }
        }
        db.execSQL(
            "INSERT INTO `inventory_item` (${cols.joinToString(", ") { "`$it`" }}) VALUES (${vals.joinToString(", ")})"
        )
    }

    fun insertLog(db: SQLiteDatabase, version: Int, row: LogSeed) {
        val cols = ArrayList<String>()
        val vals = ArrayList<String>()
        fun text(col: String, value: String) { cols += col; vals += literal(value) }
        fun int(col: String, value: Number) { cols += col; vals += value.toString() }
        int("id", row.id); text("itemId", row.itemId); int("occurredAt", row.occurredAt); text("kind", row.kind)
        int("gramsDelta", row.gramsDelta); int("remainingAfter", row.remainingAfter)
        int("unitWeightGrams", row.unitWeightGrams); int("unitPriceCents", row.unitPriceCents)
        text("brandName", row.brandName); text("typeName", row.typeName); text("subtypeName", row.subtypeName)
        text("colorName", row.colorName)
        if (version >= 12) text("detail", row.detail)
        if (version >= 13) text("businessDate", row.businessDate)
        if (version >= 15) {
            cols += listOf("brandId", "typeId", "subtypeId")
            vals += listOf(row.brandId, row.typeId, row.subtypeId).map { it?.toString() ?: "NULL" }
        }
        db.execSQL(
            "INSERT INTO `consumption_log` (${cols.joinToString(", ") { "`$it`" }}) VALUES (${vals.joinToString(", ")})"
        )
    }

    fun insertPurchase(db: SQLiteDatabase, version: Int, row: PurchaseSeed) {
        val cols = ArrayList<String>()
        val vals = ArrayList<String>()
        fun text(col: String, value: String) { cols += col; vals += literal(value) }
        fun int(col: String, value: Number) { cols += col; vals += value.toString() }
        text("id", row.id); text("inboundDate", row.inboundDate); int("recordedAt", row.recordedAt)
        text("brandName", row.brandName); text("typeName", row.typeName); text("subtypeName", row.subtypeName)
        text("colorName", row.colorName); int("unitWeightGrams", row.unitWeightGrams); int("rolls", row.rolls)
        int("amountCents", row.amountCents); int("imported", row.imported)
        if (version >= 15) {
            cols += listOf("brandId", "typeId", "subtypeId")
            vals += listOf(row.brandId, row.typeId, row.subtypeId).map { it?.toString() ?: "NULL" }
        }
        db.execSQL(
            "INSERT INTO `purchase_record` (${cols.joinToString(", ") { "`$it`" }}) VALUES (${vals.joinToString(", ")})"
        )
    }

    fun insertRollColor(
        db: SQLiteDatabase,
        itemId: String,
        position: Int,
        name: String,
        hex: String,
        colorLabelId: Long?
    ) {
        db.execSQL(
            "INSERT INTO `roll_color` (`itemId`, `position`, `name`, `hex`, `colorLabelId`) VALUES " +
                "(${literal(itemId)}, $position, ${literal(name)}, ${literal(hex)}, ${colorLabelId?.toString() ?: "NULL"})"
        )
    }

    fun insertSpool(
        db: SQLiteDatabase,
        id: Long,
        number: String,
        typeId: Long,
        detachable: Int,
        itemId: String?,
        exhausted: Int
    ) {
        db.execSQL(
            "INSERT INTO `spool` (`id`, `number`, `typeId`, `detachable`, `itemId`, `exhausted`) VALUES " +
                "($id, ${literal(number)}, $typeId, $detachable, ${itemId?.let(::literal) ?: "NULL"}, $exhausted)"
        )
    }

    fun insertSpoolSequence(db: SQLiteDatabase, code: String, lastNumber: Long) {
        db.execSQL(
            "INSERT INTO `spool_sequence` (`code`, `lastNumber`) VALUES (${literal(code)}, $lastNumber)"
        )
    }

    private fun literal(value: String): String = "'" + value.replace("'", "''") + "'"
}
