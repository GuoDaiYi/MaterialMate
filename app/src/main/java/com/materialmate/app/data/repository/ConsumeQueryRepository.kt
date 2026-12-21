package com.materialmate.app.data.repository

import android.database.Cursor
import androidx.room.InvalidationTracker
import androidx.sqlite.db.SupportSQLiteDatabase
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.data.local.entity.SpoolTypeEntity
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

/**
 * The consume page's bounded read model.
 *
 * Every list that reaches the ViewModel is either an aggregate or an explicitly
 * limited page: quick-pick option counts are aggregated in SQLite, candidate
 * rolls are ordered and limited in SQL (never filtered/grouped from a full
 * inventory snapshot), available empty spools are a limited idle-spool query,
 * and the newest consumption logs are joined with their current roll/spool in
 * one statement. No query materialises `inventory_item`, `spool` or
 * `consumption_log` just to feed the consume page.
 *
 * Raw SQL is executed on [Dispatchers.IO] against the Room-owned readable
 * database. All user-controlled values are bound as positional arguments; no
 * user input is ever concatenated into SQL text.
 */
class ConsumeQueryRepository(private val database: AppDatabase) {

    /**
     * Change signal for the consume read model.
     *
     * `data_revision` is bumped by SQLite triggers on inventory/ledger/spool
     * writes, so observing the single revision row is enough for one refresh.
     * Room's invalidation tracker additionally watches the spool tables so
     * spool-only writes (new empty spool, type rename, reactivation) still
     * refresh even if a particular trigger set is not installed. The tracker
     * only keeps temporary tracking triggers; it does not change app schema.
     */
    fun observeChanges(): Flow<Unit> = merge(
        database.statsDao().observeRevision().map { },
        spoolInvalidationSignals()
    )

