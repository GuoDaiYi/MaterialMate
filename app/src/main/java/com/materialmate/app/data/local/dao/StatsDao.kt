package com.materialmate.app.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.PurchaseRecordEntity
import kotlinx.coroutines.flow.Flow

/** One SQL-aggregated local day. Never materialises individual log rows. */
data class DailyUsageRow(
    val businessDate: String,
    val grams: Long,
    val costCents: Long
)

/**
 * Grouped active stock derived from `roll_color` + `inventory_item`.
 *
 * [componentCount] is the number of `roll_color` rows of the roll this group
 * row came from; the query only returns rolls with exactly one component, so
 * multi-colour rolls never enter colour stock. [colorName] and [colorHex] are
 * read from `roll_color`, never parsed from the legacy snapshot columns.
 */
data class ColorAggregateRow(
    val colorName: String,
    val colorHex: String,
    val componentCount: Int,
    val rolls: Int,
    val grams: Long
)

/**
 * 当前窗口内按消耗流水的 `colorName` 快照聚合的用量（v5.2 方案 B「用在哪」）。
 * 过滤条件与 `usage_daily` 完全一致：`CONSUME` / 调低的 `ADJUST`、`gramsDelta < 0`，
 * 并按业务日期范围选取。结果是有界的颜色分组行，不携带逐笔流水。
 */
data class ColorUsageRow(
    val colorName: String,
    val grams: Long
)

/** 颜色字典的窄投影，用于把历史流水里的颜色名解析成真实线材色 HEX。 */
data class ColorLabelHexRow(
    val name: String,
    val hex: String
)

/** Narrow projection for an on-demand bucket detail; no purchase/detail blobs loaded. */
data class BucketUsageRow(
    val id: Long,
    val itemId: String,
    val occurredAt: Long,
    val kind: String,
    val gramsDelta: Int,
    val unitWeightGrams: Int,
    val unitPriceCents: Int,
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val detail: String,
    val itemColorName: String?,
    val itemColorHex: String?,
    val itemColorHexes: String?
)

/**
 * Read-only, aggregate-first queries for the data page. These queries are the
 * boundary between SQLite and UI: stats code only ever sees day summaries or
 * rows belonging to one explicitly opened bucket.
 */
@Dao
interface StatsDao {
    @Query("SELECT revision FROM data_revision WHERE id = 1")
    fun observeRevision(): Flow<Long>

    @Query("SELECT revision FROM data_revision WHERE id = 1")
    suspend fun currentRevision(): Long?

    @Query(
        "SELECT businessDate, grams, costCents FROM usage_daily " +
            "WHERE businessDate BETWEEN :startDate AND :endDate ORDER BY businessDate ASC"
    )
    suspend fun dailyUsage(startDate: String, endDate: String): List<DailyUsageRow>

    /**
     * 窗口内按颜色快照聚合的用量，用量降序 → 名称升序。
     * 与 [dailyUsage] 同口径（`CONSUME` 与调低的 `ADJUST`），因此各组之和等于窗口总用量。
     */
    @Query(
        """
        SELECT l.colorName AS colorName, SUM(-l.gramsDelta) AS grams
        FROM consumption_log l
        WHERE l.businessDate BETWEEN :startDate AND :endDate
          AND l.kind IN ('CONSUME', 'ADJUST') AND l.gramsDelta < 0
        GROUP BY l.colorName
        ORDER BY grams DESC, l.colorName ASC
        """
    )
    suspend fun colorUsageRows(startDate: String, endDate: String): List<ColorUsageRow>

    /** 颜色字典的名称 → HEX 窄投影（只有十几行，用于颜色用量图例的真实线材色）。 */
    @Query("SELECT name, hex FROM color_label")
    suspend fun colorLabelHexes(): List<ColorLabelHexRow>

    /**
     * All purchases with brand / type / subtype names resolved through the
     * stable dictionary ids (schema v15); the snapshot name is only a fallback
     * for null ids (custom names or a deleted dictionary row). Price specs and
     * purchase history therefore always show the current dictionary names.
     */
    @Query(
        """
        SELECT p.id AS id, p.inboundDate AS inboundDate, p.recordedAt AS recordedAt,
               COALESCE(b.name, p.brandName) AS brandName,
               COALESCE(t.name, p.typeName) AS typeName,
               COALESCE(s.name, p.subtypeName) AS subtypeName,
               p.colorName AS colorName, p.unitWeightGrams AS unitWeightGrams, p.rolls AS rolls,
               p.amountCents AS amountCents, p.imported AS imported,
               p.brandId AS brandId, p.typeId AS typeId, p.subtypeId AS subtypeId
        FROM purchase_record p
        LEFT JOIN brand b ON b.id = p.brandId
        LEFT JOIN material_type t ON t.id = p.typeId
        LEFT JOIN material_subtype s ON s.id = p.subtypeId
        ORDER BY p.inboundDate ASC, p.recordedAt ASC, p.id ASC
        """
    )
    suspend fun allPurchases(): List<PurchaseRecordEntity>

