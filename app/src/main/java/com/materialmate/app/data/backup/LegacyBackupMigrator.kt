package com.materialmate.app.data.backup

import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.ColorSpec
import com.materialmate.app.domain.MaterialRules
import java.time.DateTimeException
import java.time.ZoneId
import java.util.Locale

/**
 * Pure Kotlin/JVM upgrade of authenticated historical logical snapshots to
 * the current schema v16 layout.
 *
 * Supported historical profiles (one per published schema version):
 *
 * - **v13** (v5.1/v5.2, the first backup format): 11 tables, no `roll_color`
 *   and no `stock_event`; `inventory_item` / `consumption_log` /
 *   `purchase_record` have no dictionary id columns.
 * - **v14** (v5.3): the v13 tables plus `roll_color` directly after
 *   `inventory_item`; still no id columns and no `stock_event`.
 * - **v15** (v6.0 internal stable-dictionary-id stage): the v14 tables plus
 *   nullable `brandId` / `typeId` / `subtypeId` on the three business tables;
 *   still no `stock_event`.
 *
 * Security model: the caller must have authenticated the archive (GCM tag +
 * header AAD) before calling [upgrade]. This object never touches ciphertext
 * or keys. It validates the profile strictly (exact ordered table list,
 * column names/declared types/order, row width, SQLite storage class and
 * nullability) so an authenticated but malformed legacy snapshot is rejected
 * as [BackupException.Corrupted] instead of being partially migrated.
 *
 * Upgrade rules:
 * 1. All existing rows and values are preserved verbatim and in order.
 * 2. v13/v14 gain nullable `brandId` / `typeId` / `subtypeId`, resolved by
 *    trimmed case-insensitive (Locale.ROOT) match of the row's snapshot name
 *    against the old snapshot's dictionary tables. Unknown / blank names and
 *    null stay `NULL`. v15 ids (including nulls) are carried unchanged.
 * 3. v13 gains `roll_color` rows generated from each `inventory_item`'s
 *    `colorName` / `colorHexes` / `colorHex` using the same pure
 *    [ColorSpec.fromItem] parse as the current color normaliser: one row per
 *    component, `position` starting at 0, `colorLabelId` matched by trimmed
 *    case-insensitive `color_label.name`, otherwise `NULL`. v14/v15 keep
 *    their stored `roll_color` rows unchanged.
 * 4. Every remaining `inventory_item` gets exactly one opening ledger event
 *    (`eventType = "OPENING"`, aligned with `domain.StockEventType`), with
 *    `deltaGrams = remainingAfter = remainingGrams`, `statusAfter = status`,
 *    `occurredAt = createdAt`, `businessDate` = local `yyyy-MM-dd` of
 *    `occurredAt` in the supplied zone (production default: device zone),
 *    ticket/spec/name/id/colour/note copied from the inventory row and
 *    `detail = "历史备份迁移期初余额"`, `referenceLogId = NULL`. Ids are
 *    1..N in inventory row order. No events are invented for historical
 *    deleted rolls or consumption logs.
 *
 * The result is always a schema-16 snapshot with the exact thirteen tables
 * and current column declarations, ready for `LogicalBackup.restore`'s
 * existing live-schema validation and transactional restore.
 */
object LegacyBackupMigrator {

    const val CURRENT_SCHEMA_VERSION: Int = 16

    /** Oldest backup schema that can be upgraded by this build. */
    val LEGACY_SCHEMA_VERSIONS: Set<Int> = setOf(13, 14, 15)

    /**
     * Opening-balance event type for migrated rolls.
     *
     * Kept as a literal here because `domain.StockEventType` is outside the
     * backup module; it is the canonical storage value agreed for migrated
     * legacy opening balances (never written by normal repository actions).
     */
    const val OPENING_EVENT_TYPE: String = "OPENING"

    /** Human-readable audit detail for migrated opening-balance rows. */
    const val OPENING_EVENT_DETAIL: String = "历史备份迁移期初余额"

    /** Upper bound per roll, mirroring `domain.MaterialRules.MAX_COLORS`. */
    const val MAX_COLORS_PER_ROLL: Int = MaterialRules.MAX_COLORS

