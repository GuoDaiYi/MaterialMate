package com.materialmate.app.ui.inventory

import org.junit.Assert.assertEquals
import org.junit.Test

class RollSheetsTest {

    @Test
    fun shortRollNumber_usesTicketSequence() {
        assertEquals("#01", shortRollNumber("261211-BAM-BKGYTQ-PLA-Silk-01"))
        assertEquals("#12", shortRollNumber("261211-BAM-RD-PLA-Basic-12"))
        assertEquals("#--", shortRollNumber(""))
    }

    @Test
    fun shortInboundDate_showsMonthAndDay() {
        assertEquals("12/11", shortInboundDate("2026-12-11"))
        assertEquals("01/05", shortInboundDate("2026-01-05"))
        assertEquals("bad-date", shortInboundDate("bad-date"))
    }
}
