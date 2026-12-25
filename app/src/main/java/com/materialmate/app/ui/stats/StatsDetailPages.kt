package com.materialmate.app.ui.stats

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.BucketUsageDetail
import com.materialmate.app.domain.ColorStockDetail
import com.materialmate.app.domain.ColorStockRoll
import com.materialmate.app.domain.ConsumptionKind
import com.materialmate.app.domain.Formatters
import com.materialmate.app.domain.PriceAxis
import com.materialmate.app.domain.PriceAxisUnit
import com.materialmate.app.domain.PricePurchase
import com.materialmate.app.domain.SpecPrice
import com.materialmate.app.domain.UsageDetail
import com.materialmate.app.ui.components.ChartSeries
import com.materialmate.app.ui.components.ColorDots
import com.materialmate.app.ui.components.MultiLineChart
import com.materialmate.app.ui.components.filamentDisplayColor
import com.materialmate.app.ui.consume.formatConsumeTime
import com.materialmate.app.ui.inventory.shortRollNumber
import com.materialmate.app.ui.theme.WindowWidthClass
import com.materialmate.app.ui.theme.WorkshopCard
import com.materialmate.app.ui.theme.WorkshopInsetBlock
import com.materialmate.app.ui.theme.adaptiveContentMaxWidth
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/* ────────────────────────── 二级详情：共用骨架 ────────────────────────── */

