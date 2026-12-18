package com.materialmate.app.ui.stats

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 消耗总览柱状图 morph 的纯几何（JVM 可跑）：重点验证「右对齐」映射下 7 ↔ 30 根柱条
 * 的柱心 / 柱宽 / 柱高如何随进度连续插值，以及窗口扩大 / 缩小 / 空数据时的增减规则。
 */
class ChartMorphGeometryTest {

    private fun bars(
        count: Int,
        startX: Float = 0f,
        step: Float = 10f,
        width: Float = 4f,
        height: (Int) -> Float = { 20f + it }
    ): List<ChartBarGeometry> = List(count) { index ->
        ChartBarGeometry(centerX = startX + step * index, width = width, height = height(index))
    }

    private fun assertClose(expected: Float, actual: Float, delta: Float = 0.0001f) {
        assertEquals(expected.toDouble(), actual.toDouble(), delta.toDouble())
    }

    @Test
    fun shrinkingFromThirtyToSevenKeepsLatestSevenMappedToOldIndices23To29() {
        val from = bars(30, step = 10f, width = 4f, height = { 20f + it })
        val to = bars(7, startX = 100f, step = 40f, width = 20f, height = { 50f + it })

        val atStart = morphBarGeometries(from, to, 0f)
        val shared = atStart.filter { it.fromIndex != null && it.toIndex != null }
        assertEquals(7, shared.size)
        assertEquals((0..6).toList(), shared.map { it.toIndex })
        assertEquals((23..29).toList(), shared.map { it.fromIndex })
        val vanished = atStart.filter { it.vanishing }
        assertEquals(23, vanished.size)
        assertEquals((0..22).toList(), vanished.map { it.fromIndex })
        assertTrue("缩小时没有新柱", atStart.none { it.emerging })

        val first = atStart.single { it.toIndex == 0 }
        assertClose(from[23].centerX, first.centerX)
        assertClose(from[23].width, first.width)
        assertClose(from[23].height, first.height)
        assertClose(1f, first.alpha)

        val atHalf = morphBarGeometries(from, to, 0.5f)
        val halfway = atHalf.single { it.toIndex == 0 }
        assertClose((from[23].centerX + to[0].centerX) / 2f, halfway.centerX)
        assertClose((from[23].width + to[0].width) / 2f, halfway.width)
        assertClose((from[23].height + to[0].height) / 2f, halfway.height)
        val oldBar0 = atHalf.single { it.fromIndex == 0 && it.vanishing }
        assertClose(from[0].height * 0.5f, oldBar0.height)
        assertClose(0.5f, oldBar0.alpha)
        assertClose(from[0].centerX, oldBar0.centerX)

        val atEnd = morphBarGeometries(from, to, 1f)
        to.forEachIndexed { index, target ->
            val bar = atEnd.single { it.toIndex == index }
            assertClose(target.centerX, bar.centerX)
            assertClose(target.width, bar.width)
            assertClose(target.height, bar.height)
        }
        assertTrue("消失的老柱在进度 1 时高度与透明度归零", atEnd.filter { it.vanishing }.all { it.height == 0f && it.alpha == 0f })
    }

    @Test
    fun expandingFromSevenToThirtySlidesSharedBarsAndGrowsTwentyThreeOlderBarsFromBaseline() {
        val from = bars(7, startX = 100f, step = 40f, width = 20f, height = { 50f + it })
        val to = bars(30, step = 10f, width = 4f, height = { 20f + it })

        val atStart = morphBarGeometries(from, to, 0f)
        assertTrue("扩窗口没有消失的老柱", atStart.none { it.vanishing })
        val sharedAtStart = atStart.filter { !it.emerging }
        assertEquals(7, sharedAtStart.size)
        assertEquals((23..29).toList(), sharedAtStart.map { it.toIndex })
        assertEquals((0..6).toList(), sharedAtStart.map { it.fromIndex })
        // 7 天最左的柱在 30 天里靠右（旧 0 → 新 23）
        val shared0 = atStart.single { it.toIndex == 23 }
        assertClose(from[0].centerX, shared0.centerX)
        assertClose(from[0].width, shared0.width)
        assertClose(from[0].height, shared0.height)
        // 新增的较老 23 根从基线（高度 0）开始，柱心在目标槽位
        val emerging = atStart.filter { it.emerging }
        assertEquals(23, emerging.size)
        assertEquals((0..22).toList(), emerging.map { it.toIndex })
        assertTrue(emerging.all { it.height == 0f && it.alpha == 1f })

        val atHalf = morphBarGeometries(from, to, 0.5f)
        val sharedHalf = atHalf.single { it.toIndex == 23 }
        assertClose((from[0].centerX + to[23].centerX) / 2f, sharedHalf.centerX)
        assertClose((from[0].width + to[23].width) / 2f, sharedHalf.width)
        assertClose((from[0].height + to[23].height) / 2f, sharedHalf.height)
        val emergingHalf = atHalf.single { it.toIndex == 0 && it.emerging }
        assertClose(to[0].centerX, emergingHalf.centerX)
        assertClose(to[0].width, emergingHalf.width)
        assertClose(to[0].height * 0.5f, emergingHalf.height)
        assertClose(1f, emergingHalf.alpha)

        val atEnd = morphBarGeometries(from, to, 1f)
        assertEquals(30, atEnd.size)
        to.forEachIndexed { index, target ->
            val bar = atEnd.single { it.toIndex == index }
            assertClose(target.centerX, bar.centerX)
            assertClose(target.width, bar.width)
            assertClose(target.height, bar.height)
        }
    }

