package com.materialmate.app.domain

object PriceMath {

    private val pricePattern = Regex("(?:[0-9]+(?:\\.[0-9]{0,2})?|\\.[0-9]{1,2})")

    fun parseInputToCents(text: String): Int? =
        parseTotalInputToCents(text)?.takeIf { it <= Int.MAX_VALUE }?.toInt()

    fun parseTotalInputToCents(text: String): Long? {
        val trimmed = text.trim()
        if (!pricePattern.matches(trimmed)) return null
        return trimmed.toBigDecimal().movePointRight(2).toPlainString().toLongOrNull()
    }

    fun totalFromUnit(unitPriceCents: Int, rolls: Int): Long = unitPriceCents.toLong() * rolls

    fun unitFromTotal(totalPriceCents: Long, rolls: Int): Int =
        ((totalPriceCents + rolls / 2) / rolls).toInt()
}
