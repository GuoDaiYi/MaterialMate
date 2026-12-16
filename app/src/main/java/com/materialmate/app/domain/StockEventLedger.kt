package com.materialmate.app.domain

/**
 * Pure reconciliation rules for the v16 append-only stock ledger.
 *
 * Invariant (per roll `itemId`, summing every event ever written for it,
 * including the terminal DELETE):
 *
 *     active roll   (row still in inventory_item): SUM(deltaGrams) == remainingGrams
 *     deleted roll  (row gone from inventory_item): SUM(deltaGrams) == 0
 *                   and the latest event is a DELETE with remainingAfter == 0
 *
 * Rationale: a roll is born with `INBOUND +unitWeightGrams` and every later
 * event records the signed change of its remaining grams, `after - before`, so
 * telescoping gives the invariant. Zero-delta audit events (NOTE / SPOOL_BIND /
 * DISCARD-without-gram-change / EDIT_SPEC that changes no grams ...) do not
 * alter the sum. Deleting a roll records `DELETE -remainingBefore`, so even a
 * previously discarded or already empty roll closes at exactly zero. A
 * discarded roll that still exists keeps its grams in the projection and is
 * therefore reconciled as an active roll (`SUM == remainingGrams`).
 *
 * Rolls inserted by raw SQL / test fixtures without the repository's INBOUND
 * event have no opening balance: they show up as a SUM_MISMATCH with
 * `actual = 0` unless their remaining is also zero. Production only creates
 * rolls through [com.materialmate.app.data.repository.InventoryRepository.addBatch].
 *
 * In addition to the quantity invariant the latest event must agree with the
 * live projection (`remainingAfter`, `statusAfter`), so a silent direct-SQL
 * update of `inventory_item` without its ledger row is reported too.
 */
data class StockLedgerProjection(
    val itemId: String,
    val remainingGrams: Int,
    val status: String
)

/** Minimal ledger row used for reconciliation; [id] is the insertion order. */
data class StockLedgerEntry(
    val id: Long,
    val itemId: String,
    val eventType: String,
    val deltaGrams: Int,
    val remainingAfter: Int,
    val statusAfter: String
)

enum class StockLedgerIssue {
    /** SUM(deltaGrams) differs from the expected closing balance (remaining for active, 0 for deleted). */
    SUM_MISMATCH,
    /** Latest event's remainingAfter no longer matches the live projection. */
    LATEST_REMAINING_MISMATCH,
    /** Latest event's statusAfter no longer matches the live projection. */
    LATEST_STATUS_MISMATCH,
    /** The roll is gone from inventory_item but the ledger does not end in DELETE -> 0. */
    MISSING_TERMINAL_DELETE
}

data class StockLedgerMismatch(
    val itemId: String,
    val issue: StockLedgerIssue,
    val expected: Long,
    val actual: Long,
    val detail: String = ""
)

data class StockLedgerVerification(
    val activeItems: Int,
    val deletedItems: Int,
    val eventCount: Int,
    val mismatches: List<StockLedgerMismatch>
) {
    val ok: Boolean get() = mismatches.isEmpty()
}

object StockEventLedger {

    /**
     * Reconciles [projections] (every row currently in `inventory_item`) with
     * every event in [entries] (`stock_event`, any order; grouped by itemId and
     * ordered by id internally). Pure and deterministic.
     */
    fun verify(
        projections: List<StockLedgerProjection>,
        entries: List<StockLedgerEntry>
    ): StockLedgerVerification {
        val active = projections.associateBy { it.itemId }
        val byItem = entries.groupBy { it.itemId }
        val mismatches = ArrayList<StockLedgerMismatch>()

        for (projection in projections) {
            val events = byItem[projection.itemId].orEmpty().sortedBy { it.id }
            val sum = events.sumOf { it.deltaGrams.toLong() }
            val expected = projection.remainingGrams.toLong()
            if (sum != expected) {
                mismatches += StockLedgerMismatch(
                    itemId = projection.itemId,
                    issue = StockLedgerIssue.SUM_MISMATCH,
                    expected = expected,
                    actual = sum,
                    detail = if (events.isEmpty()) "active roll has no ledger events (missing opening INBOUND)" else "SUM(deltaGrams) != remainingGrams"
                )
            }
            val latest = events.lastOrNull() ?: continue
            if (latest.remainingAfter != projection.remainingGrams) {
                mismatches += StockLedgerMismatch(
                    itemId = projection.itemId,
                    issue = StockLedgerIssue.LATEST_REMAINING_MISMATCH,
                    expected = expected,
                    actual = latest.remainingAfter.toLong(),
                    detail = "latest event #${latest.id} (${latest.eventType}) remainingAfter != remainingGrams"
                )
            }
            if (latest.statusAfter != projection.status) {
                mismatches += StockLedgerMismatch(
                    itemId = projection.itemId,
                    issue = StockLedgerIssue.LATEST_STATUS_MISMATCH,
                    expected = 0,
                    actual = 0,
                    detail = "latest event #${latest.id} (${latest.eventType}) statusAfter=${latest.statusAfter} != status=${projection.status}"
                )
            }
        }

        var deleted = 0
        for ((itemId, rawEvents) in byItem) {
            if (itemId in active) continue
            deleted++
            val events = rawEvents.sortedBy { it.id }
            val sum = events.sumOf { it.deltaGrams.toLong() }
            if (sum != 0L) {
                mismatches += StockLedgerMismatch(
                    itemId = itemId,
                    issue = StockLedgerIssue.SUM_MISMATCH,
                    expected = 0L,
                    actual = sum,
                    detail = "deleted roll must close at SUM(deltaGrams) == 0"
                )
            }
            val latest = events.last()
            if (latest.eventType != StockEventType.DELETE.storageValue || latest.remainingAfter != 0) {
                mismatches += StockLedgerMismatch(
                    itemId = itemId,
                    issue = StockLedgerIssue.MISSING_TERMINAL_DELETE,
                    expected = 0L,
                    actual = latest.remainingAfter.toLong(),
                    detail = "deleted roll must end with DELETE at remainingAfter=0, latest is #${latest.id} (${latest.eventType}) at ${latest.remainingAfter}"
                )
            }
        }

        return StockLedgerVerification(
            activeItems = projections.size,
            deletedItems = deleted,
            eventCount = entries.size,
            mismatches = mismatches
        )
    }
}
