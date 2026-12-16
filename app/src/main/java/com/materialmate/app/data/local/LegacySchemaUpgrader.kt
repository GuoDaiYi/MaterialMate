package com.materialmate.app.data.local

import android.database.Cursor
import android.util.Log
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.repository.RollColorRows
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.StockEventType
import java.util.Locale

/**
 * In-place, non-destructive upgrade of any pre-v16 MaterialMate database
 * (v12 official release and the unpublished v13/v14/v15 development schemas)
 * to the exact Room schema v16.
 *
 * The upgrade runs inside Room's migration transaction. It is intentionally
 * driven by the *actual* legacy columns found via `SELECT *` rather than by a
 * hard-coded per-version row layout, so every old schema flavour that carries
 * the same data is handled by one audited code path:
 *
 * 1. all triggers are dropped (old revision / usage triggers may point at
 *    pre-v16 definitions and must not fire while the projection is rebuilt);
 * 2. every known legacy table is renamed aside and new tables are created
 *    from [V16TargetDdl] (the exact exported v16 `createSql`);
 * 3. dictionaries are canonicalised deterministically (case-insensitive
 *    duplicate names are merged with references remapped; duplicate ASCII
 *    codes of distinct rows receive a deterministic suffix so no user row is
 *    lost) and the original integer ids are kept for inserted rows;
 * 4. missing current default dictionaries are added with `INSERT OR IGNORE`,
 *    which never overwrites renamed/custom rows;
 * 5. inventory / consumption logs / purchases are copied row for row with all
 *    original ids and snapshot fields. Missing dictionary ids are resolved by
 *    trimmed, case-insensitive name; unknown names stay null. Logs missing a
 *    business date get the local calendar day of `occurredAt`. Duplicate old
 *    ticket numbers keep every row: the earliest keeps the original value and
 *    later duplicates get a deterministic, collision-free `-DUPn` suffix;
 * 6. `roll_color` rows already present in v14/v15 are preserved (dangling
 *    label references fall back to the colour name or null); rolls without
 *    component rows get them generated from `ColorSpec.fromItem`, exactly like
 *    the current write path;
 * 7. `data_revision` keeps its existing counter and is seeded with id 1;
 *    `usage_daily` is recomputed from the copied real-consumption logs with
 *    the same ROUND formula the revision triggers use;
 * 8. every still-existing inventory roll without ledger rows gets one
 *    `MIGRATED_OPENING` event (`deltaGrams = remainingGrams`), so the
 *    append-only ledger verifies for migrated data. Deleted rolls (only
 *    historical logs, no inventory row) get no fabricated active events;
 * 9. old tables are dropped (children first), the current indexes are created
 *    (unique indexes are the final proof that canonicalisation succeeded),
 *    and [RevisionSchema.ensure] installs all current revision, daily rollup
 *    and stock-event guard triggers.
 *
 * Any unexpected constraint violation throws inside the Room migration
 * transaction, rolls the whole upgrade back and leaves the original v12–v15
 * database intact. Nothing is dropped without first being copied.
 */
internal object LegacySchemaUpgrader {

    private const val TAG = "LegacySchemaUpgrader"
    private const val OLD_PREFIX = "_mm_v16_old_"
    private const val OPENING_DETAIL = "从旧版本迁移的期初余额"

    private val LEGACY_TABLES = listOf(
        "inventory_item",
        "brand",
        "material_type",
        "material_subtype",
        "color_label",
        "weight_preset",
        "spool_type",
        "spool",
        "spool_sequence",
        "consumption_log",
        "purchase_record",
        "data_revision",
        "usage_daily",
        "roll_color",
        "stock_event"
    )

    /** Old tables are dropped children-first so no FK action can touch new rows. */
    private val DROP_ORDER = listOf(
        "roll_color",
        "spool",
        "consumption_log",
        "purchase_record",
        "inventory_item",
        "stock_event",
        "spool_sequence",
        "usage_daily",
        "data_revision",
        "weight_preset",
        "color_label",
        "material_subtype",
        "material_type",
        "brand",
        "spool_type"
    )

    // ------------------------------------------------------------------ entry

