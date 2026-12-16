package com.materialmate.app.domain

import com.materialmate.app.data.local.entity.InventoryItemEntity
import com.materialmate.app.ui.inventory.GroupDeletionPlan
import com.materialmate.app.ui.inventory.InventoryGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.random.Random

/**
 * JVM coverage for the pure rules behind the v5.1 bounded inventory read path:
 * literal search normalization, status matching, value rounding, keyset paging
 * and the filter-independent deletion scope model.
 */
class InventoryQueryRulesTest {

    // ---------------------------------------------------------------------
    // Search normalization + LIKE escaping
    // ---------------------------------------------------------------------

    @Test
    fun searchTermKeepsOldTrimAndHashShortcutSemantics() {
        assertEquals("abc", InventoryQueryRules.normalizeSearchTerm("  abc  "))
        assertEquals("abc", InventoryQueryRules.normalizeSearchTerm("#abc"))
        assertEquals("abc", InventoryQueryRules.normalizeSearchTerm("  #abc "))
        // Only a single leading '#' is dropped; inner '#' stays literal.
        assertEquals("a#b", InventoryQueryRules.normalizeSearchTerm("#a#b"))
        // The remainder is not trimmed again: "#  red" searched for "  red" before and still does.
        assertEquals("  red", InventoryQueryRules.normalizeSearchTerm("#  red"))
        assertNull(InventoryQueryRules.normalizeSearchTerm(""))
        assertNull(InventoryQueryRules.normalizeSearchTerm("   "))
        assertNull(InventoryQueryRules.normalizeSearchTerm("#"))
        assertNull(InventoryQueryRules.normalizeSearchTerm("  #  ".trim()))

        assertNull(InventoryQueryRules.normalizeSpoolSearchTerm("   "))
        assertEquals("BAM-001", InventoryQueryRules.normalizeSpoolSearchTerm("  BAM-001 "))
        assertEquals("#01", InventoryQueryRules.normalizeSpoolSearchTerm("#01"))
    }

    @Test
    fun likeWildcardsAreMatchedLiterally() {
        assertEquals("50!%!%!%", InventoryQueryRules.escapeLike("50%%%"))
        assertEquals("50!%", InventoryQueryRules.escapeLike("50%"))
        assertEquals("a!_b", InventoryQueryRules.escapeLike("a_b"))
        assertEquals("a!!b", InventoryQueryRules.escapeLike("a!b"))
        assertEquals("!!!%!_!!", InventoryQueryRules.escapeLike("!%_!"))
        assertEquals("100!% 纯", InventoryQueryRules.escapeLike("100% 纯"))
        assertEquals("%50!%!_!!%", InventoryQueryRules.likePattern("50%_!"))
        assertEquals("%红%", InventoryQueryRules.likePattern("红"))
        assertEquals("%%", InventoryQueryRules.likePattern(""))

        // Non-wildcard characters are untouched (including quote characters; they are bound parameters).
        assertEquals("O'Brien'; DROP TABLE x;--", InventoryQueryRules.escapeLike("O'Brien'; DROP TABLE x;--"))
    }

    @Test
    fun criteriaCarriesSqlReadyStatusAndPattern() {
        val active = InventoryCriteria(rawQuery = "  #BAM-01 ", status = MaterialStatus.IN_USE)
        assertEquals("BAM-01", active.term)
        assertEquals("%BAM-01%", active.searchPattern)
        assertEquals("IN_USE", active.statusFilter)
        assertTrue(active.searching)

        val all = InventoryCriteria(rawQuery = " # ", status = null)
        assertNull(all.term)
        assertNull(all.searchPattern)
        assertNull(all.statusFilter)
        assertFalse(all.searching)

        val discarded = InventoryCriteria(rawQuery = "x", status = MaterialStatus.DISCARDED)
        assertEquals("DISCARDED", discarded.statusFilter)
        assertEquals("%x%", discarded.searchPattern)
    }

    // ---------------------------------------------------------------------
    // Status semantics (same as MaterialStatus.fromStorage)
    // ---------------------------------------------------------------------

