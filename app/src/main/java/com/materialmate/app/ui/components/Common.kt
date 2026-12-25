package com.materialmate.app.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

// 料盘拖动吸附：落在 50 g 整档 ±10 g 内时磁吸到整档
private const val SNAP_RANGE_GRAMS = 10

// 料盘窗内的同心筋条数量：与六个观察窗一一对应，多色时按圈分层上色
private const val RIB_COUNT = 6

fun parseHexColor(hex: String): Color = try {    val normalized = if (hex.startsWith("#")) hex else "#$hex"
    Color(android.graphics.Color.parseColor(normalized))
} catch (_: Exception) {
    Color(0xFF8B93A3)
}

/**
 * 线材色用于色块 / 竖条时的可读性修正，规则与料盘（[SpoolGauge]）一致：
 * 深色主题下过暗的线材提亮、浅色主题下过亮的线材压暗，半透明色保持原样。
 * 只影响展示，不改写库存里保存的颜色值。
 */
fun filamentDisplayColor(
    hex: String,
    isDark: Boolean,
    onSurface: Color,
    onSurfaceVariant: Color
): Color {
    val base = parseHexColor(hex)
    return when {
        base.alpha < 1f -> base
        isDark && base.luminance() < 0.12f -> lerp(base, onSurface, 0.35f)
        base.luminance() > 0.8f -> lerp(base, onSurfaceVariant, 0.62f)
        else -> base
    }
}

/** 半透明色的棋盘格跟随主题，深浅色下都能看清底纹；供单色与多色圆形色标共用。 */
@Composable
private fun Checkerboard(modifier: Modifier = Modifier) {
    val checkerLight = MaterialTheme.colorScheme.surface
    val checkerDark = MaterialTheme.colorScheme.surfaceVariant
    Canvas(modifier = modifier) {
        val cells = 4
        val cellSize = this.size.minDimension / cells
        for (row in 0 until cells) {
            for (column in 0 until cells) {
                val checkerColor = if ((row + column) % 2 == 0) {
                    checkerDark
                } else {
                    checkerLight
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
            Checkerboard(modifier = Modifier.matchParentSize())
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .background(color)
        )
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, MaterialTheme.colorScheme.outlineVariant, CircleShape)
        )
    }
}

/**
 * 一卷耗材的圆形色标：单色为实心圆，多色在同一个圆内等分扇形（最多 [maxDots] 色）。
 * 颜色之间没有主次，因此不再并排多个小圆点，也不取其中某一个颜色代表整卷。
 */
@Composable
fun ColorDots(
    hexes: List<String>,
    size: Dp = 14.dp,
    maxDots: Int = 3
) {
    val colors = remember(hexes, maxDots) { hexes.take(maxDots).map(::parseHexColor) }
    if (colors.isEmpty()) return
    val outline = MaterialTheme.colorScheme.outlineVariant
    Box(
        modifier = Modifier
            .size(size)
            .clip(CircleShape)
    ) {
        if (colors.any { it.alpha < 1f }) {
            Checkerboard(modifier = Modifier.matchParentSize())
        }
        Canvas(modifier = Modifier.matchParentSize()) {
            if (colors.size == 1) {
                drawCircle(color = colors[0])
            } else {
                val step = 360f / colors.size
                colors.forEachIndexed { index, color ->
                    drawArc(
                        color = color,
                        startAngle = index * step - 90f,
                        // 极小重叠消除相邻扇形之间的抗锯齿缝隙，不改变各色占比
                        sweepAngle = step + 0.6f,
                        useCenter = true
                    )
                }
            }
        }
        Box(
            modifier = Modifier
                .matchParentSize()
                .border(1.dp, outline, CircleShape)
        )
    }
}

/**
 * 耗材圆盘：六个带筋条的观察窗 + 轴孔 + 细外圈，剩余量由筋条染色表达
 * （从正上方开始顺时针，剩余部分筋条取线材色，已用掉部分筋条保持中性灰）。
 */
