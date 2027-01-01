package com.materialmate.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialmate.app.R
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.MotionSprings
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private const val PAGE_COUNT = 6
private const val TWO_PI = (2.0 * PI).toFloat()
private const val TRACK_SAMPLES = 180

/**
 * 材小管高性能动态开场引导（5 页沉浸式动态舞台）。
 *
 * 性能架构：
 * - 零根级逐帧重组：极光漂移与 Pager 偏移全部通过 lambda 延迟到 `graphicsLayer` / `drawBehind` 阶段读取；
 * - 缓存极光光晕：3 个径向渐变光球只构建一次 Brush，逐帧仅做 GPU 平移；
 * - 可见页门控：仅当前页面（及翻页过渡中的邻页）推进动画时钟，离屏页 0 CPU/GPU 开销；
 * - 零逐帧分配：所有 Canvas 的 `Path` / `PathMeasure` / `PathEffect` / `Brush` 全部预分配复用，
 *   能量轨道使用 180 点查表（LUT）替代每帧 `PathMeasure.getPosition`；
 * - 零布局抖动：指示条、悬浮胶囊与旋转图标全部走 GPU `graphicsLayer`。
 */
@Composable
fun OnboardingOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()
    val currentPage by remember { derivedStateOf { pagerState.currentPage } }
    val isLast = currentPage == PAGE_COUNT - 1
    val haptic = LocalHapticFeedback.current
    LaunchedEffect(currentPage) {
        if (currentPage > 0) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        }
    }
    BackHandler { onFinish() }

    val pageProgressProvider = remember(pagerState) {
        { (pagerState.currentPage + pagerState.currentPageOffsetFraction).coerceIn(0f, (PAGE_COUNT - 1).toFloat()) }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        // 缓存式 GPU 极光背景：仅 3 个预绘制光球做平移变换，无逐帧渐变重建
        AuroraBackdrop(
            pageProgress = pageProgressProvider,
            isDark = isDark,
            primary = scheme.primary,
            tertiary = scheme.tertiary,
            container = scheme.primaryContainer
        )

        // 精致工坊蓝图点阵背景（缓存绘制 + GPU 视差平移）
        BlueprintDotGrid(
            pageProgress = pageProgressProvider,
            color = scheme.onBackground.copy(alpha = if (isDark) 0.08f else 0.055f)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // 顶部极简导航条
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = scheme.surface.copy(alpha = if (isDark) 0.58f else 0.78f),
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = "${currentPage + 1} / $PAGE_COUNT",
                        style = MaterialTheme.typography.labelSmall.tnum(),
                        fontWeight = FontWeight.Bold,
                        color = scheme.primary,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
                    )
                }
                Spacer(Modifier.weight(1f))
                TextButton(
                    onClick = onFinish,
                    modifier = Modifier.heightIn(min = 48.dp)
                ) {
                    Text(
                        text = if (isLast) s.done else s.skip,
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            // 视差舞台 + 文案 Pager（所有偏移严格在 graphicsLayer 阶段读取）
            HorizontalPager(
                state = pagerState,
                beyondViewportPageCount = 1,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val isCurrent = currentPage == page
                // 邻页在翻页拖动时保留流畅动态，远端离屏页彻底暂停
                val isNearActive by remember(page) {
                    derivedStateOf {
                        abs((pagerState.currentPage - page) + pagerState.currentPageOffsetFraction) < 0.98f
                    }
                }
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 上方开放式动态舞台（GPU 视差位移 + 微缩）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1.15f)
                            .graphicsLayer {
                                val raw = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                val absOff = abs(raw).coerceIn(0f, 1f)
                                val s = 1f - 0.12f * absOff
                                scaleX = s
                                scaleY = s
                                translationX = -raw * 72f
                                alpha = 1f - 0.6f * absOff
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when (page) {
                            0 -> WelcomeOrbitStage(running = isNearActive, isDark = isDark)
                            1 -> InboundFanStage(active = isCurrent, running = isNearActive, isDark = isDark)
                            2 -> SpoolEnergyStage(active = isCurrent, running = isNearActive, isDark = isDark)
                            3 -> SmartScaleStage(active = isCurrent, running = isNearActive, isDark = isDark)
                            4 -> AiAssistantStage(active = isCurrent, running = isNearActive, isDark = isDark)
                            else -> StatsVaultStage(active = isCurrent, running = isNearActive, isDark = isDark)
                        }
                    }

                    // 下方编排式文案区（轻微滞后视差）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.62f)
                            .graphicsLayer {
                                val raw = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                                val absOff = abs(raw).coerceIn(0f, 1f)
                                translationX = -raw * 32f
                                translationY = 20f * absOff
                                alpha = 1f - 0.78f * absOff
                            },
                        contentAlignment = Alignment.TopCenter
                    ) {
                        when (page) {
                            0 -> StageCopy(
                                eyebrow = s.guideS1Eyebrow,
                                title = s.guideS1Title,
                                body = s.guideS1Body
                            )
                            1 -> StageCopy(
                                eyebrow = s.guideS2Eyebrow,
                                title = s.guideS2Title,
                                body = s.guideS2Body
                            )
                            2 -> StageCopy(
                                eyebrow = s.guideS3Eyebrow,
                                title = s.guideS3Title,
                                body = s.guideS3Body
                            )
                            3 -> StageCopy(
                                eyebrow = s.guideScaleEyebrow,
                                title = s.guideScaleTitle,
                                body = s.guideScaleBody
                            )
                            4 -> StageCopy(
                                eyebrow = s.guideAiEyebrow,
                                title = s.guideAiTitle,
                                body = s.guideAiBody
                            )
                            else -> StageCopy(
                                eyebrow = s.guideS5Eyebrow,
                                title = s.guideS5Title,
                                body = s.guideS5Body
                            )
                        }
                    }
                }
            }

            // 底部 GPU 指示条 + 醒目主按钮
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                PagerPillIndicator(
                    pageCount = PAGE_COUNT,
                    progressProvider = pageProgressProvider,
                    activeColor = scheme.primary,
                    inactiveColor = scheme.outlineVariant
                )
                Button(
                    onClick = {
                        if (isLast) {
                            onFinish()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    pagerState.currentPage + 1,
                                    animationSpec = tween(
                                        durationMillis = MotionDurations.OverlayEnter - 40,
                                        easing = MotionCurves.Standard
                                    )
                                )
                            }
                        }
                    },
                    shape = RoundedCornerShape(18.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = scheme.primary,
                        contentColor = scheme.onPrimary
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                ) {
                    Text(
                        text = if (isLast) s.guideStartApp else s.next,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                    Spacer(Modifier.width(8.dp))
                    Icon(
                        imageVector = if (isLast) Icons.Outlined.CheckCircle else Icons.AutoMirrored.Outlined.ArrowForward,
                        contentDescription = null,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

/* ────────────────────────── GPU 指示胶囊（零布局抖动） ────────────────────────── */

@Composable
private fun PagerPillIndicator(
    pageCount: Int,
    progressProvider: () -> Float,
    activeColor: Color,
    inactiveColor: Color
) {
    val dotSize = 8.dp
    val activeWidth = 28.dp
    val gap = 7.dp
    val totalWidth = dotSize * (pageCount - 1) + activeWidth + gap * (pageCount - 1)

    Spacer(
        modifier = Modifier
            .width(totalWidth)
            .height(dotSize)
            .drawWithCache {
                val h = size.height
                val r = CornerRadius(h / 2f, h / 2f)
                val baseW = dotSize.toPx()
                val actW = activeWidth.toPx()
                val gapPx = gap.toPx()
                val extra = actW - baseW
                onDrawBehind {
                    val progress = progressProvider().coerceIn(0f, (pageCount - 1).toFloat())
                    var x = 0f
                    for (i in 0 until pageCount) {
                        val focus = (1f - abs(progress - i)).coerceIn(0f, 1f)
                        val w = baseW + extra * focus
                        val color = androidx.compose.ui.graphics.lerp(inactiveColor, activeColor, focus)
                        drawRoundRect(
                            color = color,
                            topLeft = Offset(x, 0f),
                            size = Size(w, h),
                            cornerRadius = r
                        )
                        x += w + gapPx
                    }
                }
            }
    )
}

/* ────────────────────────── 缓存式 GPU 极光背景 ────────────────────────── */

/**
 * 三个预缓存径向光球：Brush 只在尺寸/配色改变时构建一次，
 * 随翻页与轻微呼吸仅通过 GPU `graphicsLayer` 平移，完全避免全屏每帧重建渐变。
 */
@Composable
private fun AuroraBackdrop(
    pageProgress: () -> Float,
    isDark: Boolean,
    primary: Color,
    tertiary: Color,
    container: Color
) {
    val ambient = rememberInfiniteTransition(label = "ambientAurora")
    val drift = ambient.animateFloat(
        initialValue = 0f,
        targetValue = TWO_PI,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing)),
        label = "auroraDrift"
    )
    val alphaMain = if (isDark) 0.24f else 0.62f
    val alphaMint = if (isDark) 0.20f else 0.36f
    val alphaWarm = if (isDark) 0.16f else 0.34f
    val denom = (PAGE_COUNT - 1).toFloat()

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val wPx = constraints.maxWidth.toFloat()
        val hPx = constraints.maxHeight.toFloat()

        // 左上大光晕（嫩绿）
        CachedGlowOrb(
            color = container.copy(alpha = alphaMain),
            sizeDp = 360.dp,
            modifier = Modifier.graphicsLayer {
                val shift = pageProgress() / denom
                val d = drift.value
                translationX = wPx * (0.14f + 0.10f * sin(d) + 0.24f * shift) - size.width / 2f
                translationY = hPx * (0.18f + 0.04f * cos(d)) - size.height / 2f
            }
        )

        // 右侧中段光晕（鲜叶绿）
        CachedGlowOrb(
            color = primary.copy(alpha = alphaMint),
            sizeDp = 300.dp,
            modifier = Modifier.graphicsLayer {
                val shift = pageProgress() / denom
                val d = drift.value
                translationX = wPx * (0.86f - 0.12f * cos(d * 0.9f) - 0.22f * shift) - size.width / 2f
                translationY = hPx * (0.34f + 0.05f * sin(d * 1.1f)) - size.height / 2f
            }
        )

        // 温暖点缀光晕（日光暖赭）
        CachedGlowOrb(
            color = tertiary.copy(alpha = alphaWarm),
            sizeDp = 240.dp,
            modifier = Modifier.graphicsLayer {
                val shift = pageProgress() / denom
                val d = drift.value
                translationX = wPx * (0.20f + 0.46f * shift + 0.06f * cos(d * 1.3f)) - size.width / 2f
                translationY = hPx * (0.46f + 0.04f * sin(d * 0.7f)) - size.height / 2f
            }
        )
    }
}

