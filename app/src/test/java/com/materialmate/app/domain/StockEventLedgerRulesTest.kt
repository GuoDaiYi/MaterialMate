package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM checks for the v16 stock ledger reconciliation rules. Device tests
 * (`StockEventLedgerTest`) exercise the same rules against real Room/SQLite
 * writes; these fast checks pin the invariant definition itself.
 *
 * Invariant: for every roll, SUM(deltaGrams) over its whole history equals
 * remainingGrams while the roll is still active, and equals 0 once it has been
 * deleted (the latest event must then be DELETE with remainingAfter == 0).
 */
class StockEventLedgerRulesTest {

    private var nextId = 0L

    private fun event(
        itemId: String,
        type: StockEventType,
        delta: Int,
        remainingAfter: Int,
        statusAfter: String
    ) = StockLedgerEntry(++nextId, itemId, type.storageValue, delta, remainingAfter, statusAfter)

    private fun projection(itemId: String, remaining: Int, status: String = MaterialStatus.IN_USE.storageValue) =
        StockLedgerProjection(itemId, remaining, status)

    @Test
    fun activeRollSumsToRemainingAndZeroDeltaAuditEventsDoNotMoveIt() {
        val events = listOf(
            event("a", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("a", StockEventType.CONSUME, -200, 800, "IN_USE"),
            event("a", StockEventType.NOTE, 0, 800, "IN_USE"),
            event("a", StockEventType.SPOOL_BIND, 0, 800, "IN_USE"),
            event("a", StockEventType.ADJUST, 50, 850, "IN_USE"),
            event("a", StockEventType.UNDO_CONSUME, 100, 950, "IN_USE")
        )
        val result = StockEventLedger.verify(listOf(projection("a", 950)), events)
        assertTrue(result.mismatches.toString(), result.ok)
        assertEquals(1, result.activeItems)
        assertEquals(0, result.deletedItems)
        assertEquals(6, result.eventCount)
        assertEquals(950L, events.sumOf { it.deltaGrams.toLong() })
    }

    @Test
    fun discardedRollStillActiveKeepsRemainingAndDeletingItClosesAtZero() {
        val beforeDelete = listOf(
            event("d", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("d", StockEventType.CONSUME, -400, 600, "IN_USE"),
            event("d", StockEventType.DISCARD, 0, 600, "DISCARDED"),
            event("d", StockEventType.RESTORE, 400, 1000, "UNOPENED"),
            event("d", StockEventType.DISCARD, 0, 1000, "DISCARDED")
        )
        // Still in inventory_item: DISCARD keeps the projection grams, so the
        // active rule SUM == remainingGrams applies.
        assertTrue(StockEventLedger.verify(listOf(projection("d", 1000, "DISCARDED")), beforeDelete).ok)

        // Terminal DELETE: -remainingBefore, closing the sum at exactly 0.
        val afterDelete = beforeDelete + event("d", StockEventType.DELETE, -1000, 0, "DELETED")
        val deletedResult = StockEventLedger.verify(emptyList(), afterDelete)
        assertTrue(deletedResult.mismatches.toString(), deletedResult.ok)
        assertEquals(1, deletedResult.deletedItems)
        assertEquals(0, deletedResult.activeItems)
        assertEquals(0L, afterDelete.sumOf { it.deltaGrams.toLong() })
    }

    @Test
    fun deletedRollsIncludeEmptyAndDiscardedOnesEachEndingInDelete() {
        val events = listOf(
            // consumed to exactly 0, then deleted -> DELETE delta 0 still required
            event("empty", StockEventType.INBOUND, 500, 500, "UNOPENED"),
            event("empty", StockEventType.CONSUME, -500, 0, "USED_UP"),
            event("empty", StockEventType.DELETE, 0, 0, "DELETED"),
            // discarded with grams still on the projection, then deleted
            event("discarded", StockEventType.INBOUND, 300, 300, "UNOPENED"),
            event("discarded", StockEventType.DISCARD, 0, 300, "DISCARDED"),
            event("discarded", StockEventType.DELETE, -300, 0, "DELETED")
        )
        val result = StockEventLedger.verify(emptyList(), events)
        assertTrue(result.mismatches.toString(), result.ok)
        assertEquals(2, result.deletedItems)
    }

    @Test
    fun activeSumMismatchIsReportedWithItemIdAndAmounts() {
        val events = listOf(
            event("a", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("a", StockEventType.CONSUME, -200, 800, "IN_USE")
        )
        // Projection changed without its ledger row (e.g. raw SQL update).
        val result = StockEventLedger.verify(listOf(projection("a", 750)), events)
        assertFalse(result.ok)
        val mismatch = result.mismatches.single { it.issue == StockLedgerIssue.SUM_MISMATCH }
        assertEquals("a", mismatch.itemId)
        assertEquals(750L, mismatch.expected)
        assertEquals(800L, mismatch.actual)
        // The latest event also still claims 800 g.
        assertTrue(result.mismatches.any { it.issue == StockLedgerIssue.LATEST_REMAINING_MISMATCH && it.itemId == "a" })
    }

    @Test
    fun latestStatusMismatchIsReported() {
        val events = listOf(
            event("a", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("a", StockEventType.STATUS_CHANGE, 0, 1000, "DISCARDED")
        )
        val result = StockEventLedger.verify(listOf(projection("a", 1000, "UNOPENED")), events)
        assertFalse(result.ok)
        val mismatch = result.mismatches.single()
        assertEquals(StockLedgerIssue.LATEST_STATUS_MISMATCH, mismatch.issue)
        assertEquals("a", mismatch.itemId)
    }

    @Test
    fun deletedRollWithoutTerminalDeleteOrWithNonZeroSumIsReported() {
        // Sum happens to be 0 but there is no DELETE event: the row vanished silently.
        val vanished = listOf(
            event("v", StockEventType.INBOUND, 500, 500, "UNOPENED"),
            event("v", StockEventType.CONSUME, -500, 0, "USED_UP")
        )
        val vanishedResult = StockEventLedger.verify(emptyList(), vanished)
        assertFalse(vanishedResult.ok)
        assertEquals(StockLedgerIssue.MISSING_TERMINAL_DELETE, vanishedResult.mismatches.single().issue)

        // Events still claim 700 g on a deleted roll: both the sum and the
        // terminal-delete rule are violated.
        val dangling = listOf(
            event("w", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("w", StockEventType.CONSUME, -300, 700, "IN_USE")
        )
        val danglingResult = StockEventLedger.verify(emptyList(), dangling)
        val sum = danglingResult.mismatches.single { it.issue == StockLedgerIssue.SUM_MISMATCH }
        assertEquals(0L, sum.expected)
        assertEquals(700L, sum.actual)
        assertTrue(danglingResult.mismatches.any { it.issue == StockLedgerIssue.MISSING_TERMINAL_DELETE })
    }

    @Test
    fun activeRollWithNonZeroRemainingButNoOpeningEventIsReported() {
        // Raw-SQL / fixture insert bypassing addBatch: no INBOUND opening balance.
        val result = StockEventLedger.verify(listOf(projection("legacy", 400)), emptyList())
        assertFalse(result.ok)
        val mismatch = result.mismatches.single()
        assertEquals(StockLedgerIssue.SUM_MISMATCH, mismatch.issue)
        assertEquals(400L, mismatch.expected)
        assertEquals(0L, mismatch.actual)
        // An empty roll with no events is trivially 0 == 0 and not flagged.
        assertTrue(StockEventLedger.verify(listOf(projection("zero", 0, "USED_UP")), emptyList()).ok)
    }

    @Test
    fun editSpecAndRestoreDeltasKeepZeroDeltaAndSignedRules() {
        val events = listOf(
            event("e", StockEventType.INBOUND, 1000, 1000, "UNOPENED"),
            event("e", StockEventType.CONSUME, -200, 800, "IN_USE"),
            event("e", StockEventType.EDIT_SPEC, 0, 800, "IN_USE"),
            event("e", StockEventType.EDIT_SPEC, -300, 500, "UNOPENED"),
            event("e", StockEventType.DISCARD, 0, 500, "DISCARDED"),
            event("e", StockEventType.RESTORE, 500, 1000, "UNOPENED"),
            event("e", StockEventType.STATUS_CHANGE, -1000, 0, "USED_UP"),
            event("e", StockEventType.DELETE, 0, 0, "DELETED")
        )
        val result = StockEventLedger.verify(emptyList(), events)
        assertTrue(result.mismatches.toString(), result.ok)
        assertEquals(0L, events.sumOf { it.deltaGrams.toLong() })
        assertEquals(setOf(StockEventType.DELETE), setOf(StockEventType.fromStorage(events.last().eventType)))
        assertEquals("DELETED", events.last().statusAfter)
    }
}
