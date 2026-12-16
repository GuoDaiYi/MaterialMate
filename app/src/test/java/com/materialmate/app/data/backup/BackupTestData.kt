package com.materialmate.app.data.backup

/** Shared fixtures for the JVM backup tests. */
internal object BackupTestData {

    const val SCHEMA = 16
    const val PASSWORD = "correct-horse-battery-2026"

    val passwordChars: CharArray get() = PASSWORD.toCharArray()

    /** Exercises NULL plus every SQLite storage class, Unicode, control chars and boundary values. */
    fun typedSnapshot(schemaVersion: Int = SCHEMA): BackupSnapshot = BackupSnapshot(
        schemaVersion = schemaVersion,
        tables = listOf(
            BackupTable(
                name = "sample",
                columns = listOf(
                    BackupColumn("id", "TEXT"),
                    BackupColumn("name", "TEXT"),
                    BackupColumn("qty", "INTEGER"),
                    BackupColumn("weight", "REAL"),
                    BackupColumn("note", "TEXT"),
                    BackupColumn("payload", "BLOB")
                ),
                rows = listOf(
                    listOf(
                        BackupValue.TextValue("a-1"),
                        BackupValue.TextValue("拓竹 PLA 中文 🙂"),
                        BackupValue.IntegerValue(-42L),
                        BackupValue.RealValue(3.25),
                        BackupValue.Null,
                        BackupValue.BlobValue(byteArrayOf(0, 1, 2, 127, -1))
                    ),
                    listOf(
                        BackupValue.TextValue("a-2"),
                        BackupValue.TextValue(""),
                        BackupValue.IntegerValue(Long.MAX_VALUE),
                        BackupValue.RealValue(-0.0),
                        BackupValue.TextValue("line1\nline2\t\"quoted\" \\ \u0000end"),
                        BackupValue.BlobValue(ByteArray(0))
                    ),
                    listOf(
                        BackupValue.TextValue("a-3"),
                        BackupValue.TextValue("SECRET-PLAINTEXT-MARKER-7f3a"),
                        BackupValue.IntegerValue(Long.MIN_VALUE),
                        BackupValue.RealValue(Double.MAX_VALUE),
                        BackupValue.TextValue("普通文本"),
                        BackupValue.RealValue(0.0)
                    )
                )
            ),
            BackupTable(
                name = "empty_table",
                columns = listOf(BackupColumn("id", "INTEGER"), BackupColumn("label", "TEXT")),
                rows = emptyList()
            )
        )
    )

