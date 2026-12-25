package com.materialmate.app.ui.onboarding

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.CheckCircle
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.materialmate.app.R
import com.materialmate.app.ui.components.SpoolGauge
import com.materialmate.app.ui.theme.tnum
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

private const val PAGE_COUNT = 5
private val ExpressiveEase = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)

/**
 * 材小管「Google One 级别」动态开场引导（5 页沉浸式动态舞台）。
 *
 * 视觉语言：
 * - 全局流动极光氛围球：随翻页平滑漂移与换色，浅色清透鲜亮、深色柔和发光；
 * - 每一页都是独立编排的动态舞台（纯 Canvas + `graphicsLayer`，零 Lottie / 视频依赖，60fps）；
 *   1. 欢迎：双轨倾斜星环 + 多彩线材卫星珠 + 闪烁星芒 + 悬浮胶囊标签；
 *   2. 入库：扇形展开的彩色耗材卡堆 + 扫描光束 + 动态生成单号 + 漂浮重量币；
 *   3. 料盘：能量轨迹曲线 + 循迹光点 + 三态扩散涟漪球；
 *   4. 消耗：实时挤出波浪丝的 3D 打印喷嘴 + 上浮粒子 + 带倒计时环的撤回弹条；
 *   5. 统计：自绘发光折线 + 错峰弹性柱群 + 彩片漂浮 + 旋转光环加密盾。
 */
