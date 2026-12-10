package com.materialmate.app.domain

import kotlin.math.roundToInt

object Formatters {

    /**
     * 克 → 千克字符串，保留最多三位小数并去掉末尾 0。
     *
     * 用整数运算替代 BigDecimal：原实现每次都要 divide + stripTrailingZeros + toPlainString，
     * 库存页每个单卷卡、分组标题、统计卡都会调用，滚动时是可见的开销。
     * 输出与原实现逐字符一致（含负数与整数情形）。
     */
    fun gramsToKg(grams: Int): String = gramsToKg(grams.toLong())

    fun gramsToKg(grams: Long): String {
        val sign = if (grams < 0) "-" else ""
        val whole = kotlin.math.abs(grams / 1000)
        val frac = kotlin.math.abs(grams % 1000).toInt()
        if (frac == 0) return "$sign$whole"
        val fracText = frac.toString().padStart(3, '0').trimEnd('0')
        return "$sign$whole.$fracText"
    }

    fun gramsToKgWithUnit(grams: Int): String = gramsToKgWithUnit(grams.toLong())

    fun gramsToKgWithUnit(grams: Long): String = "${gramsToKg(grams)} kg"

    // 分 → 元字符串，固定两位小数。整数运算替代 BigDecimal，输出逐字符一致。
    fun centsToYuan(cents: Int): String = centsToYuan(cents.toLong())

    fun centsToYuan(cents: Long): String {
        val sign = if (cents < 0) "-" else ""
        val whole = kotlin.math.abs(cents / 100)
        val frac = kotlin.math.abs(cents % 100)
        return "$sign$whole.${frac.toString().padStart(2, '0')}"
    }

    fun centsToYuanWithSymbol(cents: Int): String = centsToYuanWithSymbol(cents.toLong())

    fun centsToYuanWithSymbol(cents: Long): String = "¥${centsToYuan(cents)}"

    fun remainingPercent(remainingGrams: Int, totalGrams: Int): Int {
        if (totalGrams <= 0) return 0
        return ((remainingGrams.toDouble() / totalGrams) * 100)
            .roundToInt()
            .coerceIn(0, 100)
    }
}
