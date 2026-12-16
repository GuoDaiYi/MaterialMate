package com.materialmate.app.data.local

/**
 * Exact target DDL of schema v16, mirrored from
 * `app/schemas/com.materialmate.app.data.local.AppDatabase/16.json`.
 *
 * The legacy upgrader rebuilds every pre-v16 table from these statements
 * (never from the old table definition) so Room's post-migration schema
 * validation sees the same tables, columns, defaults, collations, primary
 * keys, foreign keys, uniqueness and indexes as a freshly created v16
 * database. Keep this file in sync with the exported schema whenever the
 * entity definitions change.
 */
internal object V16TargetDdl {

    /** All 15 schema tables, in the order used by a fresh Room create. */
    val tables: List<String> = listOf(
        "CREATE TABLE IF NOT EXISTS `inventory_item` (`id` TEXT NOT NULL, `ticketNo` TEXT NOT NULL, `brandName` TEXT NOT NULL, `typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL DEFAULT '', `colorName` TEXT NOT NULL, `colorHex` TEXT NOT NULL, `colorHexes` TEXT NOT NULL DEFAULT '', `unitWeightGrams` INTEGER NOT NULL, `remainingGrams` INTEGER NOT NULL, `unitPriceCents` INTEGER NOT NULL, `inboundDate` TEXT NOT NULL, `note` TEXT NOT NULL, `status` TEXT NOT NULL DEFAULT 'IN_STOCK', `discardReason` TEXT NOT NULL DEFAULT '', `createdAt` INTEGER NOT NULL, `spoolRegistered` INTEGER NOT NULL DEFAULT 0, `version` INTEGER NOT NULL DEFAULT 0, `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, `subtypeId` INTEGER DEFAULT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE TABLE IF NOT EXISTS `roll_color` (`itemId` TEXT NOT NULL, `position` INTEGER NOT NULL, `name` TEXT NOT NULL, `hex` TEXT NOT NULL, `colorLabelId` INTEGER, PRIMARY KEY(`itemId`, `position`), FOREIGN KEY(`itemId`) REFERENCES `inventory_item`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE , FOREIGN KEY(`colorLabelId`) REFERENCES `color_label`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE TABLE IF NOT EXISTS `brand` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `code` TEXT NOT NULL COLLATE NOCASE DEFAULT '', `sortOrder` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `material_type` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `sortOrder` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `material_subtype` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `sortOrder` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `color_label` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `hex` TEXT NOT NULL, `code` TEXT NOT NULL COLLATE NOCASE DEFAULT '', `sortOrder` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `weight_preset` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `grams` INTEGER NOT NULL, `sortOrder` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `spool_type` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `name` TEXT NOT NULL COLLATE NOCASE, `code` TEXT NOT NULL COLLATE NOCASE, `detachableByDefault` INTEGER NOT NULL)",
        "CREATE TABLE IF NOT EXISTS `spool` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `number` TEXT NOT NULL, `typeId` INTEGER NOT NULL, `detachable` INTEGER NOT NULL, `itemId` TEXT, `exhausted` INTEGER NOT NULL, FOREIGN KEY(`typeId`) REFERENCES `spool_type`(`id`) ON UPDATE NO ACTION ON DELETE NO ACTION , FOREIGN KEY(`itemId`) REFERENCES `inventory_item`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE TABLE IF NOT EXISTS `spool_sequence` (`code` TEXT NOT NULL, `lastNumber` INTEGER NOT NULL, PRIMARY KEY(`code`))",
        "CREATE TABLE IF NOT EXISTS `consumption_log` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL, `kind` TEXT NOT NULL, `gramsDelta` INTEGER NOT NULL, `remainingAfter` INTEGER NOT NULL, `unitWeightGrams` INTEGER NOT NULL, `unitPriceCents` INTEGER NOT NULL, `brandName` TEXT NOT NULL, `typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL, `colorName` TEXT NOT NULL, `detail` TEXT NOT NULL DEFAULT '', `businessDate` TEXT NOT NULL DEFAULT '', `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, `subtypeId` INTEGER DEFAULT NULL, FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE TABLE IF NOT EXISTS `purchase_record` (`id` TEXT NOT NULL, `inboundDate` TEXT NOT NULL, `recordedAt` INTEGER NOT NULL, `brandName` TEXT NOT NULL, `typeName` TEXT NOT NULL, `subtypeName` TEXT NOT NULL, `colorName` TEXT NOT NULL, `unitWeightGrams` INTEGER NOT NULL, `rolls` INTEGER NOT NULL, `amountCents` INTEGER NOT NULL, `imported` INTEGER NOT NULL, `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, `subtypeId` INTEGER DEFAULT NULL, PRIMARY KEY(`id`), FOREIGN KEY(`brandId`) REFERENCES `brand`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`typeId`) REFERENCES `material_type`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL , FOREIGN KEY(`subtypeId`) REFERENCES `material_subtype`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL )",
        "CREATE TABLE IF NOT EXISTS `data_revision` (`id` INTEGER NOT NULL, `revision` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        "CREATE TABLE IF NOT EXISTS `usage_daily` (`businessDate` TEXT NOT NULL, `grams` INTEGER NOT NULL, `costCents` INTEGER NOT NULL, PRIMARY KEY(`businessDate`))",
        "CREATE TABLE IF NOT EXISTS `stock_event` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `itemId` TEXT NOT NULL, `ticketNo` TEXT NOT NULL DEFAULT '', `eventType` TEXT NOT NULL, `occurredAt` INTEGER NOT NULL DEFAULT 0, `businessDate` TEXT NOT NULL DEFAULT '', `deltaGrams` INTEGER NOT NULL DEFAULT 0, `remainingAfter` INTEGER NOT NULL DEFAULT 0, `statusAfter` TEXT NOT NULL DEFAULT '', `unitWeightGrams` INTEGER NOT NULL DEFAULT 0, `unitPriceCents` INTEGER NOT NULL DEFAULT 0, `brandName` TEXT NOT NULL DEFAULT '', `typeName` TEXT NOT NULL DEFAULT '', `subtypeName` TEXT NOT NULL DEFAULT '', `brandId` INTEGER DEFAULT NULL, `typeId` INTEGER DEFAULT NULL, `subtypeId` INTEGER DEFAULT NULL, `colorName` TEXT NOT NULL DEFAULT '', `colorHex` TEXT NOT NULL DEFAULT '', `colorHexes` TEXT NOT NULL DEFAULT '', `note` TEXT NOT NULL DEFAULT '', `detail` TEXT NOT NULL DEFAULT '', `referenceLogId` INTEGER DEFAULT NULL)"
    )

