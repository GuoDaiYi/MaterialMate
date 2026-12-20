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

    /**
     * 克 → 最多两位小数的紧凑千克字符串（先四舍五入到 0.01 kg，再去掉末尾的 0）。
     *
     * 供颜色库存看板及其详情使用：整数不带小数点（1.00 → 1），只有一位有效小数时
     * 只显示一位（1.50 → 1.5、0.60 → 0.6），确实有两位小数时才显示两位（0.08）；
     * 例如 75 g → 0.08、600 g → 0.6、1000 g → 1、1500 g → 1.5、1234 g → 1.23。
     */
    fun gramsToKgUpToTwoDecimals(grams: Int): String = gramsToKgUpToTwoDecimals(grams.toLong())

    fun gramsToKgUpToTwoDecimals(grams: Long): String {
        val absGrams = kotlin.math.abs(grams)
        // 10 g 为 0.01 kg：先取整到百分之一千克，余数 ≥ 5 g 时进一位（半分位进位）。
        val hundredths = absGrams / 10L + if (absGrams % 10L >= 5L) 1L else 0L
        if (hundredths == 0L) return "0"
        val sign = if (grams < 0) "-" else ""
        val whole = hundredths / 100L
        val frac = hundredths % 100L
        return when {
            frac == 0L -> "$sign$whole"
            frac % 10L == 0L -> "$sign$whole.${frac / 10L}"
            else -> "$sign$whole.${frac.toString().padStart(2, '0')}"
        }
    }

    fun gramsToKgUpToTwoDecimalsWithUnit(grams: Int): String =
        gramsToKgUpToTwoDecimalsWithUnit(grams.toLong())

    fun gramsToKgUpToTwoDecimalsWithUnit(grams: Long): String =
        "${gramsToKgUpToTwoDecimals(grams)} kg"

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