/**
 * 清植手账风格二级页头部：圆润返回按钮 + 鲜叶绿眉题 + 左对齐大标题，直接呼吸在宣纸白背景上。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DetailTopBar(
    title: String,
    subtitle: String?,
    scrollBehavior: TopAppBarScrollBehavior,
    onBack: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .statusBarsPadding()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal))
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Surface(
            onClick = onBack,
            shape = RoundedCornerShape(14.dp),
            color = scheme.surface,
            border = androidx.compose.foundation.BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier.size(44.dp)
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.AutoMirrored.Outlined.ArrowBack,
                    contentDescription = "返回数据统计",
                    tint = scheme.onSurface,
                    modifier = Modifier.size(20.dp)
                )
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
            if (!subtitle.isNullOrBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.semantics { heading() }
            )
        }
    }
}

@Composable
private fun AdaptiveDetailBody(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit
) {
    BoxWithConstraints(
        modifier = modifier
            .fillMaxSize()
            .windowInsetsPadding(WindowInsets.displayCutout.only(WindowInsetsSides.Horizontal)),
        contentAlignment = Alignment.TopCenter
    ) {
        val maxWidthLimit = adaptiveContentMaxWidth(
            widthClass = WindowWidthClass.fromWidthDp(maxWidth.value.toInt()),
            isFormOrSettings = false
        )
        Box(
            modifier = if (maxWidthLimit != Dp.Unspecified) {
                Modifier.fillMaxHeight().widthIn(max = maxWidthLimit).fillMaxWidth()
            } else {
                Modifier.fillMaxSize()
            }
        ) {
            content()
        }
    }
}

@Composable
private fun DetailCard(content: @Composable () -> Unit) {
    WorkshopCard(cornerRadius = 22.dp) {
        Column(modifier = Modifier.padding(18.dp)) { content() }
    }
}

@Composable
private fun DetailMetric(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    Column(modifier = modifier) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1
        )
        Spacer(Modifier.height(2.dp))
        Text(
            text = value,
            style = MaterialTheme.typography.titleSmall.tnum(),
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun DetailFootnote(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(horizontal = 4.dp)
    )
}

/* ────────────────────────── 二级详情：规格采购记录 ────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PriceDetailPage(
    route: StatsRoute.Price,
    palette: List<Color>,
    onBack: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .navigationBarsPadding()
    ) {
        DetailTopBar(
            title = com.materialmate.app.ui.theme.appStrings.priceDetailTitle,
            subtitle = route.spec?.displayName ?: route.specKey.displayName,
            scrollBehavior = scrollBehavior,
            onBack = onBack
        )
        val spec = route.spec
        if (spec == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(24.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "该规格暂无采购记录",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            }
            return@Column
        }
        val axis = remember(spec) { spec.axis() }
        val color = palette[(spec.displayName.hashCode() and Int.MAX_VALUE) % palette.size]
        AdaptiveDetailBody(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "price-summary") { PriceDetailSummary(spec) }
                item(key = "price-chart") { PriceDetailChart(spec, axis, color) }
                item(key = "price-purchases") { PurchaseHistoryCard(spec) }
                item(key = "price-note") {
                    DetailFootnote("采购价格按每笔采购的实付金额 ÷ 克重计算；同一规格合并不同颜色，多卷采购按整批登记。")
                }
            }
        }
    }
}

@Composable
private fun PriceDetailSummary(spec: SpecPrice) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = scheme.primaryContainer
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "最新采购价",
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.primary
            )
            Spacer(Modifier.height(4.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "${money(spec.latestCentsPerKg)}/kg",
                    style = MaterialTheme.typography.headlineMedium.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer
                )
                Spacer(Modifier.width(10.dp))
                PriceChangeLabel(
                    changePercent = spec.changePercent,
                    hasChange = spec.points.size >= 2
                )
            }
            Spacer(Modifier.height(14.dp))
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = scheme.surface.copy(alpha = 0.72f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailMetric(
                            label = "加权均价",
                            value = "${money(spec.averageCentsPerKg)}/kg",
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "首次采购",
                            value = "${money(spec.firstCentsPerKg)}/kg",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailMetric(
                            label = "累计采购",
                            value = "${spec.purchases.size} 笔 · ${spec.purchaseRolls} 卷",
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "累计金额",
                            value = money(spec.purchaseAmountCents),
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (spec.purchaseGrams > 0) {
                        Text(
                            text = "累计重量 ${Formatters.gramsToKgWithUnit(spec.purchaseGrams)}",
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = scheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun PriceDetailChart(spec: SpecPrice, axis: PriceAxis, color: Color) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "价格折线",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = when (axis.unit) {
                    PriceAxisUnit.DAY -> "按天 · 跨度 ≤ 45 天"
                    PriceAxisUnit.MONTH -> "按月 · 跨度 > 45 天"
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(6.dp))
        if (axis.labels.isEmpty()) {
            Text(
                text = "暂无价格点",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            MultiLineChart(
                labels = axis.labels,
                series = listOf(
                    ChartSeries(
                        name = "元/kg",
                        color = color,
                        values = axis.values.map { it?.toDouble() }
                    )
                ),
                axisText = ::moneyAxis,
                height = 192.dp
            )
            Spacer(Modifier.height(4.dp))
            Text(
                text = "没有采购的${if (axis.unit == PriceAxisUnit.DAY) "日期" else "月份"}留空，折线跨过空位相连",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PurchaseHistoryCard(spec: SpecPrice) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "采购记录",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "共 ${spec.purchases.size} 笔 · ${spec.purchaseRolls} 卷",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(4.dp))
        if (spec.purchases.isEmpty()) {
            Text(
                text = "暂无采购记录",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            spec.purchases.forEachIndexed { index, purchase ->
                if (index > 0) {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant
                    )
                }
                PurchaseDetailRow(purchase)
            }
        }
    }
}

@Composable
private fun PurchaseDetailRow(purchase: PricePurchase) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = formatPriceDate(purchase.date),
                style = MaterialTheme.typography.titleSmall.tnum(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Spacer(Modifier.height(2.dp))
            val parts = listOfNotNull(
                purchase.colorName.takeIf { it.isNotBlank() },
                "${purchase.rolls} 卷",
                purchase.grams.takeIf { it > 0 }?.let { Formatters.gramsToKgWithUnit(it) }
            )
            Text(
                text = parts.joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${money(purchase.centsPerKg)}/kg",
                style = MaterialTheme.typography.titleSmall.tnum(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            if (purchase.amountCents > 0) {
                Text(
                    text = "合计 ${money(purchase.amountCents)}",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
            }
        }
    }
}

/* ────────────────────────── 二级详情：颜色库存 ────────────────────────── */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ColorDetailPage(
    route: StatsRoute.Color,
    onBack: () -> Unit
) {
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()
    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .nestedScroll(scrollBehavior.nestedScrollConnection)
            .navigationBarsPadding()
    ) {
        DetailTopBar(
            title = com.materialmate.app.ui.theme.appStrings.colorDetailTitle,
            subtitle = route.name,
            scrollBehavior = scrollBehavior,
            onBack = onBack
        )
        val detail = route.detail
        if (detail == null) {
            Box(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                contentAlignment = Alignment.TopCenter
            ) {
                DetailCard {
                    Text(
                        text = "${route.name} 已没有可用库存",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "这些耗材可能已被消耗、废弃，或颜色记录发生了变化。返回数据页可查看最新颜色库存。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            return@Column
        }
        val scheme = MaterialTheme.colorScheme
        val displayColor = filamentDisplayColor(
            hex = detail.hex,
            isDark = scheme.surface.luminance() < 0.5f,
            onSurface = scheme.onSurface,
            onSurfaceVariant = scheme.onSurfaceVariant
        )
        AdaptiveDetailBody(modifier = Modifier.weight(1f)) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, top = 12.dp, end = 16.dp, bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item(key = "color-hero") { ColorDetailHero(detail, displayColor) }
                item(key = "color-specs") { ColorDetailSpecs(detail, displayColor) }
                item(key = "color-rolls") { ColorDetailRolls(detail) }
                item(key = "color-note") {
                    DetailFootnote("颜色库存只统计剩余量大于 0 的单色卷；多色卷、已用尽与已废弃不计入。估值按各卷当前余量折算。")
                }
            }
        }
    }
}

