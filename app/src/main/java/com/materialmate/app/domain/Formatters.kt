package com.materialmate.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

object Formatters {

    private const val WEIGHT_SCALE = 3
    private val THOUSAND = BigDecimal(1000)
    private val HUNDRED = BigDecimal(100)

    fun gramsToKg(grams: Int): String {
        val value = BigDecimal(grams).divide(THOUSAND).stripTrailingZeros()
        return if (value.scale() < 0) value.setScale(0).toPlainString() else value.toPlainString()
    }

    fun gramsToKgWithUnit(grams: Int): String = "${gramsToKg(grams)} kg"

    fun parseKgToGrams(text: String): Int? {
        val value = text.trim().toBigDecimalOrNull() ?: return null
        if (value < BigDecimal.ZERO) return null
        return value.setScale(WEIGHT_SCALE, RoundingMode.HALF_UP)
            .multiply(THOUSAND)
            .toInt()
    }

    fun centsToYuan(cents: Int): String =
        BigDecimal(cents).divide(HUNDRED).setScale(2, RoundingMode.HALF_UP).toPlainString()

    fun centsToYuan(cents: Long): String =
        BigDecimal(cents).divide(HUNDRED).setScale(2, RoundingMode.HALF_UP).toPlainString()

    fun centsToYuanWithSymbol(cents: Int): String = "¥${centsToYuan(cents)}"

    fun centsToYuanWithSymbol(cents: Long): String = "¥${centsToYuan(cents)}"

    fun remainingPercent(remainingGrams: Int, totalGrams: Int): Int {
        if (totalGrams <= 0) return 0
        return ((remainingGrams.toDouble() / totalGrams) * 100)
            .roundToInt()
            .coerceIn(0, 100)
    }

    fun sanitizeDecimalInput(input: String, maxDecimals: Int, maxIntegerDigits: Int = 6): String {
        val filtered = input.filter { it.isDigit() || it == '.' }
        val firstDot = filtered.indexOf('.')
        if (firstDot < 0) {
            return filtered.take(maxIntegerDigits)
        }
        val integerPart = filtered.substring(0, firstDot).take(maxIntegerDigits)
        val decimalPart = filtered.substring(firstDot + 1)
            .filter { it.isDigit() }
            .take(maxDecimals)
        return "$integerPart.$decimalPart"
    }
}
