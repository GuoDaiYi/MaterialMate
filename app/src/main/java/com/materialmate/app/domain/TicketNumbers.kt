package com.materialmate.app.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter

object TicketNumbers {

    // 年份后两位 + 月 + 日，例如 2026-12-08 → 261208
    private val DATE_PATTERN: DateTimeFormatter = DateTimeFormatter.ofPattern("yyMMdd")

    fun datePrefix(date: LocalDate): String = DATE_PATTERN.format(date)

    // 单号前缀：日期-品牌代号-颜色代号-种类-子项-
    fun prefix(
        datePrefix: String,
        brandCode: String,
        colorCode: String,
        typeName: String,
        subtypeName: String
    ): String = "$datePrefix-$brandCode-$colorCode-$typeName-$subtypeName-"

    fun build(prefix: String, sequence: Int): String =
        prefix + sequence.toString().padStart(2, '0')

    // 同一日期、同一「颜色 + 种类 + 子项」组合内继续递增序号
    fun nextSequence(existingTickets: List<String>, prefix: String): Int {
        val maxSequence = existingTickets.mapNotNull { ticket ->
            if (!ticket.startsWith(prefix)) return@mapNotNull null
            ticket.removePrefix(prefix).toIntOrNull()
        }.maxOrNull() ?: 0
        return maxSequence + 1
    }
}