    fun upgrade(db: SupportSQLiteDatabase, fromVersion: Int) {
        require(fromVersion in 12..15) {
            "LegacySchemaUpgrader supports only legacy schema versions 12..15, got $fromVersion"
        }

        // Renaming happens before any old row is read; deferring FK checks lets
        // Room keep its own FK configuration during the transactional rebuild.
        db.execSQL("PRAGMA defer_foreign_keys = TRUE")

        dropAllTriggers(db)
        // Removed by the historical 9→10 migration; tolerate a v9 dev leftover.
        db.execSQL("DROP TABLE IF EXISTS `spool_release`")

        val present = tableNames(db)
        val renamed = LEGACY_TABLES.filterTo(HashSet()) { it in present }
        for (table in LEGACY_TABLES) {
            if (table in renamed) db.execSQL("ALTER TABLE `$table` RENAME TO `$OLD_PREFIX$table`")
        }
        // Renamed old tables keep their old index names (e.g. two v13+ schemas
        // already had `index_consumption_log_itemId`). Release those names now
        // so the current indexes can be created BEFORE default repair runs:
        // `INSERT OR IGNORE` only works once the new unique indexes exist.
        dropExplicitIndexes(db)
        fun oldTable(table: String): String? =
            "$OLD_PREFIX$table".takeIf { table in renamed }

        for (ddl in V16TargetDdl.tables) db.execSQL(ddl)

        // ------------------------------------------------------- dictionaries
        val brandRes = canonicalizeDict(
            oldTable("brand")?.let { readLegacyDict(db, it) }.orEmpty(),
            uniqueCode = true
        )
        val typeRes = canonicalizeDict(
            oldTable("material_type")?.let { readLegacyDict(db, it) }.orEmpty(),
            uniqueCode = false
        )
        val subtypeRes = canonicalizeDict(
            oldTable("material_subtype")?.let { readLegacyDict(db, it) }.orEmpty(),
            uniqueCode = false
        )
        val colorRes = canonicalizeDict(
            oldTable("color_label")?.let { readLegacyDict(db, it) }.orEmpty(),
            uniqueCode = true
        )

        insertBrands(db, brandRes.rows)
        insertTypes(db, typeRes.rows)
        insertSubtypes(db, subtypeRes.rows)
        insertColors(db, colorRes.rows)

        val (weightRows, duplicateWeightIds) = canonicalizeWeights(
            oldTable("weight_preset")?.let { readWeights(db, it) }.orEmpty()
        )
        for (row in weightRows) {
            db.execSQL(
                "INSERT INTO `weight_preset` (`id`, `grams`, `sortOrder`) VALUES (?, ?, ?)",
                arrayOf(row.id, row.grams, row.sortOrder)
            )
        }

        val spoolTypeRes = canonicalizeSpoolTypes(
            oldTable("spool_type")?.let { readSpoolTypes(db, it) }.orEmpty()
        )
        for (row in spoolTypeRes.rows) {
            db.execSQL(
                "INSERT INTO `spool_type` (`id`, `name`, `code`, `detachableByDefault`) " +
                    "VALUES (?, ?, ?, ?)",
                arrayOf(row.id, row.name, row.code, row.detachable)
            )
        }

        // Create all current indexes now: the canonical dictionary rows are
        // final and the remaining tables are still empty. Besides proving the
        // canonicalisation produced truly unique keys, the unique indexes are
        // what lets the default repair below use real `INSERT OR IGNORE`
        // semantics (conflicting defaults are skipped, existing rows kept).
        for (ddl in V16TargetDdl.indexes) db.execSQL(ddl)

        // Additive only: fills missing current defaults without touching any
        // renamed/custom row that survived the rebuild (never overwrites).
        SeedData.ensureStatements.forEach(db::execSQL)

        // Maps reflect canonical rows + newly seeded defaults, so snapshots
        // such as subtype "Silk" resolve even when the old dictionary lacked it.
        val brandIds = nameToId(db, "brand")
        val typeIds = nameToId(db, "material_type")
        val subtypeIds = nameToId(db, "material_subtype")
        val colorIds = nameToId(db, "color_label")

        // ---------------------------------------------------------- inventory
        val oldInventory = oldTable("inventory_item")?.let { readInventory(db, it) }.orEmpty()
        val originalTickets = oldInventory.mapTo(HashSet()) { it.ticketNo }
        val usedTickets = HashSet<String>()
        var duplicateTicketCount = 0
        var firstDuplicateTicket: String? = null
        val inventory = ArrayList<InventoryRow>(oldInventory.size)
        for (raw in oldInventory) {
            var ticket = raw.ticketNo
            if (!usedTickets.add(ticket)) {
                if (firstDuplicateTicket == null) firstDuplicateTicket = ticket
                duplicateTicketCount++
                var n = 2
                while (true) {
                    val candidate = "$ticket-DUP$n"
                    if (candidate !in originalTickets && usedTickets.add(candidate)) {
                        ticket = candidate
                        break
                    }
                    n++
                }
            }
            inventory += raw.copy(
                ticketNo = ticket,
                brandId = resolveDictionaryId(raw.brandId, raw.brandName, brandRes.idMap, brandIds),
                typeId = resolveDictionaryId(raw.typeId, raw.typeName, typeRes.idMap, typeIds),
                subtypeId = resolveDictionaryId(raw.subtypeId, raw.subtypeName, subtypeRes.idMap, subtypeIds)
            )
        }
        if (duplicateTicketCount > 0) {
            Log.w(
                TAG,
                "v$fromVersion: $duplicateTicketCount duplicate inventory ticketNo value(s) kept with " +
                    "a -DUPn suffix (first duplicate: $firstDuplicateTicket)"
            )
        }
        for (row in inventory) insertInventory(db, row)
        val inventoryIds = inventory.mapTo(HashSet()) { it.id }

        // ----------------------------------------------------- consumption logs
        val oldLogs = oldTable("consumption_log")?.let { readLogs(db, it) }.orEmpty()
        var backfilledBusinessDates = 0
        for (raw in oldLogs) {
            val businessDate = if (raw.businessDate.isNotBlank()) raw.businessDate else {
                backfilledBusinessDates++
                BusinessDates.dayStringOf(raw.occurredAt)
            }
            insertLog(
                db,
                raw.copy(
                    businessDate = businessDate,
                    brandId = resolveDictionaryId(raw.brandId, raw.brandName, brandRes.idMap, brandIds),
                    typeId = resolveDictionaryId(raw.typeId, raw.typeName, typeRes.idMap, typeIds),
                    subtypeId = resolveDictionaryId(raw.subtypeId, raw.subtypeName, subtypeRes.idMap, subtypeIds)
                )
            )
        }

        // ------------------------------------------------------- purchase rows
        val oldPurchases = oldTable("purchase_record")?.let { readPurchases(db, it) }.orEmpty()
        for (raw in oldPurchases) {
            insertPurchase(
                db,
                raw.copy(
                    brandId = resolveDictionaryId(raw.brandId, raw.brandName, brandRes.idMap, brandIds),
                    typeId = resolveDictionaryId(raw.typeId, raw.typeName, typeRes.idMap, typeIds),
                    subtypeId = resolveDictionaryId(raw.subtypeId, raw.subtypeName, subtypeRes.idMap, subtypeIds)
                )
            )
        }

        // ---------------------------------------------------------- roll_color
        val oldRollColors = oldTable("roll_color")?.let { readRollColors(db, it) }.orEmpty()
        val existingColors = HashMap<String, MutableList<RollColorRow>>()
        var orphanRollColors = 0
        for (raw in oldRollColors) {
            if (raw.itemId !in inventoryIds) {
                orphanRollColors++
                continue
            }
            val fixed = raw.copy(
                colorLabelId = resolveDictionaryId(raw.colorLabelId, raw.name, colorRes.idMap, colorIds)
            )
            existingColors.getOrPut(raw.itemId) { ArrayList() }.add(fixed)
        }
        var generatedColors = 0
        for (item in inventory) {
            val stored = existingColors[item.id]
            if (stored.isNullOrEmpty()) {
                val generated = RollColorRows.build(
                    itemId = item.id,
                    colorName = item.colorName,
                    colorHexes = item.colorHexes,
                    colorHex = item.colorHex,
                    labelIds = colorIds
                )
                for (component in generated) {
                    insertRollColor(
                        db,
                        RollColorRow(
                            itemId = component.itemId,
                            position = component.position,
                            name = component.name,
                            hex = component.hex,
                            colorLabelId = component.colorLabelId
                        )
                    )
                    generatedColors++
                }
            } else {
                for (row in stored) insertRollColor(db, row)
            }
        }

        // -------------------------------------------------------- data_revision
        val oldRevisions = oldTable("data_revision")?.let { readRevisions(db, it) }.orEmpty()
        for (row in oldRevisions) {
            db.execSQL(
                "INSERT INTO `data_revision` (`id`, `revision`) VALUES (?, ?)",
                arrayOf(row.id, row.revision)
            )
        }
        db.execSQL("INSERT OR IGNORE INTO `data_revision` (`id`, `revision`) VALUES (1, 0)")

        // ---------------------------------------------------------- usage_daily
        // Rebuilt from the canonical copied logs. Formula must stay identical
        // to RevisionSchema.counted/cost (and therefore the live triggers).
        db.execSQL(
            """
            INSERT INTO `usage_daily` (`businessDate`, `grams`, `costCents`)
            SELECT `businessDate`,
                   SUM(-`gramsDelta`),
                   SUM(CAST(ROUND((-`gramsDelta`) * 1.0 * `unitPriceCents` /
                       (CASE WHEN `unitWeightGrams` <= 0 THEN 1 ELSE `unitWeightGrams` END)) AS INTEGER))
            FROM `consumption_log`
            WHERE `kind` IN ('CONSUME', 'ADJUST') AND `gramsDelta` < 0 AND `businessDate` <> ''
            GROUP BY `businessDate`
            """.trimIndent()
        )

        // ---------------------------------------------------------------- spool
        var firstSpoolTypeId: Long? = queryLong(
            db, "SELECT `id` FROM `spool_type` ORDER BY `id` ASC LIMIT 1"
        )
        if (firstSpoolTypeId == null) {
            db.execSQL(
                "INSERT INTO `spool_type` (`name`, `code`, `detachableByDefault`) " +
                    "VALUES ('旧版料盘类型', 'LEG', 1)"
            )
            firstSpoolTypeId = queryLong(
                db, "SELECT `id` FROM `spool_type` ORDER BY `id` ASC LIMIT 1"
            ) ?: 0L
        }
        val fallbackSpoolTypeId = firstSpoolTypeId

        val oldSpools = oldTable("spool")?.let { readSpools(db, it) }.orEmpty()
        val originalSpoolNumbers = oldSpools.mapTo(HashSet()) { it.number }
        val usedSpoolNumbers = HashSet<String>()
        val boundItemIds = HashSet<String>()
        var duplicateSpoolNumbers = 0
        var orphanSpoolBindings = 0
        var duplicateSpoolBindings = 0
        for (raw in oldSpools) {
            var number = raw.number
            if (!usedSpoolNumbers.add(number)) {
                duplicateSpoolNumbers++
                var n = 2
                while (true) {
                    val candidate = "${raw.number}-DUP$n"
                    if (candidate !in originalSpoolNumbers && usedSpoolNumbers.add(candidate)) {
                        number = candidate
                        break
                    }
                    n++
                }
            }
            var itemId = raw.itemId
            if (itemId != null && itemId !in inventoryIds) {
                itemId = null
                orphanSpoolBindings++
            }
            if (itemId != null && !boundItemIds.add(itemId)) {
                // In a healthy schema the unique index makes this impossible.
                // Keep both spool rows and release the later duplicate binding.
                itemId = null
                duplicateSpoolBindings++
            }
            val typeId = spoolTypeRes.idMap[raw.typeId] ?: fallbackSpoolTypeId
            db.execSQL(
                "INSERT INTO `spool` (`id`, `number`, `typeId`, `detachable`, `itemId`, `exhausted`) " +
                    "VALUES (?, ?, ?, ?, ?, ?)",
                arrayOf(raw.id, number, typeId, raw.detachable, itemId, raw.exhausted)
            )
        }

        val oldSequences = oldTable("spool_sequence")?.let { readSpoolSequences(db, it) }.orEmpty()
        for (row in oldSequences) {
            db.execSQL(
                "INSERT INTO `spool_sequence` (`code`, `lastNumber`) VALUES (?, ?)",
                arrayOf(row.code, row.lastNumber)
            )
        }

        // ----------------------------------------------------------- stock_event
        val oldEvents = oldTable("stock_event")?.let { readStockEvents(db, it) }.orEmpty()
        val itemsWithEvents = HashSet<String>()
        for (raw in oldEvents) {
            val businessDate = if (raw.businessDate.isNotBlank()) raw.businessDate else {
                BusinessDates.dayStringOf(raw.occurredAt)
            }
            insertExistingStockEvent(db, raw.copy(businessDate = businessDate))
            itemsWithEvents += raw.itemId
        }
        val openingAt = System.currentTimeMillis()
        val openingDate = BusinessDates.dayStringOf(openingAt)
        var openingCount = 0
        for (item in inventory) {
            if (item.id in itemsWithEvents) continue
            db.execSQL(
                "INSERT INTO `stock_event` (`itemId`, `ticketNo`, `eventType`, `occurredAt`, " +
                    "`businessDate`, `deltaGrams`, `remainingAfter`, `statusAfter`, `unitWeightGrams`, " +
                    "`unitPriceCents`, `brandName`, `typeName`, `subtypeName`, `brandId`, `typeId`, `subtypeId`, " +
                    "`colorName`, `colorHex`, `colorHexes`, `note`, `detail`) " +
                    "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
                arrayOf(
                    item.id,
                    item.ticketNo,
                    StockEventType.MIGRATED_OPENING.storageValue,
                    openingAt,
                    openingDate,
                    item.remainingGrams,
                    item.remainingGrams,
                    item.status,
                    item.unitWeightGrams,
                    item.unitPriceCents,
                    item.brandName,
                    item.typeName,
                    item.subtypeName,
                    item.brandId,
                    item.typeId,
                    item.subtypeId,
                    item.colorName,
                    item.colorHex,
                    item.colorHexes,
                    item.note,
                    OPENING_DETAIL
                )
            )
            openingCount++
        }

        // ------------------------------------------------------ retire old tables
        for (table in DROP_ORDER) {
            val old = "$OLD_PREFIX$table"
            if (table in renamed) db.execSQL("DROP TABLE IF EXISTS `$old`")
        }

        // Current revision, usage_daily rollup and append-only stock-event guards.
        RevisionSchema.ensure(db)

        Log.i(
            TAG,
            "Upgraded schema v$fromVersion -> v16: inventory=${inventory.size}, logs=${oldLogs.size}, " +
                "purchases=${oldPurchases.size}, rollColors=${oldRollColors.size - orphanRollColors + generatedColors}, " +
                "openings=$openingCount, backfilledBusinessDates=$backfilledBusinessDates, " +
                "duplicateTickets=$duplicateTicketCount, duplicateWeights=${duplicateWeightIds.size}, " +
                "orphanRollColors=$orphanRollColors, duplicateSpoolNumbers=$duplicateSpoolNumbers, " +
                "orphanSpoolBindings=$orphanSpoolBindings, duplicateSpoolBindings=$duplicateSpoolBindings"
        )
    }

