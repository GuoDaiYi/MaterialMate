package com.materialmate.app.domain

/**
 * 耗材规则的单一出处。
 *
 * 目前只有一条：**丝绸料（Silk）允许一卷同时有 1–3 个颜色**，其余子项仍是一个颜色。
 * 这是行为规则而不是字典清单 —— 子项本身仍然完全由 `material_subtype` 字典驱动，
 * 这里只按名称识别「哪个子项支持多色」，改名时只需改这一处常量。
 */
object MaterialRules {

    const val MULTI_COLOR_SUBTYPE = "Silk"
    const val MAX_COLORS = 3

    /** 该子项最多可选几个颜色。 */
    fun maxColors(subtypeName: String): Int =
        if (subtypeName.equals(MULTI_COLOR_SUBTYPE, ignoreCase = true)) MAX_COLORS else 1

    fun allowsMultipleColors(subtypeName: String): Boolean = maxColors(subtypeName) > 1
}