@Composable
fun SpoolGauge(
    hexes: List<String>,
    percent: Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    paintSeed: Int = 0
) {
    val currentPercent by rememberUpdatedState(percent)
    SpoolGauge(
        hexes = hexes,
        percentProvider = { currentPercent },
        modifier = modifier,
        size = size,
        paintSeed = paintSeed
    )
}

/**
 * 零分配动画版 [SpoolGauge]：传入 [percentProvider] 在绘制阶段延迟读取百分比，
 * 动画期间不触发重组、不重建 `drawWithCache`，复用单个 `Path` 对象完成扇区裁剪。
 */
@Composable
fun SpoolGauge(
    hexes: List<String>,
    percentProvider: () -> Int,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    paintSeed: Int = 0
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val contrastColor = scheme.onSurfaceVariant
    val safeHexes = hexes.ifEmpty { listOf("#8B93A3") }
    // 每种线材色都要单独做明暗修正：白色压暗、深色提亮，保证浅色 / 深色主题下都读得出
    val filamentColors = remember(safeHexes, contrastColor, isDark, scheme.onSurface) {
        safeHexes.map { hex ->
            val base = parseHexColor(hex)
            when {
                base.alpha < 1f -> base.copy(alpha = 0.55f)
                isDark && base.luminance() < 0.12f -> lerp(base, scheme.onSurface, 0.35f)
                base.luminance() > 0.8f -> lerp(base, contrastColor, 0.62f)
                else -> base
            }
        }
    }
    // 多色时哪个颜色落在哪一圈由种子打散：同一卷稳定，不同卷可以不同
    val bandOfRib = remember(safeHexes.size, paintSeed) {
        ribbonBands(safeHexes.size, paintSeed)
    }
    // 盘面与窗底改为半透明：几何不变，只让盘面更通透，内部筋条的真实色更容易透出来
    val faceColor = lerp(scheme.surface, scheme.surfaceVariant, if (isDark) 0.35f else 0.25f)
        .copy(alpha = 0.55f)
    val windowBase = (if (isDark) {
        scheme.surfaceVariant
    } else {
        lerp(scheme.surface, scheme.surfaceVariant, 0.3f)
    }).copy(alpha = 0.45f)
    val windowOutline = scheme.outline.copy(alpha = if (isDark) 0.7f else 0.55f)
    // 未剩余部分的筋条略压淡，与染色的剩余部分拉开明度差（白色线材染色后偏灰，靠明度差才读得出）
    val ribColor = if (isDark) {
        scheme.onSurfaceVariant.copy(alpha = 0.42f)
    } else {
        scheme.outline.copy(alpha = 0.55f)
    }
    val hubColor = scheme.surface
    val holeColor = scheme.surfaceVariant
    val hubOutline = scheme.outline.copy(alpha = 0.8f)

    Spacer(
        modifier = modifier
            .size(size)
            // 料盘几何（六个观察窗路径、筋条路径与半径）与百分比完全解耦，
            // 仅在尺寸/配色/种子变化时构建一次；剩余量扇区复用同一个 Path。
            .drawWithCache {
                val dimension = this.size.minDimension
                val center = Offset(dimension / 2f, dimension / 2f)
                fun radius(value: Float) = dimension * value / 100f

                // 六个观察窗沿 60° 等分排布，每个窗 44°、窗间留 16°，内外缘与四角均做圆角
                val windowSweep = 44f
                val ribInset = 5f
                val windows = List(6) { index ->
                    buildWindowPath(
                        center = center,
                        outerRadius = radius(40.2f),
                        innerRadius = radius(19.3f),
                        startAngleFromTop = index * 60f - windowSweep / 2f,
                        sweep = windowSweep,
                        cornerRadius = radius(1.4f)
                    )
                }

                // 窗内六条同心筋条：每条单独一条 Path，才能按圈用不同颜色。
                // 沿观察窗径向等距排布，内外各留约 0.8% 净距：最内 21.6%、步长 3.25%，
                // 染色加粗后半宽 0.875%，最外一条外缘 38.725% 不会压到窗框内缘 39.545%。
                val ribStart = 21.6f
                val ribStep = 3.25f
                val ribRadii = List(RIB_COUNT) { slot -> radius(ribStart + slot * ribStep) }
                val ribPaths = ribRadii.map { r ->
                    val rect = Rect(center.x - r, center.y - r, center.x + r, center.y + r)
                    Path().apply {
                        for (index in 0 until 6) {
                            val start = index * 60f - windowSweep / 2f + ribInset
                            addArc(rect, start - 90f, windowSweep - ribInset * 2f)
                        }
                    }
                }

                // 复用扇区 Path 与 Rect，动画期间零分配
                val sliceRadius = radius(41f)
                val sliceRect = Rect(
                    center.x - sliceRadius,
                    center.y - sliceRadius,
                    center.x + sliceRadius,
                    center.y + sliceRadius
                )
                val fillSlice = Path()

                // 笔刷 / 颜色在缓存阶段算好，onDrawBehind 每帧只提交绘制，不再分配对象。
                val neutralRibStroke = Stroke(
                    width = max(radius(1.05f), 0.62f),
                    cap = StrokeCap.Round
                )
                val filledRibStroke = Stroke(
                    width = max(radius(1.75f), 0.92f),
                    cap = StrokeCap.Round
                )
                val windowOutlineStroke = Stroke(
                    width = max(radius(1.31f), 0.72f),
                    join = StrokeJoin.Round
                )
                val hubOutlineStroke = Stroke(width = max(radius(1.5f), 0.8f))
                val holeOutlineStroke = Stroke(width = max(radius(0.9f), 0.6f))
                val outerStroke = Stroke(width = max(radius(1.1f), 0.7f))
                val outerColor = scheme.onSurface.copy(alpha = 0.9f)
                val hubSectorSize = Size(radius(12f) * 2f, radius(12f) * 2f)
                val hubSectorTopLeft = Offset(
                    center.x - radius(12f),
                    center.y - radius(12f)
                )
                val ribColors = IntArray(ribPaths.size) { index ->
                    bandOfRib[index] % filamentColors.size
                }

                onDrawBehind {
                    val safePercent = percentProvider().coerceIn(0, 100)

                    // 盘面
                    drawCircle(
                        color = faceColor,
                        radius = radius(45.5f),
                        center = center
                    )

                    // 观察窗底 + 中性灰筋条
                    for (window in windows) {
                        drawPath(window, color = windowBase)
                    }
                    ribPaths.forEach { path ->
                        drawPath(path = path, color = ribColor, style = neutralRibStroke)
                    }

                    // 剩余部分的筋条按圈染色；未剩余部分保持中性灰
                    if (safePercent >= 100) {
                        ribPaths.forEachIndexed { index, path ->
                            drawPath(
                                path = path,
                                color = filamentColors[ribColors[index]],
                                style = filledRibStroke
                            )
                        }
                    } else if (safePercent > 0) {
                        fillSlice.rewind()
                        fillSlice.moveTo(center.x, center.y)
                        fillSlice.arcTo(
                            sliceRect,
                            -90f,
                            360f * safePercent / 100f,
                            false
                        )
                        fillSlice.close()
                        clipPath(fillSlice) {
                            ribPaths.forEachIndexed { index, path ->
                                drawPath(
                                    path = path,
                                    color = filamentColors[ribColors[index]],
                                    style = filledRibStroke
                                )
                            }
                        }
                    }

                    // 窗框
                    for (window in windows) {
                        drawPath(
                            path = window,
                            color = windowOutline,
                            style = windowOutlineStroke
                        )
                    }

                    // 轴孔：几何尺寸不变，在圆内用真实线材色画等分扇形（C 方案的多色圆芯）
                    val hubRadius = radius(12f)
                    drawCircle(color = hubColor, radius = hubRadius, center = center)
                    val hubStep = 360f / filamentColors.size
                    filamentColors.forEachIndexed { index, color ->
                        drawArc(
                            color = color,
                            startAngle = index * hubStep - 90f,
                            // 极小重叠消除扇形间的抗锯齿缝隙
                            sweepAngle = hubStep + 0.6f,
                            useCenter = true,
                            topLeft = hubSectorTopLeft,
                            size = hubSectorSize
                        )
                    }
                    drawCircle(
                        color = hubOutline,
                        radius = hubRadius,
                        center = center,
                        style = hubOutlineStroke
                    )
                    drawCircle(color = holeColor, radius = radius(5f), center = center)
                    drawCircle(
                        color = hubOutline,
                        radius = radius(5f),
                        center = center,
                        style = holeOutlineStroke
                    )

                    // 最外圈细线
                    drawCircle(
                        color = outerColor,
                        radius = radius(46.5f),
                        center = center,
                        style = outerStroke
                    )
                }
            }
    )
}