@Composable
fun OnboardingOverlay(
    onFinish: () -> Unit,
    modifier: Modifier = Modifier
) {
    val scheme = MaterialTheme.colorScheme
    val isDark = scheme.surface.luminance() < 0.5f
    val pagerState = rememberPagerState(initialPage = 0, pageCount = { PAGE_COUNT })
    val scope = rememberCoroutineScope()
    val isLast = pagerState.currentPage == PAGE_COUNT - 1
    BackHandler { onFinish() }

    val ambient = rememberInfiniteTransition(label = "ambientAurora")
    val drift by ambient.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(11000, easing = LinearEasing)),
        label = "auroraDrift"
    )
    val pageFloat = pagerState.currentPage + pagerState.currentPageOffsetFraction

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(scheme.background)
    ) {
        // 全局流动极光光晕层（低开销 radialGradient）
        AuroraBackdrop(
            drift = drift,
            pageProgress = pageFloat,
            isDark = isDark,
            primary = scheme.primary,
            tertiary = scheme.tertiary,
            container = scheme.primaryContainer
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
                    color = scheme.surface.copy(alpha = if (isDark) 0.5f else 0.72f),
                    border = BorderStroke(1.dp, scheme.outlineVariant.copy(alpha = 0.7f))
                ) {
                    Text(
                        text = "${pagerState.currentPage + 1} / $PAGE_COUNT",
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
                        text = if (isLast) "完成" else "跳过",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = scheme.onSurfaceVariant
                    )
                }
            }

            // 视差舞台 + 文案 Pager
            HorizontalPager(
                state = pagerState,
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
            ) { page ->
                val rawOffset = (pagerState.currentPage - page) + pagerState.currentPageOffsetFraction
                val offsetAbs = abs(rawOffset).coerceIn(0f, 1f)
                val active = pagerState.currentPage == page
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // 上方开放式动态舞台（自带更强视差位移）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1.15f)
                            .graphicsLayer {
                                val s = 1f - 0.14f * offsetAbs
                                scaleX = s
                                scaleY = s
                                translationX = -rawOffset * 90f
                                alpha = 1f - 0.65f * offsetAbs
                            },
                        contentAlignment = Alignment.Center
                    ) {
                        when (page) {
                            0 -> WelcomeOrbitStage(isDark = isDark)
                            1 -> InboundFanStage(active = active, isDark = isDark)
                            2 -> SpoolEnergyStage(active = active, isDark = isDark)
                            3 -> ConsumeNozzleStage(active = active, isDark = isDark)
                            else -> StatsVaultStage(active = active, isDark = isDark)
                        }
                    }

                    // 下方编排式文案区（轻微滞后视差）
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(0.62f)
                            .graphicsLayer {
                                translationX = -rawOffset * 40f
                                translationY = 26f * offsetAbs
                                alpha = 1f - 0.8f * offsetAbs
                            },
                        contentAlignment = Alignment.TopCenter
                    ) {
                        when (page) {
                            0 -> StageCopy(
                                eyebrow = "MATERIALMATE · 材小管",
                                title = "让每一卷耗材\n都井井有条",
                                body = "专为 3D 打印室打造的离线管家，无需登录，开箱即用。从入库、料盘到消耗统计，一切顺滑如初。"
                            )
                            1 -> StageCopy(
                                eyebrow = "SMART INBOUND",
                                title = "一次填好，自动拆卷建档",
                                body = "选定规格与单卷价，自动生成逐卷唯一单号。批量入库还能一键「全用新原厂盘」或「自动选空盘」。"
                            )
                            2 -> StageCopy(
                                eyebrow = "SPOOL ECOSYSTEM",
                                title = "料盘三态流转，一眼看清",
                                body = "点顶部数字快筛状态；点开盘卡即可直接绑耗材、跳转详情、改可拆属性，或单页预览完成退绑与启用。"
                            )
                            3 -> StageCopy(
                                eyebrow = "EFFORTLESS LOGGING",
                                title = "按色快选，记错秒撤回",
                                body = "无需翻找长单号，按颜色、品牌或种类一点即扣。登记后底部立即撤回，历史记录也随时可改可删。"
                            )
                            else -> StageCopy(
                                eyebrow = "INSIGHTS & PRIVACY",
                                title = "趋势鲜明，数据本地加密",
                                body = "色卡墙、消耗总览与采购折线一目了然；支持离线加密备份 .mmbak，设置页可随时重新打开本指南。"
                            )
                        }
                    }
                }
            }

            // 底部弹性指示条 + 醒目主按钮
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 24.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    repeat(PAGE_COUNT) { index ->
                        val active = index == pagerState.currentPage
                        val dotW by animateDpAsState(
                            targetValue = if (active) 28.dp else 8.dp,
                            animationSpec = spring(dampingRatio = 0.65f, stiffness = 420f),
                            label = "dotW"
                        )
                        val dotColor by animateColorAsState(
                            targetValue = if (active) scheme.primary else scheme.outlineVariant,
                            animationSpec = tween(220),
                            label = "dotC"
                        )
                        Box(
                            modifier = Modifier
                                .height(8.dp)
                                .width(dotW)
                                .clip(RoundedCornerShape(999.dp))
                                .background(dotColor)
                        )
                    }
                }
                Button(
                    onClick = {
                        if (isLast) {
                            onFinish()
                        } else {
                            scope.launch {
                                pagerState.animateScrollToPage(
                                    pagerState.currentPage + 1,
                                    animationSpec = tween(420, easing = ExpressiveEase)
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
                        text = if (isLast) "开始使用材小管" else "下一步",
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

/* ────────────────────────── 全局流动极光背景 ────────────────────────── */

@Composable
private fun AuroraBackdrop(
    drift: Float,
    pageProgress: Float,
    isDark: Boolean,
    primary: Color,
    tertiary: Color,
    container: Color
) {
    val alphaMain = if (isDark) 0.28f else 0.68f
    val alphaWarm = if (isDark) 0.20f else 0.44f
    val alphaMint = if (isDark) 0.24f else 0.62f

    Canvas(modifier = Modifier.fillMaxSize()) {
        val w = size.width
        val h = size.height
        val shift = pageProgress / (PAGE_COUNT - 1).toFloat()

        // 左上大光晕（嫩绿）
        val c1 = Offset(
            x = w * (0.20f + 0.16f * sin(drift) + 0.28f * shift),
            y = h * (0.18f + 0.05f * cos(drift))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(container.copy(alpha = alphaMain), Color.Transparent),
                center = c1,
                radius = w * 0.68f
            ),
            radius = w * 0.68f,
            center = c1
        )

        // 右侧中段光晕（鲜叶绿）
        val c2 = Offset(
            x = w * (0.86f - 0.18f * cos(drift * 0.9f) - 0.26f * shift),
            y = h * (0.34f + 0.06f * sin(drift * 1.1f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(primary.copy(alpha = alphaMint * 0.42f), Color.Transparent),
                center = c2,
                radius = w * 0.56f
            ),
            radius = w * 0.56f,
            center = c2
        )

        // 温暖点缀光晕（日光暖赭，Google One 式冷暖呼应）
        val c3 = Offset(
            x = w * (0.18f + 0.52f * shift + 0.08f * cos(drift * 1.3f)),
            y = h * (0.48f + 0.05f * sin(drift * 0.7f))
        )
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(tertiary.copy(alpha = alphaWarm * 0.5f), Color.Transparent),
                center = c3,
                radius = w * 0.42f
            ),
            radius = w * 0.42f,
            center = c3
        )
    }
}

/* ────────────────────────── Stage 1：双轨星环欢迎舞台 ────────────────────────── */

@Composable
private fun WelcomeOrbitStage(isDark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberInfiniteTransition(label = "s1")
    val orbit by loop.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(9000, easing = LinearEasing)),
        label = "orbitAngle"
    )
    val bob by loop.animateFloat(
        initialValue = -10f,
        targetValue = 10f,
        animationSpec = infiniteRepeatable(tween(2600, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "heroBob"
    )
    val twinkle by loop.animateFloat(
        initialValue = 0.35f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1500, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "twinkle"
    )
    val spin by loop.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(22000, easing = LinearEasing)),
        label = "spoolSpin"
    )

    val beadColors = listOf(
        Color(0xFF34A853),
        Color(0xFFE8A24B),
        Color(0xFF4C8BF5),
        Color(0xFFE05A47),
        Color(0xFF9C6ADE)
    )

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f)
            val rx1 = size.width * 0.44f
            val ry1 = size.height * 0.21f
            val rx2 = size.width * 0.38f
            val ry2 = size.height * 0.17f

            // 外光环呼吸底盘
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        scheme.primary.copy(alpha = if (isDark) 0.26f else 0.18f),
                        Color.Transparent
                    ),
                    center = center,
                    radius = size.minDimension * 0.38f
                ),
                radius = size.minDimension * 0.38f,
                center = center
            )

            // 倾斜轨道 1
            rotate(degrees = -18f, pivot = center) {
                drawOval(
                    color = scheme.primary.copy(alpha = if (isDark) 0.34f else 0.24f),
                    topLeft = Offset(center.x - rx1, center.y - ry1),
                    size = Size(rx1 * 2f, ry1 * 2f),
                    style = Stroke(width = 1.6.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f)))
                )
                repeat(3) { i ->
                    val a = orbit + i * (2 * PI / 3).toFloat()
                    val px = center.x + rx1 * cos(a)
                    val py = center.y + ry1 * sin(a)
                    val depth = (sin(a) + 1f) / 2f
                    drawCircle(
                        color = beadColors[i % beadColors.size].copy(alpha = 0.45f + 0.55f * depth),
                        radius = (5.5f + 4.5f * depth).dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }

            // 倾斜轨道 2
            rotate(degrees = 26f, pivot = center) {
                drawOval(
                    color = scheme.tertiary.copy(alpha = if (isDark) 0.28f else 0.22f),
                    topLeft = Offset(center.x - rx2, center.y - ry2),
                    size = Size(rx2 * 2f, ry2 * 2f),
                    style = Stroke(width = 1.2.dp.toPx())
                )
                repeat(2) { i ->
                    val a = -orbit * 1.2f + i * PI.toFloat()
                    val px = center.x + rx2 * cos(a)
                    val py = center.y + ry2 * sin(a)
                    drawCircle(
                        color = beadColors[(i + 3) % beadColors.size],
                        radius = 7.dp.toPx(),
                        center = Offset(px, py)
                    )
                }
            }

            // 闪烁四角星芒
            drawSparkleStar(Offset(size.width * 0.16f, size.height * 0.20f), 11.dp.toPx() * twinkle, scheme.primary.copy(alpha = twinkle))
            drawSparkleStar(Offset(size.width * 0.85f, size.height * 0.24f), 8.dp.toPx() * (1.3f - twinkle), scheme.tertiary.copy(alpha = 1.2f - twinkle))
            drawSparkleStar(Offset(size.width * 0.22f, size.height * 0.82f), 7.dp.toPx() * (1.3f - twinkle), Color(0xFF4C8BF5).copy(alpha = 0.85f * (1.3f - twinkle)))
            drawSparkleStar(Offset(size.width * 0.82f, size.height * 0.78f), 12.dp.toPx() * twinkle, scheme.primary.copy(alpha = 0.85f * twinkle))
        }

        // 中央悬浮旋转完整 App 图标（背景与前景层同步旋转）
        Surface(
            shape = CircleShape,
            color = scheme.surface,
            border = BorderStroke(2.dp, scheme.primary.copy(alpha = if (isDark) 0.42f else 0.28f)),
            modifier = Modifier
                .size(134.dp)
                .graphicsLayer {
                    translationY = bob
                }
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(CircleShape)
                    .graphicsLayer { rotationZ = spin },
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

        // 四周悬浮微胶囊（错相轻浮）
        FloatingChip("入库单号", scheme.primaryContainer, scheme.onPrimaryContainer, Modifier.align(Alignment.TopStart).offset { IntOffset(14, (bob * 0.8f).roundToInt() + 14) })
        FloatingChip("纯离线", scheme.surface, scheme.primary, Modifier.align(Alignment.TopEnd).offset { IntOffset(-8, (-bob * 0.9f).roundToInt() + 26) })
        FloatingChip("料盘管理", scheme.tertiaryContainer, scheme.onTertiaryContainer, Modifier.align(Alignment.BottomStart).offset { IntOffset(10, (-bob * 0.7f).roundToInt() - 18) })
        FloatingChip("统计洞察", scheme.surface, scheme.onSurface, Modifier.align(Alignment.BottomEnd).offset { IntOffset(-10, (bob * 0.9f).roundToInt() - 14) })
    }
}