    // ----------------------------------------------------------- SQL helpers

    private fun tableNames(db: SupportSQLiteDatabase): Set<String> {
        val names = HashSet<String>()
        db.query(
            "SELECT `name` FROM `sqlite_master` WHERE `type` = 'table' AND `name` NOT LIKE 'sqlite_%'"
        ).use { cursor ->
            while (cursor.moveToNext()) names += cursor.getString(0)
        }
        return names
    }

    private fun dropAllTriggers(db: SupportSQLiteDatabase) {
        val names = ArrayList<String>()
        db.query("SELECT `name` FROM `sqlite_master` WHERE `type` = 'trigger'").use { cursor ->
            while (cursor.moveToNext()) names += cursor.getString(0)
        }
        for (name in names) {
            db.execSQL("DROP TRIGGER IF EXISTS `${name.replace("`", "``")}`")
        }
    }

    /** Drops explicit old indexes (auto-indexes of old PK/UNIQUE constraints cannot be dropped). */
    private fun dropExplicitIndexes(db: SupportSQLiteDatabase) {
        val names = ArrayList<String>()
        db.query(
            "SELECT `name` FROM `sqlite_master` WHERE `type` = 'index' AND `sql` IS NOT NULL"
        ).use { cursor ->
            while (cursor.moveToNext()) names += cursor.getString(0)
        }
        for (name in names) {
            db.execSQL("DROP INDEX IF EXISTS `${name.replace("`", "``")}`")
        }
    }

    private fun queryLong(db: SupportSQLiteDatabase, sql: String): Long? =
        db.query(sql).use { cursor ->
            if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
        }

    // ---------------------------------------------------------- text matching

    /** SQLite NOCASE folds ASCII letters only; uniqueness decisions must too. */
    private fun nocaseKey(value: String): String {
        val chars = CharArray(value.length)
        for (index in value.indices) {
            val ch = value[index]
            chars[index] = if (ch in 'a'..'z') (ch.code - 32).toChar() else ch
        }
        return String(chars)
    }

    /** Business-name matching: surroundings are ignored and case folds. */
    private fun lookupKey(value: String): String = value.trim().lowercase(Locale.ROOT)

    /**
     * [oldId] (when present and still mapped to a canonical row) is authoritative;
     * null/dangling legacy ids fall back to the trimmed, case-insensitive name.
     * Unknown names stay null instead of fabricating a dictionary row.
     */
    private fun resolveDictionaryId(
        oldId: Long?,
        name: String,
        idMap: Map<Long, Long>,
        nameToId: Map<String, Long>
    ): Long? {
        if (oldId != null) {
            val mapped = idMap[oldId]
            if (mapped != null) return mapped
        }
        return nameToId[lookupKey(name)]
    }

    private fun nameToId(db: SupportSQLiteDatabase, table: String): Map<String, Long> {
        val map = HashMap<String, Long>()
        db.query("SELECT `id`, `name` FROM `$table` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                val key = lookupKey(cursor.getString(1) ?: "")
                if (key.isNotEmpty() && key !in map) map[key] = cursor.getLong(0)
            }
        }
        return map
    }

    // ----------------------------------------------------- dictionary rows

    private data class LegacyDictRow(
        val id: Long,
        val name: String,
        val code: String,
        val hex: String,
        val sortOrder: Int
    )

    private data class DictResolution(
        val rows: List<LegacyDictRow>,
        val idMap: Map<Long, Long>
    )

    private fun canonicalizeDict(rows: List<LegacyDictRow>, uniqueCode: Boolean): DictResolution {
        val kept = ArrayList<LegacyDictRow>()
        val idMap = HashMap<Long, Long>()
        val byName = HashMap<String, LegacyDictRow>()
        for (row in rows.sortedBy { it.id }) {
            val key = nocaseKey(row.name)
            val existing = byName[key]
            if (existing != null) {
                idMap[row.id] = existing.id
            } else {
                byName[key] = row
                kept += row
                idMap[row.id] = row.id
            }
        }
        if (!uniqueCode) return DictResolution(kept, idMap)

        val usedCodes = HashSet<String>()
        val finalRows = kept.map { row ->
            if (usedCodes.add(nocaseKey(row.code))) row
            else row.copy(code = uniqueCodeFor(row.code, row.id, usedCodes))
        }
        return DictResolution(finalRows, idMap)
    }

    /**
     * Deterministic replacement for a duplicate code: `<code>#<row id>`.
     * Codes are user-editable labels generated from names in legacy versions
     * (many custom rows shared "BRD"/"Col"), so rows are kept and only the
     * colliding code is disambiguated; names, ids and references are untouched.
     */
    private fun uniqueCodeFor(base: String, id: Long, used: MutableSet<String>): String {
        var suffix = 1
        while (true) {
            val candidate = if (base.isEmpty()) {
                "#$id" + if (suffix > 1) "-$suffix" else ""
            } else {
                "$base#$id" + if (suffix > 1) "-$suffix" else ""
            }
            if (used.add(nocaseKey(candidate))) return candidate
            suffix++
        }
    }

    private fun readLegacyDict(db: SupportSQLiteDatabase, oldTable: String): List<LegacyDictRow> {
        val rows = ArrayList<LegacyDictRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += LegacyDictRow(
                    id = cursor.longOr("id", 0L),
                    name = cursor.textOr("name", ""),
                    code = cursor.textOr("code", ""),
                    hex = cursor.textOr("hex", ""),
                    sortOrder = cursor.intOr("sortOrder", 0)
                )
            }
        }
        return rows
    }

    private fun insertBrands(db: SupportSQLiteDatabase, rows: List<LegacyDictRow>) {
        for (row in rows) {
            db.execSQL(
                "INSERT INTO `brand` (`id`, `name`, `code`, `sortOrder`) VALUES (?, ?, ?, ?)",
                arrayOf(row.id, row.name, row.code, row.sortOrder)
            )
        }
    }

    private fun insertTypes(db: SupportSQLiteDatabase, rows: List<LegacyDictRow>) {
        for (row in rows) {
            db.execSQL(
                "INSERT INTO `material_type` (`id`, `name`, `sortOrder`) VALUES (?, ?, ?)",
                arrayOf(row.id, row.name, row.sortOrder)
            )
        }
    }

    private fun insertSubtypes(db: SupportSQLiteDatabase, rows: List<LegacyDictRow>) {
        for (row in rows) {
            db.execSQL(
                "INSERT INTO `material_subtype` (`id`, `name`, `sortOrder`) VALUES (?, ?, ?)",
                arrayOf(row.id, row.name, row.sortOrder)
            )
        }
    }

    private fun insertColors(db: SupportSQLiteDatabase, rows: List<LegacyDictRow>) {
        for (row in rows) {
            db.execSQL(
                "INSERT INTO `color_label` (`id`, `name`, `hex`, `code`, `sortOrder`) " +
                    "VALUES (?, ?, ?, ?, ?)",
                arrayOf(row.id, row.name, row.hex, row.code, row.sortOrder)
            )
        }
    }

    // ---------------------------------------------------- weight presets (unique grams)

    private data class WeightPresetRow(val id: Long, val grams: Int, val sortOrder: Int)

    /** Duplicate grams are the same preset; the lowest id wins, every preset value stays. */
    private fun canonicalizeWeights(rows: List<WeightPresetRow>): Pair<List<WeightPresetRow>, Set<Long>> {
        val kept = LinkedHashMap<Int, WeightPresetRow>()
        val dropped = HashSet<Long>()
        for (row in rows.sortedBy { it.id }) {
            val existing = kept[row.grams]
            if (existing == null) kept[row.grams] = row else dropped += row.id
        }
        return kept.values.toList() to dropped
    }

    private fun readWeights(db: SupportSQLiteDatabase, oldTable: String): List<WeightPresetRow> {
        val rows = ArrayList<WeightPresetRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += WeightPresetRow(
                    id = cursor.longOr("id", 0L),
                    grams = cursor.intOr("grams", 0),
                    sortOrder = cursor.intOr("sortOrder", 0)
                )
            }
        }
        return rows
    }

    // ---------------------------------------------------------- spool types

    private data class SpoolTypeRow(
        val id: Long,
        val name: String,
        val code: String,
        val detachable: Int
    )

    private data class SpoolTypeResolution(
        val rows: List<SpoolTypeRow>,
        val idMap: Map<Long, Long>
    )

    private fun canonicalizeSpoolTypes(rows: List<SpoolTypeRow>): SpoolTypeResolution {
        val kept = ArrayList<SpoolTypeRow>()
        val idMap = HashMap<Long, Long>()
        val byName = HashMap<String, SpoolTypeRow>()
        for (row in rows.sortedBy { it.id }) {
            val key = nocaseKey(row.name)
            val existing = byName[key]
            if (existing != null) {
                idMap[row.id] = existing.id
            } else {
                byName[key] = row
                kept += row
                idMap[row.id] = row.id
            }
        }
        val usedCodes = HashSet<String>()
        val finalRows = kept.map { row ->
            if (usedCodes.add(nocaseKey(row.code))) row
            else row.copy(code = uniqueCodeFor(row.code, row.id, usedCodes))
        }
        return SpoolTypeResolution(finalRows, idMap)
    }

    private fun readSpoolTypes(db: SupportSQLiteDatabase, oldTable: String): List<SpoolTypeRow> {
        val rows = ArrayList<SpoolTypeRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += SpoolTypeRow(
                    id = cursor.longOr("id", 0L),
                    name = cursor.textOr("name", ""),
                    code = cursor.textOr("code", ""),
                    detachable = cursor.intOr("detachableByDefault", 0)
                )
            }
        }
        return rows
    }

    // -------------------------------------------------------------- inventory

    private data class InventoryRow(
        val id: String,
        val ticketNo: String,
        val brandName: String,
        val typeName: String,
        val subtypeName: String,
        val colorName: String,
        val colorHex: String,
        val colorHexes: String,
        val unitWeightGrams: Int,
        val remainingGrams: Int,
        val unitPriceCents: Int,
        val inboundDate: String,
        val note: String,
        val status: String,
        val discardReason: String,
        val createdAt: Long,
        val spoolRegistered: Int,
        val version: Long,
        val brandId: Long?,
        val typeId: Long?,
        val subtypeId: Long?
    )

    private fun readInventory(db: SupportSQLiteDatabase, oldTable: String): List<InventoryRow> {
        val rows = ArrayList<InventoryRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY rowid ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += InventoryRow(
                    id = cursor.textOr("id", ""),
                    ticketNo = cursor.textOr("ticketNo", ""),
                    brandName = cursor.textOr("brandName", ""),
                    typeName = cursor.textOr("typeName", ""),
                    subtypeName = cursor.textOr("subtypeName", ""),
                    colorName = cursor.textOr("colorName", ""),
                    colorHex = cursor.textOr("colorHex", ""),
                    colorHexes = cursor.textOr("colorHexes", ""),
                    unitWeightGrams = cursor.intOr("unitWeightGrams", 0),
                    remainingGrams = cursor.intOr("remainingGrams", 0),
                    unitPriceCents = cursor.intOr("unitPriceCents", 0),
                    inboundDate = cursor.textOr("inboundDate", ""),
                    note = cursor.textOr("note", ""),
                    status = cursor.textOr("status", "IN_STOCK"),
                    discardReason = cursor.textOr("discardReason", ""),
                    createdAt = cursor.longOr("createdAt", 0L),
                    spoolRegistered = cursor.intOr("spoolRegistered", 0),
                    version = cursor.longOr("version", 0L),
                    brandId = cursor.longOrNull("brandId"),
                    typeId = cursor.longOrNull("typeId"),
                    subtypeId = cursor.longOrNull("subtypeId")
                )
            }
        }
        return rows
    }

    private fun insertInventory(db: SupportSQLiteDatabase, row: InventoryRow) {
        db.execSQL(
            "INSERT INTO `inventory_item` (`id`, `ticketNo`, `brandName`, `typeName`, `subtypeName`, " +
                "`colorName`, `colorHex`, `colorHexes`, `unitWeightGrams`, `remainingGrams`, " +
                "`unitPriceCents`, `inboundDate`, `note`, `status`, `discardReason`, `createdAt`, " +
                "`spoolRegistered`, `version`, `brandId`, `typeId`, `subtypeId`) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf(
                row.id, row.ticketNo, row.brandName, row.typeName, row.subtypeName,
                row.colorName, row.colorHex, row.colorHexes, row.unitWeightGrams, row.remainingGrams,
                row.unitPriceCents, row.inboundDate, row.note, row.status, row.discardReason, row.createdAt,
                row.spoolRegistered, row.version, row.brandId, row.typeId, row.subtypeId
            )
        )
    }

    // -------------------------------------------------------- consumption_log

    private data class LogRow(
        val id: Long,
        val itemId: String,
        val occurredAt: Long,
        val kind: String,
        val gramsDelta: Int,
        val remainingAfter: Int,
        val unitWeightGrams: Int,
        val unitPriceCents: Int,
        val brandName: String,
        val typeName: String,
        val subtypeName: String,
        val colorName: String,
        val detail: String,
        val businessDate: String,
        val brandId: Long?,
        val typeId: Long?,
        val subtypeId: Long?
    )

    private fun readLogs(db: SupportSQLiteDatabase, oldTable: String): List<LogRow> {
        val rows = ArrayList<LogRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += LogRow(
                    id = cursor.longOr("id", 0L),
                    itemId = cursor.textOr("itemId", ""),
                    occurredAt = cursor.longOr("occurredAt", 0L),
                    kind = cursor.textOr("kind", ""),
                    gramsDelta = cursor.intOr("gramsDelta", 0),
                    remainingAfter = cursor.intOr("remainingAfter", 0),
                    unitWeightGrams = cursor.intOr("unitWeightGrams", 0),
                    unitPriceCents = cursor.intOr("unitPriceCents", 0),
                    brandName = cursor.textOr("brandName", ""),
                    typeName = cursor.textOr("typeName", ""),
                    subtypeName = cursor.textOr("subtypeName", ""),
                    colorName = cursor.textOr("colorName", ""),
                    detail = cursor.textOr("detail", ""),
                    businessDate = cursor.textOr("businessDate", ""),
                    brandId = cursor.longOrNull("brandId"),
                    typeId = cursor.longOrNull("typeId"),
                    subtypeId = cursor.longOrNull("subtypeId")
                )
            }
        }
        return rows
    }

    private fun insertLog(db: SupportSQLiteDatabase, row: LogRow) {
        db.execSQL(
            "INSERT INTO `consumption_log` (`id`, `itemId`, `occurredAt`, `kind`, `gramsDelta`, " +
                "`remainingAfter`, `unitWeightGrams`, `unitPriceCents`, `brandName`, `typeName`, " +
                "`subtypeName`, `colorName`, `detail`, `businessDate`, `brandId`, `typeId`, `subtypeId`) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf(
                row.id, row.itemId, row.occurredAt, row.kind, row.gramsDelta,
                row.remainingAfter, row.unitWeightGrams, row.unitPriceCents, row.brandName, row.typeName,
                row.subtypeName, row.colorName, row.detail, row.businessDate, row.brandId, row.typeId, row.subtypeId
            )
        )
    }

    // --------------------------------------------------------- purchase_record

    private data class PurchaseRow(
        val id: String,
        val inboundDate: String,
        val recordedAt: Long,
        val brandName: String,
        val typeName: String,
        val subtypeName: String,
        val colorName: String,
        val unitWeightGrams: Int,
        val rolls: Int,
        val amountCents: Long,
        val imported: Int,
        val brandId: Long?,
        val typeId: Long?,
        val subtypeId: Long?
    )

    private fun readPurchases(db: SupportSQLiteDatabase, oldTable: String): List<PurchaseRow> {
        val rows = ArrayList<PurchaseRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY rowid ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += PurchaseRow(
                    id = cursor.textOr("id", ""),
                    inboundDate = cursor.textOr("inboundDate", ""),
                    recordedAt = cursor.longOr("recordedAt", 0L),
                    brandName = cursor.textOr("brandName", ""),
                    typeName = cursor.textOr("typeName", ""),
                    subtypeName = cursor.textOr("subtypeName", ""),
                    colorName = cursor.textOr("colorName", ""),
                    unitWeightGrams = cursor.intOr("unitWeightGrams", 0),
                    rolls = cursor.intOr("rolls", 0),
                    amountCents = cursor.longOr("amountCents", 0L),
                    imported = cursor.intOr("imported", 0),
                    brandId = cursor.longOrNull("brandId"),
                    typeId = cursor.longOrNull("typeId"),
                    subtypeId = cursor.longOrNull("subtypeId")
                )
            }
        }
        return rows
    }

    private fun insertPurchase(db: SupportSQLiteDatabase, row: PurchaseRow) {
        db.execSQL(
            "INSERT INTO `purchase_record` (`id`, `inboundDate`, `recordedAt`, `brandName`, `typeName`, " +
                "`subtypeName`, `colorName`, `unitWeightGrams`, `rolls`, `amountCents`, `imported`, " +
                "`brandId`, `typeId`, `subtypeId`) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf(
                row.id, row.inboundDate, row.recordedAt, row.brandName, row.typeName,
                row.subtypeName, row.colorName, row.unitWeightGrams, row.rolls, row.amountCents,
                row.imported, row.brandId, row.typeId, row.subtypeId
            )
        )
    }

    // --------------------------------------------------------------- roll_color

    private data class RollColorRow(
        val itemId: String,
        val position: Int,
        val name: String,
        val hex: String,
        val colorLabelId: Long?
    )

    private fun readRollColors(db: SupportSQLiteDatabase, oldTable: String): List<RollColorRow> {
        val rows = ArrayList<RollColorRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY rowid ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += RollColorRow(
                    itemId = cursor.textOr("itemId", ""),
                    position = cursor.intOr("position", 0),
                    name = cursor.textOr("name", ""),
                    hex = cursor.textOr("hex", ""),
                    colorLabelId = cursor.longOrNull("colorLabelId")
                )
            }
        }
        return rows
    }

    private fun insertRollColor(db: SupportSQLiteDatabase, row: RollColorRow) {
        db.execSQL(
            "INSERT INTO `roll_color` (`itemId`, `position`, `name`, `hex`, `colorLabelId`) " +
                "VALUES (?, ?, ?, ?, ?)",
            arrayOf(row.itemId, row.position, row.name, row.hex, row.colorLabelId)
        )
    }

    // ------------------------------------------------------- data_revision etc.

    private data class RevisionRow(val id: Int, val revision: Long)

    private fun readRevisions(db: SupportSQLiteDatabase, oldTable: String): List<RevisionRow> {
        val rows = ArrayList<RevisionRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += RevisionRow(
                    id = cursor.intOr("id", 1),
                    revision = cursor.longOr("revision", 0L)
                )
            }
        }
        return rows
    }

    // ---------------------------------------------------------- spool & spool_sequence

    private data class SpoolRow(
        val id: Long,
        val number: String,
        val typeId: Long,
        val detachable: Int,
        val itemId: String?,
        val exhausted: Int
    )

    private fun readSpools(db: SupportSQLiteDatabase, oldTable: String): List<SpoolRow> {
        val rows = ArrayList<SpoolRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += SpoolRow(
                    id = cursor.longOr("id", 0L),
                    number = cursor.textOr("number", ""),
                    typeId = cursor.longOr("typeId", 0L),
                    detachable = cursor.intOr("detachable", 0),
                    itemId = cursor.textOrNull("itemId"),
                    exhausted = cursor.intOr("exhausted", 0)
                )
            }
        }
        return rows
    }

    private data class SpoolSequenceRow(val code: String, val lastNumber: Int)

    private fun readSpoolSequences(db: SupportSQLiteDatabase, oldTable: String): List<SpoolSequenceRow> {
        val rows = ArrayList<SpoolSequenceRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY rowid ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += SpoolSequenceRow(
                    code = cursor.textOr("code", ""),
                    lastNumber = cursor.intOr("lastNumber", 0)
                )
            }
        }
        return rows
    }

    // -------------------------------------------------------------- stock_event

    private data class StockEventRow(
        val id: Long,
        val itemId: String,
        val ticketNo: String,
        val eventType: String,
        val occurredAt: Long,
        val businessDate: String,
        val deltaGrams: Int,
        val remainingAfter: Int,
        val statusAfter: String,
        val unitWeightGrams: Int,
        val unitPriceCents: Int,
        val brandName: String,
        val typeName: String,
        val subtypeName: String,
        val brandId: Long?,
        val typeId: Long?,
        val subtypeId: Long?,
        val colorName: String,
        val colorHex: String,
        val colorHexes: String,
        val note: String,
        val detail: String,
        val referenceLogId: Long?
    )

    private fun readStockEvents(db: SupportSQLiteDatabase, oldTable: String): List<StockEventRow> {
        val rows = ArrayList<StockEventRow>()
        db.query("SELECT * FROM `$oldTable` ORDER BY `id` ASC").use { cursor ->
            while (cursor.moveToNext()) {
                rows += StockEventRow(
                    id = cursor.longOr("id", 0L),
                    itemId = cursor.textOr("itemId", ""),
                    ticketNo = cursor.textOr("ticketNo", ""),
                    eventType = cursor.textOr("eventType", ""),
                    occurredAt = cursor.longOr("occurredAt", 0L),
                    businessDate = cursor.textOr("businessDate", ""),
                    deltaGrams = cursor.intOr("deltaGrams", 0),
                    remainingAfter = cursor.intOr("remainingAfter", 0),
                    statusAfter = cursor.textOr("statusAfter", ""),
                    unitWeightGrams = cursor.intOr("unitWeightGrams", 0),
                    unitPriceCents = cursor.intOr("unitPriceCents", 0),
                    brandName = cursor.textOr("brandName", ""),
                    typeName = cursor.textOr("typeName", ""),
                    subtypeName = cursor.textOr("subtypeName", ""),
                    brandId = cursor.longOrNull("brandId"),
                    typeId = cursor.longOrNull("typeId"),
                    subtypeId = cursor.longOrNull("subtypeId"),
                    colorName = cursor.textOr("colorName", ""),
                    colorHex = cursor.textOr("colorHex", ""),
                    colorHexes = cursor.textOr("colorHexes", ""),
                    note = cursor.textOr("note", ""),
                    detail = cursor.textOr("detail", ""),
                    referenceLogId = cursor.longOrNull("referenceLogId")
                )
            }
        }
        return rows
    }

    private fun insertExistingStockEvent(db: SupportSQLiteDatabase, row: StockEventRow) {
        db.execSQL(
            "INSERT INTO `stock_event` (`id`, `itemId`, `ticketNo`, `eventType`, `occurredAt`, " +
                "`businessDate`, `deltaGrams`, `remainingAfter`, `statusAfter`, `unitWeightGrams`, " +
                "`unitPriceCents`, `brandName`, `typeName`, `subtypeName`, `brandId`, `typeId`, `subtypeId`, " +
                "`colorName`, `colorHex`, `colorHexes`, `note`, `detail`, `referenceLogId`) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)",
            arrayOf(
                row.id, row.itemId, row.ticketNo, row.eventType, row.occurredAt,
                row.businessDate, row.deltaGrams, row.remainingAfter, row.statusAfter, row.unitWeightGrams,
                row.unitPriceCents, row.brandName, row.typeName, row.subtypeName, row.brandId, row.typeId,
                row.subtypeId, row.colorName, row.colorHex, row.colorHexes, row.note, row.detail,
                row.referenceLogId
            )
        )
    }

    // ---------------------------------------------------------- cursor helpers

    private fun Cursor.textOr(column: String, default: String): String {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) default else getString(index) ?: default
    }

    private fun Cursor.textOrNull(column: String): String? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getString(index)
    }

    private fun Cursor.intOr(column: String, default: Int): Int {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) default else getInt(index)
    }

    private fun Cursor.longOr(column: String, default: Long): Long {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) default else getLong(index)
    }

    private fun Cursor.longOrNull(column: String): Long? {
        val index = getColumnIndex(column)
        return if (index < 0 || isNull(index)) null else getLong(index)
    }
}

/** v12 (old release schema) → v16. */
internal val MIGRATION_12_16: Migration = object : Migration(12, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        LegacySchemaUpgrader.upgrade(db, fromVersion = 12)
    }
}

/** v13 development schema (new columns, no roll_color / ids / stock_event) → v16. */
internal val MIGRATION_13_16: Migration = object : Migration(13, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        LegacySchemaUpgrader.upgrade(db, fromVersion = 13)
    }
}

/** v14 development schema (roll_color present, no dictionary ids / stock_event) → v16. */
internal val MIGRATION_14_16: Migration = object : Migration(14, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        LegacySchemaUpgrader.upgrade(db, fromVersion = 14)
    }
}

/** v15 development schema (dictionary ids present, no stock ledger) → v16. */
internal val MIGRATION_15_16: Migration = object : Migration(15, 16) {
    override fun migrate(db: SupportSQLiteDatabase) {
        LegacySchemaUpgrader.upgrade(db, fromVersion = 15)
    }
}