@Composable
private fun ColorDetailHero(detail: ColorStockDetail, displayColor: Color) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(24.dp),
        color = scheme.primaryContainer
    ) {
        Row(
            modifier = Modifier.padding(18.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .width(24.dp)
                    .height(82.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(scheme.surface.copy(alpha = 0.85f))
                    .padding(4.dp)
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(9.dp))
                        .background(displayColor)
                        .border(0.5.dp, scheme.outline.copy(alpha = 0.35f), RoundedCornerShape(9.dp))
                )
            }
            Spacer(Modifier.width(16.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "剩余总量",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = Formatters.gramsToKgUpToTwoDecimalsWithUnit(detail.remainingGrams),
                    style = MaterialTheme.typography.displaySmall.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.onPrimaryContainer
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = "${detail.rolls} 卷 · 估值 ${money(detail.valueCents)}",
                    style = MaterialTheme.typography.bodySmall.tnum(),
                    color = scheme.onPrimaryContainer.copy(alpha = 0.8f)
                )
            }
        }
    }
}

@Composable
private fun ColorDetailSpecs(detail: ColorStockDetail, displayColor: Color) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "规格分布",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${detail.specs.size} 种规格",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        val maxGrams = detail.specs.maxOfOrNull { it.remainingGrams }?.coerceAtLeast(1L) ?: 1L
        detail.specs.forEachIndexed { index, spec ->
            if (index > 0) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
            Column(modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = spec.displayName,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f)
                    )
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "${spec.rolls} 卷",
                            style = MaterialTheme.typography.labelLarge.tnum(),
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                        Text(
                            text = Formatters.gramsToKgUpToTwoDecimalsWithUnit(spec.remainingGrams),
                            style = MaterialTheme.typography.labelSmall.tnum(),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1
                        )
                    }
                }
                Spacer(Modifier.height(8.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((spec.remainingGrams.toFloat() / maxGrams).coerceIn(0f, 1f))
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(999.dp))
                            .background(displayColor)
                    )
                }
            }
        }
    }
}

@Composable
private fun ColorDetailRolls(detail: ColorStockDetail) {
    DetailCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "库存单卷",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f)
            )
            Text(
                text = "${detail.rolls} 卷",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Spacer(Modifier.height(2.dp))
        detail.items.forEachIndexed { index, roll ->
            if (index > 0) {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant
                )
            }
            ColorDetailRollRow(roll, detail.hex)
        }
    }
}

