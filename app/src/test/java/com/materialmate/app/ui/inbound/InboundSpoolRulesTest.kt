package com.materialmate.app.ui.inbound

import com.materialmate.app.data.repository.AvailableSpool
import com.materialmate.app.data.repository.AvailableSpoolPage
import com.materialmate.app.data.repository.InboundSpoolRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * JVM tests for the inbound picker's pure rules and bounded list state:
 * literal LIKE escaping, keyset page merging, refresh / load-more limits and
 * the exact "已加载 x / 共 y" footer copy.
 */
class InboundSpoolRulesTest {

    private fun spool(id: Long) = AvailableSpool(
        id = id,
        number = "TST-${id.toString().padStart(3, '0')}",
        typeName = "测试料盘",
        typeCode = "TST",
        detachable = true
    )

    @Test
    fun pageSizeMatchesInboundSpecAndStaysInTheTwentyToThirtyRange() {
        assertEquals(25, InboundSpoolRules.PAGE_SIZE)
        assertTrue(InboundSpoolRules.PAGE_SIZE in 20..30)
        assertEquals(99, InboundSpoolRules.MAX_BATCH_ROLLS)
    }

    @Test
    fun queryIsTrimmedAndBlankMeansNoFilter() {
        assertNull(InboundSpoolRules.normalizeQuery(""))
        assertNull(InboundSpoolRules.normalizeQuery("   \t"))
        assertNull(InboundSpoolRules.likePattern(""))
        assertNull(InboundSpoolRules.likePattern("  "))
        assertEquals("TST-001", InboundSpoolRules.normalizeQuery("  TST-001 "))
        assertEquals("%TST-001%", InboundSpoolRules.likePattern("  TST-001 "))
        assertEquals("树莓红", InboundSpoolRules.normalizeQuery("树莓红"))
    }

    @Test
    fun likeWildcardsAndEscapeCharacterAreMatchedLiterally() {
        // '!' must be escaped first so it does not double-escape the wildcard escapes.
        assertEquals("100!%!_!!", InboundSpoolRules.escapeLike("100%_!"))
        assertEquals("%100!%!_!!%", InboundSpoolRules.likePattern("100%_!"))
        assertEquals("%!%%", InboundSpoolRules.likePattern("%"))
        assertEquals("%!_%", InboundSpoolRules.likePattern("_"))
        assertEquals("%!!%", InboundSpoolRules.likePattern("!"))
        // Plain text is unchanged.
        assertEquals("%PLA%", InboundSpoolRules.likePattern("PLA"))
        assertEquals("%SPC-001%", InboundSpoolRules.likePattern("SPC-001"))
    }

    @Test
    fun appendingAPageKeepsOrderAndSkipsAlreadyLoadedIds() {
        data class Row(val id: Long)
        val existing = listOf(Row(9), Row(8), Row(7))
        val next = listOf(Row(7), Row(6), Row(5), Row(6), Row(4))
        assertEquals(
            listOf(9L, 8L, 7L, 6L, 5L, 4L),
            InboundSpoolRules.appendDistinct(existing, next) { it.id }.map { it.id }
        )
        assertEquals(existing, InboundSpoolRules.appendDistinct(existing, emptyList<Row>()) { it.id })
        assertEquals(emptyList<Row>(), InboundSpoolRules.appendDistinct(emptyList(), emptyList<Row>()) { it.id })
    }

    @Test
    fun refreshReloadsAtLeastOnePageAndKeepsTheLoadedWindow() {
        assertEquals(25, InboundSpoolRules.refreshLimit(0))
        assertEquals(25, InboundSpoolRules.refreshLimit(10))
        assertEquals(25, InboundSpoolRules.refreshLimit(25))
        assertEquals(30, InboundSpoolRules.refreshLimit(30))
        assertEquals(50, InboundSpoolRules.refreshLimit(50))
        assertEquals(75, InboundSpoolRules.refreshLimit(75))
    }

    @Test
    fun bulkAssignmentMayFetchWholeBatchBeyondOnePage() {
        assertEquals(0, InboundSpoolRules.assignmentFetchLimit(-5))
        assertEquals(0, InboundSpoolRules.assignmentFetchLimit(0))
        assertEquals(30, InboundSpoolRules.assignmentFetchLimit(30))
        assertEquals(99, InboundSpoolRules.assignmentFetchLimit(99))
        assertEquals(99, InboundSpoolRules.assignmentFetchLimit(150))
        assertTrue(InboundSpoolRules.assignmentFetchLimit(30) > InboundSpoolRules.PAGE_SIZE)
    }

    @Test
    fun loadMoreIsOnlyAllowedWhenSqlCountProvesMoreRowsExist() {
        assertFalse(InboundSpoolRules.canLoadMore(loaded = false, loading = false, loadingMore = false, loadedCount = 25, total = 63))
        assertFalse(InboundSpoolRules.canLoadMore(loaded = true, loading = true, loadingMore = false, loadedCount = 25, total = 63))
        assertFalse(InboundSpoolRules.canLoadMore(loaded = true, loading = false, loadingMore = true, loadedCount = 25, total = 63))
        assertFalse(InboundSpoolRules.canLoadMore(loaded = true, loading = false, loadingMore = false, loadedCount = 0, total = 0))
        assertFalse(InboundSpoolRules.canLoadMore(loaded = true, loading = false, loadingMore = false, loadedCount = 63, total = 63))
        assertTrue(InboundSpoolRules.canLoadMore(loaded = true, loading = false, loadingMore = false, loadedCount = 25, total = 63))
        assertTrue(InboundSpoolRules.canLoadMore(loaded = true, loading = false, loadingMore = false, loadedCount = 50, total = 63))
    }