    /**
     * Whether a backup written with [backupSchemaVersion] may be read by a
     * current database at [expectedSchemaVersion]. Legacy schemas 13–15 are
     * accepted only by the current schema-16 application; every other
     * mismatch stays a [BackupException.SchemaMismatch].
     */
    fun isAcceptedSchema(backupSchemaVersion: Int, expectedSchemaVersion: Int): Boolean =
        backupSchemaVersion == expectedSchemaVersion ||
            (expectedSchemaVersion == CURRENT_SCHEMA_VERSION && backupSchemaVersion in LEGACY_SCHEMA_VERSIONS)

    fun isLegacySchema(schemaVersion: Int): Boolean = schemaVersion in LEGACY_SCHEMA_VERSIONS

    /**
     * Upgrades a strictly validated historical snapshot to schema 16.
     *
     * @param zone time zone used to derive `stock_event.businessDate` from
     *   the old `createdAt` timestamp; defaults to the device time zone like
     *   the rest of the ledger.
     */
    fun upgrade(snapshot: BackupSnapshot, zone: ZoneId = ZoneId.systemDefault()): BackupSnapshot {
        if (!isLegacySchema(snapshot.schemaVersion)) {
            throw BackupException.UnsupportedBackup(
                "仅历史版本（v13–v15）的备份需要迁移，当前快照为 v${snapshot.schemaVersion}"
            )
        }
        return try {
            upgradeValidated(snapshot, zone)
        } catch (error: BackupException) {
            throw error
        } catch (error: DateTimeException) {
            throw BackupException.Corrupted("旧备份的时间戳超出支持范围")
        } catch (error: ArithmeticException) {
            throw BackupException.Corrupted("旧备份的数值超出支持范围")
        } catch (error: IllegalArgumentException) {
            throw BackupException.Corrupted("旧备份数据结构无法迁移")
        }
    }

    /** Alias for [upgrade] for callers that prefer the "migrate" verb. */
    fun migrate(snapshot: BackupSnapshot, zone: ZoneId = ZoneId.systemDefault()): BackupSnapshot =
        upgrade(snapshot, zone)

    // ------------------------------------------------------------ profiles

    private fun cols(vararg pairs: Pair<String, String>): List<BackupColumn> =
        pairs.map { BackupColumn(it.first, it.second) }