@Composable
private fun ColorDetailRollRow(roll: ColorStockRoll, hex: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorDots(hexes = listOf(hex), size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "${shortRollNumber(roll.ticketNo)} · ${roll.brandName} · ${rollTypeLabel(roll)}",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = "${roll.status.label} · ${roll.inboundDate} 入库",
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "${roll.remainingGrams} / ${roll.unitWeightGrams} g",
                style = MaterialTheme.typography.labelLarge.tnum(),
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
            Text(
                text = "${Formatters.remainingPercent(roll.remainingGrams, roll.unitWeightGrams)}% · ${money(roll.valueCents)}",
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
        }
    }
}

private fun rollTypeLabel(roll: ColorStockRoll): String =
    if (roll.subtypeName.isBlank()) roll.typeName else "${roll.typeName}-${roll.subtypeName}"

/* ────────────────────────── 消耗趋势桶明细抽屉 ────────────────────────── */

/**
 * 消耗明细底部抽屉：按内容自适应高度（最高 560dp），避免 1–2 条记录时撑出整屏大面积留白。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BucketUsageSheet(
    detail: BucketUsageDetail,
    onDismiss: () -> Unit
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        scrimColor = Color.Black.copy(alpha = 0.36f)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(max = 560.dp)
                .navigationBarsPadding()
                .padding(start = 20.dp, end = 20.dp, bottom = 16.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = com.materialmate.app.ui.theme.appStrings.bucketDetailTitle,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = detail.fullLabel,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = {
                    scope.launch {
                        sheetState.hide()
                        onDismiss()
                    }
                }) {
                    Icon(Icons.Outlined.Close, contentDescription = "关闭消耗明细")
                }
            }
            Spacer(Modifier.height(10.dp))
            WorkshopInsetBlock(cornerRadius = 16.dp) {
                Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        DetailMetric(
                            label = "消耗量",
                            value = "${detail.usageGrams} g",
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "折合金额",
                            value = Formatters.centsToYuanWithSymbol(detail.usageCostCents),
                            modifier = Modifier.weight(1f)
                        )
                        DetailMetric(
                            label = "明细",
                            value = "${detail.rows.size} 条",
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (detail.estimatedGrams > 0) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "其中估算 ${detail.estimatedGrams} g",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            if (detail.rows.isEmpty()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 28.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "该时段暂无消耗",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "登记消耗或发生库存调低后会显示在这里",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f, fill = false),
                    contentPadding = PaddingValues(top = 2.dp, bottom = 10.dp)
                ) {
                    itemsIndexed(detail.rows, key = { _, row -> row.key }) { index, row ->
                        if (index > 0) {
                            HorizontalDivider(
                                thickness = 0.5.dp,
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }
                        UsageDetailRow(row)
                    }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                text = "仅展示有真实记录的消耗流水，按登记时间从新到旧排列；不再对缺失的历史做线性估算。",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun UsageDetailRow(row: UsageDetail) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 10.dp)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically
    ) {
        ColorDots(hexes = row.hexes.ifEmpty { FALLBACK_USAGE_DOT }, size = 18.dp)
        Spacer(Modifier.width(10.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = row.material,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            Spacer(Modifier.height(2.dp))
            val time = row.occurredAt?.let { formatConsumeTime(it) }
            val source = when {
                row.estimated -> "线性估算"
                row.kind == ConsumptionKind.CONSUME -> "消耗登记"
                row.kind == ConsumptionKind.ADJUST -> "库存调低"
                else -> "库存变动"
            }
            Text(
                text = listOfNotNull(time, source).joinToString(" · "),
                style = MaterialTheme.typography.bodySmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            if (row.detail.isNotBlank()) {
                Text(
                    text = row.detail,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Text(
                text = "-${row.grams} g",
                style = MaterialTheme.typography.labelLarge.tnum(),
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                maxLines = 1,
                modifier = Modifier
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.72f))
                    .padding(horizontal = 8.dp, vertical = 2.dp)
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = Formatters.centsToYuanWithSymbol(row.costCents),
                style = MaterialTheme.typography.labelSmall.tnum(),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1
            )
            if (row.estimated) {
                Text(
                    text = "估算",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1
                )
            }
        }
    }
}

private val FALLBACK_USAGE_DOT = listOf("#8B93A3")
private val PRICE_DATE_FORMATTER: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyy-MM-dd")

private fun formatPriceDate(date: LocalDate): String = date.format(PRICE_DATE_FORMATTER)
