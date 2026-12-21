package com.materialmate.app.ui.consume

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.domain.MaterialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure JVM coverage for the bounded consume read model: pagination state,
 * stale-candidate hiding, immediate selected-roll fallback and the SQL-count
 * driven single-match transition. No Android/Room objects are involved.
 */
class ConsumeBoundedStateTest {

    private fun item(id: String, remaining: Int = 800, color: String = "红", status: MaterialStatus = MaterialStatus.IN_USE) =
        InventoryItemEntity(
            id = id,
            ticketNo = "261215-BAM-RD-PLA-Basic-$id",
            brandName = "拓竹",
            typeName = "PLA",
            subtypeName = "Basic",
            colorName = color,
            colorHex = "#E53935",
            colorHexes = "#E53935",
            unitWeightGrams = 1000,
            remainingGrams = remaining,
            unitPriceCents = 2500,
            inboundDate = "2026-12-15",
            note = "",
            status = status.storageValue,
            createdAt = 1
        )

    private fun roll(id: String, remaining: Int = 800, color: String = "红", spoolNumber: String? = null) =
        ConsumableRoll(
            item = item(id, remaining, color),
            spool = null,
            shortNumber = "#01",
            spoolNumber = spoolNumber
        )

    private val redPick = QuickPick(color = "红")
    private val bluePick = QuickPick(color = "蓝")

    private fun key(
        pick: QuickPick = redPick,
        open: Boolean = true,
        addRollId: String? = null,
        candidateLimit: Int = CANDIDATE_PAGE_SIZE,
        logLimit: Int = CONSUME_PAGE_SIZE,
        spoolLimit: Int = AVAILABLE_SPOOL_PAGE_SIZE
    ) = ConsumeQueryKey(pick, open, addRollId, candidateLimit, logLimit, spoolLimit)

    private fun snapshot(
        key: ConsumeQueryKey,
        candidates: List<ConsumableRoll> = emptyList(),
        total: Int = candidates.size,
        selected: ConsumableRoll? = null,
        logs: Int = 0,
        totalLogs: Int = logs,
        totalSpools: Int = 0,
        options: List<QuickOption> = emptyList()
    ) = ConsumeSnapshot(
        key = key,
        loaded = true,
        availableRollCount = 230,
        colorOptions = options,
        candidateTotal = total,
        candidates = candidates,
        selectedRoll = selected,
        consumptions = List(logs) { log -> consumptionRecord(log) },
        totalConsumeCount = totalLogs,
        availableSpools = emptyList(),
        availableSpoolTotal = totalSpools
    )

    private fun consumptionRecord(index: Int) = ConsumptionRecord(
        log = com.materialmate.app.data.local.entity.ConsumptionLogEntity(
            id = index.toLong() + 1,
            itemId = "item-$index",
            occurredAt = 1000L + index,
            kind = "CONSUME",
            gramsDelta = -50,
            remainingAfter = 950,
            unitWeightGrams = 1000,
            unitPriceCents = 2500,
            brandName = "拓竹",
            typeName = "PLA",
            subtypeName = "Basic",
            colorName = "红"
        ),
        item = null,
        spoolNumber = null,
        shortNumber = null,
        hexes = emptyList(),
        grams = 50,
        editable = false,
        uneditableReason = null
    )

    private fun state(
        snapshot: ConsumeSnapshot,
        draft: ConsumeDraft,
        limits: ConsumeLimits = ConsumeLimits(),
        runtime: ConsumeRuntime = ConsumeRuntime()
    ) = buildConsumeUiState(snapshot, draft, runtime, limits)

    @Test
    fun switchingFilterHidesOldCandidatesUntilTheMatchingSnapshotArrives() {
        val oldCandidates = listOf(roll("a"), roll("b"))
        val oldSnapshot = snapshot(
            key = key(pick = redPick),
            candidates = oldCandidates,
            total = 2,
            options = listOf(QuickOption("红", 2, listOf("#E53935")))
        )
        val draft = ConsumeDraft(addSheetOpen = true, pick = bluePick, pendingSingleMatch = true)

        val loading = state(oldSnapshot, draft)
        assertTrue(loading.candidatesLoading)
        assertTrue("old red candidates must not leak under a blue filter", loading.candidates.isEmpty())
        assertEquals(0, loading.candidateTotal)
        // Options may keep the previous frame for one refresh to avoid a flashing panel.
        assertEquals(listOf("红"), loading.colorOptions.map { it.label })

        val freshCandidates = listOf(roll("c", color = "蓝"))
        val freshSnapshot = snapshot(key = key(pick = bluePick), candidates = freshCandidates, total = 1)
        val ready = state(freshSnapshot, draft.copy(pendingSingleMatch = false))
        assertFalse(ready.candidatesLoading)
        assertEquals(listOf("c"), ready.candidates.map { it.item.id })
        assertEquals(1, ready.candidateTotal)
    }

