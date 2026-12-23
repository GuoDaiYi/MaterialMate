package com.materialmate.app.ui.theme

import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * Android 官方窗口宽度尺寸类（Window Width Size Classes）：
 * - Compact (< 600dp)：手机竖屏，底部 NavigationBar + 全宽单栏内容；
 * - Medium (600–839dp)：折叠屏展开 / 小平板，侧边 NavigationRail + 内容最大宽度约束；
 * - Expanded (>= 840dp)：平板 / 桌面窗口，侧边 NavigationRail + 更宽容的内容最大宽度约束。
 */
enum class WindowWidthClass {
    COMPACT,
    MEDIUM,
    EXPANDED;

    val useNavigationRail: Boolean
        get() = this != COMPACT

    companion object {
        const val MEDIUM_MIN_WIDTH_DP = 600
        const val EXPANDED_MIN_WIDTH_DP = 840

        fun fromWidthDp(widthDp: Int): WindowWidthClass = when {
            widthDp >= EXPANDED_MIN_WIDTH_DP -> EXPANDED
            widthDp >= MEDIUM_MIN_WIDTH_DP -> MEDIUM
            else -> COMPACT
        }
    }
}

/**
 * 为大屏单栏内容计算最大可读宽度，遵循 Android 自适应布局指南：
 * 避免表单、设置项和列表卡片在大屏上被无限拉伸到全宽。
 */
fun adaptiveContentMaxWidth(widthClass: WindowWidthClass, isFormOrSettings: Boolean): Dp =
    when (widthClass) {
        WindowWidthClass.COMPACT -> Dp.Unspecified
        WindowWidthClass.MEDIUM -> if (isFormOrSettings) 640.dp else 720.dp
        WindowWidthClass.EXPANDED -> if (isFormOrSettings) 680.dp else 840.dp
    }
