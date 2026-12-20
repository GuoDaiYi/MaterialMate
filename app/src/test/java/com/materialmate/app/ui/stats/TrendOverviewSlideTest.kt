package com.materialmate.app.ui.stats

import com.materialmate.app.domain.StatsRange
import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 消耗总览下方图表区切换的滑动方向（上方数值区不参与横向滑动）：
 * - 时间分段按界面上的左右顺序判断（右侧新图从右滑入，左侧新图从左滑入）；
 * - 同一窗口内「用量 → 金额」为前进，反向为返回；
 * - 范围变化优先于口径（正常交互不会同时改两者）。
 */
class TrendOverviewSlideTest {

    @Test
    fun laterRangeSlidesInFromRightAndEarlierRangeSlidesInFromLeft() {
        assertEquals(
            1,
            trendChartSlideDirection(
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE,
                StatsRange.LAST_3_MONTHS, TrendMetric.USAGE
            )
        )
        assertEquals(
            -1,
            trendChartSlideDirection(
                StatsRange.LAST_3_MONTHS, TrendMetric.USAGE,
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE
            )
        )
        assertEquals(
            1,
            trendChartSlideDirection(
                StatsRange.LAST_7_DAYS, TrendMetric.USAGE,
                StatsRange.LAST_12_MONTHS, TrendMetric.USAGE
            )
        )
        assertEquals(
            -1,
            trendChartSlideDirection(
                StatsRange.LAST_12_MONTHS, TrendMetric.COST,
                StatsRange.LAST_7_DAYS, TrendMetric.COST
            )
        )
    }

    @Test
    fun metricOnlyChangeUsesUsageThenCostOrder() {
        assertEquals(
            1,
            trendChartSlideDirection(
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE,
                StatsRange.LAST_30_DAYS, TrendMetric.COST
            )
        )
        assertEquals(
            -1,
            trendChartSlideDirection(
                StatsRange.LAST_30_DAYS, TrendMetric.COST,
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE
            )
        )
    }

    @Test
    fun unchangedAndRangeFirstFallbackAreStable() {
        assertEquals(
            1,
            trendChartSlideDirection(
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE,
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE
            )
        )
        // 即使旧口径是 COST，只要范围从 7 天变为 30 天，方向仍由分段顺序决定。
        assertEquals(
            1,
            trendChartSlideDirection(
                StatsRange.LAST_7_DAYS, TrendMetric.COST,
                StatsRange.LAST_30_DAYS, TrendMetric.USAGE
            )
        )
    }
}