/* ────────────────────────── Stage 2：扇形卡片 + 扫光编号 ────────────────────────── */

@Composable
private fun InboundFanStage(active: Boolean, isDark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberInfiniteTransition(label = "s2")
    val fan by animateFloatAsState(
        targetValue = if (active) 1f else 0.2f,
        animationSpec = spring(dampingRatio = 0.62f, stiffness = 200f),
        label = "fanOpen"
    )
    val sweep by loop.animateFloat(
        initialValue = -0.3f,
        targetValue = 1.3f,
        animationSpec = infiniteRepeatable(tween(2400, easing = FastOutSlowInEasing)),
        label = "scanSweep"
    )
    val bob by loop.animateFloat(
        initialValue = -7f,
        targetValue = 7f,
        animationSpec = infiniteRepeatable(tween(2100, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "cardBob"
    )
    val fullTicket = "261225-BAM-WH-PLA-01"
    var charCount by remember { mutableIntStateOf(0) }
    LaunchedEffect(active) {
        if (!active) return@LaunchedEffect
        while (true) {
            for (i in 0..fullTicket.length) {
                charCount = i
                delay(55)
            }
            delay(1700)
        }
    }

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        // 扇形展开的彩色耗材后景卡（用 dp 换算确保不同分辨率都清晰露出标题）
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFFE05A47).copy(alpha = if (isDark) 0.30f else 0.16f),
            border = BorderStroke(1.2.dp, Color(0xFFE05A47).copy(alpha = 0.50f)),
            modifier = Modifier
                .size(width = 192.dp, height = 114.dp)
                .graphicsLayer {
                    rotationZ = -16f * fan
                    translationX = -46.dp.toPx() * fan
                    translationY = -58.dp.toPx() * fan + bob * 0.5f
                }
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.TopStart) {
                Text("红 · PLA-Matte", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFFE05A47))
            }
        }
        Surface(
            shape = RoundedCornerShape(22.dp),
            color = Color(0xFF4C8BF5).copy(alpha = if (isDark) 0.30f else 0.16f),
            border = BorderStroke(1.2.dp, Color(0xFF4C8BF5).copy(alpha = 0.50f)),
            modifier = Modifier
                .size(width = 192.dp, height = 114.dp)
                .graphicsLayer {
                    rotationZ = 15f * fan
                    translationX = 46.dp.toPx() * fan
                    translationY = -54.dp.toPx() * fan - bob * 0.5f
                }
        ) {
            Box(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), contentAlignment = Alignment.TopEnd) {
                Text("蓝 · PETG", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold, color = Color(0xFF4C8BF5))
            }
        }

        // 中央主入库卡（带流动扫光）
        Surface(
            shape = RoundedCornerShape(26.dp),
            color = scheme.surface,
            border = BorderStroke(1.5.dp, scheme.primary.copy(alpha = 0.42f)),
            modifier = Modifier
                .width(268.dp)
                .graphicsLayer { translationY = 18.dp.toPx() + bob * 0.7f }
        ) {
            Box {
                // 扫描光带
                Canvas(modifier = Modifier.matchParentSize()) {
                    val x = size.width * sweep
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, scheme.primaryContainer.copy(alpha = 0.65f), Color.Transparent),
                            startX = x - 80f,
                            endX = x + 80f
                        )
                    )
                }
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SpoolGauge(hexes = listOf("#287D4C"), percent = 100, size = 44.dp)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text("拓竹 · PLA-Basic", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text("3 卷 · ¥159.00", style = MaterialTheme.typography.labelSmall.tnum(), color = scheme.primary)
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

        // 右上漂浮「1 kg」徽标
        FloatingChip(
            text = "1 kg × 3",
            bg = scheme.primary,
            fg = scheme.onPrimary,
            modifier = Modifier
                .align(Alignment.TopEnd)
                .offset { IntOffset(-16, 20 + (-bob * 1.1f).roundToInt()) }
        )
        FloatingChip(
            text = "自动互算 ¥",
            bg = scheme.tertiaryContainer,
            fg = scheme.onTertiaryContainer,
            modifier = Modifier
                .align(Alignment.BottomStart)
                .offset { IntOffset(14, -44 + (bob * 0.9f).roundToInt()) }
        )
    }
}

