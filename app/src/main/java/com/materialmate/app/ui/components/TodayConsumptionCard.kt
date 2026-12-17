package com.materialmate.app.ui.components

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.materialmate.app.domain.Formatters

/**
 * 「今日消耗」看板（v5.2 从数据页迁到消耗页最开头）。
 *
 * 展示当天真实消耗克数与按流水当时单卷价折算的金额，数据来自 usage_daily
 * 的当天聚合行（与原先数据页的 TodayCard 完全同口径）。克数 ≥ 1000 g 时
 * 仍然直接以 g 显示，保留「今日消耗」原有的读数习惯。
 *
 * [grams] / [costCents] 为 null 表示首次有界快照尚未返回：此时显示破折号占位，
 * 不用 0 g 冒充「今天还没有消耗」。
 */
@Composable
fun TodayConsumptionCard(
    grams: Long?,
    costCents: Long?,
    modifier: Modifier = Modifier
) {
    val gramsText = grams?.let { "$it g" } ?: "— g"
    val costText = costCents?.let { Formatters.centsToYuanWithSymbol(it) } ?: "—"
    val description = if (grams != null && costCents != null) {
        "今日消耗 $grams g，折合 $costText"
    } else {
        "今日消耗正在读取"
    }
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .semantics(mergeDescendants = true) { contentDescription = description },
        shape = RoundedCornerShape(24.dp),
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Text(
                text = "今日消耗",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = gramsText,
                    style = MaterialTheme.typography.headlineLarge,
                    fontWeight = FontWeight.Bold
                )
                Spacer(Modifier.weight(1f))
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(
                        text = "折合",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = costText,
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }
    }
}
