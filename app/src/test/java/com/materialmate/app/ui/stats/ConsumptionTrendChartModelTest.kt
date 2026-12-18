package com.materialmate.app.ui.stats

import com.materialmate.app.domain.DataBucket
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.StatsRange
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

/**
 * `buildTrendChartModel` 的口径与刻度（morph 画图用的纯数据）：
 * 用量 ≥ 1000 g 转 kg、< 1000 g 保持 g，金额按分绘制；全 0 窗口走空态。
 */
class ConsumptionTrendChartModelTest {

    private fun bucket(label: String, grams: Long, cents: Long): DataBucket = DataBucket(
        label = label,
        fullLabel = label,
        start = LocalDate.of(2026, 12, 1),
        end = LocalDate.of(2026, 12, 1),
        usageGrams = grams,
        usageCostCents = cents
    )

    @Test
    fun usageAtLeastOneThousandGramsUsesKilogramsForBarsAxisAndTotals() {
        val stats = DataStats(
            range = StatsRange.LAST_30_DAYS,
            buckets = listOf(bucket("11/15", 600, 100), bucket("11/16", 400, 200)),
            totalUsageGrams = 1000,
            totalUsageCostCents = 300
        )
        val model = buildTrendChartModel(stats, TrendMetric.USAGE)
        assertTrue(model.hasData)
        assertEquals(TrendMetric.USAGE, model.metric)
        assertEquals(StatsRange.LAST_30_DAYS, model.range)
        assertEquals(listOf(0.6, 0.4), model.values)
        assertEquals(listOf("11/15", "11/16"), model.labels)
        assertEquals(0.0, model.scaleMin, 0.0)
        assertEquals(0.6, model.scaleMax, 0.0001)
        assertEquals(4, model.ticks.size)
        assertEquals(0.0, model.ticks.first(), 0.0001)
        assertEquals(0.6, model.ticks.last(), 0.0001)
        assertEquals(listOf("0.0 kg", "0.2 kg", "0.4 kg", "0.6 kg"), model.tickLabels)
        assertEquals(listOf("600 g", "400 g"), model.totalLabels)
        assertEquals(0.5, model.average!!, 0.0001)
    }

    @Test
    fun tinyUsageKeepsGramsAndAverageIsArithmeticMeanOfBuckets() {
        val stats = DataStats(
            range = StatsRange.LAST_7_DAYS,
            buckets = listOf(bucket("12/10", 600, 0), bucket("12/11", 300, 0)),
            totalUsageGrams = 900,
            totalUsageCostCents = 0
        )
        val model = buildTrendChartModel(stats, TrendMetric.USAGE)
        assertEquals(listOf(600.0, 300.0), model.values)
        assertEquals(listOf(0.0, 200.0, 400.0, 600.0), model.ticks)
        assertEquals(listOf("0 g", "200 g", "400 g", "600 g"), model.tickLabels)
        assertEquals(listOf("600 g", "300 g"), model.totalLabels)
        assertEquals(450.0, model.average!!, 0.0001)
        // 金额口径切换：按分取值，轴 / 柱顶仍用人民币格式
        val cost = buildTrendChartModel(stats, TrendMetric.COST)
        assertEquals(listOf(0.0, 0.0), cost.values)
        assertFalse("成本全 0 时走空态", cost.hasData)
        assertTrue(cost.ticks.isEmpty())
        assertNull(cost.average)
    }

    @Test
    fun costMetricUsesCentsAndMoneyFormatting() {
        val stats = DataStats(
            range = StatsRange.LAST_30_DAYS,
            buckets = listOf(bucket("12/10", 50, 100), bucket("12/11", 80, 300)),
            totalUsageGrams = 130,
            totalUsageCostCents = 400
        )
        val model = buildTrendChartModel(stats, TrendMetric.COST)
        assertTrue(model.hasData)
        assertEquals(TrendMetric.COST, model.metric)
        assertEquals(listOf(100.0, 300.0), model.values)
        assertEquals(listOf(0.0, 100.0, 200.0, 300.0), model.ticks)
        assertEquals(listOf("¥0", "¥1", "¥2", "¥3"), model.tickLabels)
        assertEquals(listOf("¥1", "¥3"), model.totalLabels)
        assertEquals(200.0, model.average!!, 0.0001)
    }

    @Test
    fun allZeroWindowIsEmptyAndHasNoTicksAverageOrData() {
        val stats = DataStats(
            range = StatsRange.LAST_7_DAYS,
            buckets = listOf(bucket("12/10", 0, 0), bucket("12/11", 0, 0), bucket("12/12", 0, 0)),
            totalUsageGrams = 0,
            totalUsageCostCents = 0
        )
        val model = buildTrendChartModel(stats, TrendMetric.USAGE)
        assertFalse(model.hasData)
        assertEquals(3, model.values.size)
        assertTrue("空态不画坐标轴", model.ticks.isEmpty() && model.tickLabels.isEmpty())
        assertNull(model.average)
        assertEquals("刻度最大值仅供内部几何使用，不参与绘制", 1.0, model.scaleMax, 0.0)
    }

    @Test
    fun trendChartTitleMatchesAxisUnitForGramsKilogramsAndCost() {
        assertEquals(
            "近 7 天每日消耗（g）",
            trendChartTitle(StatsRange.LAST_7_DAYS, bucketDaily = true, metric = TrendMetric.USAGE, useKg = false)
        )
        assertEquals(
            "近 30 天每日消耗（kg）",
            trendChartTitle(StatsRange.LAST_30_DAYS, bucketDaily = true, metric = TrendMetric.USAGE, useKg = true)
        )
        assertEquals(
            "近 3 个月每月消耗（元）",
            trendChartTitle(StatsRange.LAST_3_MONTHS, bucketDaily = false, metric = TrendMetric.COST, useKg = true)
        )
    }
}
