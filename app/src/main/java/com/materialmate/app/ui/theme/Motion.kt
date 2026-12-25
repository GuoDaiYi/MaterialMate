package com.materialmate.app.ui.theme

import androidx.compose.animation.ContentTransform
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.ui.Alignment
import androidx.compose.ui.unit.IntOffset

/**
 * 材小管统一动效规范（Motion Tokens）。
 *
 * 设计原则：
 * 1. 全程 GPU 合成优先：优先驱动 alpha / translation / scale / rotation，避免动画期逐帧重排（relayout）。
 * 2. 利落克制：统一使用 Material 3 Expressive 缓动曲线，入场舒展 deceleration、退场轻快 acceleration。
 * 3. 低开销：杜绝嵌套 SizeTransform / 重复 animateContentSize 争夺同一帧布局。
 */
object MotionDurations {
    /** 极微状态反馈：胶囊颜色、勾选、小图标 */
    const val Micro = 130
    /** 快速过渡：内容淡换、悬浮按钮显隐、小控件切换 */
    const val Quick = 180
    /** 常规过渡：底部坞滑块、标签切页、手风琴展开 */
    const val Standard = 240
    /** 中等页面转场：二级详情推进/返回、图表切换、步骤滑页 */
    const val Medium = 290
    /** 全屏覆盖层：新手引导/重置引导进入与退出 */
    const val OverlayEnter = 420
    const val OverlayExit = 280
}

object MotionCurves {
    /** 入场主曲线：起步敏捷、落位轻柔顺滑（苹果 / M3 Expressive 同系） */
    val EmphasizedDecelerate = CubicBezierEasing(0.18f, 0.9f, 0.22f, 1f)
    /** 退场主曲线：利落收走、不拖泥带水 */
    val EmphasizedAccelerate = CubicBezierEasing(0.32f, 0f, 0.72f, 0.12f)
    /** 双向位移曲线：滑动指示器、页签切换、柱图窗口切页 */
    val Standard = CubicBezierEasing(0.22f, 1f, 0.36f, 1f)
}

object MotionSprings {
    /** 滑动指示器：干脆无多余回弹 */
    val SlidingPill = spring<Float>(
        dampingRatio = 0.86f,
        stiffness = 540f
    )
    /** 轻微弹性缩放：引导页指示点、状态球、FAB */
    val GentlePop = spring<Float>(
        dampingRatio = 0.74f,
        stiffness = 380f
    )
    /** 预测性返回释放回弹 */
    val BackRelease = spring<Float>(
        dampingRatio = Spring.DampingRatioNoBouncy,
        stiffness = 480f
    )
}

/** 底部主标签切页：Material 3 Fade-Through，先利落退隐旧页（0–85ms），再轻柔浮现新页，彻底杜绝跨页文字重影闪烁。 */
fun mainTabTransition(): ContentTransform =
    (fadeIn(
        animationSpec = tween(
            durationMillis = 190,
            delayMillis = 85,
            easing = MotionCurves.EmphasizedDecelerate
        )
    ) + scaleIn(
        animationSpec = tween(
            durationMillis = 220,
            delayMillis = 85,
            easing = MotionCurves.EmphasizedDecelerate
        ),
        initialScale = 0.978f
    )) togetherWith
        fadeOut(
            animationSpec = tween(
                durationMillis = 85,
                easing = MotionCurves.EmphasizedAccelerate
            )
        )

/** 顶部标题眉题/大标题切页：同步 Fade-Through，无新旧标题叠影。 */
fun editorialHeaderTransition(): ContentTransform =
    (fadeIn(
        animationSpec = tween(
            durationMillis = 170,
            delayMillis = 80,
            easing = MotionCurves.EmphasizedDecelerate
        )
    ) + slideInVertically(
        animationSpec = tween(
            durationMillis = 200,
            delayMillis = 80,
            easing = MotionCurves.EmphasizedDecelerate
        )
    ) { it / 5 }) togetherWith
        fadeOut(
            animationSpec = tween(
                durationMillis = 75,
                easing = MotionCurves.EmphasizedAccelerate
            )
        )