    @Test
    fun shrinkingToThreeMonthsUsesTheSameRightAlignedRule() {
        val from = bars(30, height = { 100f + it })
        val to = bars(3, startX = 50f, step = 100f, width = 30f, height = { 10f + it })
        val atStart = morphBarGeometries(from, to, 0f)
        assertEquals(listOf(27, 28, 29), atStart.filter { !it.vanishing }.map { it.fromIndex })
        assertEquals(listOf(0, 1, 2), atStart.filter { !it.vanishing }.map { it.toIndex })
        assertEquals((0..26).toList(), atStart.filter { it.vanishing }.map { it.fromIndex })
    }

    @Test
    fun metricToggleWithSameBucketCountMovesEveryBarInPlaceByHeightOnly() {
        val from = bars(7, startX = 100f, step = 40f, width = 20f, height = { 10f + it })
        val to = bars(7, startX = 100f, step = 40f, width = 20f, height = { 60f + it * 10 })
        val atHalf = morphBarGeometries(from, to, 0.5f)
        assertEquals(7, atHalf.size)
        assertTrue(atHalf.all { it.fromIndex == it.toIndex && !it.emerging && !it.vanishing && it.alpha == 1f })
        atHalf.forEachIndexed { index, bar ->
            assertClose(from[index].centerX, bar.centerX)
            assertClose(from[index].width, bar.width)
            assertClose((from[index].height + to[index].height) / 2f, bar.height)
        }
    }

    @Test
    fun emptyDataRoundTripsThroughTheSameGeometryContractAndProgressIsClamped() {
        val bars = bars(3, startX = 30f, step = 50f, width = 12f, height = { 100f + it * 10 })
        // 有数据 → 全 0：全部原地收缩、淡出
        val disappearing = morphBarGeometries(bars, emptyList(), 0.6f)
        assertEquals(3, disappearing.size)
        assertTrue(disappearing.all { it.vanishing && it.emerging.not() && it.toIndex == null })
        disappearing.forEachIndexed { index, bar ->
            assertClose(bars[index].centerX, bar.centerX)
            assertClose(bars[index].width, bar.width)
            assertClose(bars[index].height * 0.4f, bar.height)
            assertClose(0.4f, bar.alpha)
        }
        // 全 0 → 有数据：全部在目标槽位从基线长出
        val growing = morphBarGeometries(emptyList(), bars, 0.25f)
        assertEquals(3, growing.size)
        assertTrue(growing.all { it.emerging && it.vanishing.not() && it.fromIndex == null })
        growing.forEachIndexed { index, bar ->
            assertClose(bars[index].centerX, bar.centerX)
            assertClose(bars[index].width, bar.width)
            assertClose(bars[index].height * 0.25f, bar.height)
            assertClose(1f, bar.alpha)
        }
        assertTrue(morphBarGeometries(emptyList(), emptyList(), 0.5f).isEmpty())
        // 进度越界被夹到 0..1，不会把柱高 / 透明度变成负值
        val negative = morphBarGeometries(bars, emptyList(), -2f)
        assertTrue(negative.all { it.alpha == 1f && it.height == bars[it.fromIndex!!].height })
        val over = morphBarGeometries(emptyList(), bars, 3f)
        over.forEachIndexed { index, bar ->
            assertClose(bars[index].height, bar.height)
        }
        assertNull(growing.first().fromIndex)
    }
}