private fun buildWindowPath(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    startAngleFromTop: Float,
    sweep: Float,
    cornerRadius: Float
): Path {
    fun point(radius: Float, angleFromTop: Float): Offset {
        val radians = Math.toRadians(angleFromTop.toDouble())
        return Offset(
            center.x + radius * sin(radians).toFloat(),
            center.y - radius * cos(radians).toFloat()
        )
    }

    val outerRect = Rect(
        left = center.x - outerRadius,
        top = center.y - outerRadius,
        right = center.x + outerRadius,
        bottom = center.y + outerRadius
    )
    val innerRect = Rect(
        left = center.x - innerRadius,
        top = center.y - innerRadius,
        right = center.x + innerRadius,
        bottom = center.y + innerRadius
    )
    // 把圆角长度换算成角度，四个角在视觉上保持一致
    val outerInset = Math.toDegrees((cornerRadius / outerRadius).toDouble()).toFloat()
    val innerInset = Math.toDegrees((cornerRadius / innerRadius).toDouble()).toFloat()
    val start = startAngleFromTop
    val end = startAngleFromTop + sweep
    val outerSweep = sweep - outerInset * 2f
    val innerSweep = sweep - innerInset * 2f

    return Path().apply {
        val outerStart = point(outerRadius, start + outerInset)
        moveTo(outerStart.x, outerStart.y)
        arcTo(outerRect, start + outerInset - 90f, outerSweep, false)

        // 外缘终点角上的圆角 → 沿半径向内
        val outerCorner = point(outerRadius, end)
        val outerCornerIn = point(outerRadius - cornerRadius, end)
        quadraticTo(outerCorner.x, outerCorner.y, outerCornerIn.x, outerCornerIn.y)
        val innerTop = point(innerRadius + cornerRadius, end)
        lineTo(innerTop.x, innerTop.y)

        // 内缘终点角上的圆角 → 沿内弧逆时针回到起点侧
        val innerCorner = point(innerRadius, end)
        val innerCornerIn = point(innerRadius, end - innerInset)
        quadraticTo(innerCorner.x, innerCorner.y, innerCornerIn.x, innerCornerIn.y)
        arcTo(innerRect, end - innerInset - 90f, -innerSweep, false)

        val innerStartCorner = point(innerRadius, start)
        val innerStartIn = point(innerRadius + cornerRadius, start)
        quadraticTo(innerStartCorner.x, innerStartCorner.y, innerStartIn.x, innerStartIn.y)
        val outerStartIn = point(outerRadius - cornerRadius, start)
        lineTo(outerStartIn.x, outerStartIn.y)

        val outerStartCorner = point(outerRadius, start)
        quadraticTo(outerStartCorner.x, outerStartCorner.y, outerStart.x, outerStart.y)
        close()
    }
}

