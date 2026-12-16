package com.materialmate.app.domain

/**
 * SQL-ready criteria for the active inventory page.
 *
 * The UI keeps the raw text the user typed; [term] / [searchPattern] are what
 * the database queries actually receive. `#` is stripped once from the trimmed
 * input (a ticket shortcut kept from the pre-v5 in-memory filter), and a blank
 * term means "no search filter".
 */
data class InventoryCriteria(
    val rawQuery: String = "",
    val status: MaterialStatus? = null
) {
    val term: String? get() = InventoryQueryRules.normalizeSearchTerm(rawQuery)
    val searchPattern: String? get() = term?.let(InventoryQueryRules::likePattern)
    val statusFilter: String? get() = status?.storageValue
    val searching: Boolean get() = term != null
}

/** The spool tab's status buckets. They partition every spool row. */
enum class SpoolStatusFilter(val label: String, val storageKey: String) {
    AVAILABLE("空闲", "AVAILABLE"),
    BOUND("已绑定", "BOUND"),
    EXHAUSTED("已用尽", "EXHAUSTED")
}

/** SQL-ready criteria for the bounded spool tab / available-spool picker. */
data class SpoolCriteria(
    val query: String = "",
    val status: SpoolStatusFilter? = null,
    val typeName: String? = null
) {
    val searchPattern: String?
        get() = InventoryQueryRules.normalizeSpoolSearchTerm(query)?.let(InventoryQueryRules::likePattern)
}

/**
 * Identity and ordering key of one inventory group. The same tuple is the
 * keyset cursor: it is unique among groups, so ordering by it is stable and no
 * offset can skip or duplicate a group while the table changes.
 */
data class InventoryGroupKey(
    val brandName: String,
    val typeName: String,
    val subtypeName: String,
    val colorName: String,
    val unitWeightGrams: Int
) {
    val storageKey: String = InventoryQueryRules.groupStorageKey(
        brandName, typeName, subtypeName, colorName, unitWeightGrams
    )

    val typeLabel: String
        get() = if (subtypeName.isBlank()) typeName else "$typeName-$subtypeName"
}

/** Unique keyset cursor inside one group's rolls (oldest first, like the old UI). */
data class RollCursor(val createdAt: Long, val id: String)

/**
 * Pure description of the keyset ordering used by the SQL queries. Kept here
 * (and unit-tested) so the pagination contract does not silently drift.
 */
object InventoryPaging {
    val GROUP_ORDER: Comparator<InventoryGroupKey> = compareBy(
        { it.brandName },
        { it.typeName },
        { it.subtypeName },
        { it.colorName },
        { it.unitWeightGrams }
    )

    val ROLL_ORDER: Comparator<RollCursor> = compareBy<RollCursor> { it.createdAt }.thenBy { it.id }

    /** Rows strictly after [after] in [GROUP_ORDER]; `null` starts from the first group. */
    fun pageOfGroups(
        sorted: List<InventoryGroupKey>,
        after: InventoryGroupKey?,
        limit: Int
    ): List<InventoryGroupKey> {
        require(limit > 0) { "limit must be positive" }
        return sorted.asSequence()
            .filter { after == null || GROUP_ORDER.compare(it, after) > 0 }
            .take(limit)
            .toList()
    }

    /** Rolls strictly after [after] in [ROLL_ORDER]; `null` starts from the oldest roll. */
    fun pageOfRolls(sorted: List<RollCursor>, after: RollCursor?, limit: Int): List<RollCursor> {
        require(limit > 0) { "limit must be positive" }
        return sorted.asSequence()
            .filter { after == null || ROLL_ORDER.compare(it, after) > 0 }
            .take(limit)
            .toList()
    }
}

/**
 * Pure rules shared by the inventory read path and its tests. The SQL in
 * [com.materialmate.app.data.local.dao.InventoryDao] mirrors these rules:
 * literal LIKE matching with `!` as the escape character, status matching by
 * the storage values understood by [MaterialStatus.fromStorage], and the exact
 * integer estimation formula that the pre-paging ViewModel used.
 */