    @Test
    fun candidatePaginationShowsLoadedPrefixAndTotalWithoutWaitingForTheNextPage() {
        val firstPage = List(CANDIDATE_PAGE_SIZE) { roll("r$it") }
        val firstSnapshot = snapshot(key = key(candidateLimit = 100), candidates = firstPage, total = 230)
        val draft = ConsumeDraft(addSheetOpen = true, pick = redPick)

        val first = state(firstSnapshot, draft)
        assertEquals(100, first.candidates.size)
        assertEquals(230, first.candidateTotal)
        assertTrue(first.hasMoreCandidates)
        assertFalse(first.loadingMoreCandidates)

        val loadingMore = state(firstSnapshot, draft, ConsumeLimits(candidates = 200))
        assertTrue(loadingMore.loadingMoreCandidates)
        assertEquals("previous page stays readable while loading more", 100, loadingMore.candidates.size)
        assertTrue(loadingMore.hasMoreCandidates)

        val secondPage = List(200) { roll("r$it") }
        val secondSnapshot = snapshot(key = key(candidateLimit = 200), candidates = secondPage, total = 230)
        val second = state(secondSnapshot, draft, ConsumeLimits(candidates = 200))
        assertFalse(second.loadingMoreCandidates)
        assertEquals(200, second.candidates.size)
        assertEquals("r0", second.candidates.first().item.id)
        assertTrue(second.hasMoreCandidates)

        val complete = snapshot(key = key(candidateLimit = 300), candidates = List(230) { roll("r$it") }, total = 230)
        val last = state(complete, draft, ConsumeLimits(candidates = 300))
        assertFalse(last.hasMoreCandidates)
        assertFalse(last.loadingMoreCandidates)
    }

    @Test
    fun uniqueMatchOnlyFiresAfterAFilterToggleAndIsArmedOnce() {
        val only = roll("only", remaining = 30)
        val armed = ConsumeDraft(addSheetOpen = true, pick = redPick, pendingSingleMatch = true)
        val selected = armed.afterCandidateLoad(key(), candidateTotal = 1, candidates = listOf(only))
        assertEquals("only", selected.addRollId)
        assertEquals("only", selected.pickedRoll?.item?.id)
        assertEquals("30", selected.addInput)
        assertFalse(selected.pendingSingleMatch)

        val multiple = armed.afterCandidateLoad(key(), candidateTotal = 2, candidates = listOf(roll("a"), roll("b")))
        assertNull(multiple.addRollId)
        assertFalse(multiple.pendingSingleMatch)

        // 「更换耗材」回到快速选择：条件仍唯一，但不会再次自动跳进数量步骤。
        val returned = selected.copy(addRollId = null, pickedRoll = null, addInput = "", pendingSingleMatch = false)
        val stayed = returned.afterCandidateLoad(key(), candidateTotal = 1, candidates = listOf(only))
        assertEquals(returned, stayed)

        // 已在数量步骤中时，即使迟到结果标记了 pending 也不会改写已选卷。
        val inAmount = selected.copy(pendingSingleMatch = true)
        assertEquals(inAmount, inAmount.afterCandidateLoad(key(), 1, listOf(only)))
        val closed = ConsumeDraft(addSheetOpen = false, pick = redPick, pendingSingleMatch = true)
        assertEquals(closed, closed.afterCandidateLoad(key(open = false), 1, listOf(only)))
        // 迟到的旧筛选结果不能命中当前筛选。
        assertEquals(armed, armed.afterCandidateLoad(key(pick = bluePick), 1, listOf(roll("blue", color = "蓝"))))
    }

    @Test
    fun selectedRollUsesFreshSnapshotButFallsBackToClickedRollImmediately() {
        val clicked = roll("a", remaining = 800)
        val refreshed = roll("a", remaining = 750)
        val draft = ConsumeDraft(addSheetOpen = true, pick = redPick, addRollId = "a", pickedRoll = clicked, addInput = "50")

        // The snapshot for the id has not come back yet (still the pick-step key): show the clicked row at once.
        val beforeRefresh = snapshot(key = key(addRollId = null), candidates = listOf(clicked), total = 1)
        assertEquals(800, state(beforeRefresh, draft).addSelected?.remainingGrams)

        val fresh = snapshot(key = key(addRollId = "a"), selected = refreshed)
        val afterRefresh = state(fresh, draft)
        assertEquals(750, afterRefresh.addSelected?.remainingGrams)
        assertEquals("50", afterRefresh.addInput)
        assertEquals(700, afterRefresh.remainingAfter)
        assertEquals("50", afterRefresh.consumeGrams?.toString())
    }

