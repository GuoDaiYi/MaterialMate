package com.materialmate.app.data.repository

import android.database.Cursor
import androidx.room.InvalidationTracker
import com.materialmate.app.data.local.AppDatabase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.withContext

/**
 * Lightweight projection of one idle, non-exhausted spool for the inbound page.
 *
 * The inbound form never holds a full `SpoolRecord`: a page of these options is
 * enough for the "已有空盘" picker, and a map of them is kept for the spools
 * that are already assigned to rolls in the current draft.
 */
data class AvailableSpool(
    val id: Long,
    val number: String,
    val typeName: String,
    val typeCode: String,
    val detachable: Boolean
) {
    /** Same text the old `SpoolRecord.displayName` produced. */
    val displayName: String get() = "$number · $typeName"
}

/** One keyset page of the inbound available-spool query plus its total match count. */
data class AvailableSpoolPage(
    val spools: List<AvailableSpool>,
    val totalCount: Int
)

/**
 * Pure paging / search / formatting rules of the inbound available-spool list.
 *
 * Kept free of Android types so the JVM unit tests can pin the exact contract
 * that [InboundQueryRepository]'s SQL implements.
 */
object InboundSpoolRules {
    /** First page and every "加载更多可用料盘" page of the picker. */
    const val PAGE_SIZE = 25

    /** Inbound batches are bounded by 99 rolls (same limit as the rolls field). */
    const val MAX_BATCH_ROLLS = 99

    /** Same maximum length the old in-picker search field allowed. */
    const val QUERY_MAX_LENGTH = 50

    /** Escape character used in `LIKE ... ESCAPE '!'`, matching the rest of the app. */
    const val LIKE_ESCAPE = '!'

    private const val SQLITE_ID_CHUNK = 500

    internal val idChunkSize: Int get() = SQLITE_ID_CHUNK

    /** Trims surrounding blanks; a blank query means "no search filter". */
    fun normalizeQuery(raw: String): String? = raw.trim().ifEmpty { null }

    /** Escapes LIKE wildcards so user input is matched literally (`%`, `_` and `!`). */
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

    /** Literal `%term%` pattern for SQLite `LIKE ? ESCAPE '!'`, or null for a blank query. */
    fun likePattern(rawQuery: String): String? =
        normalizeQuery(rawQuery)?.let { "%" + escapeLike(it) + "%" }

    /**
     * Rows to reload after a data revision: the already-loaded prefix stays
     * loaded (at least one page), so new writes shift into view without
     * collapsing the user's "load more" progress.
     */
    fun refreshLimit(loadedCount: Int): Int = maxOf(loadedCount, PAGE_SIZE)

    /** How many candidates a bulk caller may fetch for [needed] rolls. */
    fun assignmentFetchLimit(needed: Int): Int = needed.coerceIn(0, MAX_BATCH_ROLLS)

    /** Appends [next] after [existing] while skipping ids already present (keeps order). */
    fun <T> appendDistinct(existing: List<T>, next: List<T>, id: (T) -> Long): List<T> {
        if (next.isEmpty()) return existing
        val known = existing.mapTo(HashSet(existing.size)) { id(it) }
        val merged = ArrayList<T>(existing.size + next.size)
        merged.addAll(existing)
        for (row in next) {
            if (known.add(id(row))) merged.add(row)
        }
        return merged
    }

    /** Whether the "加载更多可用料盘" entry may load another keyset page right now. */
    fun canLoadMore(
        loaded: Boolean,
        loading: Boolean,
        loadingMore: Boolean,
        loadedCount: Int,
        total: Int
    ): Boolean = loaded && !loading && !loadingMore && loadedCount > 0 && loadedCount < total

    /** Footer copy shown in the picker. */
    fun loadedSummary(loaded: Int, total: Int): String =
        "已加载 $loaded / 共 $total 个可用料盘"
}

/**
 * Bounded read model for the inbound page's optional spool picker.
 *
 * The inbound form used to observe `SpoolRepository.spools` (every spool row)
 * and filter idle ones in memory. This repository replaces that with keyset
 * pages over idle, non-exhausted spools only:
 *  - `s.itemId IS NULL AND s.exhausted = 0` is exactly `SpoolRecord.isAvailable`;
 *  - newest first (`s.id DESC`), with `s.id < afterId` as the cursor so pages
 *    never overlap or skip;
 *  - search matches the old display name `number · typeName` or the type code,
 *    with `%` / `_` / `!` escaped and bound as parameters (never concatenated);
 *  - `data_revision` (spool/spool_type/spool_sequence triggers) is the refresh
 *    signal, with Room's spool-table invalidation as a second safety net.
 *
 * Raw SQL runs on [Dispatchers.IO] against the Room-owned readable database and
 * only materialises the requested page, a COUNT, or the handful of spool rows
 * referenced by the draft. It adds no schema and never touches inventory rows.
 */
class InboundQueryRepository(private val database: AppDatabase) {

    /**
     * Change signal for the inbound read model. The single-row `data_revision`
     * counter is bumped by SQLite triggers on spool/spool_type/spool_sequence
     * writes; the invalidation tracker additionally watches those tables.
     */
    fun observeChanges(): Flow<Unit> = merge(
        database.statsDao().observeRevision().map { },
        spoolInvalidationSignals()
    )