object InventoryQueryRules {
    /** First page and every "load more" page of group headers. */
    const val GROUP_PAGE_SIZE = 16

    /** First page and every "load more" page of rolls inside one expanded group. */
    const val ROLL_PAGE_SIZE = 80

    /** Page size of the bounded spool tab. */
    const val SPOOL_PAGE_SIZE = 120

    /** Page size of the available-spool picker inside binding dialogs. */
    const val SPOOL_PICKER_PAGE_SIZE = 50

    const val QUERY_MAX_LENGTH = 50

    /** Escape character used in every `LIKE ... ESCAPE '!'` clause. */
    const val LIKE_ESCAPE = "!"

    /**
     * Mirrors the old in-memory filter: trim, then drop a single leading `#`.
     * The remainder is matched literally (not trimmed again), so "#  red" still
     * searches for "  red" exactly as before.
     */
    fun normalizeSearchTerm(raw: String): String? =
        raw.trim().removePrefix("#").ifEmpty { null }

    /** Spool search never treated `#` specially; only surrounding blanks are ignored. */
    fun normalizeSpoolSearchTerm(raw: String): String? = raw.trim().ifEmpty { null }

    /**
     * Escapes the LIKE wildcards so user input is matched literally. `!` is the
     * escape character, therefore it must be escaped first as well.
     */
    fun escapeLike(term: String): String = buildString(term.length + 4) {
        for (ch in term) {
            when (ch) {
                '!' -> append('!').append('!')
                '%' -> append('!').append('%')
                '_' -> append('!').append('_')
                else -> append(ch)
            }
        }
    }

    fun likePattern(term: String): String = "%" + escapeLike(term) + "%"

    /**
     * Old code used `MaterialStatus.fromStorage(value) == filter`, where the
     * legacy/unknown values fall back to IN_USE. The SQL predicate does the
     * same: an IN_USE filter matches everything except the four other states;
     * every other filter is an exact storage match.
     */
    fun statusMatches(storageValue: String, filter: MaterialStatus?): Boolean =
        filter == null || MaterialStatus.fromStorage(storageValue) == filter

    /** Storage values that an IN_USE filter must not match (SQL uses the same list). */
    val nonInUseStorageValues: List<String> = listOf(
        MaterialStatus.UNOPENED.storageValue,
        MaterialStatus.USED_UP.storageValue,
        MaterialStatus.DISCARDED.storageValue,
        MaterialStatus.LOOSE.storageValue
    )

    /**
     * Same per-roll value as the old `estimateValueCents`:
     * `roundHalfUp(price × remaining ÷ weight)` in units of 1/10000 cent.
     * Roll weights <= 0 are skipped. Integer arithmetic only, so the SQL
     * aggregate `(unitPriceCents * remainingGrams * 20000 + unitWeightGrams) /
     * (2 * unitWeightGrams)` produces exactly these values.
     */
    fun scaledValueForRoll(unitPriceCents: Int, remainingGrams: Int, unitWeightGrams: Int): Long {
        if (unitWeightGrams <= 0) return 0L
        val numerator = unitPriceCents.toLong() * remainingGrams * 10_000L
        return (numerator * 2 + unitWeightGrams) / (2L * unitWeightGrams)
    }

    /** Final half-up rounding of the summed 1/10000-cent values to whole cents. */
    fun roundScaledToCents(scaledValueCents: Long): Long = (scaledValueCents + 5_000L) / 10_000L

    /** Groups storage key, byte-for-byte the format the old UI used for expansion state. */
    fun groupStorageKey(
        brandName: String,
        typeName: String,
        subtypeName: String,
        colorName: String,
        unitWeightGrams: Int
    ): String = buildString {
        listOf(brandName, typeName, subtypeName, colorName).forEach { name ->
            append(name.length).append(':').append(name)
        }
        append(unitWeightGrams)
    }

    /** Rolls that will be deleted but are hidden by the current search/status filter. */
    fun hiddenRollCount(totalRollCount: Int, matchingRollCount: Int): Int =
        (totalRollCount - matchingRollCount).coerceAtLeast(0)
}
