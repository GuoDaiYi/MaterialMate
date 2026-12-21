package com.materialmate.app.data.repository

import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.local.entity.StockEventEntity
import com.materialmate.app.domain.BusinessDates
import com.materialmate.app.domain.StockEventType

/**
 * The single low-level writer for schema v16's append-only stock ledger.
 *
 * Both [InventoryRepository] (through its private `appendEvent` funnel) and
 * [SpoolRepository] (for user-initiated spool operations that touch the
 * inventory row: bind / release / reactivate / spool deletion) use this one
 * class, so the snapshot columns, business-date freezing and INSERT rules can
 * never diverge between paths.
 *
 * Contract for callers:
 * - MUST be called inside the SAME Room `withTransaction` that performed the
 *   projection write. This class never opens its own transaction; a suspend
 *   DAO insert inside an existing transaction simply joins it, and any failure
 *   (including the insert itself) rolls the projection back with it.
 * - [item] MUST be the FINAL projection snapshot after all updates of that
 *   transaction (re-read the row), so `remainingAfter` / `statusAfter` and the
 *   spec / price / note snapshots describe the committed state.
 * - `deltaGrams` MUST be the real signed change of the projection
 *   (`finalRemaining - previousRemaining`); zero for audit-only events.
 * - For a deleted roll pass a final snapshot with `remainingGrams = 0`,
 *   `status = STOCK_EVENT_STATUS_DELETED` and `deltaGrams = -remainingBefore`.
 *   The terminal DELETE event is always the last event of that itemId.
 *
 * The recorder intentionally does not re-derive or "fix" delta against the
 * ledger sum: rolls inserted by raw SQL / legacy fixtures have no opening
 * INBOUND row, and the authoritative reconciliation is
 * [StockEventRepository.verify] (pure rules in
 * [com.materialmate.app.domain.StockEventLedger]).
 */
internal class StockEventRecorder(database: AppDatabase) {

    private val dao = database.stockEventDao()

    suspend fun appendEvent(
        item: InventoryItemEntity,
        eventType: StockEventType,
        deltaGrams: Int,
        remainingAfter: Int = item.remainingGrams,
        statusAfter: String = item.status,
        referenceLogId: Long? = null,
        detail: String = "",
        occurredAt: Long = System.currentTimeMillis()
    ): Long = dao.insert(
        event(
            item = item,
            eventType = eventType,
            deltaGrams = deltaGrams,
            remainingAfter = remainingAfter,
            statusAfter = statusAfter,
            referenceLogId = referenceLogId,
            detail = detail,
            occurredAt = occurredAt
        )
    )

    /** Builds one event row; callers batching many rows share one timestamp / business day. */
    internal fun event(
        item: InventoryItemEntity,
        eventType: StockEventType,
        deltaGrams: Int,
        remainingAfter: Int = item.remainingGrams,
        statusAfter: String = item.status,
        referenceLogId: Long? = null,
        detail: String = "",
        occurredAt: Long = System.currentTimeMillis(),
        businessDate: String = BusinessDates.dayStringOf(occurredAt)
    ): StockEventEntity = StockEventEntity(
        itemId = item.id,
        ticketNo = item.ticketNo,
        eventType = eventType.storageValue,
        occurredAt = occurredAt,
        businessDate = businessDate,
        deltaGrams = deltaGrams,
        remainingAfter = remainingAfter,
        statusAfter = statusAfter,
        unitWeightGrams = item.unitWeightGrams,
        unitPriceCents = item.unitPriceCents,
        brandName = item.brandName,
        typeName = item.typeName,
        subtypeName = item.subtypeName,
        brandId = item.brandId,
        typeId = item.typeId,
        subtypeId = item.subtypeId,
        colorName = item.colorName,
        colorHex = item.colorHex,
        colorHexes = item.colorHexes,
        note = item.note,
        detail = detail,
        referenceLogId = referenceLogId
    )

    /** Appends a batch of already built event rows in insertion order. */
    suspend fun appendEvents(events: List<StockEventEntity>): List<Long> =
        if (events.isEmpty()) emptyList() else dao.insertAll(events)
}
