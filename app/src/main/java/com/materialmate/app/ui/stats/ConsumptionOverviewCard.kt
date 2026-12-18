package com.materialmate.app.ui.stats

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.ContentTransform
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialmate.app.domain.ColorUsage
import com.materialmate.app.domain.DataStats
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.StatsRange
import com.materialmate.app.domain.UsageComparison
import com.materialmate.app.domain.colorUsageLegend
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.filamentDisplayColor
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/** 颜色用量图例里无法解析真实线材色 / 合并「其他」时的中性灰点（与消耗页回退色一致）。 */
private val OVERVIEW_FALLBACK_DOT = listOf("#8B93A3")

/**
 * 「用在哪」图例小圆点与堆叠条使用同一套线材色明暗修正（白色在浅色主题下压暗、
 * 黑色在深色主题下提亮），避免深色主题里黑点几乎看不见、浅色主题里白点只剩描边。
 * 仅影响展示，不写回库存颜色。
 */
@Composable
private fun overviewDotHexes(hexes: List<String>): List<String> {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    return hexes.take(3).map { hex ->
        val adjusted = filamentDisplayColor(
            hex = hex,
            isDark = isDark,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
        String.format(Locale.US, "#%06X", adjusted.toArgb() and 0xFFFFFF)
    }
}

/* ══════════════════════════════════════════════════════════════════════════
 * v5.2 方案 B「消耗总览」：数据页的消耗趋势卡重构
 *
 * 自上而下：标题 → 5 个时间胶囊（默认 30 天，去掉与消耗页今日看板重复的 1 天）→
 * 主数字（折合金额、日均、较前 N 天变化）→ 图表（用量 / 金额切换；窗口切换由
 * ConsumptionTrendChart 在同一画布上做柱条级 morph）→ 点柱提示 →
 * 「用在哪」（颜色占比堆叠条 + 图例）。「最先见底」卡片已按用户 2026-12-18 的审核意见删除。
 * 全部数据来自 StatsRepository.loadHome 的有界聚合（DataStats.overview），不读原始流水。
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
    val overview = trend.overview
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "消耗总览",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    text = "用量 · 花费 · 去向",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
            TrendRangeSelector(range = range, onRangeChange = onRangeChange)

            // 主数字、折合金额、日均与上期变化作为一组纵向滚轮，范围变化时同进同出。
            AnimatedContent(
                targetState = trend,
                transitionSpec = { trendOverviewTotalTransition() },
                contentKey = { it.range },
                modifier = Modifier.fillMaxWidth().clipToBounds(),
                label = "trendOverviewHero"
            ) { animatedTrend ->
                TrendHero(trend = animatedTrend)
            }

            Row(
                modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    text = trendChartTitle(trend.range, trend.bucketDaily, metric),
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(4.dp))
                TrendMetricToggle(metric = metric, onMetricChange = onMetricChange)
            }

            // 窗口 / 口径切换：同一块 Canvas 内逐根柱条 morph（不再整图横移）。
            ConsumptionTrendChart(
                trend = trend,
                metric = metric,
                palette = palette,
                selectedIndex = selectedIndex,
                onSelectBucket = onSelectBucket,
                modifier = Modifier.fillMaxWidth()
            )
            Text(
                text = if (trend.bucketDaily) "点按柱条查看当日消耗明细" else "点按柱条查看当月消耗明细",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )

            TrendDivider()
            ColorUsageSection(usages = overview.colorUsages, rangeLabel = trend.range.label)
        }
    }
}

/**
 * 时间窗口：7 天 / 30 天 / 3 个月 / 6 个月 / 1 年五个等宽胶囊排成一行。
 * 每个胶囊外保留 48dp 高的可点区域（内层 30dp 视觉胶囊），热区达标且宽度均匀。
 */
@Composable
private fun TrendRangeSelector(
    range: StatsRange,
    onRangeChange: (StatsRange) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(8.dp)
    Row(
        modifier = Modifier.fillMaxWidth().padding(top = 6.dp).height(48.dp),
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        StatsRange.consumptionTrendRanges.forEach { option ->
            val isSelected = option == range
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .clickable(onClick = { onRangeChange(option) })
                    .semantics {
                        selected = isSelected
                        role = Role.Tab
                    },
                contentAlignment = Alignment.Center
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(30.dp)
                        .clip(shape)
                        .background(if (isSelected) scheme.secondaryContainer else scheme.surface)
                        .then(
                            if (isSelected) Modifier
                            else Modifier.border(1.dp, scheme.outlineVariant, shape)
                        ),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        text = option.label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) scheme.onSecondaryContainer else scheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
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
    Column(modifier = Modifier.padding(top = 8.dp)) {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.Bottom) {
            Text(
                text = Formatters.gramsToKgWithUnit(trend.totalUsageGrams),
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = "折合 ${money(trend.totalUsageCostCents)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                color = scheme.primary,
                maxLines = 1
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
                color = scheme.onSurfaceVariant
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
                    style = MaterialTheme.typography.labelSmall.copy(fontSize = 10.sp, lineHeight = 13.sp),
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
    Box(modifier = Modifier.width(96.dp).height(48.dp)) {
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .fillMaxWidth()
                .height(30.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(scheme.surfaceVariant)
        )
        Row(modifier = Modifier.fillMaxSize()) {
            TrendMetric.entries.forEach { option ->
                val isSelected = option == metric
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clickable(onClick = { onMetricChange(option) })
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
@Composable
private fun TrendDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(vertical = 11.dp),
        thickness = 1.dp,
        color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
    )
}

/* ────────────────────────── 用在哪：颜色用量占比 ────────────────────────── */

@Composable
private fun ColorUsageSection(usages: List<ColorUsage>, rangeLabel: String) {
    val scheme = MaterialTheme.colorScheme
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "用在哪",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "按颜色 · 近 $rangeLabel",
                style = MaterialTheme.typography.labelSmall,
                color = scheme.onSurfaceVariant,
                maxLines = 1
            )
        }
        val display = colorUsageLegend(usages)
        if (display.isEmpty()) {
            Text(
                text = "本期暂无消耗，暂无颜色占比",
                style = MaterialTheme.typography.labelMedium,
                color = scheme.onSurfaceVariant,
                modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
            )
            return@Column
        }
        ColorUsageShareBar(
            usages = display,
            modifier = Modifier.padding(top = 8.dp)
        )
        val columns = if (LocalDensity.current.fontScale > 1.15f) 2 else 3
        Column(
            modifier = Modifier.padding(top = 8.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            display.chunked(columns).forEach { rowItems ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    rowItems.forEach { usage ->
                        ColorUsageLegendItem(usage = usage, modifier = Modifier.weight(1f))
                    }
                    repeat(columns - rowItems.size) { Spacer(Modifier.weight(1f)) }
                }
            }
        }
    }
}

/**
 * 百分比堆叠条：分段宽度 = 该颜色用量 ÷ 当前窗口总用量。
 * 单色用真实线材色（经 filamentDisplayColor 做深浅主题明暗修正）；
 * 多色用其分量色的水平渐变，不拿某一个颜色冒充整卷；「其他」/ 未知用中性色。
 */
@Composable
private fun ColorUsageShareBar(usages: List<ColorUsage>, modifier: Modifier = Modifier) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val total = usages.sumOf { it.grams }.coerceAtLeast(1L)
    Row(
        modifier = modifier
            .fillMaxWidth()
            .height(10.dp)
            .clip(RoundedCornerShape(5.dp))
            .background(scheme.surfaceVariant),
        horizontalArrangement = Arrangement.spacedBy(1.5.dp)
    ) {
        usages.forEach { usage ->
            val weight = (usage.grams.toFloat() / total).coerceAtLeast(0.0001f)
            val brush: Brush = if (usage.hexes.isEmpty()) {
                SolidColor(scheme.onSurfaceVariant.copy(alpha = 0.42f))
            } else {
                val colors = usage.hexes.take(3).map { hex ->
                    filamentDisplayColor(
                        hex = hex,
                        isDark = isDark,
                        onSurface = scheme.onSurface,
                        onSurfaceVariant = scheme.onSurfaceVariant
                    )
                }
                if (colors.size == 1) SolidColor(colors.first()) else Brush.horizontalGradient(colors)
            }
            Box(modifier = Modifier.weight(weight).fillMaxHeight().background(brush))
        }
    }
}

@Composable
private fun ColorUsageLegendItem(usage: ColorUsage, modifier: Modifier = Modifier) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        ColorDots(hexes = overviewDotHexes(usage.hexes.ifEmpty { OVERVIEW_FALLBACK_DOT }), size = 9.dp)
        Spacer(Modifier.width(4.dp))
        Text(
            text = buildAnnotatedString {
                withStyle(
                    SpanStyle(
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                ) { append(usage.name) }
                append(" ${Formatters.gramsToKg(usage.grams)} kg · ${usage.sharePercent}%")
            },
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

/* ────────────────────────── 文案与动画 ────────────────────────── */

internal fun trendChartTitle(range: StatsRange, bucketDaily: Boolean, metric: TrendMetric): String {
    val unit = if (metric == TrendMetric.USAGE) "g" else "元"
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
 * 主数字区的无缝纵向滚轮（v5.2）：范围变大时新内容自下而上滚入、旧内容向上滚出；变小相反。
 * 同一范围内数据刷新不触发（AnimatedContent contentKey = range）。
 */
private fun AnimatedContentTransitionScope<DataStats>.trendOverviewTotalTransition(): ContentTransform {
    val direction = if (targetState.range.ordinal >= initialState.range.ordinal) 1 else -1
    val roll = tween<androidx.compose.ui.unit.IntOffset>(durationMillis = 300, easing = FastOutSlowInEasing)
    return slideInVertically(animationSpec = roll) { height -> direction * height } togetherWith
        slideOutVertically(animationSpec = roll) { height -> -direction * height }
}
