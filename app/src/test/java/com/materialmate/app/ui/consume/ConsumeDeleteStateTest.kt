package com.materialmate.app.ui.consume

import com.materialmate.app.data.local.entity.ConsumptionLogEntity
import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.data.repository.ConsumeDeletion
import com.materialmate.app.domain.MaterialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM coverage for the v5.2 「删除消耗记录」 confirmation state:
 * how the dialog previews the inventory effect for an active roll, a full roll
 * and a roll that can no longer be restored, plus the success message wording.
 */
class ConsumeDeleteStateTest {

    private fun item(
        remaining: Int = 760,
        weight: Int = 1000,
        status: MaterialStatus = MaterialStatus.IN_USE
    ) = InventoryItemEntity(
        id = "item-1",
        ticketNo = "261215-BAM-RD-PLA-Basic-01",
        brandName = "拓竹",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "红",
        colorHex = "#E53935",
        colorHexes = "#E53935",
        unitWeightGrams = weight,
        remainingGrams = remaining,
        unitPriceCents = 2500,
        inboundDate = "2026-12-15",
        note = "",
        status = status.storageValue,
        createdAt = 1L
    )

    private fun record(
        item: InventoryItemEntity?,
        editable: Boolean,
        reason: String? = null
    ) = ConsumptionRecord(
        log = ConsumptionLogEntity(
            id = 7L,
            itemId = "item-1",
            occurredAt = 1_000L,
            kind = "CONSUME",
            gramsDelta = -50,
            remainingAfter = 950,
            unitWeightGrams = 1000,
            unitPriceCents = 2500,
            brandName = "拓竹",
            typeName = "PLA",
            subtypeName = "Basic",
            colorName = "红"
        ),
        item = item,
        spoolNumber = "BAM-001",
        shortNumber = "#01",
        hexes = listOf("#E53935"),
        grams = 50,
        editable = editable,
        uneditableReason = reason
    )

    private fun snapshot(record: ConsumptionRecord) = ConsumeSnapshot(
        key = ConsumeQueryKey(
            pick = QuickPick(),
            addSheetOpen = false,
            addRollId = null,
            candidateLimit = CANDIDATE_PAGE_SIZE,
            logLimit = CONSUME_PAGE_SIZE,
            spoolLimit = AVAILABLE_SPOOL_PAGE_SIZE
        ),
        loaded = true,
        consumptions = listOf(record),
        totalConsumeCount = 1
    )

    private fun state(
        record: ConsumptionRecord,
        deleteLogId: Long? = 7L,
        runtime: ConsumeRuntime = ConsumeRuntime()
    ) = buildConsumeUiState(
        snapshot = snapshot(record),
        draft = ConsumeDraft(deleteLogId = deleteLogId),
        runtime = runtime,
        limits = ConsumeLimits()
    )

    @Test
    fun deletePreviewRestoresConsumedGramsToAnActiveRoll() {
        val delete = state(record(item(remaining = 760), editable = true)).delete
        requireNotNull(delete)
        assertEquals(7L, delete.logId)
        assertEquals("item-1", delete.itemId)
        assertEquals(50, delete.grams)
        assertTrue(delete.restoresStock)
        assertNull(delete.stockSkipReason)
        assertEquals(760, delete.currentRemaining)
        assertEquals(810, delete.remainingAfter)
        assertEquals(50, delete.restoredGrams)
        assertTrue(delete.canConfirm)
        assertFalse(delete.saving)
    }

    @Test
    fun deletePreviewClampsRestoreAtTheFullRollWeight() {
        // 例如消耗之后又被手动改回「未拆封」：余量已是整卷，删除旧消耗不能把投影推过 1000 g。
        val delete = state(record(item(remaining = 1000, status = MaterialStatus.UNOPENED), editable = true)).delete
        requireNotNull(delete)
        assertEquals(1000, delete.remainingAfter)
        assertEquals(0, delete.restoredGrams)
        assertTrue(delete.restoresStock)
    }

    @Test
    fun deletePreviewForMissingOrTerminalRollOnlyRemovesTheRecord() {
        val missing = state(record(item = null, editable = false, reason = "耗材已删除")).delete
        requireNotNull(missing)
        assertFalse(missing.restoresStock)
        assertEquals("耗材已删除", missing.stockSkipReason)
        assertNull(missing.remainingAfter)
        assertNull(missing.restoredGrams)

        val discarded = state(
            record(
                item = item(remaining = 900, status = MaterialStatus.DISCARDED),
                editable = false,
                reason = "耗材已废弃"
            )
        ).delete
        requireNotNull(discarded)
        assertFalse(discarded.restoresStock)
        assertEquals("耗材已废弃", discarded.stockSkipReason)
        assertNull(discarded.remainingAfter)
    }

    @Test
    fun deleteStateDisappearsForUnknownTargetAndPropagatesSavingLock() {
        assertNull(state(record(item(), editable = true), deleteLogId = 999L).delete)

        val saving = state(record(item(), editable = true), runtime = ConsumeRuntime(deleteSaving = true)).delete
        requireNotNull(saving)
        assertTrue(saving.saving)
        assertFalse(saving.canConfirm)
    }

    @Test
    fun deletionMessagesDistinguishRestoredFullAndRecordOnlyOutcomes() {
        val base = ConsumeDeletion(
            logId = 7L,
            itemId = "item-1",
            grams = 50,
            stockRestored = true,
            restoredGrams = 50,
            previousRemaining = 760,
            newRemaining = 810,
            previousStatus = MaterialStatus.IN_USE,
            newStatus = MaterialStatus.IN_USE
        )
        assertEquals("已删除消耗记录 · 恢复 50 g，剩余 810 g", consumeDeletionMessage(base))
        assertEquals(
            "已删除消耗记录 · 该卷已是满卷，库存未变化",
            consumeDeletionMessage(base.copy(restoredGrams = 0, newRemaining = 1000))
        )
        assertEquals(
            "已删除消耗记录 · 未改动库存",
            consumeDeletionMessage(
                base.copy(stockRestored = false, restoredGrams = 0, newStatus = null)
            )
        )
    }
}