    private fun spoolInvalidationSignals(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer("spool", "spool_type", "spool_sequence") {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        database.invalidationTracker.addObserver(observer)
        awaitClose { database.invalidationTracker.removeObserver(observer) }
    }

    /** Number of rolls that can receive a consumption right now. */
    suspend fun consumableRollCount(): Int = count(
        "SELECT COUNT(*) FROM inventory_item i WHERE $ELIGIBLE"
    )

    /** Colour options, counting only rolls that also match the chosen brand/type. */
    suspend fun colorOptions(filter: ConsumeFilter): List<ConsumeQuickOption> =
        colorOptionRows(filter)

    /** Brand options, counting only rolls that also match the chosen colour/type. */
    suspend fun brandOptions(filter: ConsumeFilter): List<ConsumeQuickOption> =
        simpleOptionRows(expression = effectiveBrand("i"), excluded = Dimension.BRAND, filter = filter)

    /** Type options, counting only rolls that also match the chosen colour/brand. */
    suspend fun typeOptions(filter: ConsumeFilter): List<ConsumeQuickOption> =
        simpleOptionRows(expression = effectiveType("i"), excluded = Dimension.TYPE, filter = filter)

    /** Total number of consumable rolls matching every active filter dimension. */
    suspend fun countCandidates(filter: ConsumeFilter): Int {
        if (!filter.isActive) return 0
        val (clauses, args) = filterClauses("i", filter)
        val sql = "SELECT COUNT(*) FROM inventory_item i WHERE $ELIGIBLE" + clauses.sqlAnd()
        return count(sql, args.toTypedArray())
    }

    /**
     * One bounded page (prefix of the deterministic roll order) of the rolls
     * matching [filter]. The same ordering is used for every `limit`, so
     * increasing the limit appends rows without duplicates or omissions.
     */
    suspend fun candidateRolls(filter: ConsumeFilter, limit: Int): List<ConsumeRollRow> {
        if (!filter.isActive || limit <= 0) return emptyList()
        val (clauses, args) = filterClauses("i", filter)
        val sql = buildString {
            append("SELECT ").append(ITEM_COLUMNS).append(", s.number AS spoolNumber ")
            append("FROM inventory_item i LEFT JOIN spool s ON s.itemId = i.id ")
            append("WHERE ").append(ELIGIBLE).append(clauses.sqlAnd())
            append(" ORDER BY ").append(ROLL_ORDER).append(" LIMIT ?")
        }
        val bind = (args + limit).toTypedArray()
        return query(sql, bind) { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toRollRow())
            }
        }
    }

    /** The current row of one consumable roll, or null when it is gone/no longer consumable. */
    suspend fun findConsumableRoll(id: String): ConsumeRollRow? = query(
        "SELECT $ITEM_COLUMNS, s.number AS spoolNumber FROM inventory_item i " +
            "LEFT JOIN spool s ON s.itemId = i.id WHERE i.id = ? AND $ELIGIBLE LIMIT 1",
        arrayOf(id)
    ) { cursor ->
        if (cursor.moveToFirst()) cursor.toRollRow() else null
    }

    /** Total number of real CONSUME entries (kind CONSUME and negative grams). */
    suspend fun consumeLogCount(): Int = count(
        "SELECT COUNT(*) FROM consumption_log WHERE kind = 'CONSUME' AND gramsDelta < 0"
    )

    /**
     * Newest [limit] consumption entries joined with their current roll and
     * bound spool number in a single statement. Ordering matches the previous
     * `occurredAt DESC, id DESC` feed.
     */
    suspend fun recentConsumptions(limit: Int): List<ConsumeLogRow> {
        if (limit <= 0) return emptyList()
        val sql = buildString {
            append("SELECT ").append(LOG_COLUMNS).append(", ").append(ITEM_COLUMNS)
            append(", s.number AS spoolNumber ")
            append("FROM consumption_log l ")
            append("LEFT JOIN inventory_item i ON i.id = l.itemId ")
            append("LEFT JOIN spool s ON s.itemId = i.id ")
            append("WHERE l.kind = 'CONSUME' AND l.gramsDelta < 0 ")
            append("ORDER BY l.occurredAt DESC, l.id DESC LIMIT ?")
        }
        return query(sql, arrayOf(limit)) { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toLogRow())
            }
        }
    }

    /** Small spool-type dictionary used by the binding dialog. */
    suspend fun spoolTypes(): List<SpoolTypeEntity> = query(
        "SELECT id, name, code, detachableByDefault FROM spool_type ORDER BY id"
    ) { cursor ->
        buildList {
            while (cursor.moveToNext()) {
                add(
                    SpoolTypeEntity(
                        id = cursor.long("id"),
                        name = cursor.text("name"),
                        code = cursor.text("code"),
                        detachableByDefault = cursor.bool("detachableByDefault")
                    )
                )
            }
        }
    }

    /** Idle, non-exhausted spools only — never the full spool history. */
    suspend fun availableSpools(limit: Int): List<SpoolRecord> {
        if (limit <= 0) return emptyList()
        val sql = "SELECT s.id AS id, s.number AS number, s.typeId AS typeId, s.detachable AS detachable, " +
            "s.itemId AS itemId, s.exhausted AS exhausted, t.name AS typeName, t.code AS typeCode " +
            "FROM spool s JOIN spool_type t ON t.id = s.typeId " +
            "WHERE s.itemId IS NULL AND s.exhausted = 0 ORDER BY s.id DESC LIMIT ?"
        return query(sql, arrayOf(limit)) { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    val spool = SpoolEntity(
                        id = cursor.long("id"),
                        number = cursor.text("number"),
                        typeId = cursor.long("typeId"),
                        detachable = cursor.bool("detachable"),
                        itemId = cursor.nullableText("itemId"),
                        exhausted = cursor.bool("exhausted")
                    )
                    add(
                        SpoolRecord(
                            spool = spool,
                            typeName = cursor.text("typeName"),
                            typeCode = cursor.text("typeCode"),
                            materialTicketNo = null,
                            materialStatus = null,
                            materialRemainingGrams = null
                        )
                    )
                }
            }
        }
    }

    /** Total count of the same idle-spool set returned by [availableSpools]. */
    suspend fun availableSpoolCount(): Int = count(
        "SELECT COUNT(*) FROM spool s JOIN spool_type t ON t.id = s.typeId " +
            "WHERE s.itemId IS NULL AND s.exhausted = 0"
    )

    // ------------------------------------------------------------------
    // Query building blocks
    // ------------------------------------------------------------------

    private enum class Dimension { COLOR, BRAND, TYPE }

    private fun filterClauses(
        alias: String,
        filter: ConsumeFilter,
        excluded: Dimension? = null
    ): Pair<List<String>, List<Any>> {
        val clauses = ArrayList<String>(3)
        val args = ArrayList<Any>(3)
        if (excluded != Dimension.COLOR && filter.color != null) {
            // Colour equality is defined by the normalised component rows in
            // roll_color (ordered join), not by the legacy snapshot column.
            clauses += "${colorGroup(alias)} = ?"
            args += filter.color
        }
        if (excluded != Dimension.BRAND && filter.brand != null) {
            // Schema v15: brand / type options and filters follow the stable
            // dictionary id (current dictionary name), falling back to the
            // snapshot name only when the id is null (custom / deleted).
            clauses += "${effectiveBrand(alias)} = ?"
            args += filter.brand
        }
        if (excluded != Dimension.TYPE && filter.typeName != null) {
            clauses += "${effectiveType(alias)} = ?"
            args += filter.typeName
        }
        return clauses to args
    }

    private suspend fun simpleOptionRows(
        expression: String,
        excluded: Dimension,
        filter: ConsumeFilter
    ): List<ConsumeQuickOption> {
        val (clauses, args) = filterClauses("i", filter, excluded)
        // Grouping by the resolved current dictionary name (ids are unique by
        // name) keeps one option per dictionary row even if snapshots differ.
        val sql = "SELECT $expression AS label, COUNT(*) AS count FROM inventory_item i " +
            "WHERE $ELIGIBLE${clauses.sqlAnd()} GROUP BY $expression ORDER BY count DESC, label ASC"
        return query(sql, args.toTypedArray()) { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(ConsumeQuickOption(label = cursor.text("label"), count = cursor.int("count")))
                }
            }
        }
    }

    /**
     * Colour option counts are grouped in SQL over `roll_color`: a roll's
     * colour group is its components in `position` order joined with `/`.
     * Multi-colour rolls such as 红/金 therefore stay one exact group (the same
     * selection semantics as before), while their swatches come from the
     * normalised rows. Each group's swatches are read from the first roll in
     * the same deterministic roll order as before; only one indexed lookup per
     * group is made rather than materialising all rolls in Kotlin.
     */
    private suspend fun colorOptionRows(filter: ConsumeFilter): List<ConsumeQuickOption> {
        val (clauses, args) = filterClauses("i", filter, Dimension.COLOR)
        val sql = buildString {
            append("SELECT g.label AS label, g.count AS count FROM (")
            append("SELECT ").append(colorGroup("i")).append(" AS label, COUNT(*) AS count ")
            append("FROM inventory_item i WHERE ").append(ELIGIBLE)
            append(" AND ").append(colorGroup("i")).append(" IS NOT NULL")
            append(clauses.sqlAnd()).append(" GROUP BY ").append(colorGroup("i"))
            append(") g ")
            append("ORDER BY g.count DESC, g.label ASC")
        }
        val groups = query(sql, args.toTypedArray()) { cursor ->
            buildList {
                while (cursor.moveToNext()) {
                    add(cursor.text("label") to cursor.int("count"))
                }
            }
        }
        if (groups.isEmpty()) return emptyList()

        // Representative roll for each group: first in the historical roll
        // order among eligible rolls matching the other selected dimensions.
        val (subClauses, subArgs) = filterClauses("i2", filter, Dimension.COLOR)
        val hexSql = buildString {
            append("SELECT rc.hex AS hex FROM roll_color rc WHERE rc.itemId = (")
            append("SELECT i2.id FROM inventory_item i2 WHERE ").append(ELIGIBLE_2)
            append(" AND ").append(colorGroup("i2")).append(" = ?")
            append(subClauses.sqlAnd())
            append(" ORDER BY ").append(ROLL_ORDER_2).append(" LIMIT 1")
            append(") ORDER BY rc.position ASC")
        }
        // One small lookup per colour group; run them concurrently instead of
        // serializing 15+ round-trips while the pick sheet opens.
        return coroutineScope {
            groups.map { (label, count) ->
                async {
                    val hexes = query(hexSql, (listOf(label) + subArgs).toTypedArray()) { cursor ->
                        buildList { while (cursor.moveToNext()) add(cursor.text("hex")) }
                    }
                    ConsumeQuickOption(label = label, count = count, hexes = hexes)
                }
            }.awaitAll()
        }
    }

    // ------------------------------------------------------------------
    // Low-level cursor / SQLite helpers
    // ------------------------------------------------------------------

    private suspend fun <T> query(
        sql: String,
        args: Array<out Any?> = emptyArray(),
        read: (Cursor) -> T
    ): T = withContext(Dispatchers.IO) {
        database.openHelper.readableDatabase.query(sql, args).use(read)
    }

    private suspend fun count(sql: String, args: Array<out Any?> = emptyArray()): Int =
        query(sql, args) { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    private fun List<String>.sqlAnd(): String = joinToString(separator = "") { " AND $it" }

    private fun Cursor.toItem(): InventoryItemEntity = InventoryItemEntity(
        id = text("id"),
        ticketNo = text("ticketNo"),
        brandName = text("brandName"),
        typeName = text("typeName"),
        subtypeName = text("subtypeName"),
        colorName = text("colorName"),
        colorHex = text("colorHex"),
        colorHexes = text("colorHexes"),
        unitWeightGrams = int("unitWeightGrams"),
        remainingGrams = int("remainingGrams"),
        unitPriceCents = int("unitPriceCents"),
        inboundDate = text("inboundDate"),
        note = text("note"),
        status = text("status"),
        discardReason = text("discardReason"),
        createdAt = long("createdAt"),
        spoolRegistered = bool("spoolRegistered"),
        version = long("version"),
        brandId = nullableLong("brandId"),
        typeId = nullableLong("typeId"),
        subtypeId = nullableLong("subtypeId")
    )

    private fun Cursor.toRollRow(): ConsumeRollRow =
        ConsumeRollRow(item = toItem(), spoolNumber = nullableText("spoolNumber"))

    private fun Cursor.toLogRow(): ConsumeLogRow {
        val log = ConsumptionLogEntity(
            id = long("logId"),
            itemId = text("logItemId"),
            occurredAt = long("logOccurredAt"),
            kind = text("logKind"),
            gramsDelta = int("logGramsDelta"),
            remainingAfter = int("logRemainingAfter"),
            unitWeightGrams = int("logUnitWeightGrams"),
            unitPriceCents = int("logUnitPriceCents"),
            brandName = text("logBrandName"),
            typeName = text("logTypeName"),
            subtypeName = text("logSubtypeName"),
            colorName = text("logColorName"),
            detail = text("logDetail"),
            businessDate = text("logBusinessDate"),
            brandId = nullableLong("logBrandId"),
            typeId = nullableLong("logTypeId"),
            subtypeId = nullableLong("logSubtypeId")
        )
        val item = if (isNull(getColumnIndexOrThrow("id"))) null else toItem()
        return ConsumeLogRow(log = log, item = item, spoolNumber = nullableText("spoolNumber"))
    }

    private fun Cursor.index(name: String): Int = getColumnIndexOrThrow(name)

    private fun Cursor.text(name: String): String = getString(index(name)) ?: ""

    private fun Cursor.nullableText(name: String): String? {
        val position = index(name)
        return if (isNull(position)) null else getString(position)
    }

    private fun Cursor.int(name: String): Int = getInt(index(name))

    private fun Cursor.long(name: String): Long = getLong(index(name))

    private fun Cursor.nullableLong(name: String): Long? {
        val position = index(name)
        return if (isNull(position)) null else getLong(position)
    }

    private fun Cursor.bool(name: String): Boolean = getInt(index(name)) != 0

    companion object {
        /**
         * Consumable definition. `MaterialStatus.fromStorage` maps every storage
         * value other than the three terminal states to IN_USE (including legacy
         * IN_STOCK), so "UNOPENED or IN_USE" is exactly "not terminal" here. This
         * keeps the SQL predicate identical to the previous in-memory filter.
         */
        private const val ELIGIBLE =
            "i.remainingGrams > 0 AND i.status NOT IN ('USED_UP', 'DISCARDED', 'LOOSE')"
        private const val ELIGIBLE_2 =
            "i2.remainingGrams > 0 AND i2.status NOT IN ('USED_UP', 'DISCARDED', 'LOOSE')"

        /**
         * Colour group of a roll: its `roll_color` component names in
         * `position` order joined with `/`. Correlated to the inventory row
         * aliased [alias]; only internal constant aliases (`i`, `i2`) are used.
         */
        private fun colorGroup(alias: String): String =
            "(SELECT group_concat(rc.name, '/') FROM (SELECT name FROM roll_color " +
                "WHERE itemId = $alias.id ORDER BY position ASC) rc)"

        /**
         * Current dictionary name of the brand / type / subtype referenced by
         * the stable id (alias must be `i` or `i2`); snapshot fallback when the
         * id is null. `COLLATE BINARY` preserves the previous ordering.
         */
        private fun effectiveBrand(alias: String): String =
            "COALESCE((SELECT b.name FROM brand b WHERE b.id = $alias.brandId), $alias.brandName) COLLATE BINARY"

        private fun effectiveType(alias: String): String =
            "COALESCE((SELECT t.name FROM material_type t WHERE t.id = $alias.typeId), $alias.typeName) COLLATE BINARY"

        private fun effectiveSubtype(alias: String): String =
            "COALESCE((SELECT s.name FROM material_subtype s WHERE s.id = $alias.subtypeId), $alias.subtypeName) COLLATE BINARY"

        /** Same order as the previous in-memory `rollOrder` comparator. */
        private val ROLL_ORDER =
            "CASE WHEN i.status = 'UNOPENED' THEN 1 ELSE 0 END ASC, ${effectiveBrand("i")} ASC, " +
                "${effectiveType("i")} ASC, ${effectiveSubtype("i")} ASC, ${colorGroup("i")} ASC, " +
                "i.remainingGrams ASC, i.ticketNo ASC"
        private val ROLL_ORDER_2 =
            "CASE WHEN i2.status = 'UNOPENED' THEN 1 ELSE 0 END ASC, ${effectiveBrand("i2")} ASC, " +
                "${effectiveType("i2")} ASC, ${effectiveSubtype("i2")} ASC, ${colorGroup("i2")} ASC, " +
                "i2.remainingGrams ASC, i2.ticketNo ASC"

        /**
         * Explicit column list matching the Room schema (`inventory_item`)
         * with brand / type / subtype names resolved through the dictionary ids.
         */
        private const val ITEM_COLUMNS =
            "i.id AS id, i.ticketNo AS ticketNo, " +
                "COALESCE((SELECT b.name FROM brand b WHERE b.id = i.brandId), i.brandName) COLLATE BINARY AS brandName, " +
                "COALESCE((SELECT t.name FROM material_type t WHERE t.id = i.typeId), i.typeName) COLLATE BINARY AS typeName, " +
                "COALESCE((SELECT s.name FROM material_subtype s WHERE s.id = i.subtypeId), i.subtypeName) COLLATE BINARY AS subtypeName, " +
                "i.colorName AS colorName, i.colorHex AS colorHex, " +
                "i.colorHexes AS colorHexes, i.unitWeightGrams AS unitWeightGrams, " +
                "i.remainingGrams AS remainingGrams, i.unitPriceCents AS unitPriceCents, " +
                "i.inboundDate AS inboundDate, i.note AS note, i.status AS status, " +
                "i.discardReason AS discardReason, i.createdAt AS createdAt, " +
                "i.spoolRegistered AS spoolRegistered, i.version AS version, " +
                "i.brandId AS brandId, i.typeId AS typeId, i.subtypeId AS subtypeId"

        /** Log columns are prefixed so they never collide with joined inventory columns. */
        private const val LOG_COLUMNS =
            "l.id AS logId, l.itemId AS logItemId, l.occurredAt AS logOccurredAt, l.kind AS logKind, " +
                "l.gramsDelta AS logGramsDelta, l.remainingAfter AS logRemainingAfter, " +
                "l.unitWeightGrams AS logUnitWeightGrams, l.unitPriceCents AS logUnitPriceCents, " +
                "l.brandName AS logBrandName, l.typeName AS logTypeName, " +
                "l.subtypeName AS logSubtypeName, l.colorName AS logColorName, " +
                "l.detail AS logDetail, l.businessDate AS logBusinessDate, " +
                "l.brandId AS logBrandId, l.typeId AS logTypeId, l.subtypeId AS logSubtypeId"
    }
}

/** Filter fields for the bounded consume queries; null means "not restricted". */
data class ConsumeFilter(
    val color: String? = null,
    val brand: String? = null,
    val typeName: String? = null
) {
    val isActive: Boolean get() = color != null || brand != null || typeName != null
}

/** One SQL-aggregated quick-pick option. */
data class ConsumeQuickOption(
    val label: String,
    val count: Int,
    val hexes: List<String> = emptyList()
)

/** A roll row with the bound spool number already joined in (no N+1). */
data class ConsumeRollRow(
    val item: InventoryItemEntity,
    val spoolNumber: String?
)

/** A consumption log row with its current roll (if it still exists) and spool number. */
data class ConsumeLogRow(
    val log: ConsumptionLogEntity,
    val item: InventoryItemEntity?,
    val spoolNumber: String?
)
