package com.materialmate.app.data.local

import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.domain.BrandCodes
import com.materialmate.app.domain.ColorCodes

/*
 * Restored historical migration chain of the released v4.5 app (Room schema 1 → 12).
 *
 * These objects are the original migrations from the v4.5 `AppDatabase`, kept
 * behaviour-for-behaviour so an old installation at ANY schema version 1..12
 * can still be upgraded in place. The current v16 schema is reached from v12
 * through [MIGRATION_12_16]; Room therefore composes 1→2→…→12→16 (and uses the
 * direct 13→16 / 14→16 / 15→16 objects for the unpublished v5 development
 * schemas).
 *
 * Do not "clean up" the intentionally historical quirks below without a
 * migration test:
 * - 1→2 inserts only Basic/Silk and backfills every old inventory row to Basic;
 * - 2→3 / 3→4 / 4→5 backfill the legacy colour/brand codes from names;
 * - 5→6 / 6→7 rewrite stock statuses (IN_STOCK → UNOPENED/IN_USE);
 * - 8→9 creates the spool tables and inserts the five original spool types;
 * - 9→10 drops the short-lived `spool_release` table;
 * - 11→12 creates `purchase_record` and backfills one imported row per roll.
 *
 * Current defaults not produced by this old chain (for example the `Silk`
 * subtype on a fresh v4.5 install) are added additively by the v12..15→16
 * upgrader with `INSERT OR IGNORE`, never by changing these historical steps.
 */

// 库存新增耗材子项（Basic / Silk），历史库存的子项留空
internal val MIGRATION_1_2: Migration = object : Migration(1, 2) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `inventory_item` ADD COLUMN `subtypeName` TEXT NOT NULL DEFAULT ''"
        )
        // 子项未选择时默认为 Basic，历史库存同样统一归入 Basic
        db.execSQL("UPDATE `inventory_item` SET `subtypeName` = 'Basic'")
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `material_subtype` " +
                "(`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL, `sortOrder` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `material_subtype` (`name`, `sortOrder`) " +
                "VALUES ('Basic', 0), ('Silk', 1)"
        )
    }
}

// 颜色字典新增「字母标识」，用于入库单号；历史颜色按名称自动回填
internal val MIGRATION_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `color_label` ADD COLUMN `code` TEXT NOT NULL DEFAULT ''"
        )
        db.query("SELECT `id`, `name` FROM `color_label`").use { cursor ->
            while (cursor.moveToNext()) {
                db.execSQL(
                    "UPDATE `color_label` SET `code` = ? WHERE `id` = ?",
                    arrayOf(ColorCodes.of(cursor.getString(1)), cursor.getLong(0))
                )
            }
        }
    }
}

// 颜色代号由自定的三字母改为 IEC 60757 / GB/T 13534 两字母代号
internal val MIGRATION_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.query("SELECT `id`, `name` FROM `color_label`").use { cursor ->
            while (cursor.moveToNext()) {
                db.execSQL(
                    "UPDATE `color_label` SET `code` = ? WHERE `id` = ?",
                    arrayOf(ColorCodes.of(cursor.getString(1)), cursor.getLong(0))
                )
            }
        }
    }
}

// 品牌字典新增「字母标识」，用于入库单号；历史品牌按名称自动回填
internal val MIGRATION_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `brand` ADD COLUMN `code` TEXT NOT NULL DEFAULT ''"
        )
        db.query("SELECT `id`, `name` FROM `brand`").use { cursor ->
            while (cursor.moveToNext()) {
                db.execSQL(
                    "UPDATE `brand` SET `code` = ? WHERE `id` = ?",
                    arrayOf(BrandCodes.of(cursor.getString(1)), cursor.getLong(0))
                )
            }
        }
    }
}

// 库存新增耗材状态与废弃理由；历史库存默认已入库，剩余 0 g 的自动记为已用尽
internal val MIGRATION_5_6: Migration = object : Migration(5, 6) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `inventory_item` ADD COLUMN `status` TEXT NOT NULL DEFAULT 'IN_STOCK'"
        )
        db.execSQL(
            "ALTER TABLE `inventory_item` ADD COLUMN `discardReason` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL(
            "UPDATE `inventory_item` SET `status` = 'USED_UP' WHERE `remainingGrams` = 0"
        )
    }
}

// 耗材状态由「已入库 / 已用尽 / 已废弃」改为「未拆封 / 已使用 / 已用尽 / 已废弃」：
// 旧的 IN_STOCK 按克数细分，整卷未动的记为未拆封，其余记为已使用
internal val MIGRATION_6_7: Migration = object : Migration(6, 7) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "UPDATE `inventory_item` SET `status` = " +
                "CASE WHEN `remainingGrams` >= `unitWeightGrams` " +
                "THEN 'UNOPENED' ELSE 'IN_USE' END " +
                "WHERE `status` = 'IN_STOCK'"
        )
    }
}