    @Test
    fun statusMatchingFollowsFromStorageIncludingLegacyInStock() {
        // Legacy IN_STOCK and unknown values are displayed as IN_USE, so an
        // IN_USE filter must include them; every other filter is an exact match.
        assertTrue(InventoryQueryRules.statusMatches("IN_STOCK", MaterialStatus.IN_USE))
        assertTrue(InventoryQueryRules.statusMatches("IN_USE", MaterialStatus.IN_USE))
        assertTrue(InventoryQueryRules.statusMatches("SOMETHING_OLD", MaterialStatus.IN_USE))
        assertFalse(InventoryQueryRules.statusMatches("UNOPENED", MaterialStatus.IN_USE))
        assertFalse(InventoryQueryRules.statusMatches("USED_UP", MaterialStatus.IN_USE))
        assertFalse(InventoryQueryRules.statusMatches("DISCARDED", MaterialStatus.IN_USE))
        assertFalse(InventoryQueryRules.statusMatches("LOOSE", MaterialStatus.IN_USE))

        for (status in MaterialStatus.entries) {
            assertTrue(InventoryQueryRules.statusMatches(status.storageValue, status))
            assertTrue(InventoryQueryRules.statusMatches(status.storageValue, null))
            for (other in MaterialStatus.entries) {
                if (other == status) continue
                // Unknown storage values only ever map to IN_USE; known ones are exact.
                val expected = MaterialStatus.fromStorage(status.storageValue) == other
                assertEquals(expected, InventoryQueryRules.statusMatches(status.storageValue, other))
            }
        }

        // The SQL predicate's NOT IN list must be exactly the four non-IN_USE states.
        assertEquals(
            setOf("UNOPENED", "USED_UP", "DISCARDED", "LOOSE"),
            InventoryQueryRules.nonInUseStorageValues.toSet()
        )
        assertEquals(4, InventoryQueryRules.nonInUseStorageValues.size)
    }

    // ---------------------------------------------------------------------
    // Value estimation: must match the old per-roll 4-decimal half-up formula to the cent
    // ---------------------------------------------------------------------

