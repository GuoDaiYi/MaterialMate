package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.SpoolRecord
import com.materialmate.app.domain.StockLedgerProjection
import kotlinx.coroutines.flow.Flow

/**
 * Effective brand / type / subtype display names (schema v15).
 *
 * The dictionary row referenced by the stable id is the authority for the
 * current name; the snapshot column is only a fallback for rows without an id
 * (custom / unknown names, legacy test fixtures or a deleted dictionary row).
 * `COLLATE BINARY` keeps the ordering and equality semantics the snapshot
 * columns had before the id columns existed.
 */
private const val EFFECTIVE_BRAND =
    "COALESCE((SELECT b.name FROM brand b WHERE b.id = i.brandId), i.brandName) COLLATE BINARY"
private const val EFFECTIVE_TYPE =
    "COALESCE((SELECT t.name FROM material_type t WHERE t.id = i.typeId), i.typeName) COLLATE BINARY"
private const val EFFECTIVE_SUBTYPE =
    "COALESCE((SELECT s.name FROM material_subtype s WHERE s.id = i.subtypeId), i.subtypeName) COLLATE BINARY"

/** Explicit column list of `inventory_item` with id-authoritative dictionary names. */
private const val EFFECTIVE_ITEM_COLUMNS =
    "i.id AS id, i.ticketNo AS ticketNo, $EFFECTIVE_BRAND AS brandName, $EFFECTIVE_TYPE AS typeName, " +
        "$EFFECTIVE_SUBTYPE AS subtypeName, i.colorName AS colorName, i.colorHex AS colorHex, " +
        "i.colorHexes AS colorHexes, i.unitWeightGrams AS unitWeightGrams, i.remainingGrams AS remainingGrams, " +
        "i.unitPriceCents AS unitPriceCents, i.inboundDate AS inboundDate, i.note AS note, i.status AS status, " +
        "i.discardReason AS discardReason, i.createdAt AS createdAt, i.spoolRegistered AS spoolRegistered, " +
        "i.version AS version, i.brandId AS brandId, i.typeId AS typeId, i.subtypeId AS subtypeId"

/**
 * Roll predicate shared by every inventory read query (alias `i`):
 * - status: `null` = all; IN_USE also accepts legacy/unknown storage values
 *   (MaterialStatus.fromStorage maps them to IN_USE), other states exact match;
 * - search: `null` = no search; otherwise literal, ASCII-case-insensitive LIKE
 *   (`!` is the escape character, see InventoryQueryRules.escapeLike) over the
 *   current dictionary names (by id), ticket number, note, and the bound
 *   spool's display name/type code.
 */
private const val ROLL_MATCH_SQL =
    "((:statusFilter IS NULL OR (:statusFilter = 'IN_USE' AND i.status NOT IN ('UNOPENED','USED_UP','DISCARDED','LOOSE')) " +
        "OR i.status = :statusFilter) " +
        "AND (:pattern IS NULL OR $EFFECTIVE_BRAND LIKE :pattern ESCAPE '!' OR $EFFECTIVE_TYPE LIKE :pattern ESCAPE '!' " +
        "OR $EFFECTIVE_SUBTYPE LIKE :pattern ESCAPE '!' OR i.colorName LIKE :pattern ESCAPE '!' " +
        "OR i.ticketNo LIKE :pattern ESCAPE '!' OR i.note LIKE :pattern ESCAPE '!' " +
        "OR EXISTS (SELECT 1 FROM spool sx JOIN spool_type tx ON tx.id = sx.typeId WHERE sx.itemId = i.id " +
        "AND ((sx.number || ' · ' || tx.name) LIKE :pattern ESCAPE '!' OR tx.code LIKE :pattern ESCAPE '!'))))"

