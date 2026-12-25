package com.materialmate.app.ui.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageComparison
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.WorkshopSegmentedControl
import kotlin.math.abs
import kotlin.math.roundToInt

/* ══════════════════════════════════════════════════════════════════════════
 * 「消耗总览」：数据页的消耗趋势卡
 *
 * 自上而下：标题 → 5 个时间分段（7 天 / 30 天 / 3 个月 / 6 个月 / 1 年，默认 30 天）→
 * 主数字（折合金额、日均、较前 N 天变化；窗口变化沿用 300ms 纵向滚轮）→
 * 下方图表区（标题 + 用量 / 金额切换 + 柱图 + 提示；窗口 / 口径变化独立做 300ms
 * 常规横向滑动）→ 点柱提示。
 * 全部数据来自 StatsRepository.loadHome 的有界聚合，不读原始流水。
 * ══════════════════════════════════════════════════════════════════════════ */

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ConsumptionOverviewCard(
    range: StatsRange,
    metric: TrendMetric,
    trend: DataStats,
    palette: List<Color>,
    selectedIndex: Int?,
    onRangeChange: (StatsRange) -> Unit,
    onMetricChange: (TrendMetric) -> Unit,
    onSelectBucket: (Int) -> Unit
) {
    WorkshopCard(cornerRadius = 24.dp) {
        Column(modifier = Modifier.fillMaxWidth()) {
            // 双色调杂志卡头：上半段鲜嫩浅绿承托大数字，下半段纯白承托柱图
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(MaterialTheme.colorScheme.primaryContainer)
                    .padding(horizontal = 16.dp, vertical = 14.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = "消耗总览",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .weight(1f)
                            .semantics { heading() }
                    )
                    Text(
                        text = "用量 · 花费",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1
                    )
                }
                TrendRangeSelector(range = range, onRangeChange = onRangeChange)

                AnimatedContent(
                    targetState = trend,
                    transitionSpec = { trendOverviewTotalTransition() },
                    contentKey = { it.range },
                    modifier = Modifier.fillMaxWidth().clipToBounds(),
                    label = "trendOverviewHero"
                ) { animatedTrend ->
                    TrendHero(trend = animatedTrend)
                }
            }

            AnimatedContent(
                targetState = TrendChartPage(trend = trend, metric = metric),
                transitionSpec = { trendChartPageTransition() },
                contentKey = { it.trend.range },
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .clipToBounds(),
                label = "trendOverviewChart"
            ) { page ->
                val pageTrend = page.trend
                val pageMetric = page.metric
                Column(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = trendChartTitle(
                                range = pageTrend.range,
                                bucketDaily = pageTrend.bucketDaily,
                                metric = pageMetric,
                                useKg = pageMetric == TrendMetric.USAGE && pageTrend.totalUsageGrams >= 1000
                            ),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                        Spacer(Modifier.width(4.dp))
                        TrendMetricToggle(metric = pageMetric, onMetricChange = onMetricChange)
                    }

                    ConsumptionTrendChart(
                        trend = pageTrend,
                        metric = pageMetric,
                        palette = palette,
                        selectedIndex = selectedIndex,
                        onSelectBucket = onSelectBucket,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Text(
                        text = if (pageTrend.bucketDaily) "点按柱条查看当日消耗明细" else "点按柱条查看当月消耗明细",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    }
}

/** 消耗总览下方图表区的一页：某个时间窗口下的展示数据 + 当前柱图口径。 */
private data class TrendChartPage(
    val trend: DataStats,
    val metric: TrendMetric
)

/**
 * 时间窗口：7 天 / 30 天 / 3 个月 / 6 个月 / 1 年一体化滑动分段器（热区 48dp）。
 */
@Composable
private fun TrendRangeSelector(
    range: StatsRange,
    onRangeChange: (StatsRange) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 10.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(scheme.surface.copy(alpha = 0.62f))
            .padding(3.dp),
        horizontalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        StatsRange.consumptionTrendRanges.forEach { option ->
            val isSelected = option == range
            Box(
                modifier = Modifier
                    .weight(1f)
                    .height(34.dp)
                    .clip(RoundedCornerShape(9.dp))
                    .background(if (isSelected) scheme.primary else Color.Transparent)
                    .clickable {
                        if (!isSelected) {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        onRangeChange(option)
                    }
                    .semantics {
                        selected = isSelected
                        role = Role.Tab
                    },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = option.label,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) scheme.onPrimary else scheme.onPrimaryContainer,
                    maxLines = 1
                )
            }
        }
    }
}