    @Test
    fun footerCopyShowsLoadedAndTotalCounts() {
        assertEquals("已加载 25 / 共 63 个可用料盘", InboundSpoolRules.loadedSummary(25, 63))
        assertEquals("已加载 0 / 共 0 个可用料盘", InboundSpoolRules.loadedSummary(0, 0))
        assertEquals("已加载 26 / 共 26 个可用料盘", InboundSpoolRules.loadedSummary(26, 26))
    }

    @Test
    fun firstPageThenLoadMoreAppendsWithoutDuplicatesUntilTotalIsReached() {
        val initial = InboundAvailableSpools()
        assertFalse(initial.loaded)
        assertFalse(initial.hasMore)
        assertFalse(initial.loading)

        val searching = initial.startQuery("TST")
        assertEquals("TST", searching.query)
        assertTrue(searching.loading)
        assertFalse(searching.loaded)
        assertFalse(searching.hasMore)
        assertTrue(searching.spools.isEmpty())

        val first = searching.firstPageLoaded(
            AvailableSpoolPage(spools = (1L..25L).map { spool(it) }, totalCount = 28),
            forQuery = "TST"
        )
        assertTrue(first.loaded)
        assertFalse(first.loading)
        assertTrue(first.hasMore)
        assertEquals(25, first.spools.size)
        assertEquals("已加载 25 / 共 28 个可用料盘", first.summary)

        // The next keyset page overlaps by one row (already displayed id 25) plus two new rows.
        val loadingMore = first.copy(loadingMore = true)
        assertFalse(InboundSpoolRules.canLoadMore(true, false, loadingMore.loadingMore, 25, 28))
        val second = loadingMore.moreLoaded(
            AvailableSpoolPage(spools = listOf(spool(25), spool(26), spool(27), spool(28)), totalCount = 28)
        )
        assertEquals((1L..28L).toList(), second.spools.map { it.id })
        assertEquals(28, second.total)
        assertFalse(second.loadingMore)
        assertFalse(second.hasMore)
        assertEquals("已加载 28 / 共 28 个可用料盘", second.summary)

        // A reload after a revision replaces the loaded prefix with fresh SQL rows/count.
        val refreshed = second.refreshed(
            AvailableSpoolPage(spools = (2L..28L).map { spool(it) }, totalCount = 27)
        )
        assertEquals((2L..28L).toList(), refreshed.spools.map { it.id })
        assertEquals(27, refreshed.total)
        assertFalse(refreshed.hasMore)
        assertTrue(refreshed.loaded)

        // Editing the query clears rows of the old result immediately.
        val changed = refreshed.startQuery("PLA")
        assertEquals("PLA", changed.query)
        assertTrue(changed.spools.isEmpty())
        assertEquals(0, changed.total)
        assertTrue(changed.loading)
        assertFalse(changed.loaded)
        assertFalse(changed.failed)
    }

    @Test
    fun refreshUpdatesTotalEvenWhenRowsDisappearOrAppearAtTheTop() {
        val loaded = InboundAvailableSpools().firstPageLoaded(
            AvailableSpoolPage((10L..34L).map { spool(it) }, totalCount = 40),
            forQuery = ""
        )
        assertEquals(40, loaded.total)
        assertTrue(loaded.hasMore)

        // A spool left the available set externally; refreshed prefix now has 24 rows and total 39.
        val shrunk = loaded.refreshed(AvailableSpoolPage((11L..34L).map { spool(it) }, totalCount = 39))
        assertEquals(24, shrunk.spools.size)
        assertEquals(39, shrunk.total)
        assertTrue(shrunk.hasMore)
        assertEquals("已加载 24 / 共 39 个可用料盘", shrunk.summary)

        // A newly released spool has the highest id and shifts into the refreshed prefix.
        val grown = shrunk.refreshed(AvailableSpoolPage((35L downTo 11L).map { spool(it) }, totalCount = 40))
        assertEquals(35L, grown.spools.first().id)
        assertEquals(25, grown.spools.size)
        assertEquals(40, grown.total)
        assertTrue(grown.hasMore)
    }

    @Test
    fun failuresNeverDiscardRowsAlreadyLoadedButMarkAnEmptyPickerAsFailed() {
        val loaded = InboundAvailableSpools().firstPageLoaded(
            AvailableSpoolPage(spools = listOf(spool(3), spool(2)), totalCount = 2),
            forQuery = ""
        )
        val failedRefresh = loaded.copy(loadingMore = true).failed()
        assertEquals(listOf(3L, 2L), failedRefresh.spools.map { it.id })
        assertFalse(failedRefresh.failed)
        assertFalse(failedRefresh.loading)
        assertFalse(failedRefresh.loadingMore)
        assertTrue(failedRefresh.loaded)

        val failedInitial = InboundAvailableSpools().startQuery("x").failed()
        assertTrue(failedInitial.failed)
        assertFalse(failedInitial.loading)
        assertFalse(failedInitial.loaded)
        assertTrue(failedInitial.spools.isEmpty())
    }
}
