package com.materialmate.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.materialmate.app.data.settings.ThemeMode

/**
 * 工坊卡片：浅色模式依靠背景与纯白卡面的微色差 + 极细 0.5dp 描边 + 轻阴影浮出，
 * 深色模式依靠抬升灰阶 + 克制边框区分，告别满屏 1dp 粗线框。
 */
@Composable
fun WorkshopCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val shape = RoundedCornerShape(cornerRadius)
    val borderColor = if (isDark) {
        scheme.outlineVariant.copy(alpha = 0.85f)
    } else {
        scheme.outlineVariant.copy(alpha = 0.55f)
    }
    val elevation = if (isDark) 0.dp else 1.dp

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = scheme.surface,
            shadowElevation = elevation,
            border = BorderStroke(0.5.dp, borderColor)
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = scheme.surface,
            shadowElevation = elevation,
            border = BorderStroke(0.5.dp, borderColor)
        ) {
            Column(content = content)
        }
    }
}

/**
 * 工坊内嵌区块：无边框色调底块，用于统计条、指标汇总与分组内衬。
 */
@Composable
fun WorkshopInsetBlock(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 14.dp,
    color: Color = MaterialTheme.colorScheme.surfaceContainer,
    content: @Composable ColumnScope.() -> Unit
) {
    Surface(
        modifier = modifier.fillMaxWidth(),
        shape = RoundedCornerShape(cornerRadius),
        color = color
    ) {
        Column(content = content)
    }
}

/**
 * 一体化滑动分段选择器（Sliding Pill Segmented Control）。
 *
 * 视觉轨道高度 [trackHeight]（默认 38dp），外部容器保证至少 48dp 可点热区；
 * 选中滑块使用纯净卡片面 + 轻微投影在色调轨道内平滑滑动，减少多枚独立描边按钮的割裂感。
 */
@Composable
fun <T> WorkshopSegmentedControl(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier,
    icon: ((T) -> ImageVector)? = null,
    trackHeight: Dp = 38.dp,
    touchHeight: Dp = 48.dp
) {
    if (options.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val isDark = scheme.surface.luminance() < 0.5f
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val trackShape = RoundedCornerShape(12.dp)
    val thumbShape = RoundedCornerShape(9.dp)
    val inset = 3.dp

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(touchHeight.coerceAtLeast(trackHeight)),
        contentAlignment = Alignment.Center
    ) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxWidth()
                .height(trackHeight)
                .clip(trackShape)
                .background(scheme.surfaceContainer)
                .padding(inset)
        ) {
            val count = options.size
            val segmentWidth = maxWidth / count
            val thumbOffset by animateDpAsState(
                targetValue = segmentWidth * selectedIndex,
                animationSpec = tween(durationMillis = 220, easing = FastOutSlowInEasing),
                label = "segmentThumbOffset"
            )
            // 滑动胶囊底板
            Box(
                modifier = Modifier
                    .offset { IntOffset(thumbOffset.roundToPx(), 0) }
                    .width(segmentWidth)
                    .fillMaxHeight()
                    .shadow(
                        elevation = if (isDark) 0.dp else 1.5.dp,
                        shape = thumbShape,
                        ambientColor = Color.Black.copy(alpha = 0.14f),
                        spotColor = Color.Black.copy(alpha = 0.14f)
                    )
                    .clip(thumbShape)
                    .background(if (isDark) scheme.surfaceContainerHighest else scheme.surface)
            )
            Row(modifier = Modifier.fillMaxSize()) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) scheme.primary else scheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = 180),
                        label = "segmentTextColor"
                    )
                    Row(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .clip(thumbShape)
                            .clickable(
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                onClick = {
                                    if (!isSelected) {
                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                    }
                                    onSelect(option)
                                }
                            )
                            .semantics {
                                this.selected = isSelected
                                role = Role.Tab
                            },
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (icon != null) {
                            Icon(
                                imageVector = icon(option),
                                contentDescription = null,
                                tint = textColor,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                        }
                        Text(
                            text = label(option),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }
        }
    }
}

/**
 * 紧凑型工坊胶囊搜索框：最小 48dp 无障碍触控高度，无外层浮动 Label 空白，适合列表顶部高频过滤。
 */