/** 主数字区：总量（kg）+ 折合金额 + 日均（克 / 元）与较前一等长窗口的暖赭 / 松绿变化徽标。 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TrendHero(trend: DataStats) {
    val overview = trend.overview
    val scheme = MaterialTheme.colorScheme
    Column(modifier = Modifier.padding(top = 12.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                text = Formatters.gramsToKgWithUnit(trend.totalUsageGrams),
                style = MaterialTheme.typography.displaySmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onPrimaryContainer,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = "折合 ${money(trend.totalUsageCostCents)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.primary,
                maxLines = 1,
                modifier = Modifier.padding(bottom = 5.dp)
            )
        }
        FlowRow(
            modifier = Modifier.fillMaxWidth().padding(top = 6.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Text(
                text = "日均 ${overview.averageDailyGrams} g · 折合 ${money(overview.averageDailyCostCents)}/天",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onPrimaryContainer.copy(alpha = 0.78f)
            )
            // 完全空数据（本期与上期都没有消耗）时不显示「上期无消耗」，避免新装用户误以为漏记。
            overview.comparison
                ?.takeIf { trend.totalUsageGrams > 0L || it.previousGrams > 0L }
                ?.let { comparison ->
                TrendDeltaBadge(comparison = comparison, range = trend.range)
            }
        }
    }
}

/**
 * 较前期徽标：用量上升用暖赭（提醒关注用量 / 花费），下降或持平用松绿系；
 * 上期没有消耗时不显示无穷大百分比，只显示「上期无消耗」。
 */
@Composable
private fun TrendDeltaBadge(comparison: UsageComparison, range: StatsRange) {
    val percent = comparison.changePercent
    val scheme = MaterialTheme.colorScheme
    val container: Color
    val content: Color
    val headline: String
    val description: String
    when {
        percent == null -> {
            container = scheme.surfaceVariant
            content = scheme.onSurfaceVariant
            headline = "上期无消耗"
            description = "上一等长窗口没有消耗，暂无变化百分比"
        }
        percent > 0 -> {
            container = scheme.tertiaryContainer
            content = scheme.onTertiaryContainer
            headline = "↑ $percent%"
            description = "较前 ${range.label}增加 $percent%"
        }
        percent < 0 -> {
            container = scheme.secondaryContainer
            content = scheme.onSecondaryContainer
            headline = "↓ ${abs(percent)}%"
            description = "较前 ${range.label}减少 ${abs(percent)}%"
        }
        else -> {
            container = scheme.secondaryContainer
            content = scheme.onSecondaryContainer
            headline = "→ 0%"
            description = "较前 ${range.label}持平"
        }
    }
    Surface(
        modifier = Modifier.semantics { contentDescription = description },
        shape = RoundedCornerShape(999.dp),
        color = container
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(3.dp)
        ) {
            Text(
                text = headline,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = content,
                maxLines = 1
            )
            if (percent != null) {
                Text(
                    text = "较前 ${range.label}",
                    style = MaterialTheme.typography.labelSmall,
                    color = content,
                    maxLines = 1
                )
            }
        }
    }
}

/**
 * 图表口径分段控件：用量 | 金额。
 * 外层 96×48dp 承载热区，内层 30dp 高轨道绘制选中态；每个选项 48dp 宽、48dp 高。
 */