    private fun referenceEstimateCents(rolls: List<Triple<Int, Int, Int>>): Long {
        var total = BigDecimal.ZERO
        for ((price, remaining, weight) in rolls) {
            if (weight <= 0) continue
            val value = BigDecimal(price).multiply(BigDecimal(remaining))
                .divide(BigDecimal(weight), 4, RoundingMode.HALF_UP)
            total = total.add(value)
        }
        return total.setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    private fun rulesEstimateCents(rolls: List<Triple<Int, Int, Int>>): Long {
        var scaled = 0L
        for ((price, remaining, weight) in rolls) {
            scaled += InventoryQueryRules.scaledValueForRoll(price, remaining, weight)
        }
        return InventoryQueryRules.roundScaledToCents(scaled)
    }

    @Test
    fun singleRollRoundingIsHalfUpAtTheFourthDecimal() {
        // 2500 cents for a full 1000 g roll → 2500 cents (25,000,000 scaled units).
        assertEquals(25_000_000L, InventoryQueryRules.scaledValueForRoll(2500, 1000, 1000))
        assertEquals(2500L, InventoryQueryRules.roundScaledToCents(25_000_000L))

        // 1 cent × 500 g / 1000 g = 0.5 cent → half-up to 1 cent (not banker's rounding).
        assertEquals(5000L, InventoryQueryRules.scaledValueForRoll(1, 500, 1000))
        assertEquals(1L, InventoryQueryRules.roundScaledToCents(5000L))

        // 1 cent × 499 g / 1000 g = 0.499 cent → 0 cent.
        assertEquals(4990L, InventoryQueryRules.scaledValueForRoll(1, 499, 1000))
        assertEquals(0L, InventoryQueryRules.roundScaledToCents(4990L))

        // Non-positive roll weight is skipped entirely (old code's `continue`).
        assertEquals(0L, InventoryQueryRules.scaledValueForRoll(2500, 1000, 0))
        assertEquals(0L, InventoryQueryRules.scaledValueForRoll(2500, 1000, -10))
    }

    @Test
    fun valueRoundsTheSumOfPerRollValuesNotEachRollToCents() {
        // Two rolls each worth 0.25 cent: per-roll-to-cents would yield 0, the old
        // formula sums the 4-decimal values first (0.5) and then rounds half-up to 1.
        val rolls = listOf(Triple(1, 250, 1000), Triple(1, 250, 1000))
        assertEquals(2500L, InventoryQueryRules.scaledValueForRoll(1, 250, 1000))
        assertEquals(1L, rulesEstimateCents(rolls))
        assertEquals(referenceEstimateCents(rolls), rulesEstimateCents(rolls))
    }

    @Test
    fun integerEstimateAgreesWithBigDecimalReferenceOnRandomRolls() {
        val random = Random(20261216)
        val weights = intArrayOf(0, -5, 1, 200, 500, 1000, 2000, 750)
        repeat(40) { round ->
            val rolls = List(1 + random.nextInt(60)) {
                Triple(
                    random.nextInt(0, 100_000),
                    random.nextInt(0, 5000),
                    weights[random.nextInt(weights.size)]
                )
            }
            val expected = referenceEstimateCents(rolls)
            val actual = rulesEstimateCents(rolls)
            assertEquals("round $round", expected, actual)
            assertTrue(actual >= 0L)
        }
        // Empty stock is worth zero, not an error.
        assertEquals(0L, rulesEstimateCents(emptyList()))
        // All zero-weight rolls contribute nothing, matching the old skip.
        assertEquals(0L, rulesEstimateCents(listOf(Triple(9999, 999, 0))))
    }

    // ---------------------------------------------------------------------
    // Keyset paging: no offsets, no duplicates, no gaps
    // ---------------------------------------------------------------------

    private fun sampleGroups(): List<InventoryGroupKey> {
        val brands = listOf("", "A", "B", "拓竹", "a", "A/B")
        val types = listOf("PLA", "PETG", "PLA")
        val subtypes = listOf("", "Basic", "Matte")
        val colors = listOf("白", "黑", "透明", "红/金")
        val weights = listOf(500, 1000, 2000)
        val result = ArrayList<InventoryGroupKey>()
        outer@ for (brand in brands) for (type in types) for (sub in subtypes) for (color in colors) {
            for (weight in weights) {
                result += InventoryGroupKey(brand, type, sub, color, weight)
                if (result.size >= 61) break@outer
            }
        }
        return result
    }

    @Test
    fun groupKeysetPagesCoverEveryGroupExactlyOnce() {
        val all = sampleGroups().sortedWith(InventoryPaging.GROUP_ORDER)
        assertEquals(61, all.size)
        assertEquals(all, all.distinct())
        // Different tuples must never share an expansion/storage key.
        assertEquals(all.size, all.map { it.storageKey }.toSet().size)

        val collected = ArrayList<InventoryGroupKey>()
        var after: InventoryGroupKey? = null
        var pages = 0
        while (true) {
            val page = InventoryPaging.pageOfGroups(all, after, InventoryQueryRules.GROUP_PAGE_SIZE)
            pages++
            assertTrue(page.size <= InventoryQueryRules.GROUP_PAGE_SIZE)
            if (page.isEmpty()) break
            if (after != null) {
                assertTrue(InventoryPaging.GROUP_ORDER.compare(page.first(), after!!) > 0)
            }
            collected += page
            after = page.last()
            if (page.size < InventoryQueryRules.GROUP_PAGE_SIZE) break
        }
        assertEquals(61, collected.size)
        assertEquals(all, collected)
        assertEquals(4, pages) // 16 + 16 + 16 + 13
        assertEquals(61, collected.toSet().size)

        // Starting mid-list with a cursor (refresh after the first group was deleted) works too.
        val afterDeleted = all.drop(1)
        val next = InventoryPaging.pageOfGroups(afterDeleted, null, InventoryQueryRules.GROUP_PAGE_SIZE)
        assertEquals(16, next.size)
        assertEquals(afterDeleted.take(16), next)
    }

    private fun sampleRollCursors(): List<RollCursor> {
        val result = ArrayList<RollCursor>()
        // Deliberate createdAt ties (same millisecond), ids are unique.
        for (i in 0 until 205) {
            val createdAt = 1_700_000_000_000L + (i / 3) * 10
            result += RollCursor(createdAt, "roll-${(i * 37) % 205}-$i")
        }
        return result
    }

    @Test
    fun rollKeysetPagesCoverEveryRollExactlyOnceIncludingCreatedAtTies() {
        val all = sampleRollCursors().sortedWith(InventoryPaging.ROLL_ORDER)
        assertEquals(205, all.size)
        assertEquals(all.size, all.distinct().size)
        assertTrue(all.zipWithNext().any { (a, b) -> a.createdAt == b.createdAt }) // ties exist

        val collected = ArrayList<RollCursor>()
        var after: RollCursor? = null
        var pages = 0
        while (true) {
            val page = InventoryPaging.pageOfRolls(all, after, InventoryQueryRules.ROLL_PAGE_SIZE)
            pages++
            if (page.isEmpty()) break
            if (after != null) {
                assertTrue(InventoryPaging.ROLL_ORDER.compare(page.first(), after!!) > 0)
            }
            collected += page
            after = page.last()
            if (page.size < InventoryQueryRules.ROLL_PAGE_SIZE) break
        }
        // 80 + 80 + 45
        assertEquals(3, pages)
        assertEquals(205, collected.size)
        assertEquals(all, collected)
        assertEquals(205, collected.toSet().size)

        // The SQL keyset is `(createdAt > :afterCreatedAt OR (createdAt = ... AND id > :afterId))`.
        // Verify the pure helper agrees with that predicate at every tie boundary.
        for (i in 0 until all.size - 1) {
            val cursor = all[i]
            val next = InventoryPaging.pageOfRolls(all, cursor, 1).single()
            assertEquals(all[i + 1], next)
            val sqlCondition = next.createdAt > cursor.createdAt ||
                (next.createdAt == cursor.createdAt && next.id > cursor.id)
            assertTrue(sqlCondition)
        }
    }

    @Test
    fun storageKeyFormatIsTheSameAsBeforePaging() {
        val key = InventoryGroupKey("拓竹", "PLA", "Basic", "红", 1000)
        // 2:拓竹 3:PLA 5:Basic 1:红 1000 (the old buildString(length:name...) format)
        assertEquals("2:拓竹3:PLA5:Basic1:红1000", key.storageKey)
        assertEquals(key.storageKey, InventoryQueryRules.groupStorageKey("拓竹", "PLA", "Basic", "红", 1000))
        assertEquals("PLA-Basic", key.typeLabel)
        assertEquals("PLA", InventoryGroupKey("拓竹", "PLA", "", "红", 1000).typeLabel)
        assertNotEquals(key.storageKey, key.copy(unitWeightGrams = 500).storageKey)
        assertNotEquals(key.storageKey, key.copy(subtypeName = "Basic2").storageKey)
    }

    // ---------------------------------------------------------------------
    // Group headers / deletion scope are SQL summaries, not derived from loaded items
    // ---------------------------------------------------------------------

    @Test
    fun groupHeaderStatsComeFromSqlNotFromLoadedItemPage() {
        val oneLoaded = InventoryItemEntity(
            id = "i1", ticketNo = "T-01", brandName = "拓竹", typeName = "PLA", subtypeName = "Basic",
            colorName = "红", colorHex = "#E53935", colorHexes = "#E53935", unitWeightGrams = 1000,
            remainingGrams = 300, unitPriceCents = 2500, inboundDate = "2026-12-01", note = "",
            status = "IN_USE", createdAt = 200
        )
        val group = InventoryGroup(
            brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
            colorHex = "#E53935", colorHexes = listOf("#E53935"), unitWeightGrams = 1000,
            rollCount = 7, remainingGrams = 4_500, items = listOf(oneLoaded), hasMoreItems = true
        )
        // Header values must be the SQL summary, even though only one roll is loaded.
        assertEquals(7, group.rollCount)
        assertEquals(4_500, group.remainingGrams)
        assertEquals(7_000, group.totalGrams)
        assertEquals(1, group.items.size)
        assertTrue(group.hasMoreItems)
        assertEquals(oneLoaded, group.items.single())
    }

    @Test
    fun deletionPlanUsesFullGroupScopeAndReportsFilterHiddenRolls() {
        val plan = GroupDeletionPlan(
            brandName = "拓竹", typeName = "PLA", subtypeName = "Basic", colorName = "红",
            unitWeightGrams = 1000, totalRollCount = 7, matchingRollCount = 3,
            boundSpoolIds = listOf(11L, 12L, 15L)
        )
        // Dialog scope is the full 7 rolls and all 3 bound spools, not the 3 visible ones.
        assertEquals(7, plan.totalRollCount)
        assertEquals(4, plan.hiddenRollCount)
        assertEquals(3, plan.boundSpoolCount)
        assertEquals("PLA-Basic", plan.typeLabel)

        // No hidden rolls when the filter matches the whole group.
        val unFiltered = plan.copy(matchingRollCount = 7)
        assertEquals(0, unFiltered.hiddenRollCount)

        // A stale visible count larger than the full group is clamped, not negative.
        assertEquals(0, InventoryQueryRules.hiddenRollCount(3, 9))
        assertEquals(0, InventoryQueryRules.hiddenRollCount(0, 0))
        assertEquals(5, InventoryQueryRules.hiddenRollCount(5, 0))
    }

    @Test
    fun pageSizesStayInsideTheAgreedBounds() {
        assertTrue(InventoryQueryRules.GROUP_PAGE_SIZE in 12..20)
        assertTrue(InventoryQueryRules.ROLL_PAGE_SIZE in 80..100)
        assertTrue(InventoryQueryRules.SPOOL_PAGE_SIZE in 100..200)
        assertEquals(50, InventoryQueryRules.QUERY_MAX_LENGTH)
        assertEquals("!", InventoryQueryRules.LIKE_ESCAPE)
    }
}