/**
 * 可拖动的料盘调节盘：直接拖动圆盘，按角度快速设定剩余克数。
 *
 * - 接近 [stepGrams] 整档 ±[SNAP_RANGE_GRAMS] g 时磁吸过去，其余位置保持精确到克，不会把拖动限制成只能停在整档；
 * - 不允许跨越正上方的 0° / 360° 分界：从右上角（接近 0 g）滑到左上角（接近满重量），
 *   或反向从左上角滑到右上角，都会被拒绝，避免剩余量瞬间跳变。
 */
@Composable
fun SpoolDial(
    hexes: List<String>,
    grams: Int,
    totalGrams: Int,
    onGramsChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 196.dp,
    stepGrams: Int = 50
) {
    val safeTotal = totalGrams.coerceAtLeast(1)
    val safeGrams = grams.coerceIn(0, safeTotal)
    val percent = ((safeGrams.toFloat() / safeTotal) * 100f)
        .roundToInt()
        .coerceIn(0, 100)
    // 吸附后与当前值相同就不回调，减少无意义的重组
    val currentGrams by rememberUpdatedState(safeGrams)
    val step = stepGrams.coerceAtLeast(1)
    // 只有落在整档 ±10 g 内才磁吸，偏离更多时按实际角度精确取值
    val snapRange = SNAP_RANGE_GRAMS

    Box(
        modifier = modifier
            .size(size)
            .pointerInput(safeTotal, step) {
                // 连续角度（0° 为正上方，顺时针增大），跨过 0°/360° 的位置不合法
                var lastAngle = Float.NaN

                fun angleAt(position: Offset): Float? {
                    val cx = this.size.width / 2f
                    val cy = this.size.height / 2f
                    val dx = position.x - cx
                    val dy = position.y - cy
                    val minSide = minOf(this.size.width, this.size.height).toFloat()
                    if (sqrt(dx * dx + dy * dy) < minSide * 0.12f) return null
                    var degrees = Math.toDegrees(atan2(dy.toDouble(), dx.toDouble())).toFloat()
                    degrees = (degrees + 90f + 360f) % 360f
                    return degrees
                }

                fun emit(angle: Float) {
                    val raw = (angle / 360f * safeTotal).roundToInt().coerceIn(0, safeTotal)
                    val nearest = ((raw + step / 2) / step) * step
                    val snapped = if (abs(raw - nearest) <= snapRange) nearest else raw
                    val value = snapped.coerceIn(0, safeTotal)
                    if (value != currentGrams) onGramsChange(value)
                }

                detectDragGestures(
                    onDragStart = { position ->
                        angleAt(position)?.let { angle ->
                            lastAngle = angle
                            emit(angle)
                        }
                    },
                    onDrag = { change, _ ->
                        change.consume()
                        val angle = angleAt(change.position) ?: return@detectDragGestures
                        if (lastAngle.isNaN()) {
                            lastAngle = angle
                            emit(angle)
                            return@detectDragGestures
                        }
                        // 把角度差归一化到 (-180, 180]，再累加成连续角度
                        var delta = angle - lastAngle
                        if (delta > 180f) delta -= 360f
                        if (delta < -180f) delta += 360f
                        val next = lastAngle + delta
                        // 越过正上方（<0° 或 >360°）直接忽略本次移动
                        if (next < 0f || next > 360f) return@detectDragGestures
                        lastAngle = next
                        emit(next)
                    }
                )
            },
        contentAlignment = Alignment.Center
    ) {
        SpoolGauge(hexes = hexes, percent = percent, size = size)
    }
}

/**
 * 多色丝绸料的分圈上色规则：内圈 → 外圈依次取色。
 *
 * 六条筋条按颜色数均分：2 色为 3+3、3 色为 2+2+2；颜色本身没有主次，
 * 哪些圈落在哪种颜色由 [seed] 打散，同一卷每次绘制保持一致，不同卷（seed 不同）顺序不同。
 */
private fun ribbonBands(colorCount: Int, seed: Int): List<Int> {
    if (colorCount <= 1) return List(RIB_COUNT) { 0 }
    val order = MutableList(colorCount) { it }
    val random = Random(seed.toLong() * 31L + colorCount)
    for (index in order.lastIndex downTo 1) {
        val swap = random.nextInt(index + 1)
        val holder = order[index]
        order[index] = order[swap]
        order[swap] = holder
    }
    return List(RIB_COUNT) { slot -> order[(slot * colorCount / RIB_COUNT).coerceAtMost(order.lastIndex)] }
}