@Composable
fun WorkshopSearchField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp),
        shape = RoundedCornerShape(999.dp),
        color = scheme.surfaceContainerHigh
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 16.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = scheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Box(
                modifier = Modifier.weight(1f),
                contentAlignment = Alignment.CenterStart
            ) {
                if (value.isEmpty()) {
                    Text(
                        text = placeholder,
                        style = MaterialTheme.typography.bodyMedium,
                        color = scheme.onSurfaceVariant.copy(alpha = 0.85f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                BasicTextField(
                    value = value,
                    onValueChange = onValueChange,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = scheme.onSurface),
                    cursorBrush = SolidColor(scheme.primary),
                    modifier = Modifier
                        .fillMaxWidth()
                        .semantics { contentDescription = placeholder }
                )
            }
            if (value.isNotEmpty()) {
                IconButton(
                    onClick = { onValueChange("") },
                    modifier = Modifier.size(48.dp)
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Close,
                        contentDescription = "清除搜索",
                        tint = scheme.onSurfaceVariant,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

/**
 * 材小管专属矢量图标：3D 打印挤出喷嘴 + 挤出耗材丝，替代原先容易误解的「水滴」图标。
 */
object WorkshopIcons {
    val FilamentNozzleOutlined: ImageVector by lazy {
        ImageVector.Builder(
            name = "FilamentNozzleOutlined",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // 上部耗材进料管
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(9f, 3f)
                lineTo(15f, 3f)
                lineTo(15f, 7f)
                lineTo(9f, 7f)
                close()
            }
            // 加热块 + 锥形喷嘴
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(6.5f, 7f)
                lineTo(17.5f, 7f)
                lineTo(17.5f, 11.5f)
                lineTo(13.5f, 16.5f)
                lineTo(10.5f, 16.5f)
                lineTo(6.5f, 11.5f)
                close()
            }
            // 挤出的线材弧线
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 1.9f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 16.5f)
                lineTo(12f, 18.5f)
                curveTo(12f, 20f, 10.6f, 21f, 8.8f, 21f)
                lineTo(6f, 21f)
                moveTo(12f, 18.5f)
                curveTo(12f, 20f, 13.4f, 21f, 15.2f, 21f)
                lineTo(18f, 21f)
            }
        }.build()
    }

    val FilamentNozzleFilled: ImageVector by lazy {
        ImageVector.Builder(
            name = "FilamentNozzleFilled",
            defaultWidth = 24.dp,
            defaultHeight = 24.dp,
            viewportWidth = 24f,
            viewportHeight = 24f
        ).apply {
            // 实心进料管
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 2.5f)
                lineTo(15f, 2.5f)
                lineTo(15f, 6.2f)
                lineTo(9f, 6.2f)
                close()
            }
            // 实心加热块 + 喷嘴
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 7.2f)
                lineTo(18f, 7.2f)
                lineTo(18f, 11.7f)
                lineTo(13.6f, 17f)
                lineTo(10.4f, 17f)
                lineTo(6f, 11.7f)
                close()
            }
            // 挤出的线材底线
            path(
                stroke = SolidColor(Color.Black),
                strokeLineWidth = 2.1f,
                strokeLineCap = StrokeCap.Round,
                strokeLineJoin = StrokeJoin.Round
            ) {
                moveTo(12f, 16.5f)
                lineTo(12f, 18.5f)
                curveTo(12f, 20f, 10.6f, 21f, 8.8f, 21f)
                lineTo(6f, 21f)
                moveTo(12f, 18.5f)
                curveTo(12f, 20f, 13.4f, 21f, 15.2f, 21f)
                lineTo(18f, 21f)
            }
        }.build()
    }
}

@Preview(showBackground = true, name = "Workshop Components Light")
@Composable
private fun WorkshopPrimitivesLightPreview() {
    MaterialMateTheme(mode = ThemeMode.LIGHT) {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WorkshopSegmentedControl(
                options = listOf("耗材", "料盘"),
                selected = "耗材",
                label = { it },
                onSelect = {}
            )
            WorkshopSearchField(
                value = "",
                onValueChange = {},
                placeholder = "品牌 / 颜色 / 单号 / 料盘"
            )
            WorkshopCard {
                Column(Modifier.padding(16.dp)) {
                    Text("Tactile Workshop Card", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("6.42 kg · ¥164.79", style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}

@Preview(showBackground = true, name = "Workshop Components Dark")
@Composable
private fun WorkshopPrimitivesDarkPreview() {
    MaterialMateTheme(mode = ThemeMode.DARK) {
        Column(
            modifier = Modifier
                .background(MaterialTheme.colorScheme.background)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            WorkshopSegmentedControl(
                options = listOf("7 天", "30 天", "3 个月", "6 个月", "1 年"),
                selected = "30 天",
                label = { it },
                onSelect = {}
            )
            WorkshopCard {
                Column(Modifier.padding(16.dp)) {
                    Text("深色工坊卡片", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(4.dp))
                    Text("330 g · ¥10.90", style = MaterialTheme.typography.headlineMedium)
                }
            }
        }
    }
}