    /** All schema indexes, created after the data copy. */
    val indexes: List<String> = listOf(
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_createdAt` ON `inventory_item` (`createdAt`)",
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_group` ON `inventory_item` (`brandName`, `typeName`, `subtypeName`, `colorName`, `unitWeightGrams`)",
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_type_status` ON `inventory_item` (`typeName`, `status`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_inventory_item_ticketNo` ON `inventory_item` (`ticketNo`)",
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_brandId` ON `inventory_item` (`brandId`)",
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_typeId` ON `inventory_item` (`typeId`)",
        "CREATE INDEX IF NOT EXISTS `index_inventory_item_subtypeId` ON `inventory_item` (`subtypeId`)",
        "CREATE INDEX IF NOT EXISTS `index_roll_color_itemId` ON `roll_color` (`itemId`)",
        "CREATE INDEX IF NOT EXISTS `index_roll_color_colorLabelId` ON `roll_color` (`colorLabelId`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_brand_name` ON `brand` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_brand_code` ON `brand` (`code`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_material_type_name` ON `material_type` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_material_subtype_name` ON `material_subtype` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_color_label_name` ON `color_label` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_color_label_code` ON `color_label` (`code`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_weight_preset_grams` ON `weight_preset` (`grams`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_spool_type_name` ON `spool_type` (`name`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_spool_type_code` ON `spool_type` (`code`)",
        "CREATE INDEX IF NOT EXISTS `index_spool_typeId` ON `spool` (`typeId`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_spool_number` ON `spool` (`number`)",
        "CREATE UNIQUE INDEX IF NOT EXISTS `index_spool_itemId` ON `spool` (`itemId`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_itemId` ON `consumption_log` (`itemId`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_occurredAt` ON `consumption_log` (`occurredAt`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_item_time` ON `consumption_log` (`itemId`, `occurredAt`, `id`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_time_id` ON `consumption_log` (`occurredAt`, `id`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_day_kind` ON `consumption_log` (`businessDate`, `kind`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_kind_time` ON `consumption_log` (`kind`, `occurredAt`, `id`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_brandId` ON `consumption_log` (`brandId`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_typeId` ON `consumption_log` (`typeId`)",
        "CREATE INDEX IF NOT EXISTS `index_consumption_log_subtypeId` ON `consumption_log` (`subtypeId`)",
        "CREATE INDEX IF NOT EXISTS `index_purchase_record_date` ON `purchase_record` (`inboundDate`, `recordedAt`)",
        "CREATE INDEX IF NOT EXISTS `index_purchase_record_spec_date` ON `purchase_record` (`brandName`, `typeName`, `subtypeName`, `unitWeightGrams`, `inboundDate`)",
        "CREATE INDEX IF NOT EXISTS `index_purchase_record_brandId` ON `purchase_record` (`brandId`)",
        "CREATE INDEX IF NOT EXISTS `index_purchase_record_typeId` ON `purchase_record` (`typeId`)",
        "CREATE INDEX IF NOT EXISTS `index_purchase_record_subtypeId` ON `purchase_record` (`subtypeId`)",
        "CREATE INDEX IF NOT EXISTS `index_stock_event_item_id` ON `stock_event` (`itemId`, `id`)",
        "CREATE INDEX IF NOT EXISTS `index_stock_event_occurredAt` ON `stock_event` (`occurredAt`)",
        "CREATE INDEX IF NOT EXISTS `index_stock_event_eventType` ON `stock_event` (`eventType`)",
        "CREATE INDEX IF NOT EXISTS `index_stock_event_referenceLogId` ON `stock_event` (`referenceLogId`)"
    )
}
