package com.materialmate.app.ui.inbound

import com.materialmate.app.data.repository.AvailableSpool
import com.materialmate.app.data.repository.AvailableSpoolPage
import com.materialmate.app.data.repository.InboundSpoolRules

/**
 * Bounded state of the inbound page's "已有空盘" picker.
 *
 * Only the pages the user actually loaded (first page = 25 rows, every
 * "加载更多可用料盘" adds another 25-row keyset page) live in memory. [total]
 * is the SQL COUNT for the active [query], so [hasMore] never guesses from a
 * page being non-empty.
 */
data class InboundAvailableSpools(
    val spools: List<AvailableSpool> = emptyList(),
    val total: Int = 0,
    val query: String = "",
    val loading: Boolean = false,
    val loadingMore: Boolean = false,
    val loaded: Boolean = false,
    val failed: Boolean = false
) {
    /** True only when a page beyond the already loaded rows is known to exist. */
    val hasMore: Boolean get() = loaded && spools.size < total

    /** e.g. "已加载 25 / 共 63 个可用料盘". */
    val summary: String get() = InboundSpoolRules.loadedSummary(spools.size, total)

    /** Search text changed: drop rows of the previous query and wait for the new first page. */
    fun startQuery(newQuery: String): InboundAvailableSpools = copy(
        spools = emptyList(),
        total = 0,
        query = newQuery,
        loading = true,
        loadingMore = false,
        loaded = false,
        failed = false
    )

    /** First page (or a revision refresh of the loaded prefix) for [forQuery] arrived. */
    fun firstPageLoaded(page: AvailableSpoolPage, forQuery: String): InboundAvailableSpools = copy(
        spools = page.spools,
        total = page.totalCount,
        query = forQuery,
        loading = false,
        loadingMore = false,
        loaded = true,
        failed = false
    )

    /** A keyset "load more" page arrived; ids already present are never duplicated. */
    fun moreLoaded(page: AvailableSpoolPage): InboundAvailableSpools = copy(
        spools = InboundSpoolRules.appendDistinct(spools, page.spools) { it.id },
        total = page.totalCount,
        loading = false,
        loadingMore = false,
        loaded = true,
        failed = false
    )

    /** A revision refresh of the loaded prefix finished. */
    fun refreshed(page: AvailableSpoolPage): InboundAvailableSpools = copy(
        spools = page.spools,
        total = page.totalCount,
        loading = false,
        loadingMore = false,
        loaded = true,
        failed = false
    )

    /** A failed load never discards already loaded rows; it only records the error for an empty picker. */
    fun failed(): InboundAvailableSpools = copy(
        loading = false,
        loadingMore = false,
        failed = !loaded
    )
}
