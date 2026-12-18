package com.materialmate.app.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.domain.Formatters
import com.materialmate.app.ui.theme.MaterialMateTheme
import com.materialmate.app.ui.theme.tnum

/**
 * 「今日消耗」看板（工坊 Hero 卡片风格）。
 *
 * 展示当天真实消耗克数与按流水当时单卷价折算的金额，数据来自 usage_daily
 * 的当天聚合行。克数 ≥ 1000 g 时仍然直接以 g 显示，保留「今日消耗」的读数习惯。
 *
 * [grams] / [costCents] 为 null 表示首次有界快照尚未返回：此时显示破折号占位，
 * 不用 0 g 冒充「今天还没有消耗」。
 */
@Composable
fun TodayConsumptionCard(
    grams: Long?,
    costCents: Long?,
    modifier: Modifier = Modifier,
    todayCount: Int? = null
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val gramsValue = grams?.toString() ?: "—"
    val costText = costCents?.let { Formatters.centsToYuanWithSymbol(it) } ?: "—"
    val description = if (grams != null && costCents != null) {
        "今日消耗 $grams g，折合 $costText"
    } else {
        "今日消耗正在读取"
    }
    val gradient = if (isDark) {
        Brush.horizontalGradient(
            colors = listOf(
                scheme.primaryContainer.copy(alpha = 0.55f),
                scheme.surfaceContainerHigh
            )
        )
    } else {
        Brush.horizontalGradient(
            colors = listOf(
                scheme.primaryContainer.copy(alpha = 0.45f),
                scheme.surface
            )
        )
    }
    val shape = RoundedCornerShape(22.dp)
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = description },
        shape = shape,
        color = scheme.surface,
        shadowElevation = if (isDark) 0.dp else 1.dp,
        border = BorderStroke(
            width = 0.75.dp,
            color = scheme.primary.copy(alpha = if (isDark) 0.32f else 0.2f)
        )
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(gradient)
                .padding(horizontal = 18.dp, vertical = 16.dp)
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "今日消耗",
                        style = MaterialTheme.typography.labelLarge,
                        color = scheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    if (todayCount != null) {
                        Text(
                            text = if (todayCount == 0) "今日暂无记录" else "今日 $todayCount 笔",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSecondaryContainer,
                            modifier = Modifier
                                .clip(RoundedCornerShape(999.dp))
                                .background(scheme.secondaryContainer.copy(alpha = 0.85f))
                                .padding(horizontal = 9.dp, vertical = 3.dp)
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Bottom
                ) {
                    Row(verticalAlignment = Alignment.Bottom) {
                        Text(
                            text = gramsValue,
                            style = MaterialTheme.typography.displaySmall.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.onSurface
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            text = "g",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = scheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Column(horizontalAlignment = Alignment.End) {
                        Text(
                            text = "折合花费",
                            style = MaterialTheme.typography.labelSmall,
                            color = scheme.onSurfaceVariant
                        )
                        Text(
                            text = costText,
                            style = MaterialTheme.typography.headlineSmall.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.primary
                        )
                    }
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Today Card Light")
@Composable
private fun TodayConsumptionCardLightPreview() {
    MaterialMateTheme(mode = ThemeMode.LIGHT) {
        Box(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) {
            TodayConsumptionCard(grams = 330L, costCents = 1090L, todayCount = 3)
        }
    }
}

@Preview(showBackground = true, name = "Today Card Dark")
@Composable
private fun TodayConsumptionCardDarkPreview() {
    MaterialMateTheme(mode = ThemeMode.DARK) {
        Box(Modifier.background(MaterialTheme.colorScheme.background).padding(16.dp)) {
            TodayConsumptionCard(grams = 330L, costCents = 1090L, todayCount = 3)
        }
    }
}
