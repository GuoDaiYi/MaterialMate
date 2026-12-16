package com.materialmate.app.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Append-only stock ledger row (schema v16, table `stock_event`).
 *
 * Every write that changes a roll's quantity, status or spec appends one row in
 * the same transaction that updates `inventory_item` (see
 * `InventoryRepository.appendEvent` / `StockEventRecorder`). The table is the
 * authoritative audit trail; `inventory_item.remainingGrams` is its synchronous
 * projection. Immutability is enforced by SQLite itself:
 * `trg_stock_event_no_update` / `trg_stock_event_no_delete` (installed by
 * `StockEventSchema.ensure`) abort every UPDATE and DELETE with
 * `RAISE(ABORT, ...)`. The DAO exposes INSERT/query only.
 *
 * Deliberate schema choices:
 * - `itemId` has NO foreign key: it is a frozen history key, not a live
 *   reference. Rows survive deletion of their inventory roll and dictionary
 *   renames/deletions (dictionary ids below are audit snapshots, not FKs).
 * - The snapshot columns (ticket / spec / price / names / colours / note) make
 *   every event independently auditable even after the roll is edited/deleted.
 * - `referenceLogId` is an optional, unenforced pointer to the related
 *   `consumption_log.id`: the log created by the same write (consume, discard,
 *   restore, remove ...), the corrected log for `adjustConsume`, or the deleted
 *   log id for `undoConsume`.
 * - `deltaGrams` is signed and always the real projection change
 *   (`after - before`); zero-delta audit events never pretend grams moved.
 *   `remainingAfter` / `statusAfter` are the final projection values of the
 *   transaction that wrote the event (`statusAfter` is `DELETED` for DELETE).
 * - Indexes: `(itemId, id)` for per-roll replay/SUM, `occurredAt` for time
 *   queries, `eventType` for type filters, `referenceLogId` for log joins.
 * - `occurredAt` / `businessDate` are frozen at write time in local time
 *   (`yyyy-MM-dd`), matching the rest of the ledger.
 *
 * All snapshot/default fields have Kotlin defaults so tests and tools can
 * construct a minimal audit row directly: e.g.
 * `StockEventEntity(itemId = "roll", eventType = "NOTE")`.
 */
@Entity(
    tableName = "stock_event",
    indices = [
        Index(value = ["itemId", "id"], name = "index_stock_event_item_id"),
        Index(value = ["occurredAt"], name = "index_stock_event_occurredAt"),
        Index(value = ["eventType"], name = "index_stock_event_eventType"),
        Index(value = ["referenceLogId"], name = "index_stock_event_referenceLogId")
    ]
)
data class StockEventEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** Frozen roll id; intentionally not a foreign key so history survives deletion. */
    val itemId: String,
    @ColumnInfo(defaultValue = "''") val ticketNo: String = "",
    /** See `StockEventType.storageValue` (INBOUND / CONSUME / ADJUST / ... / DELETE). */
    val eventType: String,
    @ColumnInfo(defaultValue = "0") val occurredAt: Long = 0,
    @ColumnInfo(defaultValue = "''") val businessDate: String = "",
    @ColumnInfo(defaultValue = "0") val deltaGrams: Int = 0,
    @ColumnInfo(defaultValue = "0") val remainingAfter: Int = 0,
    @ColumnInfo(defaultValue = "''") val statusAfter: String = "",
    @ColumnInfo(defaultValue = "0") val unitWeightGrams: Int = 0,
    @ColumnInfo(defaultValue = "0") val unitPriceCents: Int = 0,
    @ColumnInfo(defaultValue = "''") val brandName: String = "",
    @ColumnInfo(defaultValue = "''") val typeName: String = "",
    @ColumnInfo(defaultValue = "''") val subtypeName: String = "",
    @ColumnInfo(defaultValue = "NULL") val brandId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val typeId: Long? = null,
    @ColumnInfo(defaultValue = "NULL") val subtypeId: Long? = null,
    @ColumnInfo(defaultValue = "''") val colorName: String = "",
    @ColumnInfo(defaultValue = "''") val colorHex: String = "",
    @ColumnInfo(defaultValue = "''") val colorHexes: String = "",
    /** Snapshot of the roll note after the event. */
    @ColumnInfo(defaultValue = "''") val note: String = "",
    /** Human-readable audit detail (reason, old→new, spool number ...). */
    @ColumnInfo(defaultValue = "''") val detail: String = "",
    @ColumnInfo(defaultValue = "NULL") val referenceLogId: Long? = null
)
