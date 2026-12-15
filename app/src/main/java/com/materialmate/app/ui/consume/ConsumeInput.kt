package com.materialmate.app.ui.consume

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue

internal const val MAX_CONSUME_DIGITS = 6
internal const val MAX_SEARCH_LENGTH = 50

/** 消耗克数只保留数字并限制最多 6 位，保持输入顺序不变。 */
internal fun sanitizeConsumeInput(text: String): String =
    text.filter { it.isDigit() }.take(MAX_CONSUME_DIGITS)

/**
 * 清理消耗输入框的 [TextFieldValue]，并在过滤非数字 / 截断超长输入时
 * 按原光标前的有效字符数还原光标位置，避免光标跳到错误位置。
 */
internal fun sanitizeConsumeField(value: TextFieldValue): TextFieldValue {
    val raw = value.text
    val filtered = sanitizeConsumeInput(raw)
    if (filtered == raw) return value

    val selectionMin = value.selection.min.coerceIn(0, raw.length)
    val selectionMax = value.selection.max.coerceIn(0, raw.length)
    val newMin = raw.take(selectionMin).count { it.isDigit() }.coerceAtMost(filtered.length)
    val newMax = raw.take(selectionMax).count { it.isDigit() }.coerceAtMost(filtered.length)
    return TextFieldValue(
        text = filtered,
        selection = TextRange(newMin, newMax)
    )
}

/** 搜索框限制最大长度，保留原有光标位置。 */
internal fun limitSearchField(value: TextFieldValue): TextFieldValue {
    if (value.text.length <= MAX_SEARCH_LENGTH) return value
    val text = value.text.take(MAX_SEARCH_LENGTH)
    val selectionMin = value.selection.min.coerceAtMost(MAX_SEARCH_LENGTH)
    val selectionMax = value.selection.max.coerceAtMost(MAX_SEARCH_LENGTH)
    return TextFieldValue(
        text = text,
        selection = TextRange(selectionMin, selectionMax)
    )
}