@Composable
private fun CachedGlowOrb(
    color: Color,
    sizeDp: androidx.compose.ui.unit.Dp,
    modifier: Modifier = Modifier
) {
    Spacer(
        modifier = modifier
            .size(sizeDp)
            .drawWithCache {
                val radius = size.minDimension / 2f
                val brush = Brush.radialGradient(
                    colors = listOf(color, Color.Transparent),
                    center = Offset(radius, radius),
                    radius = radius
                )
                onDrawBehind {
                    drawCircle(brush = brush, radius = radius)
                }
            }
    )
}

/* ────────────────────────── Stage 1：双轨星环欢迎舞台 ────────────────────────── */

@Composable
private fun WelcomeOrbitStage(
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    // 统一单帧时钟：仅在页面可见时推进，且只在 draw / graphicsLayer 中读取
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    clock.floatValue = (clock.floatValue + dt) % 198f // LCM-friendly loop
                }
                lastNanos = nanos
            }
        }
    }

    val beadColors = remember {
        listOf(
            Color(0xFF34A853),
            Color(0xFFE8A24B),
            Color(0xFF4C8BF5),
            Color(0xFFE05A47),
            Color(0xFF9C6ADE)
        )
    }

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height / 2f)
                    val rx1 = size.width * 0.44f
                    val ry1 = size.height * 0.21f
                    val rx2 = size.width * 0.38f
                    val ry2 = size.height * 0.17f
                    val oval1TopLeft = Offset(center.x - rx1, center.y - ry1)
                    val oval1Size = Size(rx1 * 2f, ry1 * 2f)
                    val oval2TopLeft = Offset(center.x - rx2, center.y - ry2)
                    val oval2Size = Size(rx2 * 2f, ry2 * 2f)
                    val dashStroke = Stroke(
                        width = 1.6.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                    )
                    val solidStroke = Stroke(width = 1.2.dp.toPx())
                    val glowRadius = size.minDimension * 0.38f
                    val glowBrush = Brush.radialGradient(
                        colors = listOf(
                            scheme.primary.copy(alpha = if (isDark) 0.26f else 0.18f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = glowRadius
                    )
                    val orbit1Color = scheme.primary.copy(alpha = if (isDark) 0.34f else 0.24f)
                    val orbit2Color = scheme.tertiary.copy(alpha = if (isDark) 0.28f else 0.22f)
                    val starPath = Path()
                    val starPositions = listOf(
                        Offset(size.width * 0.16f, size.height * 0.20f),
                        Offset(size.width * 0.85f, size.height * 0.24f),
                        Offset(size.width * 0.22f, size.height * 0.82f),
                        Offset(size.width * 0.82f, size.height * 0.78f)
                    )
                    val starSizes = floatArrayOf(11.dp.toPx(), 8.dp.toPx(), 7.dp.toPx(), 12.dp.toPx())
                    val starColors = listOf(
                        scheme.primary,
                        scheme.tertiary,
                        Color(0xFF4C8BF5),
                        scheme.primary
                    )
                    val tickOuter = size.minDimension * 0.45f
                    val tickInnerShort = size.minDimension * 0.425f
                    val tickInnerLong = size.minDimension * 0.405f
                    val tickColor = scheme.primary.copy(alpha = if (isDark) 0.24f else 0.18f)
                    val tickRadii = Array(36) { idx ->
                        val angle = idx * (TWO_PI / 36f)
                        val rIn = if (idx % 3 == 0) tickInnerLong else tickInnerShort
                        Offset(center.x + rIn * cos(angle), center.y + rIn * sin(angle)) to
                            Offset(center.x + tickOuter * cos(angle), center.y + tickOuter * sin(angle))
                    }

                    onDrawBehind {
                        val t = clock.floatValue
                        val orbit = t * (TWO_PI / 9f)
                        val twinkle = 0.675f + 0.325f * sin(t * (TWO_PI / 3.0f))

                        // 外光环呼吸底盘（预缓存 Brush）
                        drawCircle(brush = glowBrush, radius = glowRadius, center = center)

                        // 精密刻度外环缓慢旋转
                        rotate(degrees = (t * 6f) % 360f, pivot = center) {
                            for (i in tickRadii.indices) {
                                val (a, b) = tickRadii[i]
                                drawLine(
                                    color = tickColor,
                                    start = a,
                                    end = b,
                                    strokeWidth = if (i % 3 == 0) 2.2f else 1.2f,
                                    cap = StrokeCap.Round
                                )
                            }
                        }

                        // 倾斜轨道 1
                        rotate(degrees = -18f, pivot = center) {
                            drawOval(
                                color = orbit1Color,
                                topLeft = oval1TopLeft,
                                size = oval1Size,
                                style = dashStroke
                            )
                            for (i in 0 until 3) {
                                val a = orbit + i * (TWO_PI / 3f)
                                val px = center.x + rx1 * cos(a)
                                val py = center.y + ry1 * sin(a)
                                val depth = (sin(a) + 1f) * 0.5f
                                drawCircle(
                                    color = beadColors[i].copy(alpha = 0.45f + 0.55f * depth),
                                    radius = (5.5f + 4.5f * depth).dp.toPx(),
                                    center = Offset(px, py)
                                )
                            }
                        }

                        // 倾斜轨道 2
                        rotate(degrees = 26f, pivot = center) {
                            drawOval(
                                color = orbit2Color,
                                topLeft = oval2TopLeft,
                                size = oval2Size,
                                style = solidStroke
                            )
                            for (i in 0 until 2) {
                                val a = -orbit * 1.2f + i * PI.toFloat()
                                val px = center.x + rx2 * cos(a)
                                val py = center.y + ry2 * sin(a)
                                drawCircle(
                                    color = beadColors[i + 3],
                                    radius = 7.dp.toPx(),
                                    center = Offset(px, py)
                                )
                            }
                        }

                        // 复用单个星芒 Path
                        val altTwinkle = (1.35f - twinkle).coerceIn(0.3f, 1f)
                        drawReusableSparkleStar(starPath, starPositions[0], starSizes[0] * twinkle, starColors[0].copy(alpha = twinkle))
                        drawReusableSparkleStar(starPath, starPositions[1], starSizes[1] * altTwinkle, starColors[1].copy(alpha = altTwinkle))
                        drawReusableSparkleStar(starPath, starPositions[2], starSizes[2] * altTwinkle, starColors[2].copy(alpha = 0.85f * altTwinkle))
                        drawReusableSparkleStar(starPath, starPositions[3], starSizes[3] * twinkle, starColors[3].copy(alpha = 0.85f * twinkle))
                    }
                }
        )

        // 中央悬浮旋转完整 App 图标（纯 GPU 旋转与轻浮，硬件图层隔离）
        Surface(
            shape = CircleShape,
            color = scheme.surface,
            border = BorderStroke(2.dp, scheme.primary.copy(alpha = if (isDark) 0.42f else 0.28f)),
            modifier = Modifier
                .size(134.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * (TWO_PI / 5.2f)) * 9f
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .graphicsLayer {
                        rotationZ = (clock.floatValue * (360f / 22f)) % 360f
                        compositingStrategy = CompositingStrategy.Offscreen
                    },
                contentAlignment = Alignment.Center
            ) {
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_background),
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop
                )
                Image(
                    painter = painterResource(id = R.drawable.ic_launcher_foreground),
                    contentDescription = "材小管应用图标",
                    modifier = Modifier.requiredSize(196.dp)
                )
            }
        }

        // 四周悬浮微胶囊（纯 GPU translationY，零 layout 阶段开销）
        val s = appStrings
        FloatingChip(
            s.guideS1Chips[0], scheme.primaryContainer, scheme.onPrimaryContainer,
            Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 6.dp).graphicsLayer {
                translationY = sin(clock.floatValue * (TWO_PI / 5.2f)) * 7f
            }
        )
        FloatingChip(
            s.guideS1Chips[1], scheme.surface, scheme.primary,
            Modifier.align(Alignment.TopEnd).padding(end = 4.dp, top = 12.dp).graphicsLayer {
                translationY = -sin(clock.floatValue * (TWO_PI / 5.2f)) * 8f
            }
        )
        FloatingChip(
            s.guideS1Chips[2], scheme.tertiaryContainer, scheme.onTertiaryContainer,
            Modifier.align(Alignment.BottomStart).padding(start = 6.dp, bottom = 10.dp).graphicsLayer {
                translationY = -sin(clock.floatValue * (TWO_PI / 5.2f)) * 6f
            }
        )
        FloatingChip(
            s.guideS1Chips[3], scheme.surface, scheme.onSurface,
            Modifier.align(Alignment.BottomEnd).padding(end = 6.dp, bottom = 6.dp).graphicsLayer {
                translationY = sin(clock.floatValue * (TWO_PI / 5.2f)) * 7f
            }
        )
    }
}