    /**
     * Shape of a real empty MaterialMate database: all thirteen user tables
     * (schema v16: the twelve v15 tables plus `stock_event`), no rows.
     */
    fun emptyLibrarySnapshot(schemaVersion: Int = SCHEMA): BackupSnapshot {
        val shapes = mapOf(
            "brand" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("name", "TEXT"), BackupColumn("code", "TEXT"), BackupColumn("sortOrder", "INTEGER")),
            "material_type" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("name", "TEXT"), BackupColumn("sortOrder", "INTEGER")),
            "material_subtype" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("name", "TEXT"), BackupColumn("sortOrder", "INTEGER")),
            "color_label" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("name", "TEXT"), BackupColumn("hex", "TEXT"), BackupColumn("code", "TEXT"), BackupColumn("sortOrder", "INTEGER")),
            "weight_preset" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("grams", "INTEGER"), BackupColumn("sortOrder", "INTEGER")),
            "spool_type" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("name", "TEXT"), BackupColumn("code", "TEXT"), BackupColumn("detachableByDefault", "INTEGER")),
            "inventory_item" to listOf(
                BackupColumn("id", "TEXT"),
                BackupColumn("remainingGrams", "INTEGER"),
                BackupColumn("brandId", "INTEGER"),
                BackupColumn("typeId", "INTEGER"),
                BackupColumn("subtypeId", "INTEGER")
            ),
            "roll_color" to listOf(
                BackupColumn("itemId", "TEXT"),
                BackupColumn("position", "INTEGER"),
                BackupColumn("name", "TEXT"),
                BackupColumn("hex", "TEXT"),
                BackupColumn("colorLabelId", "INTEGER")
            ),
            "spool" to listOf(BackupColumn("id", "INTEGER"), BackupColumn("typeId", "INTEGER"), BackupColumn("itemId", "TEXT")),
            "spool_sequence" to listOf(BackupColumn("code", "TEXT"), BackupColumn("lastNumber", "INTEGER")),
            "consumption_log" to listOf(
                BackupColumn("id", "INTEGER"),
                BackupColumn("itemId", "TEXT"),
                BackupColumn("brandId", "INTEGER"),
                BackupColumn("typeId", "INTEGER"),
                BackupColumn("subtypeId", "INTEGER")
            ),
            "purchase_record" to listOf(
                BackupColumn("id", "TEXT"),
                BackupColumn("amountCents", "INTEGER"),
                BackupColumn("brandId", "INTEGER"),
                BackupColumn("typeId", "INTEGER"),
                BackupColumn("subtypeId", "INTEGER")
            ),
            // Schema v16 append-only stock ledger: 23 typed columns, explicit
            // autoincrement id, nullable audit snapshots (dictionary ids /
            // referenceLogId), no foreign keys.
            "stock_event" to listOf(
                BackupColumn("id", "INTEGER"),
                BackupColumn("itemId", "TEXT"),
                BackupColumn("ticketNo", "TEXT"),
                BackupColumn("eventType", "TEXT"),
                BackupColumn("occurredAt", "INTEGER"),
                BackupColumn("businessDate", "TEXT"),
                BackupColumn("deltaGrams", "INTEGER"),
                BackupColumn("remainingAfter", "INTEGER"),
                BackupColumn("statusAfter", "TEXT"),
                BackupColumn("unitWeightGrams", "INTEGER"),
                BackupColumn("unitPriceCents", "INTEGER"),
                BackupColumn("brandName", "TEXT"),
                BackupColumn("typeName", "TEXT"),
                BackupColumn("subtypeName", "TEXT"),
                BackupColumn("brandId", "INTEGER"),
                BackupColumn("typeId", "INTEGER"),
                BackupColumn("subtypeId", "INTEGER"),
                BackupColumn("colorName", "TEXT"),
                BackupColumn("colorHex", "TEXT"),
                BackupColumn("colorHexes", "TEXT"),
                BackupColumn("note", "TEXT"),
                BackupColumn("detail", "TEXT"),
                BackupColumn("referenceLogId", "INTEGER")
            )
        )
        return BackupSnapshot(
            schemaVersion = schemaVersion,
            tables = LogicalBackupTableOrder.names.map { name ->
                BackupTable(name, shapes.getValue(name), emptyList())
            }
        )
    }

    /**
     * Representative v16 `stock_event` rows in the column order declared above:
     * a complete INBOUND, a zero-delta NOTE with a null referenceLogId, and a
     * terminal DELETE (`remainingAfter=0`, `statusAfter=DELETED`, negative delta).
     */
    fun stockEventRows(): List<List<BackupValue>> = listOf(
        listOf(
            BackupValue.IntegerValue(1L),
            BackupValue.TextValue("roll-a"),
            BackupValue.TextValue("BAMPLA-RED-001"),
            BackupValue.TextValue("INBOUND"),
            BackupValue.IntegerValue(1_797_000_000_000L),
            BackupValue.TextValue("2026-12-16"),
            BackupValue.IntegerValue(1000L),
            BackupValue.IntegerValue(1000L),
            BackupValue.TextValue("UNOPENED"),
            BackupValue.IntegerValue(1000L),
            BackupValue.IntegerValue(2500L),
            BackupValue.TextValue("拓竹"),
            BackupValue.TextValue("PLA"),
            BackupValue.TextValue("Basic"),
            BackupValue.IntegerValue(1L),
            BackupValue.IntegerValue(2L),
            BackupValue.IntegerValue(3L),
            BackupValue.TextValue("红"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("首批备注"),
            BackupValue.TextValue("入库"),
            BackupValue.Null
        ),
        listOf(
            BackupValue.IntegerValue(2L),
            BackupValue.TextValue("roll-a"),
            BackupValue.TextValue("BAMPLA-RED-001"),
            BackupValue.TextValue("NOTE"),
            BackupValue.IntegerValue(1_797_000_001_000L),
            BackupValue.TextValue("2026-12-16"),
            BackupValue.IntegerValue(0L),
            BackupValue.IntegerValue(1000L),
            BackupValue.TextValue("UNOPENED"),
            BackupValue.IntegerValue(1000L),
            BackupValue.IntegerValue(2500L),
            BackupValue.TextValue("拓竹"),
            BackupValue.TextValue("PLA"),
            BackupValue.TextValue("Basic"),
            BackupValue.IntegerValue(1L),
            BackupValue.IntegerValue(2L),
            BackupValue.IntegerValue(3L),
            BackupValue.TextValue("红"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("改备注"),
            BackupValue.TextValue("备注更新"),
            BackupValue.Null
        ),
        listOf(
            BackupValue.IntegerValue(3L),
            BackupValue.TextValue("roll-a"),
            BackupValue.TextValue("BAMPLA-RED-001"),
            BackupValue.TextValue("DELETE"),
            BackupValue.IntegerValue(1_797_000_002_000L),
            BackupValue.TextValue("2026-12-16"),
            BackupValue.IntegerValue(-1000L),
            BackupValue.IntegerValue(0L),
            BackupValue.TextValue("DELETED"),
            BackupValue.IntegerValue(1000L),
            BackupValue.IntegerValue(2500L),
            BackupValue.TextValue("拓竹"),
            BackupValue.TextValue("PLA"),
            BackupValue.TextValue("Basic"),
            BackupValue.IntegerValue(1L),
            BackupValue.IntegerValue(2L),
            BackupValue.IntegerValue(3L),
            BackupValue.TextValue("红"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("#E53935"),
            BackupValue.TextValue("改备注"),
            BackupValue.TextValue("删除耗材"),
            BackupValue.IntegerValue(42L)
        )
    )

    /** The full thirteen-table v16 library shape with representative `stock_event` rows. */
    fun librarySnapshotWithStockEvents(schemaVersion: Int = SCHEMA): BackupSnapshot {
        val empty = emptyLibrarySnapshot(schemaVersion)
        return empty.copy(
            tables = empty.tables.map { table ->
                if (table.name == "stock_event") table.copy(rows = stockEventRows()) else table
            }
        )
    }

    // ------------------------------------------------ historical profiles (13–15)

    const val LEGACY_13 = 13
    const val LEGACY_14 = 14
    const val LEGACY_15 = 15

    private fun iv(value: Long): BackupValue = BackupValue.IntegerValue(value)

    private fun tx(value: String): BackupValue = BackupValue.TextValue(value)

    private fun cols(vararg pairs: Pair<String, String>): List<BackupColumn> =
        pairs.map { BackupColumn(it.first, it.second) }

    private val LEGACY_BRAND_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "code" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val LEGACY_TYPE_COLS = cols("id" to "INTEGER", "name" to "TEXT", "sortOrder" to "INTEGER")
    private val LEGACY_SUBTYPE_COLS = cols("id" to "INTEGER", "name" to "TEXT", "sortOrder" to "INTEGER")
    private val LEGACY_COLOR_LABEL_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "hex" to "TEXT", "code" to "TEXT", "sortOrder" to "INTEGER"
    )
    private val LEGACY_WEIGHT_COLS = cols("id" to "INTEGER", "grams" to "INTEGER", "sortOrder" to "INTEGER")
    private val LEGACY_SPOOL_TYPE_COLS = cols(
        "id" to "INTEGER", "name" to "TEXT", "code" to "TEXT", "detachableByDefault" to "INTEGER"
    )
    private val LEGACY_INVENTORY_BASE_COLS = cols(
        "id" to "TEXT", "ticketNo" to "TEXT", "brandName" to "TEXT", "typeName" to "TEXT",
        "subtypeName" to "TEXT", "colorName" to "TEXT", "colorHex" to "TEXT", "colorHexes" to "TEXT",
        "unitWeightGrams" to "INTEGER", "remainingGrams" to "INTEGER", "unitPriceCents" to "INTEGER",
        "inboundDate" to "TEXT", "note" to "TEXT", "status" to "TEXT", "discardReason" to "TEXT",
        "createdAt" to "INTEGER", "spoolRegistered" to "INTEGER", "version" to "INTEGER"
    )
    private val LEGACY_DICTIONARY_ID_COLS = cols(
        "brandId" to "INTEGER", "typeId" to "INTEGER", "subtypeId" to "INTEGER"
    )
    private val LEGACY_ROLL_COLOR_COLS = cols(
        "itemId" to "TEXT", "position" to "INTEGER", "name" to "TEXT", "hex" to "TEXT", "colorLabelId" to "INTEGER"
    )
    private val LEGACY_SPOOL_COLS = cols(
        "id" to "INTEGER", "number" to "TEXT", "typeId" to "INTEGER",
        "detachable" to "INTEGER", "itemId" to "TEXT", "exhausted" to "INTEGER"
    )
    private val LEGACY_SPOOL_SEQUENCE_COLS = cols("code" to "TEXT", "lastNumber" to "INTEGER")
    private val LEGACY_CONSUMPTION_BASE_COLS = cols(
        "id" to "INTEGER", "itemId" to "TEXT", "occurredAt" to "INTEGER", "kind" to "TEXT",
        "gramsDelta" to "INTEGER", "remainingAfter" to "INTEGER", "unitWeightGrams" to "INTEGER",
        "unitPriceCents" to "INTEGER", "brandName" to "TEXT", "typeName" to "TEXT",
        "subtypeName" to "TEXT", "colorName" to "TEXT", "detail" to "TEXT", "businessDate" to "TEXT"
    )
    private val LEGACY_CONSUMPTION_COLS = LEGACY_CONSUMPTION_BASE_COLS + LEGACY_DICTIONARY_ID_COLS
    private val LEGACY_PURCHASE_BASE_COLS = cols(
        "id" to "TEXT", "inboundDate" to "TEXT", "recordedAt" to "INTEGER", "brandName" to "TEXT",
        "typeName" to "TEXT", "subtypeName" to "TEXT", "colorName" to "TEXT",
        "unitWeightGrams" to "INTEGER", "rolls" to "INTEGER", "amountCents" to "INTEGER", "imported" to "INTEGER"
    )
    private val LEGACY_PURCHASE_COLS = LEGACY_PURCHASE_BASE_COLS + LEGACY_DICTIONARY_ID_COLS

    /** Exact historical table/column profiles as they came from PRAGMA table_info. */
    fun legacyTableShapes(schemaVersion: Int): List<Pair<String, List<BackupColumn>>> {
        val inventoryCols = if (schemaVersion == LEGACY_15) {
            LEGACY_INVENTORY_BASE_COLS + LEGACY_DICTIONARY_ID_COLS
        } else {
            LEGACY_INVENTORY_BASE_COLS
        }
        val consumptionCols = if (schemaVersion == LEGACY_15) LEGACY_CONSUMPTION_COLS else LEGACY_CONSUMPTION_BASE_COLS
        val purchaseCols = if (schemaVersion == LEGACY_15) LEGACY_PURCHASE_COLS else LEGACY_PURCHASE_BASE_COLS
        val beforeRoll = listOf(
            "brand" to LEGACY_BRAND_COLS,
            "material_type" to LEGACY_TYPE_COLS,
            "material_subtype" to LEGACY_SUBTYPE_COLS,
            "color_label" to LEGACY_COLOR_LABEL_COLS,
            "weight_preset" to LEGACY_WEIGHT_COLS,
            "spool_type" to LEGACY_SPOOL_TYPE_COLS,
            "inventory_item" to inventoryCols
        )
        val afterInventory = buildList {
            if (schemaVersion != LEGACY_13) add("roll_color" to LEGACY_ROLL_COLOR_COLS)
            add("spool" to LEGACY_SPOOL_COLS)
            add("spool_sequence" to LEGACY_SPOOL_SEQUENCE_COLS)
            add("consumption_log" to consumptionCols)
            add("purchase_record" to purchaseCols)
        }
        return beforeRoll + afterInventory
    }

    /** Realistic-but-empty logical snapshot of a historical schema. */
    fun legacyEmptySnapshot(schemaVersion: Int): BackupSnapshot = BackupSnapshot(
        schemaVersion = schemaVersion,
        tables = legacyTableShapes(schemaVersion).map { (name, columns) -> BackupTable(name, columns, emptyList()) }
    )

    /**
     * Representative historical logical snapshot (schema 13, 14 or 15):
     * - dictionaries: brands 拓竹(1)/三绿(2), types PLA(10)/PETG(20),
     *   subtypes Basic(100)/Matte(200)/Silk(300), color labels
     *   红(1000)/金(1001)/蓝(1002)/White(1003);
     * - five inventory rolls: a consumed red roll, a multi-colour 红/金 roll,
     *   a custom-colour 梦蓝 roll, an unknown-brand zero-remaining roll with
     *   padded/case-insensitive type name and blank subtype, and a discarded
     *   roll with retained grams and padded/case-insensitive names;
     * - four consumption logs, one of them for a roll that no longer exists
     *   (`roll-deleted-history`, historical deleted-only flow);
     * - three purchase records incl. unknown brand / blank subtype;
     * - spools (one bound, one unbound with null itemId, one exhausted) and a
     *   spool sequence.
     *
     * Schema 14/15 include stored `roll_color` rows (one deliberately has a
     * null label for a dictionary colour) and schema 15 carries dictionary
     * ids incl. deliberate nulls that differ from name resolution.
     */
    fun legacyShowcaseSnapshot(schemaVersion: Int): BackupSnapshot {
        require(schemaVersion in 13..15) { "legacy fixture is v13..v15" }
        val brands = listOf(
            listOf(iv(1), tx("拓竹"), tx("BAM"), iv(0)),
            listOf(iv(2), tx("三绿"), tx("SUN"), iv(1))
        )
        val types = listOf(
            listOf(iv(10), tx("PLA"), iv(0)),
            listOf(iv(20), tx("PETG"), iv(1))
        )
        val subtypes = listOf(
            listOf(iv(100), tx("Basic"), iv(0)),
            listOf(iv(200), tx("Matte"), iv(1)),
            listOf(iv(300), tx("Silk"), iv(2))
        )
        val labels = listOf(
            listOf(iv(1000), tx("红"), tx("#E53935"), tx("RD"), iv(0)),
            listOf(iv(1001), tx("金"), tx("#D4AF37"), tx("GD"), iv(1)),
            listOf(iv(1002), tx("蓝"), tx("#2F6FED"), tx("BU"), iv(2)),
            listOf(iv(1003), tx("White"), tx("#FFFFFF"), tx("WH"), iv(3))
        )
        val weights = listOf(listOf(iv(1), iv(1000), iv(0)), listOf(iv(2), iv(500), iv(1)))
        val spoolTypes = listOf(
            listOf(iv(5), tx("通用料盘"), tx("GEN"), iv(1))
        )

        val inventoryBase = listOf(
            // id, ticketNo, brandName, typeName, subtypeName, colorName, colorHex, colorHexes,
            // unitWeight, remaining, unitPrice, inboundDate, note, status, discardReason,
            // createdAt, spoolRegistered, version
            listOf(
                tx("roll-red"), tx("BAM-PLA-RD-001"), tx("拓竹"), tx("PLA"), tx("Basic"),
                tx("红"), tx("#E53935"), tx("#E53935"), iv(1000), iv(800), iv(2500),
                tx("2026-01-05"), tx("首批备注"), tx("IN_STOCK"), tx(""), iv(1_767_614_400_000L), iv(0), iv(3)
            ),
            listOf(
                tx("roll-multi"), tx("BAM-PLA-RDGD-002"), tx("拓竹"), tx("PLA"), tx("Silk"),
                tx("红/金"), tx("#E53935"), tx("#E53935|#D4AF37"), iv(500), iv(450), iv(1200),
                tx("2026-01-06"), tx("多色丝绸"), tx("IN_STOCK"), tx(""), iv(1_767_700_800_000L), iv(0), iv(2)
            ),
            listOf(
                tx("roll-custom"), tx("BAM-CUSTOM-003"), tx("拓竹"), tx("PLA"), tx("Basic"),
                tx("梦蓝"), tx("#123456"), tx("#123456"), iv(800), iv(800), iv(1600),
                tx("2026-01-07"), tx("自定义色"), tx("UNOPENED"), tx(""), iv(1_767_787_200_000L), iv(0), iv(0)
            ),
            listOf(
                tx("roll-unknown"), tx("UNK-004"), tx("未知品牌"), tx(" pla "), tx("  "),
                tx("红/金/白"), tx("#E53935"), tx("#E53935|#D4AF37|#FFFFFF"), iv(300), iv(0), iv(0),
                tx("2026-01-08"), tx("未知品牌零余量"), tx("USED_UP"), tx(""), iv(1_767_873_600_000L), iv(0), iv(4)
            ),
            listOf(
                tx("roll-discarded"), tx("SUN-PETG-BU-005"), tx("三绿 "), tx(" petg "), tx("Matte"),
                tx("蓝"), tx("#2F6FED"), tx("#2F6FED"), iv(600), iv(350), iv(2000),
                tx("2026-01-09"), tx("已废弃保留余量"), tx("DISCARDED"), tx("受潮"), iv(1_767_960_000_000L), iv(1), iv(7)
            )
        )

        // v15 stored ids (deliberate nulls / unresolved values must survive verbatim).
        val v15InventoryIds = mapOf(
            "roll-red" to listOf(iv(1), iv(10), BackupValue.Null),
            "roll-multi" to listOf(iv(1), iv(10), iv(300)),
            "roll-custom" to listOf(BackupValue.Null, iv(10), iv(100)),
            "roll-unknown" to listOf(BackupValue.Null, iv(10), BackupValue.Null),
            "roll-discarded" to listOf(iv(2), iv(20), iv(200))
        )
        val inventoryRows = if (schemaVersion == LEGACY_15) {
            inventoryBase.map { row ->
                val itemId = (row[0] as BackupValue.TextValue).value
                row + v15InventoryIds.getValue(itemId)
            }
        } else {
            inventoryBase
        }

        val rollColorRows = listOf(
            // roll-red: dictionary label preserved
            listOf(tx("roll-red"), iv(0), tx("红"), tx("#E53935"), iv(1000)),
            // roll-multi: second component intentionally unlinked in v14/v15 storage;
            // migration must keep it null instead of re-resolving by name.
            listOf(tx("roll-multi"), iv(0), tx("红"), tx("#E53935"), iv(1000)),
            listOf(tx("roll-multi"), iv(1), tx("金"), tx("#D4AF37"), BackupValue.Null),
            // custom colour stays unlinked
            listOf(tx("roll-custom"), iv(0), tx("梦蓝"), tx("#123456"), BackupValue.Null),
            // three components: red + gold known, 白 unknown
            listOf(tx("roll-unknown"), iv(0), tx("红"), tx("#E53935"), iv(1000)),
            listOf(tx("roll-unknown"), iv(1), tx("金"), tx("#D4AF37"), iv(1001)),
            listOf(tx("roll-unknown"), iv(2), tx("白"), tx("#FFFFFF"), BackupValue.Null),
            listOf(tx("roll-discarded"), iv(0), tx("蓝"), tx("#2F6FED"), iv(1002))
        )

        val consumptionBase = listOf(
            // id, itemId, occurredAt, kind, gramsDelta, remainingAfter, unitWeight, unitPrice,
            // brandName, typeName, subtypeName, colorName, detail, businessDate
            listOf(
                iv(1), tx("roll-red"), iv(1_767_618_000_000L), tx("CONSUME"), iv(-200), iv(800),
                iv(1000), iv(2500), tx("拓竹"), tx("PLA"), tx("Basic"), tx("红"), tx("首次消耗"), tx("2026-01-05")
            ),
            listOf(
                iv(2), tx("roll-multi"), iv(1_767_704_400_000L), tx("CONSUME"), iv(-50), iv(450),
                iv(500), iv(1200), tx("拓竹"), tx("PLA"), tx("Silk"), tx("红/金"), tx("多色消耗"), tx("2026-01-06")
            ),
            listOf(
                iv(3), tx("roll-discarded"), iv(1_768_000_000_000L), tx("DISCARD"), iv(0), iv(350),
                iv(600), iv(2000), tx("三绿"), tx("PETG"), tx("Matte"), tx("蓝"), tx("受潮废弃"), tx("2026-01-10")
            ),
            // Historical flow of a deleted roll: no inventory row, no event may be invented.
            listOf(
                iv(4), tx("roll-deleted-history"), iv(1_768_100_000_000L), tx("CONSUME"), iv(-300), iv(0),
                iv(300), iv(900), tx("未知旧品牌"), tx("PLA"), tx("Basic"), tx("旧色"), tx("已删除料卷的历史流水"), tx("2026-01-11")
            )
        )
        val v15ConsumptionIds = mapOf(
            1L to listOf(iv(1), iv(10), iv(100)),
            2L to listOf(iv(1), iv(10), iv(300)),
            3L to listOf(iv(2), iv(20), iv(200)),
            4L to listOf(BackupValue.Null, iv(10), BackupValue.Null)
        )
        val consumptionRows = if (schemaVersion == LEGACY_15) {
            consumptionBase.map { row ->
                val id = (row[0] as BackupValue.IntegerValue).value
                row + v15ConsumptionIds.getValue(id)
            }
        } else {
            consumptionBase
        }

        val purchaseBase = listOf(
            // id, inboundDate, recordedAt, brandName, typeName, subtypeName, colorName,
            // unitWeight, rolls, amountCents, imported
            listOf(
                tx("PO-1"), tx("2026-01-05"), iv(1_767_600_000_000L), tx("拓竹"), tx("PLA"), tx("Basic"),
                tx("红"), iv(1000), iv(1), iv(2500), iv(1)
            ),
            listOf(
                tx("PO-2"), tx("2026-01-09"), iv(1_768_000_000_000L), tx("三绿"), tx("PETG"), tx("Matte"),
                tx("蓝"), iv(600), iv(1), iv(2000), iv(0)
            ),
            listOf(
                tx("PO-3"), tx("2026-01-12"), iv(1_768_200_000_000L), tx("未知采购品牌"), tx("PLA"), tx("  "),
                tx("梦蓝"), iv(800), iv(2), iv(3200), iv(0)
            )
        )
        val v15PurchaseIds = listOf(
            listOf(iv(1), iv(10), iv(100)),
            listOf(iv(2), iv(20), iv(200)),
            listOf(BackupValue.Null, BackupValue.Null, BackupValue.Null)
        )
        val purchaseRows = if (schemaVersion == LEGACY_15) {
            purchaseBase.mapIndexed { index, row -> row + v15PurchaseIds[index] }
        } else {
            purchaseBase
        }

        val spoolRows = listOf(
            listOf(iv(1), tx("S-001"), iv(5), iv(1), tx("roll-red"), iv(0)),
            listOf(iv(2), tx("S-002"), iv(5), iv(0), BackupValue.Null, iv(0)),
            listOf(iv(3), tx("S-003"), iv(5), iv(1), tx("roll-multi"), iv(1))
        )
        val spoolSequenceRows = listOf(listOf(tx("GEN"), iv(3)))

        val data: Map<String, List<List<BackupValue>>> = mapOf(
            "brand" to brands,
            "material_type" to types,
            "material_subtype" to subtypes,
            "color_label" to labels,
            "weight_preset" to weights,
            "spool_type" to spoolTypes,
            "inventory_item" to inventoryRows,
            "roll_color" to rollColorRows,
            "spool" to spoolRows,
            "spool_sequence" to spoolSequenceRows,
            "consumption_log" to consumptionRows,
            "purchase_record" to purchaseRows
        )
        return BackupSnapshot(
            schemaVersion = schemaVersion,
            tables = legacyTableShapes(schemaVersion).map { (name, columns) ->
                BackupTable(name, columns, data[name].orEmpty())
            }
        )
    }

    /**
     * Full current schema-16 PRAGMA column shapes (names + declared types,
     * in table/column order) as exported by `schemas/.../16.json`. Unlike
     * [emptyLibrarySnapshot] (a deliberately abbreviated codec fixture), this
     * mirrors the complete live table columns used by the upgrade target.
     */
    fun currentTableColumns(): Map<String, List<BackupColumn>> = mapOf(
        "brand" to LEGACY_BRAND_COLS,
        "material_type" to LEGACY_TYPE_COLS,
        "material_subtype" to LEGACY_SUBTYPE_COLS,
        "color_label" to LEGACY_COLOR_LABEL_COLS,
        "weight_preset" to LEGACY_WEIGHT_COLS,
        "spool_type" to LEGACY_SPOOL_TYPE_COLS,
        "inventory_item" to (LEGACY_INVENTORY_BASE_COLS + LEGACY_DICTIONARY_ID_COLS),
        "roll_color" to LEGACY_ROLL_COLOR_COLS,
        "spool" to LEGACY_SPOOL_COLS,
        "spool_sequence" to LEGACY_SPOOL_SEQUENCE_COLS,
        "consumption_log" to LEGACY_CONSUMPTION_COLS,
        "purchase_record" to LEGACY_PURCHASE_COLS,
        "stock_event" to BACKUP_CURRENT_STOCK_EVENT_COLS
    )

    private val BACKUP_CURRENT_STOCK_EVENT_COLS = cols(
        "id" to "INTEGER", "itemId" to "TEXT", "ticketNo" to "TEXT", "eventType" to "TEXT",
        "occurredAt" to "INTEGER", "businessDate" to "TEXT", "deltaGrams" to "INTEGER",
        "remainingAfter" to "INTEGER", "statusAfter" to "TEXT", "unitWeightGrams" to "INTEGER",
        "unitPriceCents" to "INTEGER", "brandName" to "TEXT", "typeName" to "TEXT",
        "subtypeName" to "TEXT", "brandId" to "INTEGER", "typeId" to "INTEGER",
        "subtypeId" to "INTEGER", "colorName" to "TEXT", "colorHex" to "TEXT",
        "colorHexes" to "TEXT", "note" to "TEXT", "detail" to "TEXT", "referenceLogId" to "INTEGER"
    )
}

/** JVM-side copy of the table order so pure unit tests do not touch Android classes. */
internal object LogicalBackupTableOrder {
    val names = listOf(
        "brand", "material_type", "material_subtype", "color_label", "weight_preset", "spool_type",
        "inventory_item", "roll_color", "spool", "spool_sequence", "consumption_log", "purchase_record",
        "stock_event"
    )
}