/* ────────────────────────── Stage 3：能量轨迹与三态涟漪球 ────────────────────────── */

@Composable
private fun SpoolEnergyStage(active: Boolean, isDark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberInfiniteTransition(label = "s3")
    val traveler by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(3600, easing = LinearEasing)),
        label = "energyTravel"
    )
    val trackScale by animateFloatAsState(
        targetValue = if (active) 1f else 0.88f,
        animationSpec = spring(dampingRatio = 0.65f, stiffness = 240f),
        label = "trackScale"
    )

    // 共享几何常量：保证轨道顶点、水波圆心与三个 StateOrb 圆心在任意密度下严格重合
    val orbSize = 86.dp
    val orbRadius = orbSize / 2
    val topOrbTopY = 22.dp
    val sideInset = 16.dp
    val bottomOffset = 50.dp

    // 统一按三角轨道三段各自真实弧长触发激活与水波，确保光点抵达圆心瞬间水波从正中心扩散
    var seg1Frac by remember { mutableFloatStateOf(1f / 3f) }
    var seg2Frac by remember { mutableFloatStateOf(2f / 3f) }
    val activeNode = when {
        traveler < seg1Frac -> 0
        traveler < seg2Frac -> 1
        else -> 2
    }

    Box(
        modifier = Modifier
            .size(320.dp)
            .graphicsLayer {
                scaleX = trackScale
                scaleY = trackScale
            },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val rPx = orbRadius.toPx()
            val top = Offset(size.width / 2f, topOrbTopY.toPx() + rPx)
            val right = Offset(size.width - sideInset.toPx() - rPx, size.height - bottomOffset.toPx() - rPx)
            val left = Offset(sideInset.toPx() + rPx, size.height - bottomOffset.toPx() - rPx)

            val seg1 = Path().apply {
                moveTo(top.x, top.y)
                quadraticTo(size.width * 0.78f, size.height * 0.34f, right.x, right.y)
            }
            val seg2 = Path().apply {
                moveTo(right.x, right.y)
                quadraticTo(size.width * 0.50f, size.height * 0.88f, left.x, left.y)
            }
            val seg3 = Path().apply {
                moveTo(left.x, left.y)
                quadraticTo(size.width * 0.22f, size.height * 0.34f, top.x, top.y)
            }
            val len1 = PathMeasure().apply { setPath(seg1, false) }.length
            val len2 = PathMeasure().apply { setPath(seg2, false) }.length
            val len3 = PathMeasure().apply { setPath(seg3, false) }.length
            val totalLen = (len1 + len2 + len3).coerceAtLeast(1f)
            val f1 = len1 / totalLen
            val f2 = (len1 + len2) / totalLen
            if (abs(seg1Frac - f1) > 0.001f) seg1Frac = f1
            if (abs(seg2Frac - f2) > 0.001f) seg2Frac = f2

            val track = Path().apply {
                moveTo(top.x, top.y)
                quadraticTo(size.width * 0.78f, size.height * 0.34f, right.x, right.y)
                quadraticTo(size.width * 0.50f, size.height * 0.88f, left.x, left.y)
                quadraticTo(size.width * 0.22f, size.height * 0.34f, top.x, top.y)
                close()
            }
            drawPath(
                path = track,
                color = scheme.primary.copy(alpha = if (isDark) 0.32f else 0.28f),
                style = Stroke(width = 3.2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            )

            val measure = PathMeasure().apply { setPath(track, true) }
            val nodeIndex = when {
                traveler < f1 -> 0
                traveler < f2 -> 1
                else -> 2
            }
            val nodeRipple = when (nodeIndex) {
                0 -> (traveler / f1).coerceIn(0f, 1f)
                1 -> ((traveler - f1) / (f2 - f1).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
                else -> ((traveler - f2) / (1f - f2).coerceAtLeast(0.001f)).coerceIn(0f, 1f)
            }
            val activeColor = when (nodeIndex) {
                0 -> scheme.primary
                1 -> scheme.tertiary
                else -> scheme.secondary
            }

            // 彗星拖尾（5 个渐隐尾迹点，让能量路径在任意瞬间都充满动感）
            for (t in 5 downTo 1) {
                val tailFrac = (traveler - t * 0.028f + 1f) % 1f
                val tailPos = measure.getPosition(measure.length * tailFrac)
                drawCircle(
                    color = activeColor.copy(alpha = (6 - t) * 0.11f),
                    radius = (7f - t * 0.7f).dp.toPx(),
                    center = tailPos
                )
            }
            val pos = measure.getPosition(measure.length * traveler)
            // 发光能量脉冲点
            drawCircle(
                brush = Brush.radialGradient(listOf(activeColor.copy(alpha = 0.75f), Color.Transparent), pos, 26.dp.toPx()),
                radius = 26.dp.toPx(),
                center = pos
            )
            drawCircle(color = activeColor, radius = 7.5.dp.toPx(), center = pos)

            // 当前激活节点的同心扩散水波（圆心严格等于 StateOrb 圆心）
            val activeCenter = when (nodeIndex) {
                0 -> top
                1 -> right
                else -> left
            }
            val easedRipple = FastOutSlowInEasing.transform(nodeRipple)
            drawCircle(
                color = activeColor.copy(alpha = (1f - easedRipple) * 0.55f),
                radius = rPx + 32.dp.toPx() * easedRipple,
                center = activeCenter,
                style = Stroke(width = 2.5.dp.toPx())
            )
        }

        StateOrb("空闲", "可绑定", scheme.primaryContainer, scheme.primary, activeNode == 0, Modifier.align(Alignment.TopCenter).offset(y = topOrbTopY))
        StateOrb("已绑定", "使用中", scheme.tertiaryContainer, scheme.tertiary, activeNode == 1, Modifier.align(Alignment.BottomEnd).offset(x = -sideInset, y = -bottomOffset))
        StateOrb("已用尽", "不可拆", scheme.surfaceContainerHigh, scheme.onSurface, activeNode == 2, Modifier.align(Alignment.BottomStart).offset(x = sideInset, y = -bottomOffset))

        // 中央核心提示胶囊（居中对齐三角形质心）
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.90f else 0.96f),
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier.offset(y = 26.dp)
        ) {
            Text(
                text = when (activeNode) {
                    0 -> "可拆盘自动回空闲"
                    1 -> "点击跳转耗材详情"
                    else -> "填原因可手动启用"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = scheme.onSurface,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
            )
        }
    }
}