/* ────────────────────────── Stage 2：扇形卡片 + 扫光编号 ────────────────────────── */

@Composable
private fun InboundFanStage(
    active: Boolean,
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val fan = animateFloatAsState(
        targetValue = if (active) 1f else 0.18f,
        animationSpec = spring(dampingRatio = 0.76f, stiffness = 240f),
        label = "fanOpen"
    )
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    clock.floatValue = (clock.floatValue + dt) % 100.8f
                }
                lastNanos = nanos
            }
        }
    }

    val fullTicket = "261225-BAM-WH-PLA-01"
    var charCount by remember { mutableIntStateOf(if (active) 0 else fullTicket.length) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (isActive) {
            for (i in 0..fullTicket.length) {
                charCount = i
                delay(55)
            }
            delay(1800)
        }
    }

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        // 扇形展开的后景卡（纯 GPU 旋转和平移）
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFFE05A47).copy(alpha = if (isDark) 0.30f else 0.16f),
            border = BorderStroke(1.2.dp, Color(0xFFE05A47).copy(alpha = 0.50f)),
            modifier = Modifier
                .size(width = 192.dp, height = 114.dp)
                .graphicsLayer {
                    val f = fan.value
                    val b = sin(clock.floatValue * (TWO_PI / 4.2f)) * 5f
                    rotationZ = -16f * f
                    translationX = -46.dp.toPx() * f
                    translationY = -58.dp.toPx() * f + b * 0.5f
                }
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.TopStart) {
                Text(s.guideS2FanLeft, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFFE05A47))
            }
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF4C8BF5).copy(alpha = if (isDark) 0.30f else 0.16f),
            border = BorderStroke(1.2.dp, Color(0xFF4C8BF5).copy(alpha = 0.50f)),
            modifier = Modifier
                .size(width = 192.dp, height = 114.dp)
                .graphicsLayer {
                    val f = fan.value
                    val b = sin(clock.floatValue * (TWO_PI / 4.2f)) * 5f
                    rotationZ = 15f * f
                    translationX = 46.dp.toPx() * f
                    translationY = -54.dp.toPx() * f - b * 0.5f
                }
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.TopEnd) {
                Text(s.guideS2FanRight, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFF4C8BF5))
            }
        }

        // 中央主入库卡（GPU 平移缓存扫光带）
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = scheme.surface,
            border = BorderStroke(1.5.dp, scheme.primary.copy(alpha = 0.42f)),
            modifier = Modifier
                .width(268.dp)
                .graphicsLayer {
                    val b = sin(clock.floatValue * (TWO_PI / 4.2f)) * 5f
                    translationY = 18.dp.toPx() + b * 0.7f
                }
        ) {
            Box(modifier = Modifier.clip(RoundedCornerShape(26.dp))) {
                // 预缓存扫光渐变条，逐帧仅做 GPU translationX
                Spacer(
                    modifier = Modifier
                        .matchParentSize()
                        .graphicsLayer {
                            val progress = (clock.floatValue % 2.6f) / 2.6f
                            val eased = FastOutSlowInEasing.transform(progress)
                            translationX = (-0.55f + eased * 1.95f) * size.width
                        }
                        .drawWithCache {
                            val bandW = size.width * 0.42f
                            val brush = Brush.horizontalGradient(
                                colors = listOf(
                                    Color.Transparent,
                                    scheme.primaryContainer.copy(alpha = if (isDark) 0.36f else 0.65f),
                                    Color.Transparent
                                ),
                                startX = 0f,
                                endX = bandW
                            )
                            onDrawBehind {
                                drawRect(brush = brush, size = Size(bandW, size.height))
                            }
                        }
                )
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpoolGauge(hexes = listOf("#287D4C"), percent = 100, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(s.guideS2SampleTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(s.guideS2SampleSub, style = MaterialTheme.typography.labelSmall.tnum(), color = scheme.primary)
                        }
                    }
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = scheme.primaryContainer.copy(alpha = 0.75f),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = fullTicket.take(charCount) + if (charCount < fullTicket.length) "▌" else "",
                            style = MaterialTheme.typography.labelMedium.tnum(),
                            fontWeight = FontWeight.Bold,
                            color = scheme.onPrimaryContainer,
                            maxLines = 1,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        FloatingChip(
            text = s.guideS2ChipWeight,
            bg = scheme.primary,
            fg = scheme.onPrimary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .padding(end = 10.dp, top = 12.dp)
                .graphicsLayer {
                    translationY = -sin(clock.floatValue * (TWO_PI / 4.2f)) * 7f
                }
        )
        FloatingChip(
            text = s.guideS2ChipPrice,
            bg = scheme.tertiaryContainer,
            fg = scheme.onTertiaryContainer,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 8.dp, bottom = 22.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * (TWO_PI / 4.2f)) * 6f
                }
        )
    }
}

