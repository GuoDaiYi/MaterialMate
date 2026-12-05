package com.materialmate.app.domain

import java.math.BigDecimal
import java.math.RoundingMode

object PriceMath {

    fun parseInputToCents(text: String): Int? {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) return null
        val value = trimmed.toBigDecimalOrNull() ?: return null
        if (value < BigDecimal.ZERO) return null
        return value.setScale(2, RoundingMode.HALF_UP)
            .multiply(BigDecimal(100))
            .toInt()
    }

    fun centsToInput(cents: Int): String =
        BigDecimal(cents).divide(BigDecimal(100)).setScale(2, RoundingMode.HALF_UP).toPlainString()

    fun totalFromUnit(unitPriceCents: Int, rolls: Int): Int =
        (unitPriceCents.toLong() * rolls)
            .coerceAtMost(Int.MAX_VALUE.toLong())
            .toInt()

    fun unitFromTotal(totalPriceCents: Int, rolls: Int): Int {
        if (rolls <= 0) return 0
        return BigDecimal(totalPriceCents)
            .divide(BigDecimal(rolls), 0, RoundingMode.HALF_UP)
            .toInt()
    }
}
