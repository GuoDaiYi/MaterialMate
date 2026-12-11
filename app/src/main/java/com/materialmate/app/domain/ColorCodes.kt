package com.materialmate.app.domain

/**
 * 颜色代号：用于入库单号中的颜色段，采用 IEC 60757 / GB/T 13534 的两字母代号。
 * 标准未包含「透明」，本应用自定为 CL；颜色字典可改名或新增，匹配不到时按包含关系回退。
 */
object ColorCodes {

    private const val DEFAULT_CODE = "Col"

    // 顺序即匹配优先级：组合色（如「粉红」）命中先出现的颜色词
    private val TOKENS: List<Pair<List<String>, String>> = listOf(
        listOf("透明", "clear", "transparent") to "CL",
        listOf("白", "white") to "WH",
        listOf("黑", "black") to "BK",
        listOf("金", "gold") to "GD",
        listOf("银", "silver") to "SR",
        listOf("粉", "pink") to "PK",
        listOf("红", "red") to "RD",
        listOf("青", "cyan", "turquoise", "teal") to "TQ",
        listOf("绿", "green") to "GN",
        listOf("灰", "gray", "grey") to "GY",
        listOf("蓝", "blue") to "BU",
        listOf("紫", "violet", "purple") to "VT",
        listOf("黄", "yellow") to "YE",
        listOf("橙", "orange") to "OG",
        listOf("棕", "brown") to "BN"
    )

    fun of(colorName: String): String {
        val name = colorName.trim()
        if (name.isEmpty()) return DEFAULT_CODE
        // 自定义颜色直接用 HEX 作为名称，取末两位十六进制作代号
        if (name.startsWith("#")) return ofCustomHex(name)
        val lower = name.lowercase()

        // 1. 名称完全一致（含「白色」「White」这类写法）
        TOKENS.firstOrNull { (tokens, _) -> tokens.any { lower == it || lower == "${it}色" } }
            ?.let { return it.second }

        // 2. 名称包含颜色词，如「浅蓝」「light blue」
        TOKENS.firstOrNull { (tokens, _) -> tokens.any { lower.contains(it) } }
            ?.let { return it.second }

        // 3. 英文名兜底：取前 3 个字母
        val ascii = name.filter { it.code < 128 && it.isLetterOrDigit() }
        if (ascii.length >= 3) return ascii.take(3).replaceFirstChar { it.uppercase() }

        return DEFAULT_CODE
    }

    /** 多色（丝绸料）时把各颜色的代号按顺序拼接，例如 红 + 金 → RDGD。 */
    fun join(colorNames: List<String>): String =
        colorNames.filter { it.isNotBlank() }.joinToString("") { of(it) }

    /** 自定义色的代号：取 HEX 末两位，例如 #8E24AA → AA。 */
    fun ofCustomHex(hex: String): String {
        val digits = hex.filter { it.isLetterOrDigit() }
        return if (digits.length >= 2) digits.takeLast(2).uppercase() else DEFAULT_CODE
    }
}