/** Spool tab predicate: status bucket, optional type name, literal search. */
private const val SPOOL_FILTER_SQL =
    "((:spoolStatus IS NULL OR (:spoolStatus = 'AVAILABLE' AND s.itemId IS NULL AND s.exhausted = 0) " +
        "OR (:spoolStatus = 'BOUND' AND s.itemId IS NOT NULL AND s.exhausted = 0) " +
        "OR (:spoolStatus = 'EXHAUSTED' AND s.exhausted = 1)) " +
        "AND (:typeName IS NULL OR t.name = :typeName) " +
        "AND (:pattern IS NULL OR (s.number || ' · ' || t.name) LIKE :pattern ESCAPE '!' " +
        "OR t.code LIKE :pattern ESCAPE '!' " +
        "OR (CASE WHEN s.exhausted = 1 THEN '已用尽' WHEN s.itemId IS NOT NULL THEN '已绑定' ELSE '空闲' END) LIKE :pattern ESCAPE '!' " +
        "OR COALESCE(i.ticketNo, '') LIKE :pattern ESCAPE '!' " +
        "OR COALESCE(i.brandName, '') LIKE :pattern ESCAPE '!' " +
        "OR COALESCE(i.typeName, '') LIKE :pattern ESCAPE '!' " +
        "OR COALESCE(i.colorName, '') LIKE :pattern ESCAPE '!'))"

private const val SPOOL_RECORD_SELECT =
    "SELECT s.*, t.name AS typeName, t.code AS typeCode, i.ticketNo AS materialTicketNo, " +
        "i.status AS materialStatus, i.remainingGrams AS materialRemainingGrams, " +
        "i.brandName AS materialBrandName, i.typeName AS materialTypeName, " +
        "i.colorName AS materialColorName, i.colorHexes AS materialColorHexes, " +
        "i.colorHex AS materialColorHex FROM spool s " +
        "JOIN spool_type t ON t.id = s.typeId LEFT JOIN inventory_item i ON i.id = s.itemId"

@Dao
interface InventoryDao {

