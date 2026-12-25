package com.materialmate.app.ui.theme

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.mutableStateMapOf

/**
 * 杂志式页面大标题（无传统 TopAppBar 框体）：
 * 小号鲜叶绿眉题 + 醒目左对齐大字标题，直接呼吸在宣纸白背景之上。
 */
@Composable
fun EditorialHeader(
    eyebrow: String,
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    val scheme = MaterialTheme.colorScheme
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Bottom
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = eyebrow,
                style = MaterialTheme.typography.labelSmall.tnum(),
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.8.sp,
                color = scheme.primary
            )
            Spacer(Modifier.height(2.dp))
            Text(
                text = title,
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
                color = scheme.onBackground,
                modifier = Modifier.semantics { heading() }
            )
        }
        if (trailing != null) {
            Spacer(Modifier.width(12.dp))
            trailing()
        }
    }
}

/**
 * 瑞士细线选项卡（Underline Tabs）：告别厚重胶囊轨道，用粗细鲜明的叶绿底线指示当前项。
 */
@Composable
fun <T> EditorialUnderlineTabs(
    options: List<T>,
    selected: T,
    label: (T) -> String,
    onSelect: (T) -> Unit,
    modifier: Modifier = Modifier
) {
    if (options.isEmpty()) return
    val scheme = MaterialTheme.colorScheme
    val haptic = LocalHapticFeedback.current
    val density = LocalDensity.current
    val indicatorWidthPx = with(density) { 28.dp.toPx() }
    val tabCenters = remember(options.size) { mutableStateMapOf<Int, Float>() }
    val selectedIndex = options.indexOf(selected).coerceAtLeast(0)
    val targetCenter = tabCenters[selectedIndex] ?: 0f
    val animatedCenter = animateFloatAsState(
        targetValue = targetCenter,
        animationSpec = MotionSprings.SlidingPill,
        label = "underlineTabCenter"
    )
    val hasMeasured = targetCenter > 0f

    Column(modifier = modifier.fillMaxWidth()) {
        Box(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(24.dp)
            ) {
                options.forEachIndexed { index, option ->
                    val isSelected = option == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) scheme.onBackground else scheme.onSurfaceVariant,
                        animationSpec = tween(MotionDurations.Micro, easing = MotionCurves.Standard),
                        label = "underlineTabText"
                    )
                    Column(
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .onGloballyPositioned { coords ->
                                tabCenters[index] = coords.positionInParent().x + coords.size.width / 2f
                            }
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
                        verticalArrangement = Arrangement.SpaceBetween,
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = label(option),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = textColor,
                            maxLines = 1
                        )
                        Spacer(Modifier.height(11.dp))
                    }
                }
            }

            // 共享 GPU 滑动叶绿指示线（零 relayout）
            if (hasMeasured) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .graphicsLayer {
                            translationX = animatedCenter.value - indicatorWidthPx / 2f
                        }
                        .width(28.dp)
                        .height(3.dp)
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.primary)
                )
            }
        }
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(1.dp)
                .background(scheme.outlineVariant.copy(alpha = 0.8f))
        )
    }
}

/**
 * 扁平手账容器（零阴影，1dp 利落描边或纯色块填充）。
 */
@Composable
fun WorkshopCard(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 20.dp,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    borderColor: Color? = null,
    borderWidth: Dp = 1.dp,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    val resolvedBorder = borderColor ?: scheme.outlineVariant.copy(alpha = 0.85f)
    val border = if (borderWidth > 0.dp) BorderStroke(borderWidth, resolvedBorder) else null
    val shape = RoundedCornerShape(cornerRadius)

    if (onClick != null) {
        Surface(
            onClick = onClick,
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = border
        ) {
            Column(content = content)
        }
    } else {
        Surface(
            modifier = modifier.fillMaxWidth(),
            shape = shape,
            color = containerColor,
            border = border
        ) {
            Column(content = content)
        }
    }
}

/**
 * 无边框纯色块内衬（用于 Bento 指标格与轻量信息底衬）。
 */
@Composable
fun WorkshopInsetBlock(
    modifier: Modifier = Modifier,
    cornerRadius: Dp = 18.dp,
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
 * 紧凑下划线 / 胶囊分段选择器（零阴影，用于时间窗口、主题等）。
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
            val thumbIndex = animateFloatAsState(
                targetValue = selectedIndex.toFloat(),
                animationSpec = MotionSprings.SlidingPill,
                label = "segmentThumbIndex"
            )
            Surface(
                modifier = Modifier
                    .graphicsLayer {
                        translationX = size.width * thumbIndex.value
                    }
                    .width(segmentWidth)
                    .fillMaxHeight(),
                shape = thumbShape,
                color = scheme.primary
            ) {}
            Row(modifier = Modifier.fillMaxSize()) {
                options.forEach { option ->
                    val isSelected = option == selected
                    val textColor by animateColorAsState(
                        targetValue = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                        animationSpec = tween(durationMillis = MotionDurations.Micro, easing = MotionCurves.Standard),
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
 * 宣纸白细线搜索框：白底 + 1dp 柔和细边，利落清爽，最小 48dp 热区。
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
        shape = RoundedCornerShape(14.dp),
        color = scheme.surface,
        border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.9f))
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 48.dp)
                .padding(start = 14.dp, end = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Search,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(19.dp)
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
                        color = scheme.onSurfaceVariant.copy(alpha = 0.8f),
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
 * 材小管专属矢量图标：3D 打印挤出喷嘴 + 挤出耗材丝。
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
            path(fill = SolidColor(Color.Black)) {
                moveTo(9f, 2.5f)
                lineTo(15f, 2.5f)
                lineTo(15f, 6.2f)
                lineTo(9f, 6.2f)
                close()
            }
            path(fill = SolidColor(Color.Black)) {
                moveTo(6f, 7.2f)
                lineTo(18f, 7.2f)
                lineTo(18f, 11.7f)
                lineTo(13.6f, 17f)
                lineTo(10.4f, 17f)
                lineTo(6f, 11.7f)
                close()
            }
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