/* ────────────────────────── Stage 4：动态挤出喷嘴 + 倒计时撤回条 ────────────────────────── */

@Composable
private fun ConsumeNozzleStage(active: Boolean, isDark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberInfiniteTransition(label = "s4")
    val nozzleX by loop.animateFloat(
        initialValue = -58f,
        targetValue = 58f,
        animationSpec = infiniteRepeatable(tween(2200, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "nozzleX"
    )
    val phase by loop.animateFloat(
        initialValue = 0f,
        targetValue = (2 * PI).toFloat(),
        animationSpec = infiniteRepeatable(tween(1400, easing = LinearEasing)),
        label = "wavePhase"
    )
    val countdown by loop.animateFloat(
        initialValue = 1f,
        targetValue = 0f,
        animationSpec = infiniteRepeatable(tween(3200, easing = LinearEasing)),
        label = "undoCountdown"
    )
    val puff by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing)),
        label = "puff"
    )

    Column(
        modifier = Modifier.size(320.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Canvas(modifier = Modifier.fillMaxWidth().height(175.dp)) {
            val bedY = size.height * 0.80f
            val centerX = size.width / 2f
            val nx = centerX + nozzleX.dp.toPx() * 0.6f

            // 打印热床底板 + 细刻度线
            drawRoundRect(
                color = scheme.outlineVariant.copy(alpha = if (isDark) 0.55f else 0.92f),
                topLeft = Offset(size.width * 0.10f, bedY),
                size = Size(size.width * 0.80f, 10.dp.toPx()),
                cornerRadius = CornerRadius(5.dp.toPx())
            )
            repeat(7) { idx ->
                val tx = size.width * (0.16f + idx * 0.113f)
                drawLine(
                    color = scheme.surface.copy(alpha = 0.55f),
                    start = Offset(tx, bedY + 2.dp.toPx()),
                    end = Offset(tx, bedY + 8.dp.toPx()),
                    strokeWidth = 1.5.dp.toPx()
                )
            }

            // 挤出的鲜绿波浪耗材层
            val wavePath = Path().apply {
                val startX = size.width * 0.18f
                val endX = nx
                moveTo(startX, bedY - 6.dp.toPx())
                val steps = 28
                for (i in 0..steps) {
                    val t = i.toFloat() / steps
                    val x = startX + (endX - startX) * t
                    val y = bedY - 6.dp.toPx() - sin(t * 8f + phase).toFloat() * 3.dp.toPx()
                    lineTo(x, y)
                }
            }
            drawPath(
                path = wavePath,
                color = scheme.primary,
                style = Stroke(width = 7.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
            )
            // 下层柔和已冷却层
            drawRoundRect(
                color = scheme.primaryContainer,
                topLeft = Offset(size.width * 0.18f, bedY - 2.dp.toPx()),
                size = Size((nx - size.width * 0.18f).coerceAtLeast(10f), 4.dp.toPx()),
                cornerRadius = CornerRadius(2.dp.toPx())
            )

            // 移动中的 3D 喷嘴头
            val nozzleTop = bedY - 82.dp.toPx()
            drawRoundRect(
                color = scheme.surfaceContainerHighest,
                topLeft = Offset(nx - 22.dp.toPx(), nozzleTop),
                size = Size(44.dp.toPx(), 34.dp.toPx()),
                cornerRadius = CornerRadius(8.dp.toPx())
            )
            drawRoundRect(
                color = scheme.primary,
                topLeft = Offset(nx - 6.dp.toPx(), nozzleTop - 22.dp.toPx()),
                size = Size(12.dp.toPx(), 24.dp.toPx()),
                cornerRadius = CornerRadius(3.dp.toPx())
            )
            val tip = Path().apply {
                moveTo(nx - 16.dp.toPx(), nozzleTop + 34.dp.toPx())
                lineTo(nx + 16.dp.toPx(), nozzleTop + 34.dp.toPx())
                lineTo(nx + 4.dp.toPx(), bedY - 12.dp.toPx())
                lineTo(nx - 4.dp.toPx(), bedY - 12.dp.toPx())
                close()
            }
            drawPath(path = tip, color = scheme.tertiary)

            // 喷嘴下方发光融点
            drawCircle(
                brush = Brush.radialGradient(listOf(scheme.primary.copy(alpha = 0.8f), Color.Transparent), Offset(nx, bedY - 8.dp.toPx()), 18.dp.toPx()),
                radius = 18.dp.toPx(),
                center = Offset(nx, bedY - 8.dp.toPx())
            )

            // 飘升的克数微粒子（始终在喷嘴轮廓外侧上升，避免遮挡喷头）
            drawCircle(
                color = scheme.primary.copy(alpha = (1f - puff) * 0.75f),
                radius = 5.dp.toPx(),
                center = Offset(nx - 26.dp.toPx() - 18.dp.toPx() * puff, bedY - 22.dp.toPx() - 56.dp.toPx() * puff)
            )
            drawCircle(
                color = scheme.tertiary.copy(alpha = (1f - puff) * 0.7f),
                radius = 4.dp.toPx(),
                center = Offset(nx + 28.dp.toPx() + 18.dp.toPx() * puff, bedY - 18.dp.toPx() - 48.dp.toPx() * puff)
            )
            drawSparkleStar(
                center = Offset(nx + 38.dp.toPx(), nozzleTop + 10.dp.toPx() - 22.dp.toPx() * puff),
                radius = 6.dp.toPx() * (1f - puff * 0.4f),
                color = scheme.primary.copy(alpha = (1f - puff) * 0.8f)
            )
        }

        Spacer(Modifier.height(10.dp))

        // 悬浮撤销条（带实时倒计时圆环！）
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = scheme.inverseSurface,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
                .graphicsLayer {
                    translationY = if (active) sin(phase * 0.5f).toFloat() * 4f else 18f
                }
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Box(modifier = Modifier.size(30.dp), contentAlignment = Alignment.Center) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        drawArc(
                            color = scheme.inversePrimary.copy(alpha = 0.25f),
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            style = Stroke(width = 2.5.dp.toPx())
                        )
                        drawArc(
                            color = scheme.inversePrimary,
                            startAngle = -90f,
                            sweepAngle = 360f * countdown,
                            useCenter = false,
                            style = Stroke(width = 2.5.dp.toPx(), cap = StrokeCap.Round)
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = null,
                        tint = scheme.inversePrimary,
                        modifier = Modifier.size(15.dp)
                    )
                }
                Spacer(Modifier.width(10.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Text("已消耗 150 g", style = MaterialTheme.typography.titleSmall.tnum(), fontWeight = FontWeight.Bold, color = scheme.inverseOnSurface)
                    Text("拓竹 PLA-Basic · 余 850 g", style = MaterialTheme.typography.labelSmall.tnum(), color = scheme.inverseOnSurface.copy(alpha = 0.72f))
                }
                Text(
                    text = "撤回",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold,
                    color = scheme.inversePrimary
                )
            }
        }
    }
}