/* ────────────────────────── Stage 3：能量轨迹与三态涟漪球（查表 LUT 零分配） ────────────────────────── */

@Composable
private fun SpoolEnergyStage(
    active: Boolean,
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val traveler = remember { mutableFloatStateOf(0f) }

    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    traveler.floatValue = (traveler.floatValue + dt / 3.6f) % 1f
                }
                lastNanos = nanos
            }
        }
    }

    val trackScale = animateFloatAsState(
        targetValue = if (active) 1f else 0.9f,
        animationSpec = MotionSprings.GentlePop,
        label = "trackScale"
    )

    // 共享几何常量：轨道顶点、水波圆心与 StateOrb 圆心在任意密度下严格重合
    val orbSize = 86.dp
    val orbRadius = orbSize / 2
    val topOrbTopY = 22.dp
    val sideInset = 16.dp
    val bottomOffset = 50.dp
    val stageSize = 320.dp

    // 在 Composition 阶段按固定尺寸预计算三段弧长比例与 LUT，杜绝在 drawWithCache 中写入状态
    val density = androidx.compose.ui.platform.LocalDensity.current
    val trackGeometry = remember(density) {
        with(density) {
            val w = stageSize.toPx()
            val h = stageSize.toPx()
            val rPx = orbRadius.toPx()
            val top = Offset(w / 2f, topOrbTopY.toPx() + rPx)
            val right = Offset(w - sideInset.toPx() - rPx, h - bottomOffset.toPx() - rPx)
            val left = Offset(sideInset.toPx() + rPx, h - bottomOffset.toPx() - rPx)

            val seg1 = Path().apply {
                moveTo(top.x, top.y)
                quadraticTo(w * 0.78f, h * 0.34f, right.x, right.y)
            }
            val seg2 = Path().apply {
                moveTo(right.x, right.y)
                quadraticTo(w * 0.50f, h * 0.88f, left.x, left.y)
            }
            val seg3 = Path().apply {
                moveTo(left.x, left.y)
                quadraticTo(w * 0.22f, h * 0.34f, top.x, top.y)
            }
            val measure = PathMeasure()
            measure.setPath(seg1, false)
            val len1 = measure.length
            measure.setPath(seg2, false)
            val len2 = measure.length
            measure.setPath(seg3, false)
            val len3 = measure.length
            val totalLen = (len1 + len2 + len3).coerceAtLeast(1f)
            val f1 = len1 / totalLen
            val f2 = (len1 + len2) / totalLen

            val track = Path().apply {
                moveTo(top.x, top.y)
                quadraticTo(w * 0.78f, h * 0.34f, right.x, right.y)
                quadraticTo(w * 0.50f, h * 0.88f, left.x, left.y)
                quadraticTo(w * 0.22f, h * 0.34f, top.x, top.y)
                close()
            }
            measure.setPath(track, true)
            val fullLen = measure.length
            val sampleX = FloatArray(TRACK_SAMPLES)
            val sampleY = FloatArray(TRACK_SAMPLES)
            for (i in 0 until TRACK_SAMPLES) {
                val pt = measure.getPosition(fullLen * i / TRACK_SAMPLES)
                sampleX[i] = pt.x
                sampleY[i] = pt.y
            }
            SpoolTrackGeometry(
                track = track,
                f1 = f1,
                f2 = f2,
                sampleX = sampleX,
                sampleY = sampleY,
                centers = arrayOf(top, right, left),
                orbRadiusPx = rPx
            )
        }
    }

    // 仅在切换激活节点时更新（每圈仅 3 次重组，而非 216 次）
    val activeNode by remember(trackGeometry) {
        derivedStateOf {
            val t = traveler.floatValue
            when {
                t < trackGeometry.f1 -> 0
                t < trackGeometry.f2 -> 1
                else -> 2
            }
        }
    }

    Box(
        modifier = Modifier
            .size(stageSize)
            .graphicsLayer {
                val s = trackScale.value
                scaleX = s
                scaleY = s
            },
        contentAlignment = Alignment.Center
    ) {
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val trackStroke = Stroke(
                        width = 3.2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                    )
                    val rippleStroke = Stroke(width = 2.5.dp.toPx())
                    val trackColor = scheme.primary.copy(alpha = if (isDark) 0.32f else 0.28f)
                    val colors = arrayOf(scheme.primary, scheme.tertiary, scheme.secondary)
                    val headR = 7.5.dp.toPx()
                    val haloOuterR = 20.dp.toPx()
                    val haloMidR = 13.dp.toPx()
                    val rippleGrow = 32.dp.toPx()
                    val tailRadii = FloatArray(5) { idx -> (6.3f - idx * 0.75f).dp.toPx() }
                    val f1 = trackGeometry.f1
                    val f2 = trackGeometry.f2
                    val rPx = trackGeometry.orbRadiusPx
                    val sampleX = trackGeometry.sampleX
                    val sampleY = trackGeometry.sampleY
                    val centers = trackGeometry.centers
                    val track = trackGeometry.track

                    onDrawBehind {
                        val t = traveler.floatValue
                        drawPath(path = track, color = trackColor, style = trackStroke)

                        val nodeIndex = when {
                            t < f1 -> 0
                            t < f2 -> 1
                            else -> 2
                        }
                        val nodeRipple = when (nodeIndex) {
                            0 -> (t / f1).coerceIn(0f, 1f)
                            1 -> ((t - f1) / (f2 - f1).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                            else -> ((t - f2) / (1f - f2).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                        }
                        val activeColor = colors[nodeIndex]

                        // 彗星拖尾（查表读取）
                        for (k in 5 downTo 1) {
                            val tailFrac = (t - k * 0.024f + 1f) % 1f
                            val idx = (tailFrac * TRACK_SAMPLES).toInt().coerceIn(0, TRACK_SAMPLES - 1)
                            drawCircle(
                                color = activeColor.copy(alpha = (6 - k) * 0.11f),
                                radius = tailRadii[k - 1],
                                center = Offset(sampleX[idx], sampleY[idx])
                            )
                        }

                        // 当前光点（双层柔光环替代逐帧 radialGradient）
                        val headIdx = (t * TRACK_SAMPLES).toInt().coerceIn(0, TRACK_SAMPLES - 1)
                        val pos = Offset(sampleX[headIdx], sampleY[headIdx])
                        drawCircle(color = activeColor.copy(alpha = 0.16f), radius = haloOuterR, center = pos)
                        drawCircle(color = activeColor.copy(alpha = 0.34f), radius = haloMidR, center = pos)
                        drawCircle(color = activeColor, radius = headR, center = pos)

                        // 同心扩散水波（圆心严格等于 StateOrb 圆心）
                        val easedRipple = MotionCurves.EmphasizedDecelerate.transform(nodeRipple)
                        drawCircle(
                            color = activeColor.copy(alpha = (1f - easedRipple) * 0.52f),
                            radius = rPx + rippleGrow * easedRipple,
                            center = centers[nodeIndex],
                            style = rippleStroke
                        )
                    }
                }
        )

        val s = appStrings
        StateOrb(s.guideS3OrbIdle.first, s.guideS3OrbIdle.second, scheme.primaryContainer, scheme.primary, activeNode == 0, Modifier.align(Alignment.TopCenter).offset(y = topOrbTopY))
        StateOrb(s.guideS3OrbBound.first, s.guideS3OrbBound.second, scheme.tertiaryContainer, scheme.tertiary, activeNode == 1, Modifier.align(Alignment.BottomEnd).offset(x = -sideInset, y = -bottomOffset))
        StateOrb(s.guideS3OrbUsedUp.first, s.guideS3OrbUsedUp.second, scheme.surfaceContainerHigh, scheme.onSurface, activeNode == 2, Modifier.align(Alignment.BottomStart).offset(x = sideInset, y = -bottomOffset))

        // 中央核心提示胶囊
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.92f else 0.96f),
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier.offset(y = 26.dp)
        ) {
            Text(
                text = s.guideS3Hints[activeNode],
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/* ────────────────────────── Stage 4（新）：蓝牙智能称重舞台 ────────────────────────── */

@Composable
private fun BlueprintDotGrid(
    pageProgress: () -> Float,
    color: Color
) {
    Spacer(
        modifier = Modifier
            .fillMaxSize()
            .graphicsLayer {
                translationX = -pageProgress() * 18f
            }
            .drawWithCache {
                val step = 28.dp.toPx()
                val radius = 1.4.dp.toPx()
                val pts = mutableListOf<Offset>()
                var y = step / 2f
                while (y < size.height) {
                    var x = -step
                    while (x < size.width + step * 5f) {
                        pts += Offset(x, y)
                        x += step
                    }
                    y += step
                }
                val arr = pts.toList()
                onDrawBehind {
                    drawPoints(
                        points = arr,
                        pointMode = androidx.compose.ui.graphics.PointMode.Points,
                        color = color,
                        strokeWidth = radius * 2f,
                        cap = StrokeCap.Round
                    )
                }
            }
    )
}

@Composable
private fun SmartScaleStage(
    active: Boolean,
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    clock.floatValue = (clock.floatValue + dt) % 120f
                }
                lastNanos = nanos
            }
        }
    }

    val entryScale = animateFloatAsState(
        targetValue = if (active) 1f else 0.9f,
        animationSpec = MotionSprings.GentlePop,
        label = "scaleStagePop"
    )

    Box(
        modifier = Modifier
            .size(320.dp)
            .graphicsLayer {
                val sc = entryScale.value
                scaleX = sc
                scaleY = sc
            },
        contentAlignment = Alignment.Center
    ) {
        // 中央动态物理称重台 + 脉冲 BLE 无线波纹
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val cx = size.width / 2f
                    val baseTop = size.height * 0.67f
                    val baseW = 196.dp.toPx()
                    val baseH = 34.dp.toPx()
                    val platterW = 212.dp.toPx()
                    val platterH = 12.dp.toPx()
                    val riserW = 46.dp.toPx()
                    val riserH = 14.dp.toPx()
                    val waveCenter = Offset(cx, baseTop - 88.dp.toPx())
                    val waveStroke = Stroke(width = 2.6.dp.toPx(), cap = StrokeCap.Round)
                    val baseColor = if (isDark) Color(0xFF2B3236) else Color(0xFF363C3F)
                    val primary = scheme.primary
                    val tertiary = scheme.tertiary
                    val primaryContainer = scheme.primaryContainer
                    val ledOff = scheme.outlineVariant.copy(alpha = 0.5f)
                    val baseGlow = Brush.radialGradient(
                        colors = listOf(primary.copy(alpha = if (isDark) 0.25f else 0.16f), Color.Transparent),
                        center = Offset(cx, baseTop + 10.dp.toPx()),
                        radius = 120.dp.toPx()
                    )

                    onDrawBehind {
                        val t = clock.floatValue
                        // 料盘周期性下压回弹（模拟放盘称重）
                        val cycle = (t % 3.4f) / 3.4f
                        val pressDip = when {
                            cycle < 0.22f -> 0f
                            cycle < 0.42f -> FastOutSlowInEasing.transform((cycle - 0.22f) / 0.20f)
                            cycle < 0.85f -> 1f
                            else -> 1f - FastOutSlowInEasing.transform((cycle - 0.85f) / 0.15f)
                        } * 5.dp.toPx()

                        drawCircle(brush = baseGlow, radius = 120.dp.toPx(), center = Offset(cx, baseTop + 10.dp.toPx()))

                        // BLE 无线脉冲弧（3 道向外扩散）
                        for (i in 0 until 3) {
                            val phase = ((t * 0.65f) + i * 0.33f) % 1f
                            val r = (38f + phase * 92f).dp.toPx()
                            val a = (1f - phase) * 0.55f
                            drawArc(
                                color = primary.copy(alpha = a),
                                startAngle = -140f,
                                sweepAngle = 100f,
                                useCenter = false,
                                topLeft = Offset(waveCenter.x - r, waveCenter.y - r),
                                size = Size(r * 2f, r * 2f),
                                style = waveStroke
                            )
                        }

                        // 承重支撑柱（随压下微缩）
                        drawRoundRect(
                            color = tertiary,
                            topLeft = Offset(cx - riserW / 2f, baseTop - riserH + pressDip),
                            size = Size(riserW, (riserH - pressDip * 0.6f).coerceAtLeast(6f)),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )

                        // 六窗托盘（Pine Green）
                        drawRoundRect(
                            color = primary,
                            topLeft = Offset(cx - platterW / 2f, baseTop - riserH - platterH + pressDip),
                            size = Size(platterW, platterH),
                            cornerRadius = CornerRadius(6.dp.toPx())
                        )
                        // 托盘高光边
                        drawRoundRect(
                            color = primaryContainer.copy(alpha = 0.55f),
                            topLeft = Offset(cx - platterW / 2f + 12.dp.toPx(), baseTop - riserH - platterH + 2.dp.toPx() + pressDip),
                            size = Size(platterW - 24.dp.toPx(), 3.dp.toPx()),
                            cornerRadius = CornerRadius(2.dp.toPx())
                        )

                        // 底座外壳（Graphite）
                        drawRoundRect(
                            color = baseColor,
                            topLeft = Offset(cx - baseW / 2f, baseTop),
                            size = Size(baseW, baseH),
                            cornerRadius = CornerRadius(12.dp.toPx())
                        )
                        // 实体去皮按键圆点（Amber）
                        drawCircle(
                            color = tertiary,
                            radius = 5.5.dp.toPx(),
                            center = Offset(cx, baseTop + baseH / 2f)
                        )
                        // 状态指示灯
                        val blink = (sin(t * 5f) + 1f) * 0.5f
                        drawCircle(
                            color = androidx.compose.ui.graphics.lerp(ledOff, primaryContainer, blink),
                            radius = 3.dp.toPx(),
                            center = Offset(cx + baseW * 0.34f, baseTop + baseH / 2f)
                        )
                    }
                }
        )

        // 悬浮在托盘上方的料盘徽章（随周期轻落回弹）
        Box(
            modifier = Modifier
                .align(Alignment.Center)
                .graphicsLayer {
                    val t = clock.floatValue
                    val cycle = (t % 3.4f) / 3.4f
                    val drop = when {
                        cycle < 0.22f -> -18.dp.toPx() + sin(t * 3f) * 4f
                        cycle < 0.42f -> -18.dp.toPx() * (1f - FastOutSlowInEasing.transform((cycle - 0.22f) / 0.20f))
                        cycle < 0.85f -> 3.dp.toPx()
                        else -> -18.dp.toPx() * FastOutSlowInEasing.transform((cycle - 0.85f) / 0.15f)
                    }
                    translationY = -4.dp.toPx() + drop
                }
        ) {
            SpoolGauge(
                hexes = listOf("#287D4C", "#34A853"),
                percent = 69,
                size = 86.dp
            )
        }

        // 顶部数字遥测卡片
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.92f else 0.97f),
            border = BorderStroke(1.2.dp, scheme.primary.copy(alpha = 0.4f)),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 18.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * 1.6f) * 4f
                }
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(2.dp)
            ) {
                Text(
                    text = "${s.guideScaleReadoutGross}  ·  ${s.guideScaleReadoutTare}",
                    style = MaterialTheme.typography.labelSmall.tnum(),
                    color = scheme.onSurfaceVariant
                )
                Text(
                    text = s.guideScaleReadoutSync,
                    style = MaterialTheme.typography.titleSmall.tnum(),
                    fontWeight = FontWeight.Bold,
                    color = scheme.primary
                )
            }
        }

        FloatingChip(
            text = s.guideScaleChipBle,
            bg = scheme.primary,
            fg = scheme.onPrimary,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .padding(start = 10.dp, bottom = 24.dp)
                .graphicsLayer { translationY = sin(clock.floatValue * 2.1f) * 4f }
        )
        FloatingChip(
            text = s.guideScaleChipManual,
            bg = scheme.tertiaryContainer,
            fg = scheme.onTertiaryContainer,
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 24.dp)
                .graphicsLayer { translationY = -sin(clock.floatValue * 2.1f) * 4f }
        )
    }
}