    @Query(
        """
        SELECT rc.name AS colorName, rc.hex AS colorHex,
               (SELECT COUNT(*) FROM roll_color rc2 WHERE rc2.itemId = i.id) AS componentCount,
               COUNT(*) AS rolls, SUM(i.remainingGrams) AS grams
        FROM inventory_item i
        JOIN roll_color rc ON rc.itemId = i.id
        WHERE i.status != 'DISCARDED' AND i.remainingGrams > 0
          AND (SELECT COUNT(*) FROM roll_color rc2 WHERE rc2.itemId = i.id) = 1
        GROUP BY rc.name, rc.hex, componentCount
        ORDER BY rc.name ASC, rc.hex ASC
        """
    )
    suspend fun colorAggregates(): List<ColorAggregateRow>

    /**
     * In-stock rolls for one single colour: the roll must have exactly one
     * `roll_color` row and that row's normalised name must equal [name].
     * Multi-colour rolls are excluded by the component-count predicate.
     */
    @Query(
        """
        SELECT i.id AS id, i.ticketNo AS ticketNo,
               COALESCE(b.name, i.brandName) AS brandName,
               COALESCE(t.name, i.typeName) AS typeName,
               COALESCE(s.name, i.subtypeName) AS subtypeName,
               i.colorName AS colorName, i.colorHex AS colorHex, i.colorHexes AS colorHexes,
               i.unitWeightGrams AS unitWeightGrams, i.remainingGrams AS remainingGrams,
               i.unitPriceCents AS unitPriceCents, i.inboundDate AS inboundDate, i.note AS note,
               i.status AS status, i.discardReason AS discardReason, i.createdAt AS createdAt,
               i.spoolRegistered AS spoolRegistered, i.version AS version,
               i.brandId AS brandId, i.typeId AS typeId, i.subtypeId AS subtypeId
        FROM inventory_item i
        LEFT JOIN brand b ON b.id = i.brandId
        LEFT JOIN material_type t ON t.id = i.typeId
        LEFT JOIN material_subtype s ON s.id = i.subtypeId
        JOIN roll_color rc ON rc.itemId = i.id
        WHERE i.status != 'DISCARDED' AND i.remainingGrams > 0
          AND rc.name = :name
          AND (SELECT COUNT(*) FROM roll_color rc2 WHERE rc2.itemId = i.id) = 1
        ORDER BY i.remainingGrams DESC, i.inboundDate ASC, i.ticketNo ASC
        """
    )
    suspend fun inStockByColor(name: String): List<InventoryItemEntity>

    @Query(
        """
        SELECT l.id AS id, l.itemId AS itemId, l.occurredAt AS occurredAt, l.kind AS kind,
               l.gramsDelta AS gramsDelta, l.unitWeightGrams AS unitWeightGrams,
               l.unitPriceCents AS unitPriceCents,
               COALESCE(b.name, l.brandName) AS brandName,
               COALESCE(t.name, l.typeName) AS typeName,
               COALESCE(s.name, l.subtypeName) AS subtypeName,
               l.colorName AS colorName,
               l.detail AS detail,
               i.colorName AS itemColorName, i.colorHex AS itemColorHex, i.colorHexes AS itemColorHexes
        FROM consumption_log l
        LEFT JOIN brand b ON b.id = l.brandId
        LEFT JOIN material_type t ON t.id = l.typeId
        LEFT JOIN material_subtype s ON s.id = l.subtypeId
        LEFT JOIN inventory_item i ON i.id = l.itemId
        WHERE l.businessDate BETWEEN :startDate AND :endDate
          AND l.kind IN ('CONSUME', 'ADJUST') AND l.gramsDelta < 0
        ORDER BY l.occurredAt DESC, l.id DESC
        """
    )
    suspend fun bucketUsageRows(startDate: String, endDate: String): List<BucketUsageRow>

    @Query(
        """
        SELECT MIN(day) AS earliest FROM (
            SELECT MIN(businessDate) AS day FROM consumption_log WHERE businessDate <> ''
            UNION ALL
            SELECT MIN(inboundDate) AS day FROM purchase_record
            UNION ALL
            SELECT MIN(inboundDate) AS day FROM inventory_item
        )
        """
    )
    suspend fun earliestActivityDate(): String?
}