    private val BRAND_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "code" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val MATERIAL_TYPE_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val MATERIAL_SUBTYPE_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val COLOR_LABEL_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "hex" to "TEXT", "code" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val WEIGHT_PRESET_COLS = cols(
        "id" to "INTEGER", "grams" to "INTEGER", "sortOrder" to "INTEGER"
    )
    private val SPOOL_TYPE_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "code" to "TEXT", "detachableByDefault" to "INTEGER"
    )

    private val INVENTORY_BASE_COLS = cols(
        "id" to "TEXT",
        "ticketNo" to "TEXT",
        "brandName" to "TEXT",
        "typeName" to "TEXT",
        "subtypeName" to "TEXT",
        "colorName" to "TEXT",
        "colorHex" to "TEXT",
        "colorHexes" to "TEXT",
        "unitWeightGrams" to "INTEGER",
        "remainingGrams" to "INTEGER",
        "unitPriceCents" to "INTEGER",
        "inboundDate" to "TEXT",
        "note" to "TEXT",
        "status" to "TEXT",
        "discardReason" to "TEXT",
        "createdAt" to "INTEGER",
        "spoolRegistered" to "INTEGER",
        "version" to "INTEGER"
    )
    private val DICTIONARY_ID_COLS = cols(
        "brandId" to "INTEGER", "typeId" to "INTEGER", "subtypeId" to "INTEGER"
    )
    private val INVENTORY_COLS = INVENTORY_BASE_COLS + DICTIONARY_ID_COLS

    private val ROLL_COLOR_COLS = cols(
        "itemId" to "TEXT", "position" to "INTEGER", "name" to "TEXT", "hex" to "TEXT", "colorLabelId" to "INTEGER"
    )
    private val SPOOL_COLS = cols(
        "id" to "INTEGER", "number" to "TEXT", "typeId" to "INTEGER",
        "detachable" to "INTEGER", "itemId" to "TEXT", "exhausted" to "INTEGER"
    )
    private val SPOOL_SEQUENCE_COLS = cols(
        "code" to "TEXT", "lastNumber" to "INTEGER"
    )

    private val CONSUMPTION_BASE_COLS = cols(
        "id" to "INTEGER",
        "itemId" to "TEXT",
        "occurredAt" to "INTEGER",
        "kind" to "TEXT",
        "gramsDelta" to "INTEGER",
        "remainingAfter" to "INTEGER",
        "unitWeightGrams" to "INTEGER",
        "unitPriceCents" to "INTEGER",
        "brandName" to "TEXT",
        "typeName" to "TEXT",
        "subtypeName" to "TEXT",
        "colorName" to "TEXT",
        "detail" to "TEXT",
        "businessDate" to "TEXT"
    )
    private val CONSUMPTION_COLS = CONSUMPTION_BASE_COLS + DICTIONARY_ID_COLS

    private val PURCHASE_BASE_COLS = cols(
        "id" to "TEXT",
        "inboundDate" to "TEXT",
        "recordedAt" to "INTEGER",
        "brandName" to "TEXT",
        "typeName" to "TEXT",
        "subtypeName" to "TEXT",
        "colorName" to "TEXT",
        "unitWeightGrams" to "INTEGER",
        "rolls" to "INTEGER",
        "amountCents" to "INTEGER",
        "imported" to "INTEGER"
    )
    private val PURCHASE_COLS = PURCHASE_BASE_COLS + DICTIONARY_ID_COLS

    private val STOCK_EVENT_COLS = cols(
        "id" to "INTEGER",
        "itemId" to "TEXT",
        "ticketNo" to "TEXT",
        "eventType" to "TEXT",
        "occurredAt" to "INTEGER",
        "businessDate" to "TEXT",
        "deltaGrams" to "INTEGER",
        "remainingAfter" to "INTEGER",
        "statusAfter" to "TEXT",
        "unitWeightGrams" to "INTEGER",
        "unitPriceCents" to "INTEGER",
        "brandName" to "TEXT",
        "typeName" to "TEXT",
        "subtypeName" to "TEXT",
        "brandId" to "INTEGER",
        "typeId" to "INTEGER",
        "subtypeId" to "INTEGER",
        "colorName" to "TEXT",
        "colorHex" to "TEXT",
        "colorHexes" to "TEXT",
        "note" to "TEXT",
        "detail" to "TEXT",
        "referenceLogId" to "INTEGER"
    )

    /** Columns that were nullable in the legacy schema (value may be SQL NULL). */
    private val LEGACY_NULLABLE_COLUMNS: Set<String> = setOf(
        "spool.itemId",
        "roll_color.colorLabelId",
        "inventory_item.brandId",
        "inventory_item.typeId",
        "inventory_item.subtypeId",
        "consumption_log.brandId",
        "consumption_log.typeId",
        "consumption_log.subtypeId",
        "purchase_record.brandId",
        "purchase_record.typeId",
        "purchase_record.subtypeId"
    )

    private fun shape(name: String, columns: List<BackupColumn>): BackupTable =
        BackupTable(name, columns, emptyList())

    private val PROFILE_13: List<BackupTable> = listOf(
        shape("brand", BRAND_COLS),
        shape("material_type", MATERIAL_TYPE_COLS),
        shape("material_subtype", MATERIAL_SUBTYPE_COLS),
        shape("color_label", COLOR_LABEL_COLS),
        shape("weight_preset", WEIGHT_PRESET_COLS),
        shape("spool_type", SPOOL_TYPE_COLS),
        shape("inventory_item", INVENTORY_BASE_COLS),
        shape("spool", SPOOL_COLS),
        shape("spool_sequence", SPOOL_SEQUENCE_COLS),
        shape("consumption_log", CONSUMPTION_BASE_COLS),
        shape("purchase_record", PURCHASE_BASE_COLS)
    )

    private val PROFILE_14: List<BackupTable> = listOf(
        shape("brand", BRAND_COLS),
        shape("material_type", MATERIAL_TYPE_COLS),
        shape("material_subtype", MATERIAL_SUBTYPE_COLS),
        shape("color_label", COLOR_LABEL_COLS),
        shape("weight_preset", WEIGHT_PRESET_COLS),
        shape("spool_type", SPOOL_TYPE_COLS),
        shape("inventory_item", INVENTORY_BASE_COLS),
        shape("roll_color", ROLL_COLOR_COLS),
        shape("spool", SPOOL_COLS),
        shape("spool_sequence", SPOOL_SEQUENCE_COLS),
        shape("consumption_log", CONSUMPTION_BASE_COLS),
        shape("purchase_record", PURCHASE_BASE_COLS)
    )

    private val PROFILE_15: List<BackupTable> = listOf(
        shape("brand", BRAND_COLS),
        shape("material_type", MATERIAL_TYPE_COLS),
        shape("material_subtype", MATERIAL_SUBTYPE_COLS),
        shape("color_label", COLOR_LABEL_COLS),
        shape("weight_preset", WEIGHT_PRESET_COLS),
        shape("spool_type", SPOOL_TYPE_COLS),
        shape("inventory_item", INVENTORY_COLS),
        shape("roll_color", ROLL_COLOR_COLS),
        shape("spool", SPOOL_COLS),
        shape("spool_sequence", SPOOL_SEQUENCE_COLS),
        shape("consumption_log", CONSUMPTION_COLS),
        shape("purchase_record", PURCHASE_COLS)
    )

    private fun profileFor(schemaVersion: Int): List<BackupTable> = when (schemaVersion) {
        13 -> PROFILE_13
        14 -> PROFILE_14
        15 -> PROFILE_15
        else -> throw BackupException.UnsupportedBackup("不支持迁移的旧备份版本 v$schemaVersion")
    }

    // ------------------------------------------------------------ upgrade

    private fun upgradeValidated(snapshot: BackupSnapshot, zone: ZoneId): BackupSnapshot {
        val schemaVersion = snapshot.schemaVersion
        val expected = profileFor(schemaVersion)
        validateLegacyProfile(snapshot, expected)

        val byName = snapshot.tables.associateBy { it.name }
        val brandIds = idsByName(byName.getValue("brand"), "id", "name")
        val typeIds = idsByName(byName.getValue("material_type"), "id", "name")
        val subtypeIds = idsByName(byName.getValue("material_subtype"), "id", "name")
        val labelIds = idsByName(byName.getValue("color_label"), "id", "name")

        val oldInventory = byName.getValue("inventory_item")
        val inventoryRows = if (schemaVersion == 15) {
            oldInventory.rows
        } else {
            appendResolvedIds(oldInventory.rows, oldInventory.columns, brandIds, typeIds, subtypeIds)
        }

        val rollColorRows = if (schemaVersion == 13) {
            generateRollColors(oldInventory, labelIds)
        } else {
            byName.getValue("roll_color").rows
        }

        val consumptionRows = if (schemaVersion == 15) {
            byName.getValue("consumption_log").rows
        } else {
            val oldConsumption = byName.getValue("consumption_log")
            appendResolvedIds(oldConsumption.rows, oldConsumption.columns, brandIds, typeIds, subtypeIds)
        }

        val purchaseRows = if (schemaVersion == 15) {
            byName.getValue("purchase_record").rows
        } else {
            val oldPurchase = byName.getValue("purchase_record")
            appendResolvedIds(oldPurchase.rows, oldPurchase.columns, brandIds, typeIds, subtypeIds)
        }

        val openingRows = generateOpeningEvents(inventoryRows, zone)

        // Fixed schema-16 table order; every old row is carried over and the
        // two new v16 destinations are fully materialised before restore.
        val upgraded = BackupSnapshot(
            schemaVersion = CURRENT_SCHEMA_VERSION,
            tables = listOf(
                BackupTable("brand", BRAND_COLS, byName.getValue("brand").rows),
                BackupTable("material_type", MATERIAL_TYPE_COLS, byName.getValue("material_type").rows),
                BackupTable("material_subtype", MATERIAL_SUBTYPE_COLS, byName.getValue("material_subtype").rows),
                BackupTable("color_label", COLOR_LABEL_COLS, byName.getValue("color_label").rows),
                BackupTable("weight_preset", WEIGHT_PRESET_COLS, byName.getValue("weight_preset").rows),
                BackupTable("spool_type", SPOOL_TYPE_COLS, byName.getValue("spool_type").rows),
                BackupTable("inventory_item", INVENTORY_COLS, inventoryRows),
                BackupTable("roll_color", ROLL_COLOR_COLS, rollColorRows),
                BackupTable("spool", SPOOL_COLS, byName.getValue("spool").rows),
                BackupTable("spool_sequence", SPOOL_SEQUENCE_COLS, byName.getValue("spool_sequence").rows),
                BackupTable("consumption_log", CONSUMPTION_COLS, consumptionRows),
                BackupTable("purchase_record", PURCHASE_COLS, purchaseRows),
                BackupTable("stock_event", STOCK_EVENT_COLS, openingRows)
            )
        )
        upgraded.validate()
        return upgraded
    }

    /**
     * Rejects any deviation from the exact historical schema profile. Error
     * messages name only schema metadata (never user values).
     */
    private fun validateLegacyProfile(snapshot: BackupSnapshot, expected: List<BackupTable>) {
        val version = snapshot.schemaVersion
        if (snapshot.tables.size != expected.size) {
            throw BackupException.Corrupted("旧备份 v$version 的数据表数量与历史结构不一致")
        }
        for (index in expected.indices) {
            val shape = expected[index]
            val table = snapshot.tables[index]
            if (table.name != shape.name) {
                throw BackupException.Corrupted("旧备份 v$version 的数据表结构与历史结构不一致")
            }
            if (table.columns != shape.columns) {
                throw BackupException.Corrupted("旧备份数据表 ${table.name} 的列结构与 v$version 历史结构不一致")
            }
            if (table.rows.size > BackupPayload.MAX_ROWS_PER_TABLE) {
                throw BackupException.FileTooLarge(BackupFormat.MAX_BACKUP_BYTES)
            }
            val types = shape.columns.map { it.declaredType }
            val nullable = shape.columns.map { "${table.name}.${it.name}" in LEGACY_NULLABLE_COLUMNS }
            for (row in table.rows) {
                if (row.size != shape.columns.size) {
                    throw BackupException.Corrupted("旧备份数据表 ${table.name} 存在列数不一致的行")
                }
                for (columnIndex in shape.columns.indices) {
                    val value = row[columnIndex]
                    if (value is BackupValue.Null) {
                        if (!nullable[columnIndex]) {
                            throw BackupException.Corrupted("旧备份数据表 ${table.name} 存在非法的空值")
                        }
                        continue
                    }
                    val matches = when (types[columnIndex]) {
                        "INTEGER" -> value is BackupValue.IntegerValue
                        "TEXT" -> value is BackupValue.TextValue
                        else -> false
                    }
                    if (!matches) {
                        throw BackupException.Corrupted("旧备份数据表 ${table.name} 的列值类型与 v$version 历史结构不一致")
                    }
                }
            }
        }
    }

    private fun idsByName(table: BackupTable, idColumn: String, nameColumn: String): Map<String, Long> {
        val idIndex = table.columns.indexOfFirst { it.name == idColumn }
        val nameIndex = table.columns.indexOfFirst { it.name == nameColumn }
        val ids = HashMap<String, Long>()
        for (row in table.rows) {
            val key = normalizeName(textAt(row, nameIndex))
            if (key.isEmpty()) continue
            ids[key] = longAt(row, idIndex)
        }
        return ids
    }

    private fun normalizeName(raw: String): String = raw.trim().lowercase(Locale.ROOT)

    private fun resolveId(ids: Map<String, Long>, rawName: String): Long? {
        val key = normalizeName(rawName)
        if (key.isEmpty()) return null
        return ids[key]
    }

    private fun appendResolvedIds(
        rows: List<List<BackupValue>>,
        columns: List<BackupColumn>,
        brandIds: Map<String, Long>,
        typeIds: Map<String, Long>,
        subtypeIds: Map<String, Long>
    ): List<List<BackupValue>> {
        val brandIndex = columns.indexOfFirst { it.name == "brandName" }
        val typeIndex = columns.indexOfFirst { it.name == "typeName" }
        val subtypeIndex = columns.indexOfFirst { it.name == "subtypeName" }
        return rows.map { row ->
            row + listOf(
                idValue(resolveId(brandIds, textAt(row, brandIndex))),
                idValue(resolveId(typeIds, textAt(row, typeIndex))),
                idValue(resolveId(subtypeIds, textAt(row, subtypeIndex)))
            )
        }
    }

    private fun idValue(id: Long?): BackupValue =
        if (id == null) BackupValue.Null else BackupValue.IntegerValue(id)

    /**
     * v13 `roll_color` backfill mirroring `RollColorRows.build` exactly
     * (ColorSpec parsing, position order, hex list and label lookup).
     */
    private fun generateRollColors(inventory: BackupTable, labelIds: Map<String, Long>): List<List<BackupValue>> {
        val columns = inventory.columns
        val idIndex = columns.indexOfFirst { it.name == "id" }
        val nameIndex = columns.indexOfFirst { it.name == "colorName" }
        val hexesIndex = columns.indexOfFirst { it.name == "colorHexes" }
        val hexIndex = columns.indexOfFirst { it.name == "colorHex" }
        val rows = ArrayList<List<BackupValue>>()
        for (row in inventory.rows) {
            val itemId = textAt(row, idIndex)
            val colorName = textAt(row, nameIndex)
            val colorHexes = textAt(row, hexesIndex)
            val colorHex = textAt(row, hexIndex)

            // Bound amplification before ColorSpec allocates its component lists:
            // historical multi-colour rolls had at most MAX_COLORS_PER_ROLL parts.
            val namesCount = countComponents(colorName, '/')
            val hexSource = if (colorHexes.isBlank()) colorHex else colorHexes
            val hexesCount = countComponents(hexSource, '|')
            if (namesCount > MAX_COLORS_PER_ROLL || hexesCount > MAX_COLORS_PER_ROLL) {
                throw BackupException.Corrupted("旧备份中料卷的颜色数量超出支持上限")
            }

            val spec = ColorSpec.fromItem(colorName, colorHexes, colorHex)
            if (spec.names.size > MAX_COLORS_PER_ROLL) {
                throw BackupException.Corrupted("旧备份中料卷的颜色数量超出支持上限")
            }
            for ((position, name) in spec.names.withIndex()) {
                if (rows.size >= BackupPayload.MAX_ROWS_PER_TABLE) {
                    throw BackupException.FileTooLarge(BackupFormat.MAX_BACKUP_BYTES)
                }
                val hex = spec.hexes.getOrElse(position) { colorHex.trim() }
                rows.add(
                    listOf(
                        BackupValue.TextValue(itemId),
                        BackupValue.IntegerValue(position.toLong()),
                        BackupValue.TextValue(name),
                        BackupValue.TextValue(hex),
                        idValue(labelIds[normalizeName(name)])
                    )
                )
            }
        }
        return rows
    }

    /**
     * Counts non-blank trimmed components of [raw] split on [delimiter]
     * without allocating the split list (same filter semantics as
     * `ColorSpec.fromItem` / Kotlin `split + trim + filter(isNotEmpty)`).
     */
    private fun countComponents(raw: String, delimiter: Char): Int {
        var count = 0
        var segmentHasContent = false
        for (ch in raw) {
            if (ch == delimiter) {
                if (segmentHasContent) count++
                segmentHasContent = false
            } else if (!ch.isWhitespace()) {
                segmentHasContent = true
            }
        }
        if (segmentHasContent) count++
        return count
    }

    /**
     * One opening balance event per remaining inventory roll, in inventory
     * row order with ids 1..N. `deltaGrams = remainingAfter = remainingGrams`
     * makes `SUM(deltaGrams) == remainingGrams` hold immediately and the
     * latest event match the live status/remaining projection.
     */
    private fun generateOpeningEvents(inventoryRows: List<List<BackupValue>>, zone: ZoneId): List<List<BackupValue>> {
        if (inventoryRows.isEmpty()) return emptyList()
        val ix = INVENTORY_COLS.withIndex().associate { it.value.name to it.index }
        fun at(row: List<BackupValue>, name: String): BackupValue = row[ix.getValue(name)]
        return inventoryRows.mapIndexed { index, row ->
            val occurredAt = longAt(row, ix.getValue("createdAt"))
            val businessDate = BusinessDates.dayStringOf(occurredAt, zone)
            val remaining = at(row, "remainingGrams")
            listOf(
                BackupValue.IntegerValue((index + 1).toLong()),
                at(row, "id"),
                at(row, "ticketNo"),
                BackupValue.TextValue(OPENING_EVENT_TYPE),
                BackupValue.IntegerValue(occurredAt),
                BackupValue.TextValue(businessDate),
                remaining,
                remaining,
                at(row, "status"),
                at(row, "unitWeightGrams"),
                at(row, "unitPriceCents"),
                at(row, "brandName"),
                at(row, "typeName"),
                at(row, "subtypeName"),
                at(row, "brandId"),
                at(row, "typeId"),
                at(row, "subtypeId"),
                at(row, "colorName"),
                at(row, "colorHex"),
                at(row, "colorHexes"),
                at(row, "note"),
                BackupValue.TextValue(OPENING_EVENT_DETAIL),
                BackupValue.Null
            )
        }
    }

    private fun textAt(row: List<BackupValue>, index: Int): String =
        (row[index] as BackupValue.TextValue).value

    private fun longAt(row: List<BackupValue>, index: Int): Long =
        (row[index] as BackupValue.IntegerValue).value
}
