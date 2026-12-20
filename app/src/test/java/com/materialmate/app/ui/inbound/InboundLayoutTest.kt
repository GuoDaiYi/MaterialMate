package com.materialmate.app.ui.inbound

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 入库页富余高度分配：只用于常规字体有空间时填满卡片与结算条之间的留白。 */
class InboundLayoutTest {

    @Test
    fun noSpaceOrOverflowLeavesAllCardsAtNaturalSize() {
        assertEquals(InboundExtraAllocation(0, 0, 0), allocateInboundExtra(0))
        assertEquals(InboundExtraAllocation(0, 0, 0), allocateInboundExtra(-120))
        assertEquals(0, allocateInboundExtra(-1).totalPx)
    }

    @Test
    fun extraSpaceIsDistributedWithoutLosingPixels() {
        val sample = allocateInboundExtra(150)
        assertEquals(InboundExtraAllocation(21, 51, 78), sample)
        assertEquals(150, sample.totalPx)
        assertTrue(sample.previewPx > 0)
        assertTrue(sample.infoPx > sample.previewPx)
        assertTrue(sample.pricePx > sample.infoPx)

        for (total in 0..2000 step 7) {
            val allocation = allocateInboundExtra(total)
            assertEquals(total, allocation.totalPx)
            assertTrue(allocation.previewPx >= 0)
            assertTrue(allocation.infoPx >= 0)
            assertTrue(allocation.pricePx >= 0)
        }
    }
}