/* ────────────────────────── Stage 5：自绘折线 + 弹性柱群 + 加密盾 ────────────────────────── */

@Composable
private fun StatsVaultStage(active: Boolean, isDark: Boolean) {
    val scheme = MaterialTheme.colorScheme
    val loop = rememberInfiniteTransition(label = "s5")
    val progress by animateFloatAsState(
        targetValue = if (active) 1f else 0f,
        animationSpec = tween(1200, easing = ExpressiveEase),
        label = "chartReveal"
    )
    val ringSpin by loop.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(tween(14000, easing = LinearEasing)),
        label = "shieldRing"
    )
    val bob by loop.animateFloat(
        initialValue = -5f,
        targetValue = 5f,
        animationSpec = infiniteRepeatable(tween(2000, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "vaultBob"
    )

    val bars = listOf(0.38f, 0.62f, 0.48f, 0.88f, 0.66f, 0.94f)
    val barColors = listOf(
        scheme.primaryContainer,
        scheme.primary.copy(alpha = 0.5f),
        scheme.primaryContainer,
        scheme.primary,
        scheme.primary.copy(alpha = 0.65f),
        scheme.tertiary
    )

    Box(modifier = Modifier.size(320.dp), contentAlignment = Alignment.Center) {
        // 背景分析画板（略微上提并留出底部徽章安全空间）
        Surface(
            shape = RoundedCornerShape(28.dp),
            color = scheme.surface.copy(alpha = if (isDark) 0.90f else 0.95f),
            border = BorderStroke(1.dp, scheme.outlineVariant),
            modifier = Modifier
                .width(276.dp)
                .height(190.dp)
                .graphicsLayer { translationY = -18.dp.toPx() }
        ) {
            Box(modifier = Modifier.padding(start = 18.dp, end = 18.dp, top = 16.dp, bottom = 30.dp)) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val slot = size.width / bars.size
                    val bw = slot * 0.54f
                    val points = mutableListOf<Offset>()
                    bars.forEachIndexed { idx, value ->
                        val h = size.height * 0.76f * value * progress
                        val cx = slot * (idx + 0.5f)
                        drawRoundRect(
                            color = barColors[idx],
                            topLeft = Offset(cx - bw / 2f, size.height - h),
                            size = Size(bw, h),
                            cornerRadius = CornerRadius(8.dp.toPx())
                        )
                        points += Offset(cx, size.height - h - 12.dp.toPx())
                    }
                    // 折线下方极光渐变填充
                    if (points.size >= 2) {
                        val area = Path().apply {
                            moveTo(points.first().x, size.height)
                            points.forEach { lineTo(it.x, it.y) }
                            lineTo(points.last().x, size.height)
                            close()
                        }
                        drawPath(
                            path = area,
                            brush = Brush.verticalGradient(
                                colors = listOf(scheme.primary.copy(alpha = if (isDark) 0.22f else 0.14f), Color.Transparent)
                            )
                        )
                    }
                    // 自绘折线
                    val line = Path().apply {
                        points.forEachIndexed { i, pt ->
                            if (i == 0) moveTo(pt.x, pt.y) else lineTo(pt.x, pt.y)
                        }
                    }
                    drawPath(
                        path = line,
                        color = scheme.primary,
                        style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                    )
                    points.forEach { pt ->
                        drawCircle(color = scheme.surface, radius = 6.dp.toPx(), center = pt)
                        drawCircle(color = scheme.primary, radius = 3.5.dp.toPx(), center = pt)
                    }
                }
            }
        }

        // 前景悬浮加密护盾徽章（像印章一样贴在画板下缘，不再遮挡柱子主体）
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset { IntOffset(0, (-2 + bob).roundToInt()) }
                .size(100.dp),
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize().graphicsLayer { rotationZ = ringSpin }) {
                drawCircle(
                    color = scheme.primary.copy(alpha = 0.55f),
                    style = Stroke(width = 2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)))
                )
            }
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

        // 漂浮彩标（与卡片留出清爽间距）
        FloatingChip(".mmbak 离线加密", scheme.primaryContainer, scheme.onPrimaryContainer, Modifier.align(Alignment.TopStart).offset { IntOffset(6, (4 + bob * 0.8f).roundToInt()) })
        FloatingChip("色卡墙", scheme.tertiaryContainer, scheme.onTertiaryContainer, Modifier.align(Alignment.TopEnd).offset { IntOffset(-10, (12 - bob * 0.8f).roundToInt()) })
    }
}

/* ────────────────────────── 公共小组件 ────────────────────────── */

@Composable
private fun StageCopy(eyebrow: String, title: String, body: String) {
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
    val scale by animateFloatAsState(
        targetValue = if (highlighted) 1.12f else 0.94f,
        animationSpec = spring(dampingRatio = 0.58f, stiffness = 340f),
        label = "orbScale"
    )
    Surface(
        modifier = modifier
            .size(86.dp)
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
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

private fun DrawScope.drawSparkleStar(center: Offset, radius: Float, color: Color) {
    val inner = radius * 0.28f
    val path = Path().apply {
        moveTo(center.x, center.y - radius)
        lineTo(center.x + inner, center.y - inner)
        lineTo(center.x + radius, center.y)
        lineTo(center.x + inner, center.y + inner)
        lineTo(center.x, center.y + radius)
        lineTo(center.x - inner, center.y + inner)
        lineTo(center.x - radius, center.y)
        lineTo(center.x - inner, center.y - inner)
        close()
    }
    drawPath(path = path, color = color)
}