@Composable
private fun TrendMetricToggle(
    metric: TrendMetric,
    onMetricChange: (TrendMetric) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    Box(modifier = Modifier.width(96.dp).height(48.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(scheme.surfaceContainer)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            TrendMetric.entries.forEach { option ->
                val isSelected = option == metric
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(onClick = {
                            if (!isSelected) {
                                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            }
                            onMetricChange(option)
                        })
                        .semantics {
                            selected = isSelected
                            role = Role.Tab
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 2.dp)
                            .height(26.dp)
                            .clip(RoundedCornerShape(7.dp))
                            .background(if (isSelected) scheme.surface else Color.Transparent),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = option.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                            color = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}

/** 160×? 的细线分隔：只用 outlineVariant 的 55% 不透明度，和卡片描边同族但更轻。 */
/* ────────────────────────── 文案与动画 ────────────────────────── */

internal fun trendChartTitle(
    range: StatsRange,
    bucketDaily: Boolean,
    metric: TrendMetric,
    useKg: Boolean = false
): String {
    val unit = when {
        metric == TrendMetric.COST -> "元"
        useKg -> "kg"
        else -> "g"
    }
    val granularity = if (bucketDaily) "每日" else "每月"
    return "近 ${range.label}${granularity}消耗（$unit）"
}

/** 金额柱顶：整元时不带小数，否则保留两位（分）；仅用于图表上的紧凑标注。 */
internal fun costTotalText(cents: Double): String {
    val rounded = cents.roundToInt()
    val yuan = rounded / 100
    val fraction = rounded % 100
    return if (fraction == 0) "¥$yuan" else "¥$yuan.${fraction.toString().padStart(2, '0')}"
}

/**
 * 下方图表区的滑动方向：仅在时间窗口变化时按分段器左右位置判断，返回 +1 表示
 * 新图从右侧滑入、旧图向左退出；-1 表示反向；同一窗口内切换口径返回 0，
 * 表示柱形图原地直接更新（不横移、不播放滑页动画）。
 */
internal fun trendChartSlideDirection(
    fromRange: StatsRange,
    fromMetric: TrendMetric,
    toRange: StatsRange,
    toMetric: TrendMetric
): Int {
    if (fromRange == toRange) return 0
    return if (toRange.ordinal > fromRange.ordinal) 1 else -1
}

/** 消耗总览下方图表区在时间窗口变化时的常规横向滑动：首尾相接、无变形 / 缩放 / 整段淡出。 */
private fun AnimatedContentTransitionScope<TrendChartPage>.trendChartPageTransition(): ContentTransform {
    val forward = trendChartSlideDirection(
        fromRange = initialState.trend.range,
        fromMetric = initialState.metric,
        toRange = targetState.trend.range,
        toMetric = targetState.metric
    ) >= 0
    val slide = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    return if (forward) {
        slideInHorizontally(animationSpec = slide) { width -> width } togetherWith
            slideOutHorizontally(animationSpec = slide) { width -> -width }
    } else {
        slideInHorizontally(animationSpec = slide) { width -> -width } togetherWith
        slideOutHorizontally(animationSpec = slide) { width -> width }
    }
}

/**
 * 上方数值区的原动画（v5.2）：范围变大时新内容自下而上滚入、旧内容向上滚出；
 * 范围变小时方向相反。300ms FastOutSlowInEasing，contentKey = range 使同窗口刷新与
 * 口径切换都不重播。
 */
private fun AnimatedContentTransitionScope<DataStats>.trendOverviewTotalTransition(): ContentTransform {
    val direction = if (targetState.range.ordinal >= initialState.range.ordinal) 1 else -1
    val roll = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    return slideInVertically(animationSpec = roll) { height -> direction * height } togetherWith
        slideOutVertically(animationSpec = roll) { height -> -direction * height }
}
