package com.materialmate.app.domain

/**
 * 品牌代号：用于入库单号中的品牌段。
 * 预置品牌按官方英文名取 3 字母缩写（拓竹 Bambu Lab→BAM、三绿 SUNLU→SUN、
 * GEEK→GEK、爱乐酷 ELEGOO→ELE）；自建品牌按名称匹配，无法匹配时取英文前 3 位。
 */
object BrandCodes {

    private const val DEFAULT_CODE = "BRD"

    // 顺序即匹配优先级
    private val TOKENS: List<Pair<List<String>, String>> = listOf(
        listOf("拓竹", "bambu", "bambulab") to "BAM",
        listOf("三绿", "sunlu") to "SUN",
        listOf("爱乐酷", "elegoo") to "ELE",
        listOf("极客", "geek") to "GEK"
    )

    fun of(brandName: String): String {
        val name = brandName.trim()
        if (name.isEmpty()) return DEFAULT_CODE
        val lower = name.lowercase()
        val compact = lower.filter { it.isLetterOrDigit() }

        // 1. 名称完全一致（忽略空格），如「Bambu Lab」「SUNLU」
        TOKENS.firstOrNull { (tokens, _) ->
            tokens.any { lower == it || compact == it.filter { c -> c.isLetterOrDigit() } }
        }?.let { return it.second }

        // 2. 名称包含品牌词，如「拓竹科技」「Bambu Lab 官方」
        TOKENS.firstOrNull { (tokens, _) -> tokens.any { lower.contains(it) } }
            ?.let { return it.second }

        // 3. 英文名兜底：取前 3 个字母数字
        val ascii = name.filter { it.code < 128 && it.isLetterOrDigit() }
        if (ascii.length >= 3) return ascii.take(3).uppercase()

        return DEFAULT_CODE
    }
}
