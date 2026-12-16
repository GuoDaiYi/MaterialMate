package com.materialmate.app.data.repository

import androidx.room.withTransaction
import com.materialmate.app.data.local.AppDatabase
import com.materialmate.app.data.local.entity.StockEventEntity
import com.materialmate.app.domain.StockEventLedger
import com.materialmate.app.domain.StockLedgerEntry
import com.materialmate.app.domain.StockLedgerProjection
import com.materialmate.app.domain.StockLedgerVerification
import kotlinx.coroutines.flow.Flow

/**
 * Read / reconciliation API for the schema v16 append-only stock ledger.
 *
 * The ledger is the authoritative audit and quantity source; the
 * `inventory_item.remainingGrams` column is its synchronous projection written
 * in the same transaction. This repository never writes: events are appended
 * only by the stock writers ([InventoryRepository], [SpoolRepository]) through
 * [StockEventRecorder], and the DAO is INSERT/query only. SQLite's
 * `trg_stock_event_no_update` / `trg_stock_event_no_delete` triggers enforce
 * that no row can ever be changed or removed afterwards.
 *
 * Wiring note: `AppContainer` is intentionally untouched by the v16 ledger
 * change, so this repository can be constructed on demand as
 * `StockEventRepository(database)`; it takes no ownership of the database.
 */
class StockEventRepository(database: AppDatabase) {

    private val database: AppDatabase = database
    private val eventDao = database.stockEventDao()
    private val inventoryDao = database.inventoryDao()

    /** Live per-roll ledger, oldest first. Re-emits after every appended event (data_revision triggers). */
    fun observeEvents(itemId: String): Flow<List<StockEventEntity>> = eventDao.observeForItem(itemId)

    /** One-shot per-roll history, oldest first. */
    suspend fun eventsForItem(itemId: String): List<StockEventEntity> = eventDao.forItem(itemId)

    /** Signed sum of every delta for the roll: == remainingGrams while active, == 0 once deleted. */
    suspend fun sumDelta(itemId: String): Long = eventDao.sumDelta(itemId)

    /** Most recent event of the roll, or null when it has no history yet. */
    suspend fun latestEvent(itemId: String): StockEventEntity? = eventDao.latestForItem(itemId)

    /** Every ledger row in insertion order (explicit reconciliation / audit export only). */
    suspend fun allEvents(): List<StockEventEntity> = eventDao.all()

    suspend fun count(): Int = eventDao.count()

    /**
     * Reconciles the live `inventory_item` projection with the complete event
     * ledger inside one consistent read transaction and applies the pure
     * [StockEventLedger.verify] rules:
     *
     * - active roll (row exists): `SUM(deltaGrams) == remainingGrams`, and the
     *   latest event's `remainingAfter` / `statusAfter` equal the projection;
     * - deleted roll (events exist, row gone): `SUM(deltaGrams) == 0` and the
     *   latest event is `DELETE` with `remainingAfter == 0`;
     * - active roll with a non-zero remaining but no events at all (raw-SQL
     *   fixture / legacy opening without INBOUND) is reported as SUM_MISMATCH.
     *
     * [StockLedgerVerification.ok] is true only when there are no mismatches;
     * [StockLedgerVerification.mismatches] pinpoints every offending itemId.
     */
    suspend fun verify(): StockLedgerVerification = database.withTransaction {
        val projections: List<StockLedgerProjection> = inventoryDao.ledgerProjections()
        val entries: List<StockLedgerEntry> = eventDao.all().map { event ->
            StockLedgerEntry(
                id = event.id,
                itemId = event.itemId,
                eventType = event.eventType,
                deltaGrams = event.deltaGrams,
                remainingAfter = event.remainingAfter,
                statusAfter = event.statusAfter
            )
        }
        StockEventLedger.verify(projections, entries)
    }
}
