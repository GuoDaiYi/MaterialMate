package com.materialmate.app.domain

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.roundToInt

object Formatters {

    private const val WEIGHT_SCALE = 3
    private val THOUSAND = BigDecimal(1000)
    private val HUNDRED = BigDecimal(100)

    /**
     * 克 → 千克字符串，保留最多三位小数并去掉末尾 0。
     *
     * 用整数运算替代 BigDecimal：原实现每次都要 divide + stripTrailingZeros + toPlainString，
     * 库存页每个单卷卡、分组标题、统计卡都会调用，滚动时是可见的开销。
     * 输出与原实现逐字符一致（含负数与整数情形）。
     */
    fun gramsToKg(grams: Int): String {
        val sign = if (grams < 0) "-" else ""
        val abs = kotlin.math.abs(grams.toLong())
        val whole = abs / 1000
        val frac = (abs % 1000).toInt()
        if (frac == 0) return "$sign$whole"
        val fracText = frac.toString().padStart(3, '0').trimEnd('0')
        return "$sign$whole.$fracText"
    }

    fun gramsToKg(grams: Long): String {
        val sign = if (grams < 0) "-" else ""
        val abs = kotlin.math.abs(grams)
        val whole = abs / 1000
        val frac = (abs % 1000).toInt()
        if (frac == 0) return "$sign$whole"
        val fracText = frac.toString().padStart(3, '0').trimEnd('0')
        return "$sign$whole.$fracText"
    }

    fun gramsToKgWithUnit(grams: Int): String = "${gramsToKg(grams)} kg"

    fun gramsToKgWithUnit(grams: Long): String = "${gramsToKg(grams)} kg"

    fun parseKgToGrams(text: String): Int? {
        val value = text.trim().toBigDecimalOrNull() ?: return null
        if (value < BigDecimal.ZERO) return null
        return value.setScale(WEIGHT_SCALE, RoundingMode.HALF_UP)
            .multiply(THOUSAND)
            .toInt()
    }

    // 分 → 元字符串，固定两位小数。整数运算替代 BigDecimal，输出逐字符一致。
    fun centsToYuan(cents: Int): String = centsToYuan(cents.toLong())

    fun centsToYuan(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val abs = kotlin.math.abs(cents)
        return "$sign${abs / 100}.${(abs % 100).toString().padStart(2, '0')}"
    }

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