/** 同一页内二级标签切页（例如库存「耗材 ↔ 料盘」）：方向感知短程视差 + 淡换。 */
fun subTabSlideTransition(forward: Boolean): ContentTransform {
    val dir = if (forward) 1 else -1
    val slideIn = tween<IntOffset>(MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate)
    val slideOut = tween<IntOffset>(MotionDurations.Quick, easing = MotionCurves.EmphasizedAccelerate)
    return (slideInHorizontally(slideIn) { width -> dir * width / 10 } +
        fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate))) togetherWith
        (slideOutHorizontally(slideOut) { width -> -dir * width / 12 } +
            fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate)))
}

/** 页面推进/返回转场（例如数据页 ↔ 采购/颜色详情）。 */
fun drillInTransition(opening: Boolean): ContentTransform {
    val slideIn = tween<IntOffset>(MotionDurations.Medium, easing = MotionCurves.EmphasizedDecelerate)
    val slideOut = tween<IntOffset>(MotionDurations.Standard, easing = MotionCurves.EmphasizedAccelerate)
    val fadeEnter = tween<Float>(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)
    val fadeExit = tween<Float>(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate)
    return if (opening) {
        (slideInHorizontally(slideIn) { width -> width / 3 } + fadeIn(fadeEnter)) togetherWith
            (slideOutHorizontally(slideOut) { width -> -width / 10 } + fadeOut(fadeExit))
    } else {
        (slideInHorizontally(slideIn) { width -> -width / 10 } + fadeIn(fadeEnter)) togetherWith
            (slideOutHorizontally(slideOut) { width -> width / 3 } + fadeOut(fadeExit))
    }
}

/** 轻量内容交叉淡变（弹窗内模式切换、提示文本）。 */
fun quickCrossfadeTransition(): ContentTransform =
    fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate)) togetherWith
        fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate))

/** 手风琴展开（如设置页字典分组）：快速舒展、利落收合。 */
fun accordionEnterTransition(): EnterTransition =
    expandVertically(
        animationSpec = tween(MotionDurations.Standard, easing = MotionCurves.EmphasizedDecelerate),
        expandFrom = Alignment.Top
    ) + fadeIn(tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedDecelerate))

fun accordionExitTransition(): ExitTransition =
    shrinkVertically(
        animationSpec = tween(MotionDurations.Quick, easing = MotionCurves.EmphasizedAccelerate),
        shrinkTowards = Alignment.Top
    ) + fadeOut(tween(MotionDurations.Micro, easing = MotionCurves.EmphasizedAccelerate))

/** 点击「重置引导 / 新手引导」全屏进入动效：轻抬 + 微缩放大 + 利落覆盖（配合底层主界面快速退隐，无双层文字叠影）。 */
fun onboardingEnterTransition(): EnterTransition =
    fadeIn(tween(260, delayMillis = 50, easing = MotionCurves.EmphasizedDecelerate)) +
        scaleIn(
            animationSpec = tween(MotionDurations.OverlayEnter, easing = MotionCurves.EmphasizedDecelerate),
            initialScale = 0.94f
        ) +
        slideInVertically(
            animationSpec = tween(MotionDurations.OverlayEnter, easing = MotionCurves.EmphasizedDecelerate),
            initialOffsetY = { it / 18 }
        )

/** 退出引导（完成 / 跳过 / 返回）动效：利落退场，避免与回弹的主界面文字叠影。 */
fun onboardingExitTransition(): ExitTransition =
    fadeOut(tween(180, easing = MotionCurves.EmphasizedAccelerate)) +
        scaleOut(
            animationSpec = tween(MotionDurations.OverlayExit, easing = MotionCurves.EmphasizedAccelerate),
            targetScale = 0.96f
        ) +
        slideOutVertically(
            animationSpec = tween(MotionDurations.OverlayExit, easing = MotionCurves.EmphasizedAccelerate),
            targetOffsetY = { it / 24 }
        )
