package com.materialmate.app.domain

import java.time.LocalDate
import java.time.format.DateTimeFormatter

object TicketNumbers {

    private val DATE_PATTERN: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd")

    fun datePrefix(date: LocalDate): String = DATE_PATTERN.format(date)

    fun build(datePrefix: String, sequence: Int, roll: Int): String {
        val sequencePart = sequence.toString().padStart(3, '0')
        val rollPart = roll.toString().padStart(2, '0')
        return "RK-$datePrefix-$sequencePart-$rollPart"
    }

    fun nextSequence(existingTickets: List<String>, datePrefix: String): Int {
        val prefix = "RK-$datePrefix-"
        val maxSequence = existingTickets.mapNotNull { ticket ->
            if (!ticket.startsWith(prefix)) return@mapNotNull null
            ticket.removePrefix(prefix).substringBefore('-').toIntOrNull()
        }.maxOrNull() ?: 0
        return maxSequence + 1
    }
}
