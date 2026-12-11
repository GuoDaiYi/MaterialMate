package com.materialmate.app.domain

/**
 * 一卷耗材的颜色：丝绸料可以同时有 1–3 个颜色，颜色之间没有主次之分。
 *
 * 存储上沿用 `colorName` 与新增的 `colorHexes`：
 * - `colorName` 用 `/` 连接，例如 `红/金`，单选时就是 `红`；
 * - `colorHexes` 用 `|` 连接，顺序与名称一致，用于料盘分圈染色。
 *
 * 单号里的颜色段由 [joinedCodes] 拼接（红 + 金 → `RDGD`），保证同一组颜色的单号前缀稳定。
 */
data class ColorSpec(
    val names: List<String>,
    val hexes: List<String>
) {
    val size: Int get() = names.size
    val displayName: String get() = names.joinToString("/")

    val primaryHex: String get() = hexes.firstOrNull() ?: ""

    /** 存在数据库 `colorHexes` 列里的形式。 */
    val joinedHexes: String get() = hexes.joinToString("|")

    /** 入库单号里的颜色代号，多色时按顺序拼接。 */
    val joinedCodes: String get() = ColorCodes.join(names)

    fun isEmpty(): Boolean = names.isEmpty() && hexes.isEmpty()

    companion object {
        fun of(name: String, hex: String): ColorSpec =
            ColorSpec(listOf(name), listOf(hex))

        fun ofPicks(picks: List<ColorPick>): ColorSpec =
            ColorSpec(picks.map { it.name }, picks.map { it.hex })

        /** 从库存记录还原：兼容只有 `colorHex` 的历史数据。 */
        fun fromItem(colorName: String, colorHexes: String, colorHex: String): ColorSpec {
            val names = colorName.split("/").map { it.trim() }.filter { it.isNotEmpty() }
            val hexes = colorHexes.ifBlank { colorHex }
                .split("|").map { it.trim() }.filter { it.isNotEmpty() }
            val count = maxOf(names.size, hexes.size)
            if (count == 0) return ColorSpec(emptyList(), emptyList())
            return ColorSpec(
                names = List(count) { index -> names.getOrElse(index) { hexes.getOrElse(index) { "" } } },
                hexes = List(count) { index -> hexes.getOrElse(index) { colorHex } }
            )
        }
    }
}

/** 选色界面与 ViewModel 之间传递的一个颜色（字典色或自定义色）。 */
data class ColorPick(
    val name: String,
    val hex: String
)