    private fun spoolInvalidationSignals(): Flow<Unit> = callbackFlow {
        val observer = object : InvalidationTracker.Observer("spool", "spool_type", "spool_sequence") {
            override fun onInvalidated(tables: Set<String>) {
                trySend(Unit)
            }
        }
        database.invalidationTracker.addObserver(observer)
        awaitClose { database.invalidationTracker.removeObserver(observer) }
    }

    /**
     * One keyset page of idle, non-exhausted spools matching [query], plus the
     * total number of spools matching that same query.
     *
     * @param query raw text typed by the user (trimmed, matched literally)
     * @param afterId id of the last row already loaded; null starts at page one
     * @param limit maximum rows returned (the caller passes [InboundSpoolRules.PAGE_SIZE])
     */
    suspend fun availableSpoolPage(
        query: String,
        afterId: Long?,
        limit: Int
    ): AvailableSpoolPage {
        val pattern = InboundSpoolRules.likePattern(query)
        val filter = StringBuilder(AVAILABLE_WHERE)
        val filterArgs = ArrayList<Any>(2)
        if (pattern != null) {
            // Same predicate as the old in-memory `displayName.contains(term) || typeCode.contains(term)`.
            filter.append(" AND ((s.number || ' · ' || t.name) LIKE ? ESCAPE '!' OR t.code LIKE ? ESCAPE '!')")
            filterArgs.add(pattern)
            filterArgs.add(pattern)
        }
        val total = count("SELECT COUNT(*) $SPOOL_SOURCE WHERE $filter", filterArgs.toTypedArray())
        if (limit <= 0 || total == 0) return AvailableSpoolPage(emptyList(), total)

        val pageFilter = StringBuilder(filter)
        val pageArgs = ArrayList<Any>(filterArgs.size + 2)
        pageArgs.addAll(filterArgs)
        if (afterId != null) {
            pageFilter.append(" AND s.id < ?")
            pageArgs.add(afterId)
        }
        pageArgs.add(limit)
        val sql = "SELECT $SPOOL_COLUMNS $SPOOL_SOURCE WHERE $pageFilter ORDER BY s.id DESC LIMIT ?"
        val rows = query(sql, pageArgs.toTypedArray()) { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toAvailableSpool())
            }
        }
        return AvailableSpoolPage(rows, total)
    }

    /**
     * Fresh state of the given spool ids, limited to those that are still idle
     * and not exhausted. Ids that are bound, exhausted or deleted are simply
     * absent from the result, which lets the form mark those assignments stale.
     */
    suspend fun availableSpoolsByIds(ids: Collection<Long>): List<AvailableSpool> {
        val wanted = ids.toSet().filter { it > 0L }
        if (wanted.isEmpty()) return emptyList()
        return wanted.chunked(InboundSpoolRules.idChunkSize).flatMap { chunk ->
            val placeholders = chunk.joinToString(separator = ",") { "?" }
            val sql = "SELECT $SPOOL_COLUMNS $SPOOL_SOURCE WHERE $AVAILABLE_WHERE AND s.id IN ($placeholders)"
            query(sql, chunk.toTypedArray()) { cursor ->
                buildList {
                    while (cursor.moveToNext()) add(cursor.toAvailableSpool())
                }
            }
        }
    }

    /**
     * The newest [needed] idle spools in one query for callers that fill a whole
     * inbound batch at once. Deliberately not capped at [InboundSpoolRules.PAGE_SIZE]:
     * a 30-spool batch must receive 30 candidates, not one 25-row page. The result
     * is still only a proposal — [InventoryRepository.addBatch] re-validates every
     * assignment atomically inside its write transaction.
     */
    suspend fun availableSpoolsForAssignment(needed: Int): List<AvailableSpool> {
        val limit = InboundSpoolRules.assignmentFetchLimit(needed)
        if (limit <= 0) return emptyList()
        val sql = "SELECT $SPOOL_COLUMNS $SPOOL_SOURCE WHERE $AVAILABLE_WHERE ORDER BY s.id DESC LIMIT ?"
        return query(sql, arrayOf(limit)) { cursor ->
            buildList {
                while (cursor.moveToNext()) add(cursor.toAvailableSpool())
            }
        }
    }

    private suspend fun <T> query(
        sql: String,
        args: Array<out Any?> = emptyArray(),
        read: (Cursor) -> T
    ): T = withContext(Dispatchers.IO) {
        database.openHelper.readableDatabase.query(sql, args).use(read)
    }

    private suspend fun count(sql: String, args: Array<out Any?> = emptyArray()): Int =
        query(sql, args) { cursor -> if (cursor.moveToFirst()) cursor.getInt(0) else 0 }

    private fun Cursor.toAvailableSpool(): AvailableSpool = AvailableSpool(
        id = getLong(getColumnIndexOrThrow("id")),
        number = getString(getColumnIndexOrThrow("number")) ?: "",
        typeName = getString(getColumnIndexOrThrow("typeName")) ?: "",
        typeCode = getString(getColumnIndexOrThrow("typeCode")) ?: "",
        detachable = getInt(getColumnIndexOrThrow("detachable")) != 0
    )

    private companion object {
        /** `SpoolRecord.isAvailable`: unbound and not exhausted. */
        const val AVAILABLE_WHERE = "s.itemId IS NULL AND s.exhausted = 0"

        const val SPOOL_SOURCE = "FROM spool s JOIN spool_type t ON t.id = s.typeId"

        /** Explicit columns so the mapping only depends on the existing schema. */
        const val SPOOL_COLUMNS =
            "s.id AS id, s.number AS number, t.name AS typeName, t.code AS typeCode, " +
                "s.detachable AS detachable"
    }
}