    @Test
    fun spoolAndLogPaginationExposeMoreFlagsAndLoadingState() {
        val key = key()
        val snap = snapshot(key = key, logs = 300, totalLogs = 700, totalSpools = 45)
            .copy(availableSpools = List(20) { spool(it) })

        val base = state(snap, ConsumeDraft())
        assertTrue(base.dataLoaded)
        // v5.2：一级菜单直接使用整页已加载记录，不再像 v4.3 那样只留 3 条。
        assertEquals(300, base.consumptions.size)
        assertTrue(base.hasMoreConsumptions)
        assertTrue(base.hasMoreAvailableSpools)
        assertFalse(base.loadingMoreSpools)
        assertFalse(base.loadingMoreConsumptions)

        val loadingMore = state(snap, ConsumeDraft(), ConsumeLimits(consumptions = 600, spools = 40))
        assertTrue(loadingMore.loadingMoreConsumptions)
        assertTrue(loadingMore.loadingMoreSpools)
        assertEquals("old log page stays visible while loading", 300, loadingMore.consumptions.size)
        assertEquals(20, loadingMore.availableSpools.size)

        val more = snap.copy(
            key = key.copy(logLimit = 600, spoolLimit = 40),
            consumptions = List(600) { consumptionRecord(it) },
            availableSpools = List(40) { spool(it) }
        )
        val loadedMore = state(more, ConsumeDraft(), ConsumeLimits(consumptions = 600, spools = 40))
        assertFalse(loadedMore.loadingMoreConsumptions)
        assertFalse(loadedMore.loadingMoreSpools)
        assertEquals(600, loadedMore.consumptions.size)
        assertEquals(40, loadedMore.availableSpools.size)
        assertTrue(loadedMore.hasMoreConsumptions)
        assertTrue(loadedMore.hasMoreAvailableSpools)
    }

    @Test
    fun initialSnapshotIsReportedAsNotLoadedInsteadOfAsEmptyData() {
        val initial = state(ConsumeSnapshot(), ConsumeDraft(addSheetOpen = true))
        assertFalse(initial.dataLoaded)
        assertTrue(initial.consumptions.isEmpty())
        assertEquals(0, initial.availableRollCount)
    }

    @Test
    fun closedSheetSnapshotKeepsMainListLoadedButMarksSheetDataUnloaded() {
        val closedSnapshot = snapshot(key = key(open = false), logs = 3, totalLogs = 5)
        val closed = state(closedSnapshot, ConsumeDraft(addSheetOpen = false))
        assertTrue(closed.dataLoaded)
        assertFalse(closed.sheetDataLoaded)
        assertEquals(3, closed.consumptions.size)

        val openSnapshot = snapshot(key = key(open = true), logs = 3, totalLogs = 5)
        val opening = state(openSnapshot, ConsumeDraft(addSheetOpen = true))
        assertTrue(opening.dataLoaded)
        assertTrue(opening.sheetDataLoaded)
    }

    @Test
    fun uiStateCarriesTodaysUsageFromTheDailyAggregateSnapshot() {
        val snap = snapshot(key = key()).copy(todayGrams = 135, todayCostCents = 420)
        val state = state(snap, ConsumeDraft())
        assertEquals(135L, state.todayGrams)
        assertEquals(420L, state.todayCostCents)
    }

    @Test
    fun rollRowCarriesJoinedSpoolNumberWithoutMaterialisingSpoolRecord() {
        val row = ConsumableRoll(item("a"), spool = null, shortNumber = "#01", spoolNumber = "BAM-007")
        assertEquals("BAM-007", row.spoolNumber)
        assertNull(row.spool)
        val legacy = ConsumableRoll(item("a"), null, "#01")
        assertNull(legacy.spoolNumber)
        assertEquals("#01", legacy.shortNumber)
    }

    @Test
    fun candidateHeadlineAndLoadMoreLabelsReportTotalAndLoadedCounts() {
        assertEquals("没有符合条件的耗材", candidateHeadline(0, 0))
        assertEquals("已匹配 1 卷耗材", candidateHeadline(1, 1))
        assertEquals("匹配 2 卷，点选一卷", candidateHeadline(2, 2))
        assertEquals("匹配 230 卷 · 已加载 100 卷，可继续加载更多", candidateHeadline(230, 100))
        assertEquals("加载更多候选（已加载 100 / 共 230 卷）", loadMoreCandidatesLabel(100, 230))
        assertEquals("已加载 20 / 共 45 个空闲料盘", loadMoreSpoolsLabel(20, 45))
    }

    private fun spool(index: Int) = com.materialmate.app.data.local.entity.SpoolRecord(
        spool = com.materialmate.app.data.local.entity.SpoolEntity(
            id = index.toLong() + 1,
            number = "TST-${index + 1}",
            typeId = 1,
            detachable = true
        ),
        typeName = "测试料盘",
        typeCode = "TST",
        materialTicketNo = null,
        materialStatus = null,
        materialRemainingGrams = null
    )
}