// 库存新增多色字段（丝绸料可存 1–3 个颜色），历史库存回填为单色
internal val MIGRATION_7_8: Migration = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "ALTER TABLE `inventory_item` ADD COLUMN `colorHexes` TEXT NOT NULL DEFAULT ''"
        )
        db.execSQL("UPDATE `inventory_item` SET `colorHexes` = `colorHex`")
    }
}

internal val MIGRATION_8_9: Migration = object : Migration(8, 9) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `inventory_item` ADD COLUMN `spoolRegistered` INTEGER NOT NULL DEFAULT 0")
        db.execSQL(
            "CREATE TABLE `spool_type` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`name` TEXT NOT NULL COLLATE NOCASE, `code` TEXT NOT NULL COLLATE NOCASE, " +
                "`detachableByDefault` INTEGER NOT NULL)"
        )
        db.execSQL("CREATE UNIQUE INDEX `index_spool_type_name` ON `spool_type` (`name`)")
        db.execSQL("CREATE UNIQUE INDEX `index_spool_type_code` ON `spool_type` (`code`)")
        db.execSQL(
            "CREATE TABLE `spool` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`number` TEXT NOT NULL, `typeId` INTEGER NOT NULL, `detachable` INTEGER NOT NULL, " +
                "`itemId` TEXT, `exhausted` INTEGER NOT NULL, " +
                "FOREIGN KEY(`typeId`) REFERENCES `spool_type`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION, " +
                "FOREIGN KEY(`itemId`) REFERENCES `inventory_item`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL)"
        )
        db.execSQL("CREATE INDEX `index_spool_typeId` ON `spool` (`typeId`)")
        db.execSQL("CREATE UNIQUE INDEX `index_spool_number` ON `spool` (`number`)")
        db.execSQL("CREATE UNIQUE INDEX `index_spool_itemId` ON `spool` (`itemId`)")
        db.execSQL("CREATE TABLE `spool_sequence` (`code` TEXT NOT NULL PRIMARY KEY, `lastNumber` INTEGER NOT NULL)")
        db.execSQL(
            "CREATE TABLE `spool_release` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`spoolId` INTEGER NOT NULL, `ticketNo` TEXT NOT NULL, `reason` TEXT NOT NULL, " +
                "`reactivated` INTEGER NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "FOREIGN KEY(`spoolId`) REFERENCES `spool`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE)"
        )
        db.execSQL("CREATE INDEX `index_spool_release_spoolId` ON `spool_release` (`spoolId`)")
        db.execSQL(SeedData.spoolTypes)
    }
}

internal val MIGRATION_9_10: Migration = object : Migration(9, 10) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP TABLE IF EXISTS `spool_release`")
    }
}

// v11：新增库存变更流水（消耗 / 手动调整 / 废弃 / 删除），供数据页 7 / 30 天窗口与库存走势使用。
// 旧版本没有流水可回填，历史月份继续由剩余量线性摊分估算。
internal val MIGRATION_10_11: Migration = object : Migration(10, 11) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `consumption_log` (" +
                "`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                "`itemId` TEXT NOT NULL, " +
                "`occurredAt` INTEGER NOT NULL, " +
                "`kind` TEXT NOT NULL, " +
                "`gramsDelta` INTEGER NOT NULL, " +
                "`remainingAfter` INTEGER NOT NULL, " +
                "`unitWeightGrams` INTEGER NOT NULL, " +
                "`unitPriceCents` INTEGER NOT NULL, " +
                "`brandName` TEXT NOT NULL, " +
                "`typeName` TEXT NOT NULL, " +
                "`subtypeName` TEXT NOT NULL, " +
                "`colorName` TEXT NOT NULL)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_consumption_log_itemId` " +
                "ON `consumption_log` (`itemId`)"
        )
        db.execSQL(
            "CREATE INDEX IF NOT EXISTS `index_consumption_log_occurredAt` " +
                "ON `consumption_log` (`occurredAt`)"
        )
    }
}

internal val MIGRATION_11_12: Migration = object : Migration(11, 12) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("ALTER TABLE `consumption_log` ADD COLUMN `detail` TEXT NOT NULL DEFAULT ''")
        db.execSQL(
            "CREATE TABLE `purchase_record` (`id` TEXT NOT NULL PRIMARY KEY, " +
                "`inboundDate` TEXT NOT NULL, `recordedAt` INTEGER NOT NULL, " +
                "`brandName` TEXT NOT NULL, `typeName` TEXT NOT NULL, " +
                "`subtypeName` TEXT NOT NULL, `colorName` TEXT NOT NULL, " +
                "`unitWeightGrams` INTEGER NOT NULL, `rolls` INTEGER NOT NULL, " +
                "`amountCents` INTEGER NOT NULL, `imported` INTEGER NOT NULL)"
        )
        db.execSQL(
            "INSERT INTO `purchase_record` SELECT `id`, `inboundDate`, `createdAt`, " +
                "`brandName`, `typeName`, `subtypeName`, `colorName`, `unitWeightGrams`, " +
                "1, `unitPriceCents`, 1 FROM `inventory_item`"
        )
    }
}
