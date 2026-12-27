package com.materialmate.app.data.local.dao

import com.materialmate.app.domain.InventoryGroupKey

/**
 * Narrow projections returned by the inventory read path. None of them carries
 * the roll list of the whole table: group headers are aggregated in SQLite and
 * individual rolls are only fetched, one bounded page at a time, for a group
 * the user actually expanded.
 */
data class InventoryGroupSummaryRow(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int,
    /** Newest roll in the group (SQLite MAX bare-column rule selects its colour fields). */
    val newestCreatedAt: Long,
    val colorHex: String,
    val colorHexes: String,
    /** Rolls in this group matching the current status + search predicate (from SQL). */
    val rollCount: Int,
    /** SUM(remainingGrams) of exactly those matching rolls (from SQL). */
    val remainingGrams: Int
) {
    val key: InventoryGroupKey
        get() = InventoryGroupKey(brandName, typeName, subtypeName, colorName, unitWeightGrams)
}

/** COUNT(DISTINCT group) + COUNT(rolls) over the whole table for the active predicate. */
data class InventoryMatchTotalsRow(
    val groupCount: Int,
    val rollCount: Int
)

/**
 * Global stock totals (rolls, grams, value, distinct groups), always computed
 * in SQL over every non-DISCARDED roll regardless of the page's search/status
 * filter. `scaledValueCents` is the sum of per-roll 1/10000-cent values;
 * the final rounding to cents happens through InventoryQueryRules.
 */
data class InventoryStatsRow(
    val rollCount: Int,
    val remainingGrams: Int,
    val scaledValueCents: Long,
    val typeCount: Int
)

/** Global spool buckets for the spool tab header. */
data class SpoolTotalsRow(
    val available: Int,
    val bound: Int,
    val exhausted: Int
)

/**
 * Bounded roll projection for the in-app AI assistant's read-only search tool.
 * Uses id-authoritative dictionary names and joins the bound spool number so
 * the assistant never triggers N+1 queries or full-table loads.
 */
data class AiRollLookupRow(
    val id: String,
    val ticketNo: String,
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int,
    val remainingGrams: Int,
    val unitPriceCents: Int,
    val inboundDate: String,
    val note: String,
    val status: String,
    val discardReason: String,
    val boundSpoolNumber: String?
)
