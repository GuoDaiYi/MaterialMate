package com.materialmate.app.domain

import java.math.BigDecimal

/**
 * 入库页「自定义单卷重量」的解析与校验。
 *
 * 入库页的重量单位统一为千克，因此这里接收千克文本，最多 3 位小数（精确到克）。
 * 自定义重量只在当前入库草稿内生效，**不写入 `weight_preset` 字典**；
 * 若输入的克数与字典预设完全一致，界面会直接选中该预设。
 */
object WeightInput {

    /** 自定义下限 50 g（0.05 kg），覆盖试用装 / 小盘耗材。 */
    const val MIN_GRAMS = 50

    /** 自定义上限 20 kg（20000 g）。 */
    const val MAX_GRAMS = 20_000

    /** 输入框提示的取值范围，例如「0.05–20」。 */
    const val RANGE_HINT = "0.05–20"

    /**
     * 千克文本 → 克；空文本、非数字、超过 3 位小数或超出 [MIN_GRAMS]–[MAX_GRAMS] 返回 null。
     */
    fun parseGrams(input: String): Int? {
        val text = input.trim()
        if (!text.matches(Regex("^\\d{1,2}(\\.\\d{1,3})?$"))) return null
        val value: BigDecimal = text.toBigDecimalOrNull() ?: return null
        val grams = value.movePointRight(3)
        // 防御：即使将来放开小数位，也只在能精确到克时才接受
        if (grams.stripTrailingZeros().scale() > 0) return null
        val result = runCatching { grams.toInt() }.getOrNull() ?: return null
        return result.takeIf { it in MIN_GRAMS..MAX_GRAMS }
    }

    /** 自定义重量是否落在允许区间内。 */
    fun isAllowed(grams: Int): Boolean = grams in MIN_GRAMS..MAX_GRAMS
}