    @Query("SELECT * FROM inventory_item ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<InventoryItemEntity>>

    @Query("SELECT * FROM inventory_item WHERE id = :id")
    suspend fun find(id: String): InventoryItemEntity?

    @Query("SELECT * FROM inventory_item WHERE ticketNo = :ticketNo")
    suspend fun findByTicket(ticketNo: String): InventoryItemEntity

    @Query("SELECT * FROM inventory_item WHERE ticketNo = :ticketNo COLLATE NOCASE LIMIT 1")
    suspend fun findByTicketOrNull(ticketNo: String): InventoryItemEntity?

    /**
     * Bounded read-only search projection for the in-app AI assistant. Reuses
     * the same id-authoritative dictionary names and literal LIKE predicate as
     * the inventory page while joining the bound spool number in one statement.
     */
    @Query(
        "SELECT i.id AS id, i.ticketNo AS ticketNo, $EFFECTIVE_BRAND AS brandName, " +
            "$EFFECTIVE_TYPE AS typeName, $EFFECTIVE_SUBTYPE AS subtypeName, " +
            "i.colorName AS colorName, i.unitWeightGrams AS unitWeightGrams, " +
            "i.remainingGrams AS remainingGrams, i.unitPriceCents AS unitPriceCents, " +
            "i.inboundDate AS inboundDate, i.note AS note, i.status AS status, " +
            "i.discardReason AS discardReason, s.number AS boundSpoolNumber " +
            "FROM inventory_item i LEFT JOIN spool s ON s.itemId = i.id " +
            "WHERE $ROLL_MATCH_SQL " +
            "ORDER BY CASE i.status WHEN 'IN_USE' THEN 0 WHEN 'UNOPENED' THEN 1 ELSE 2 END, " +
            "i.createdAt DESC LIMIT :limit"
    )
    suspend fun searchRollsForAi(
        statusFilter: String?,
        pattern: String?,
        limit: Int
    ): List<AiRollLookupRow>

    @Query("UPDATE inventory_item SET spoolRegistered = 1, version = version + 1 WHERE id = :id")
    suspend fun markSpoolRegistered(id: String)

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertAll(items: List<InventoryItemEntity>)

    @Query(
        "UPDATE inventory_item SET remainingGrams = :remainingGrams, note = :note, " +
            "status = :status, version = version + 1 WHERE id = :id"
    )
    suspend fun updateRoll(id: String, remainingGrams: Int, note: String, status: String)

    // 撤回消耗：只恢复克数与状态，不改备注
    @Query("UPDATE inventory_item SET remainingGrams = :remainingGrams, status = :status, version = version + 1 WHERE id = :id")
    suspend fun restoreRoll(id: String, remainingGrams: Int, status: String)

    @Query(
        "UPDATE inventory_item SET status = :status, discardReason = :discardReason, " +
            "remainingGrams = :remainingGrams, version = version + 1 WHERE id = :id"
    )
    suspend fun updateStatus(
        id: String,
        status: String,
        discardReason: String,
        remainingGrams: Int
    )

    @Query("DELETE FROM inventory_item WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query(
        "UPDATE inventory_item SET ticketNo = :ticketNo, brandName = :brandName, " +
            "typeName = :typeName, subtypeName = :subtypeName, colorName = :colorName, " +
            "colorHex = :colorHex, colorHexes = :colorHexes, unitWeightGrams = :unitWeightGrams, " +
        "remainingGrams = :remainingGrams, unitPriceCents = :unitPriceCents, " +
        "inboundDate = :inboundDate, note = :note, status = :status, " +
        "brandId = :brandId, typeId = :typeId, subtypeId = :subtypeId, " +
        "version = version + 1 WHERE id = :id"
    )
    suspend fun updateMaterial(
        id: String,
        ticketNo: String,
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        colorHex: String,
        colorHexes: String,
        unitWeightGrams: Int,
        remainingGrams: Int,
        unitPriceCents: Int,
        inboundDate: String,
        note: String,
        status: String,
        brandId: Long?,
        typeId: Long?,
        subtypeId: Long?
    )

    /**
     * Deletes every roll of one group key. The key's brand / type / subtype
     * names are matched against the current dictionary names through the stable
     * ids (snapshot fallback when an id is null), exactly like the summaries
     * that produced the key. The subquery form works on every API level.
     */
    @Query(
        "DELETE FROM inventory_item WHERE id IN (SELECT i.id FROM inventory_item i " +
            "WHERE $EFFECTIVE_BRAND = :brandName AND $EFFECTIVE_TYPE = :typeName " +
            "AND $EFFECTIVE_SUBTYPE = :subtypeName " +
            "AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams)"
    )
    suspend fun deleteGroup(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): Int

    @Query(
        "SELECT i.id FROM inventory_item i WHERE $EFFECTIVE_BRAND = :brandName " +
            "AND $EFFECTIVE_TYPE = :typeName AND $EFFECTIVE_SUBTYPE = :subtypeName " +
            "AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams"
    )
    suspend fun groupIds(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): List<String>

    @Query("SELECT ticketNo FROM inventory_item WHERE ticketNo >= :prefix AND ticketNo < :prefix || char(1114111)")
    suspend fun ticketNumbersWithPrefix(prefix: String): List<String>

    // Usage counts: by current dictionary name (id-authoritative) for Settings,
    // and by stable id for callers that already hold the dictionary row.
    @Query("SELECT COUNT(*) FROM inventory_item i WHERE $EFFECTIVE_BRAND = :name")
    suspend fun countByBrand(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item i WHERE $EFFECTIVE_TYPE = :name")
    suspend fun countByType(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item i WHERE $EFFECTIVE_SUBTYPE = :name")
    suspend fun countBySubtype(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE colorName = :name")
    suspend fun countByColor(name: String): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE brandId = :id")
    suspend fun countByBrandId(id: Long): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE typeId = :id")
    suspend fun countByTypeId(id: Long): Int

    @Query("SELECT COUNT(*) FROM inventory_item WHERE subtypeId = :id")
    suspend fun countBySubtypeId(id: Long): Int

    /**
     * Dictionary snapshot synchronisation (schema v15): the dictionary name was
     * updated first, now every inventory snapshot linked by primary key follows.
     * Rows with a null id (custom names / legacy fixtures) keep their text.
     */
    @Query("UPDATE inventory_item SET brandName = :newName, version = version + 1 WHERE brandId = :brandId")
    suspend fun renameBrand(brandId: Long, newName: String)

    @Query("UPDATE inventory_item SET typeName = :newName, version = version + 1 WHERE typeId = :typeId")
    suspend fun renameType(typeId: Long, newName: String)

    @Query("UPDATE inventory_item SET subtypeName = :newName, version = version + 1 WHERE subtypeId = :subtypeId")
    suspend fun renameSubtype(subtypeId: Long, newName: String)

    /**
     * Rewrites the legacy colour snapshot columns from the authoritative
     * `roll_color` rows (used by DictionaryRepository after a dictionary
     * colour rename / hex change). Never called to change colours on its own.
     */
    @Query(
        "UPDATE inventory_item SET colorName = :colorName, colorHex = :colorHex, " +
            "colorHexes = :colorHexes, version = version + 1 WHERE id = :id"
    )
    suspend fun updateColorFields(id: String, colorName: String, colorHex: String, colorHexes: String)

    // ------------------------------------------------------------------
    // v5.1 bounded read path (inventory groups / rolls / stats)
    // ------------------------------------------------------------------

    @Query("SELECT revision FROM data_revision WHERE id = 1")
    fun observeRevision(): Flow<Long>

    /**
     * Schema v16: one lightweight row per active roll for explicit stock-ledger
     * reconciliation ([com.materialmate.app.data.repository.StockEventRepository.verify]).
     * This is NOT part of any UI read model — pages keep using the bounded
     * keyset / aggregate queries above; reconciliation is an on-demand audit.
     */
    @Query("SELECT id AS itemId, remainingGrams AS remainingGrams, status AS status FROM inventory_item ORDER BY id ASC")
    suspend fun ledgerProjections(): List<StockLedgerProjection>

    /**
     * Global active-stock totals in SQL, independent of the page's search,
     * status filter or loaded pages. Mirrors InventoryViewModel's old
     * estimateValueCents per roll in 1/10000 cent units. Rows with a
     * non-positive roll weight contribute nothing to the value, but still
     * count as rolls (same as the old in-memory aggregation).
     */
    @Query(
        "SELECT " +
            "(SELECT COUNT(*) FROM inventory_item WHERE status <> 'DISCARDED') AS rollCount, " +
            "(SELECT COALESCE(SUM(remainingGrams), 0) FROM inventory_item WHERE status <> 'DISCARDED') AS remainingGrams, " +
            "(SELECT COUNT(*) FROM (SELECT 1 FROM inventory_item i WHERE i.status <> 'DISCARDED' " +
            "GROUP BY $EFFECTIVE_BRAND, $EFFECTIVE_TYPE, $EFFECTIVE_SUBTYPE, i.colorName, i.unitWeightGrams)) AS typeCount, " +
            "(SELECT COALESCE(SUM(CASE WHEN unitWeightGrams > 0 THEN " +
            "(unitPriceCents * remainingGrams * 20000 + unitWeightGrams) / (2 * unitWeightGrams) ELSE 0 END), 0) " +
            "FROM inventory_item WHERE status <> 'DISCARDED') AS scaledValueCents"
    )
    suspend fun inventoryStats(): InventoryStatsRow

    /** Total matching groups and rolls for the active predicate (light COUNT queries). */
    @Query(
        "SELECT COUNT(*) AS groupCount, COALESCE(SUM(cnt), 0) AS rollCount FROM (" +
            "SELECT COUNT(*) AS cnt FROM inventory_item i WHERE " + ROLL_MATCH_SQL +
            " GROUP BY $EFFECTIVE_BRAND, $EFFECTIVE_TYPE, $EFFECTIVE_SUBTYPE, i.colorName, i.unitWeightGrams)"
    )
    suspend fun matchTotals(statusFilter: String?, pattern: String?): InventoryMatchTotalsRow

    /**
     * Keyset page of group summaries. Group order is the unique tuple
     * (brandName, typeName, subtypeName, colorName, unitWeightGrams); the same
     * tuple is the cursor, so pages never use OFFSET and cannot skip/duplicate.
     *
     * Brand / type / subtype come from the dictionary rows referenced by
     * `brandId` / `typeId` / `subtypeId` (snapshot fallback when an id is null),
     * so a renamed dictionary yields exactly one group under its current name
     * even if a stored snapshot is stale.
     *
     * The aggregate counts only rolls matching the predicate (status + search)
     * while colour fields come from the newest roll of the whole group via
     * SQLite's single-MAX bare-column rule, matching the old buildGroups order.
     */
    @Query(
        "SELECT brandName, typeName, subtypeName, colorName, unitWeightGrams, newestCreatedAt, " +
            "colorHex, colorHexes, rollCount, remainingGrams FROM (" +
            "SELECT $EFFECTIVE_BRAND AS brandName, $EFFECTIVE_TYPE AS typeName, $EFFECTIVE_SUBTYPE AS subtypeName, " +
            "i.colorName AS colorName, i.unitWeightGrams AS unitWeightGrams, " +
            "MAX(i.createdAt) AS newestCreatedAt, i.colorHex AS colorHex, i.colorHexes AS colorHexes, " +
            "SUM(CASE WHEN " + ROLL_MATCH_SQL + " THEN 1 ELSE 0 END) AS rollCount, " +
            "SUM(CASE WHEN " + ROLL_MATCH_SQL + " THEN i.remainingGrams ELSE 0 END) AS remainingGrams " +
            "FROM inventory_item i GROUP BY $EFFECTIVE_BRAND, $EFFECTIVE_TYPE, $EFFECTIVE_SUBTYPE, i.colorName, i.unitWeightGrams" +
            ") WHERE rollCount > 0 " +
            "AND (:hasCursor = 0 OR brandName > :afterBrand " +
            "OR (brandName = :afterBrand AND (typeName > :afterType " +
            "OR (typeName = :afterType AND (subtypeName > :afterSubtype " +
            "OR (subtypeName = :afterSubtype AND (colorName > :afterColor " +
            "OR (colorName = :afterColor AND unitWeightGrams > :afterWeight)))))))) " +
            "ORDER BY brandName ASC, typeName ASC, subtypeName ASC, colorName ASC, unitWeightGrams ASC " +
            "LIMIT :limit"
    )
    suspend fun groupSummaries(
        statusFilter: String?,
        pattern: String?,
        hasCursor: Int,
        afterBrand: String,
        afterType: String,
        afterSubtype: String,
        afterColor: String,
        afterWeight: Int,
        limit: Int
    ): List<InventoryGroupSummaryRow>

    /**
     * Bounded roll page of exactly one group, with the same status/search
     * predicate as the summary. Ordered oldest first with `id` as the unique
     * tie-breaker; `(createdAt, id)` is the keyset cursor. The group key is
     * matched by dictionary id and the returned rows carry the current
     * dictionary names (ids remain populated for callers that need them).
     */
    @Query(
        "SELECT $EFFECTIVE_ITEM_COLUMNS FROM inventory_item i " +
            "WHERE $EFFECTIVE_BRAND = :brandName AND $EFFECTIVE_TYPE = :typeName AND $EFFECTIVE_SUBTYPE = :subtypeName " +
            "AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams " +
            "AND " + ROLL_MATCH_SQL + " " +
            "AND (:hasCursor = 0 OR i.createdAt > :afterCreatedAt " +
            "OR (i.createdAt = :afterCreatedAt AND i.id > :afterId)) " +
            "ORDER BY i.createdAt ASC, i.id ASC LIMIT :limit"
    )
    suspend fun groupRolls(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int,
        statusFilter: String?,
        pattern: String?,
        hasCursor: Int,
        afterCreatedAt: Long,
        afterId: String,
        limit: Int
    ): List<InventoryItemEntity>

    /** Full spool records (with type + material summary) for the given bound rolls. */
    @Query(
        SPOOL_RECORD_SELECT + " WHERE s.itemId IN (:itemIds)"
    )
    suspend fun spoolsForItems(itemIds: List<String>): List<SpoolRecord>

    @Query(
        "SELECT COUNT(*) FROM inventory_item i WHERE $EFFECTIVE_BRAND = :brandName AND $EFFECTIVE_TYPE = :typeName " +
            "AND $EFFECTIVE_SUBTYPE = :subtypeName AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams"
    )
    suspend fun groupRollCount(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): Int

    @Query(
        "SELECT COUNT(*) FROM inventory_item i WHERE $EFFECTIVE_BRAND = :brandName AND $EFFECTIVE_TYPE = :typeName " +
            "AND $EFFECTIVE_SUBTYPE = :subtypeName AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams " +
            "AND " + ROLL_MATCH_SQL
    )
    suspend fun groupRollCountMatching(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int,
        statusFilter: String?,
        pattern: String?
    ): Int

    /** Every spool bound to any roll of the group, independent of the page filter. */
    @Query(
        "SELECT s.id FROM spool s INNER JOIN inventory_item i ON i.id = s.itemId " +
            "WHERE $EFFECTIVE_BRAND = :brandName AND $EFFECTIVE_TYPE = :typeName AND $EFFECTIVE_SUBTYPE = :subtypeName " +
            "AND i.colorName = :colorName AND i.unitWeightGrams = :unitWeightGrams ORDER BY s.id ASC"
    )
    suspend fun boundSpoolIdsForGroup(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): List<Long>

    // ------------------------------------------------------------------
    // v5.1 bounded read path (spool tab / available-spool picker)
    // ------------------------------------------------------------------

    @Query(
        "SELECT " +
            "COALESCE(SUM(CASE WHEN s.itemId IS NULL AND s.exhausted = 0 THEN 1 ELSE 0 END), 0) AS available, " +
            "COALESCE(SUM(CASE WHEN s.itemId IS NOT NULL AND s.exhausted = 0 THEN 1 ELSE 0 END), 0) AS bound, " +
            "COALESCE(SUM(CASE WHEN s.exhausted = 1 THEN 1 ELSE 0 END), 0) AS exhausted FROM spool s"
    )
    suspend fun spoolTotals(): SpoolTotalsRow

    @Query(
        SPOOL_RECORD_SELECT + " WHERE " + SPOOL_FILTER_SQL +
            " AND (:hasCursor = 0 OR s.id < :afterId) ORDER BY s.id DESC LIMIT :limit"
    )
    suspend fun spoolPage(
        spoolStatus: String?,
        typeName: String?,
        pattern: String?,
        hasCursor: Int,
        afterId: Long,
        limit: Int
    ): List<SpoolRecord>

    @Query(
        "SELECT COUNT(*) FROM spool s JOIN spool_type t ON t.id = s.typeId " +
            "LEFT JOIN inventory_item i ON i.id = s.itemId WHERE " + SPOOL_FILTER_SQL
    )
    suspend fun spoolMatchCount(spoolStatus: String?, typeName: String?, pattern: String?): Int

    /** Distinct type names that currently have at least one spool row. */
    @Query(
        "SELECT DISTINCT t.name FROM spool s JOIN spool_type t ON t.id = s.typeId ORDER BY t.name ASC"
    )
    suspend fun spoolTypeNames(): List<String>

    @Query(SPOOL_RECORD_SELECT + " WHERE s.id = :spoolId")
    suspend fun findSpoolRecord(spoolId: Long): SpoolRecord?

    @Query(
        SPOOL_RECORD_SELECT + " WHERE s.itemId IS NULL AND s.exhausted = 0 " +
            "AND (:pattern IS NULL OR (s.number || ' · ' || t.name) LIKE :pattern ESCAPE '!' " +
            "OR t.code LIKE :pattern ESCAPE '!') " +
            "AND (:hasCursor = 0 OR s.id < :afterId) ORDER BY s.id DESC LIMIT :limit"
    )
    suspend fun availableSpools(
        pattern: String?,
        hasCursor: Int,
        afterId: Long,
        limit: Int
    ): List<SpoolRecord>

    @Query(
        "SELECT COUNT(*) FROM spool s JOIN spool_type t ON t.id = s.typeId " +
            "WHERE s.itemId IS NULL AND s.exhausted = 0 " +
            "AND (:pattern IS NULL OR (s.number || ' · ' || t.name) LIKE :pattern ESCAPE '!' " +
            "OR t.code LIKE :pattern ESCAPE '!')"
    )
    suspend fun availableSpoolCount(pattern: String?): Int

    /**
     * Bounded list of unbound rolls that can legally be attached to an idle spool:
     * remaining > 0, status UNOPENED or IN_USE, and not currently linked by any spool.
     */
    @Query(
        "SELECT i.* FROM inventory_item i " +
            "LEFT JOIN spool s ON s.itemId = i.id " +
            "WHERE s.id IS NULL AND i.remainingGrams > 0 " +
            "AND i.status IN ('UNOPENED', 'IN_USE') " +
            "AND (:pattern IS NULL OR i.ticketNo LIKE :pattern ESCAPE '!' " +
            "OR i.brandName LIKE :pattern ESCAPE '!' " +
            "OR i.typeName LIKE :pattern ESCAPE '!' " +
            "OR i.colorName LIKE :pattern ESCAPE '!') " +
            "ORDER BY CASE i.status WHEN 'IN_USE' THEN 0 ELSE 1 END, i.createdAt DESC " +
            "LIMIT :limit"
    )
    suspend fun bindableUnboundItems(pattern: String?, limit: Int): List<InventoryItemEntity>
}
