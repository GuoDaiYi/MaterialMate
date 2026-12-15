package com.materialmate.app.ui.consume

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.MaterialStatus
import com.materialmate.app.domain.consumeAdjustmentBounds
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ConsumeStateTest {

    private fun item(remainingGrams: Int, status: MaterialStatus) = InventoryItemEntity(
        id = "item-1",
        ticketNo = "261211-BAM-WH-PLA-Basic-03",
        brandName = "拓竹",
        typeName = "PLA",
        subtypeName = "Basic",
        colorName = "白",
        colorHex = "#FFFFFF",
        colorHexes = "#FFFFFF",
        unitWeightGrams = 1000,
        remainingGrams = remainingGrams,
        unitPriceCents = 2500,
        inboundDate = "2026-12-11",
        note = "",
        status = status.storageValue,
        createdAt = 1
    )

    private fun state(remainingGrams: Int, status: MaterialStatus, input: String) = ConsumeUiState(
        addSelected = ConsumableRoll(item(remainingGrams, status), null, "#03"),
        addInput = input
    )

    private fun adjustState(
        input: String,
        oldGrams: Int = 50,
        currentRemaining: Int = 950,
        unitWeightGrams: Int = 1000
    ): AdjustConsumeUiState {
        val bounds = consumeAdjustmentBounds(oldGrams, currentRemaining, unitWeightGrams)
        return AdjustConsumeUiState(
            logId = 7L,
            itemId = "item-1",
            brandName = "拓竹",
            typeName = "PLA",
            colorName = "白",
            hexes = listOf("#FFFFFF"),
            shortNumber = "#03",
            spoolNumber = null,
            oldGrams = oldGrams,
            currentRemaining = currentRemaining,
            unitWeightGrams = unitWeightGrams,
            minGrams = bounds.minGrams,
            maxGrams = bounds.maxGrams,
            input = input
        )
    }

    @Test
    fun partialConsumptionStartsUseAndKeepsRemainingWeight() {
        val state = state(1000, MaterialStatus.UNOPENED, "250")
        assertEquals(250, state.consumeGrams)
        assertEquals(750, state.remainingAfter)
        assertEquals(MaterialStatus.IN_USE, state.statusAfter)
        assertTrue(state.canConfirm)
    }

    @Test
    fun consumingAllMarksUsedUp() {
        val state = state(1000, MaterialStatus.IN_USE, "1000")
        assertEquals(0, state.remainingAfter)
        assertEquals(MaterialStatus.USED_UP, state.statusAfter)
        assertTrue(state.canConfirm)
    }

    @Test
    fun amountAboveRemainingIsRejected() {
        val state = state(500, MaterialStatus.IN_USE, "600")
        assertNull(state.consumeGrams)
        assertNotNull(state.inputError)
        assertFalse(state.canConfirm)
    }

    @Test
    fun blankInputCannotConfirm() {
        val state = state(500, MaterialStatus.IN_USE, "")
        assertNull(state.consumeGrams)
        assertNull(state.inputError)
        assertFalse(state.canConfirm)
    }

    @Test
    fun increasingRegisteredAmountUpdatesPreview() {
        val adjust = adjustState(input = "80")
        assertEquals(1, adjust.minGrams)
        assertEquals(1000, adjust.maxGrams)
        assertEquals(80, adjust.newGrams)
        assertEquals(920, adjust.remainingAfter)
        assertNull(adjust.inputError)
        assertFalse(adjust.unchanged)
        assertTrue(adjust.canConfirm)
    }

    @Test
    fun unchangedRegisteredAmountCannotBeConfirmed() {
        val adjust = adjustState(input = "50")
        assertEquals(50, adjust.newGrams)
        assertEquals(950, adjust.remainingAfter)
        assertTrue(adjust.unchanged)
        assertFalse(adjust.canConfirm)
        assertNull(adjust.inputError)
    }

    @Test
    fun amountAboveAvailableStockIsRejected() {
        val adjust = adjustState(input = "1001")
        assertNull(adjust.newGrams)
        assertEquals("最多可调整为 1000 g", adjust.inputError)
        assertNull(adjust.remainingAfter)
        assertFalse(adjust.canConfirm)
    }

    @Test
    fun amountBelowBoundsIsRejected() {
        val adjust = adjustState(input = "300", oldGrams = 1500, currentRemaining = 0, unitWeightGrams = 1000)
        assertEquals(500, adjust.minGrams)
        assertEquals(1500, adjust.maxGrams)
        assertNull(adjust.newGrams)
        assertEquals("最少可调整为 500 g", adjust.inputError)
        assertFalse(adjust.canConfirm)

        val zero = adjustState(input = "0", oldGrams = 200, currentRemaining = 0)
        assertEquals("消耗量需大于 0", zero.inputError)
        assertNull(zero.newGrams)
    }

    @Test
    fun blankOrMalformedAdjustedAmountCannotBeConfirmed() {
        val blank = adjustState(input = "")
        assertNull(blank.inputError)
        assertNull(blank.newGrams)
        assertFalse(blank.canConfirm)

        val malformed = adjustState(input = "abc")
        assertEquals("请输入整数克数", malformed.inputError)
        assertNull(malformed.newGrams)
        assertFalse(malformed.canConfirm)
    }
}