/* ────────────────────────── Stage 5（新）：AI 仓库助手舞台 ────────────────────────── */

@Composable
private fun AiAssistantStage(
    active: Boolean,
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    clock.floatValue = (clock.floatValue + dt) % 120f
                }
                lastNanos = nanos
            }
        }
    }

    val pop = animateFloatAsState(
        targetValue = if (active) 1f else 0.9f,
        animationSpec = MotionSprings.GentlePop,
        label = "aiStagePop"
    )

    Box(
        modifier = Modifier
            .size(320.dp)
            .graphicsLayer {
                val sc = pop.value
                scaleX = sc
                scaleY = sc
            },
        contentAlignment = Alignment.Center
    ) {
        // 旋转全息环 + 核心脉冲光晕
        Spacer(
            modifier = Modifier
                .fillMaxSize()
                .drawWithCache {
                    val center = Offset(size.width / 2f, size.height * 0.36f)
                    val outerR = 86.dp.toPx()
                    val midR = 62.dp.toPx()
                    val ringStroke = Stroke(
                        width = 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                    )
                    val glowBrush = Brush.radialGradient(
                        colors = listOf(
                            scheme.primary.copy(alpha = if (isDark) 0.34f else 0.22f),
                            scheme.tertiary.copy(alpha = if (isDark) 0.14f else 0.08f),
                            Color.Transparent
                        ),
                        center = center,
                        radius = 128.dp.toPx()
                    )
                    val primary = scheme.primary
                    val tertiary = scheme.tertiary

                    onDrawBehind {
                        val t = clock.floatValue
                        drawCircle(brush = glowBrush, radius = 128.dp.toPx(), center = center)
                        rotate(degrees = (t * 24f) % 360f, pivot = center) {
                            drawCircle(color = primary.copy(alpha = 0.42f), radius = outerR, center = center, style = ringStroke)
                            drawCircle(color = primary, radius = 5.dp.toPx(), center = Offset(center.x + outerR, center.y))
                        }
                        rotate(degrees = (-t * 36f) % 360f, pivot = center) {
                            drawCircle(color = tertiary.copy(alpha = 0.45f), radius = midR, center = center, style = ringStroke)
                            drawCircle(color = tertiary, radius = 4.dp.toPx(), center = Offset(center.x - midR, center.y))
                        }
                    }
                }
        )

        // 中央 AI 徽标球
        Surface(
            shape = CircleShape,
            color = scheme.primary,
            border = BorderStroke(2.dp, scheme.primaryContainer),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 74.dp)
                .size(72.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * 1.9f) * 5f
                }
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = Icons.Outlined.AutoAwesome,
                    contentDescription = null,
                    tint = scheme.onPrimary,
                    modifier = Modifier.size(34.dp)
                )
            }
        }

        // 悬浮用户对话气泡
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = scheme.primaryContainer,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 12.dp)
                .graphicsLayer {
                    translationY = -sin(clock.floatValue * 1.6f) * 3.5f
                }
        ) {
            Text(
                text = s.guideAiPromptSample,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = scheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
            )
        }

        // 底部安全确认卡片
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.94f else 0.98f),
            border = BorderStroke(1.5.dp, scheme.primary.copy(alpha = 0.42f)),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 26.dp)
                .width(264.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * 2.0f) * 4f
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(
                    modifier = Modifier
                        .size(38.dp)
                        .clip(RoundedCornerShape(12.dp))
                        .background(scheme.primaryContainer),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Outlined.CheckCircle,
                        contentDescription = null,
                        tint = scheme.primary,
                        modifier = Modifier.size(20.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = s.guideAiConfirmTitle,
                        style = MaterialTheme.typography.labelSmall,
                        color = scheme.primary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = s.guideAiConfirmSub,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onSurface
                    )
                }
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = scheme.primary
                ) {
                    Text(
                        text = s.confirm,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = scheme.onPrimary,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }

        Surface(
            shape = RoundedCornerShape(999.dp),
            color = scheme.tertiaryContainer,
            border = BorderStroke(1.dp, scheme.tertiary.copy(alpha = 0.25f)),
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 10.dp, bottom = 2.dp)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                Icon(Icons.Outlined.Lock, contentDescription = null, tint = scheme.onTertiaryContainer, modifier = Modifier.size(12.dp))
                Text(
                    text = s.guideAiChipKeystore,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = FontWeight.Bold,
                    color = scheme.onTertiaryContainer
                )
            }
        }
    }
}

