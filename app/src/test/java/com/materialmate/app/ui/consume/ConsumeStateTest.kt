package com.materialmate.app.ui.consume

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.MaterialStatus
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
        selected = ConsumableRoll(item(remainingGrams, status), null, "#03"),
        consumeInput = input
    )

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
}
