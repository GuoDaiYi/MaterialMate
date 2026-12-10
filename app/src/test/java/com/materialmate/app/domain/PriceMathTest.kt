package com.materialmate.app.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PriceMathTest {
    @Test
    fun unitPriceRejectsInvalidDecimalsAndOverflow() {
        assertEquals(50, PriceMath.parseInputToCents(".50"))
        assertEquals(Int.MAX_VALUE, PriceMath.parseInputToCents("21474836.47"))
        listOf(".", "-1", "1.234", "1.2.3", "21474836.48").forEach { input ->
            assertNull(input, PriceMath.parseInputToCents(input))
        }
    }

    @Test
    fun batchTotalCanExceedTheSingleRollStorageLimit() {
        val total = PriceMath.totalFromUnit(Int.MAX_VALUE, 99)

        assertEquals(212600881053L, total)
        assertEquals(total, PriceMath.parseTotalInputToCents(Formatters.centsToYuan(total)))
        assertEquals(Int.MAX_VALUE, PriceMath.unitFromTotal(total, 99))
        assertEquals(334, PriceMath.unitFromTotal(1001, 3))
    }
}
