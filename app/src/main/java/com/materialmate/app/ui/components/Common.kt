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