/* ────────────────────────── Stage 6：自绘折线 + 弹性柱群 + 加密盾 ────────────────────────── */

@Composable
private fun StatsVaultStage(
    active: Boolean,
    running: Boolean,
    isDark: Boolean
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val progress = remember { Animatable(if (active) 1f else 0f) }
    LaunchedEffect(active) {
        if (active) {
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 820, easing = MotionCurves.EmphasizedDecelerate)
            )
        } else {
            progress.snapTo(0.25f)
        }
    }
    val clock = remember { mutableFloatStateOf(0f) }
    LaunchedEffect(running) {
        if (!running) return@LaunchedEffect
        var lastNanos = 0L
        while (isActive) {
            withFrameNanos { nanos ->
                if (lastNanos != 0L) {
                    val dt = ((nanos - lastNanos) / 1_000_000_000f).coerceAtMost(0.05f)
                    clock.floatValue = (clock.floatValue + dt) % 140f
                }
                lastNanos = nanos
            }
        }
    }

    val bars = remember { floatArrayOf(0.38f, 0.62f, 0.48f, 0.88f, 0.66f, 0.94f) }
    val barColors = remember(scheme) {
        listOf(
            scheme.primaryContainer,
            scheme.primary.copy(alpha = 0.5f),
            scheme.primaryContainer,
            scheme.primary,
            scheme.primary.copy(alpha = 0.65f),
            scheme.tertiary
        )
    }

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.90f else 0.95f),
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier
                .width(276.dp)
                .height(190.dp)
                .graphicsLayer { translationY = -18.dp.toPx() }
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 30.dp)
                    .drawWithCache {
                        val slot = size.width / bars.size
                        val bw = slot * 0.54f
                        val corner = CornerRadius(8.dp.toPx())
                        val lineStroke = Stroke(
                            width = 3.dp.toPx(),
                            cap = StrokeCap.Round,
                            join = StrokeJoin.Round
                        )
                        val areaBrush = Brush.verticalGradient(
                            colors = listOf(
                                scheme.primary.copy(alpha = if (isDark) 0.22f else 0.14f),
                                Color.Transparent
                            )
                        )
                        val areaPath = Path()
                        val linePath = Path()
                        val pxArr = FloatArray(bars.size) { idx -> slot * (idx + 0.5f) }
                        val pyArr = FloatArray(bars.size)
                        val gap = 12.dp.toPx()
                        val outerDotR = 6.dp.toPx()
                        val innerDotR = 3.5.dp.toPx()
                        val primary = scheme.primary
                        val surface = scheme.surface

                        onDrawBehind {
                            val p = progress.value
                            val hMax = size.height * 0.76f * p
                            for (i in bars.indices) {
                                val h = hMax * bars[i]
                                val cx = pxArr[i]
                                drawRoundRect(
                                    color = barColors[i],
                                    topLeft = Offset(cx - bw / 2f, size.height - h),
                                    size = Size(bw, h),
                                    cornerRadius = corner
                                )
                                pyArr[i] = size.height - h - gap
                            }

                            areaPath.rewind()
                            areaPath.moveTo(pxArr[0], size.height)
                            for (i in bars.indices) areaPath.lineTo(pxArr[i], pyArr[i])
                            areaPath.lineTo(pxArr.last(), size.height)
                            areaPath.close()
                            drawPath(path = areaPath, brush = areaBrush)

                            linePath.rewind()
                            linePath.moveTo(pxArr[0], pyArr[0])
                            for (i in 1 until bars.size) linePath.lineTo(pxArr[i], pyArr[i])
                            drawPath(path = linePath, color = primary, style = lineStroke)

                            for (i in bars.indices) {
                                val pt = Offset(pxArr[i], pyArr[i])
                                drawCircle(color = surface, radius = outerDotR, center = pt)
                                drawCircle(color = primary, radius = innerDotR, center = pt)
                            }
                        }
                    }
            )
        }

        // 前景悬浮加密护盾徽章（纯 GPU 旋转 + 轻浮）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 2.dp)
                .size(100.dp)
                .graphicsLayer {
                    translationY = sin(clock.floatValue * (TWO_PI / 4.0f)) * 5f
                },
            contentAlignment = Alignment.Center
        ) {
            Spacer(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer { rotationZ = (clock.floatValue * (360f / 14f)) % 360f }
                    .drawWithCache {
                        val ringStroke = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                        )
                        val ringColor = scheme.primary.copy(alpha = 0.55f)
                        onDrawBehind {
                            drawCircle(color = ringColor, style = ringStroke)
                        }
                    }
            )
            Surface(
                shape = CircleShape,
                color = scheme.primary,
                modifier = Modifier.size(68.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.VerifiedUser,
                        contentDescription = null,
                        tint = scheme.onPrimary,
                        modifier = Modifier.size(32.dp)
                    )
                }
            }
        }

        val s = appStrings
        FloatingChip(
            s.guideS5ChipBackup, scheme.primaryContainer, scheme.onPrimaryContainer,
            Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = 4.dp).graphicsLayer {
                translationY = sin(clock.floatValue * (TWO_PI / 4.0f)) * 4f
            }
        )
        FloatingChip(
            s.guideS5ChipWall, scheme.tertiaryContainer, scheme.onTertiaryContainer,
            Modifier.align(Alignment.TopEnd).padding(end = 10.dp, top = 12.dp).graphicsLayer {
                translationY = -sin(clock.floatValue * (TWO_PI / 4.0f)) * 4f
            }
        )
    }
}

