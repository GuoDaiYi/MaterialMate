package com.materialmate.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import java.util.Locale

fun parseHexColor(hex: String): Color = try {
    val normalized = if (hex.startsWith("#")) hex else "#$hex"
    Color(android.graphics.Color.parseColor(normalized))
} catch (_: IllegalArgumentException) {
    Color(0xFF9AA0A6)
}

fun colorToHex(color: Color): String =
    String.format(Locale.US, "#%08X", color.toArgb())

@Composable
fun ColorSwatch(
    hex: String,
    modifier: Modifier = Modifier,
    size: Dp = 20.dp
) {
    val color = remember(hex) { parseHexColor(hex) }
    Box(
        modifier = modifier
            .size(size)
            .clip(CircleShape)
    ) {
        if (color.alpha < 1f) {
            Canvas(modifier = Modifier.matchParentSize()) {
                val cells = 4
                val cellSize = this.size.minDimension / cells
                for (row in 0 until cells) {
                    for (column in 0 until cells) {
                        val checkerColor = if ((row + column) % 2 == 0) {
                            Color(0xFFD9D9D9)
                        } else {
                            Color.White
                        }
                        drawRect(
                            color = checkerColor,
                            topLeft = Offset(column * cellSize, row * cellSize),
                            size = Size(cellSize, cellSize)
                        )
                    }
                }
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(color)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, Color(0x33000000), CircleShape)
        )
    }
}

@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    trailing: (@Composable () -> Unit)? = null
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(top = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.weight(1f)
        )
        trailing?.invoke()
    }
}

/**
 * 耗材圆盘：用环形刻度表示剩余量，剩余百分比越高，环绕的耗材圈越完整。
 */
@Composable
fun SpoolGauge(
    hex: String,
    percent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp
) {
    val filamentColor = remember(hex) {
        val base = parseHexColor(hex)
        when {
            base.alpha < 1f -> base.copy(alpha = 0.55f)
            base.luminance() > 0.8f -> lerp(base, Color(0xFF6F7979), 0.5f)
            else -> base
        }
    }
    val safePercent = percent.coerceIn(0, 100)
    val trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.22f)
    val hubColor = MaterialTheme.colorScheme.surface
    val rimColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.6f)

    Canvas(modifier = modifier.size(size)) {
        val dimension = this.size.minDimension
        val strokeWidth = dimension * 0.22f
        val inset = strokeWidth / 2f
        val arcSize = Size(dimension - strokeWidth, dimension - strokeWidth)
        val topLeft = Offset(inset, inset)

        drawArc(
            color = trackColor,
            startAngle = -90f,
            sweepAngle = 360f,
            useCenter = false,
            topLeft = topLeft,
            size = arcSize,
            style = Stroke(width = strokeWidth)
        )

        if (safePercent > 0) {
            drawArc(
                color = filamentColor,
                startAngle = -90f,
                sweepAngle = 360f * safePercent / 100f,
                useCenter = false,
                topLeft = topLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
            )
        }

        val hubRadius = dimension * 0.17f
        drawCircle(color = hubColor, radius = hubRadius)
        drawCircle(
            color = rimColor,
            radius = hubRadius,
            style = Stroke(width = 1.dp.toPx())
        )
        drawCircle(
            color = rimColor,
            radius = dimension / 2f - 0.5.dp.toPx(),
            style = Stroke(width = 1.dp.toPx())
        )
    }
}
