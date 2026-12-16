package com.materialmate.app.domain

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Calendar-day helpers used when writing business facts. The local day is
 * persisted with each ledger event so stats remain stable if the device time
 * zone changes later.
 */
object BusinessDates {
    fun dayOf(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): LocalDate =
        Instant.ofEpochMilli(epochMillis).atZone(zone).toLocalDate()

    fun dayStringOf(epochMillis: Long, zone: ZoneId = ZoneId.systemDefault()): String =
        dayOf(epochMillis, zone).toString()
}