/* ────────────────────────── 公共小组件 ────────────────────────── */

@Composable
private fun StageCopy(eyebrow: String, title: String, body: String) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text(
            text = eyebrow,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.2.sp,
            color = scheme.primary
        )
        Text(
            text = title,
            style = MaterialTheme.typography.headlineMedium,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            color = scheme.onBackground,
            lineHeight = 34.sp
        )
        Text(
            text = body,
            style = MaterialTheme.typography.bodyMedium,
            color = scheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            lineHeight = 22.sp
        )
    }
}

@Composable
private fun FloatingChip(
    text: String,
    bg: Color,
    fg: Color,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(999.dp),
        color = bg,
        border = BorderStroke(1.dp, fg.copy(alpha = 0.14f))
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = fg,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}

@Composable
private fun StateOrb(
    title: String,
    sub: String,
    bg: Color,
    fg: Color,
    highlighted: Boolean,
    modifier: Modifier = Modifier
) {
    val scale = animateFloatAsState(
        targetValue = if (highlighted) 1.10f else 0.95f,
        animationSpec = MotionSprings.GentlePop,
        label = "orbScale"
    )
    Surface(
        modifier = modifier
            .size(86.dp)
            .graphicsLayer {
                val s = scale.value
                scaleX = s
                scaleY = s
            },
        shape = CircleShape,
        color = bg,
        border = BorderStroke(if (highlighted) 2.5.dp else 1.dp, fg.copy(alpha = if (highlighted) 0.9f else 0.25f))
    ) {
        Column(
            modifier = Modifier.fillMaxSize(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center
        ) {
            Text(title, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold, color = fg)
            Text(sub, style = MaterialTheme.typography.labelSmall, color = fg.copy(alpha = 0.8f))
        }
    }
}

private class SpoolTrackGeometry(
    val track: Path,
    val f1: Float,
    val f2: Float,
    val sampleX: FloatArray,
    val sampleY: FloatArray,
    val centers: Array<Offset>,
    val orbRadiusPx: Float
)

private fun DrawScope.drawReusableSparkleStar(
    path: Path,
    center: Offset,
    radius: Float,
    color: Color
) {
    val inner = radius * 0.28f
    path.rewind()
    path.moveTo(center.x, center.y - radius)
    path.lineTo(center.x + inner, center.y - inner)
    path.lineTo(center.x + radius, center.y)
    path.lineTo(center.x + inner, center.y + inner)
    path.lineTo(center.x, center.y + radius)
    path.lineTo(center.x - inner, center.y + inner)
    path.lineTo(center.x - radius, center.y)
    path.lineTo(center.x - inner, center.y - inner)
    path.close()
    drawPath(path = path, color = color)
}
