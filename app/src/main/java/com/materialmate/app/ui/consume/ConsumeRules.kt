package com.materialmate.app.ui.consume

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 快速选择耗材的三个维度：颜色 / 品牌 / 种类。 */
enum class QuickDimension(val label: String) {
    COLOR("颜色"),
    BRAND("品牌"),
    TYPE("种类")
}

/**
 * 添加消耗时的快速选择条件，三个维度同时生效（AND）。
 * null 表示该维度不限制；全部为 null 时不展示任何候选卷。
 */
data class QuickPick(
    val color: String? = null,
    val brand: String? = null,
    val typeName: String? = null
) {
    val isActive: Boolean get() = color != null || brand != null || typeName != null

    fun matches(roll: ConsumableRoll): Boolean {
        val item = roll.item
        return (color == null || item.colorName == color) &&
            (brand == null || item.brandName == brand) &&
            (typeName == null || item.typeName == typeName)
    }

    /** 条件命中且恰好只有一卷时返回它（添加消耗会自动进入数量步骤）；否则返回 null。 */
    fun singleMatch(rolls: List<ConsumableRoll>): ConsumableRoll? =
        if (isActive) rolls.filter(::matches).singleOrNull() else null
}

/** 快速选择面板里的一个可选项；颜色项带色值圆点，count 为当前可消耗卷数。 */
data class QuickOption(
    val label: String,
    val count: Int,
    val hexes: List<String> = emptyList()
)

/**
 * 某个维度的可选项只统计满足「其它两个维度已选条件」的卷，
 * 这样面板上列出的每个选项点下去都至少还能找到一卷耗材，不会出现空结果死路。
 */
fun quickOptions(
    rolls: List<ConsumableRoll>,
    dimension: QuickDimension,
    pick: QuickPick
): List<QuickOption> {
    val eligible = rolls.filter { roll ->
        val item = roll.item
        when (dimension) {
            QuickDimension.COLOR ->
                (pick.brand == null || item.brandName == pick.brand) &&
                    (pick.typeName == null || item.typeName == pick.typeName)
            QuickDimension.BRAND ->
                (pick.color == null || item.colorName == pick.color) &&
                    (pick.typeName == null || item.typeName == pick.typeName)
            QuickDimension.TYPE ->
                (pick.color == null || item.colorName == pick.color) &&
                    (pick.brand == null || item.brandName == pick.brand)
        }
    }
    val options = when (dimension) {
        QuickDimension.COLOR -> eligible.groupBy { it.item.colorName }.map { (name, group) ->
            QuickOption(label = name, count = group.size, hexes = group.first().colorSpec.hexes)
        }
        QuickDimension.BRAND -> eligible.groupBy { it.item.brandName }.map { (name, group) ->
            QuickOption(label = name, count = group.size)
        }
        QuickDimension.TYPE -> eligible.groupBy { it.item.typeName }.map { (name, group) ->
            QuickOption(label = name, count = group.size)
        }
    }
    return options.sortedWith(compareByDescending<QuickOption> { it.count }.thenBy { it.label })
}

/**
 * 候选区标题：按 SQL 统计的命中总数展示，而不是只报当前页条数。
 * 超过一页时同时告诉用户已加载多少，避免误以为后面没有更多。
 */
fun candidateHeadline(total: Int, loaded: Int): String = when {
    total <= 0 -> "没有符合条件的耗材"
    total == 1 -> "已匹配 1 卷耗材"
    loaded < total -> "匹配 $total 卷 · 已加载 $loaded 卷，可继续加载更多"
    else -> "匹配 $total 卷，点选一卷"
}

/** 「加载更多候选」按钮文案：同时显示已加载 / 总数。 */
fun loadMoreCandidatesLabel(loaded: Int, total: Int): String =
    "加载更多候选（已加载 $loaded / 共 $total 卷）"

/** 绑定弹窗里空闲料盘的分页提示。 */
fun loadMoreSpoolsLabel(loaded: Int, total: Int): String =
    "已加载 $loaded / 共 $total 个空闲料盘"

/** 浏览历史消耗时统一使用完整到分钟的本地时间，保证跨年也能读清。 */
private val CONSUME_TIME_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")

fun formatConsumeTime(
    occurredAt: Long,
    zoneId: ZoneId = ZoneId.systemDefault()
): String = Instant.ofEpochMilli(occurredAt).atZone(zoneId).format(CONSUME_TIME_FORMATTER)

private val CONSUME_HM_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("HH:mm")

internal fun consumeRecordDay(millis: Long, zoneId: ZoneId = ZoneId.systemDefault()): LocalDate =
    Instant.ofEpochMilli(millis).atZone(zoneId).toLocalDate()

internal fun formatConsumeHourMinute(millis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String =
    Instant.ofEpochMilli(millis).atZone(zoneId).format(CONSUME_HM_FORMATTER)
