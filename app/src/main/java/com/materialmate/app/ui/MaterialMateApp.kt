package com.materialmate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.settings.AppLanguage
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.ai.AiAssistantScreen
import com.materialmate.app.ui.consume.ConsumeScreen
import com.materialmate.app.ui.inbound.InboundScreen
import com.materialmate.app.ui.inbound.InboundViewModel
import com.materialmate.app.ui.inventory.InventoryScreen
import com.materialmate.app.ui.onboarding.OnboardingOverlay
import com.materialmate.app.ui.scale.ScaleSyncScreen
import com.materialmate.app.ui.settings.SettingsScreen
import com.materialmate.app.ui.stats.StatsScreen
import com.materialmate.app.ui.theme.AppStrings
import com.materialmate.app.ui.theme.EditorialHeader
import com.materialmate.app.ui.theme.MotionCurves
import com.materialmate.app.ui.theme.MotionDurations
import com.materialmate.app.ui.theme.MotionSprings
import com.materialmate.app.ui.theme.WindowWidthClass
import com.materialmate.app.ui.theme.WorkshopIcons
import com.materialmate.app.ui.theme.adaptiveContentMaxWidth
import com.materialmate.app.ui.theme.appStrings
import com.materialmate.app.ui.theme.editorialHeaderTransition
import com.materialmate.app.ui.theme.mainTabTransition
import com.materialmate.app.ui.theme.onboardingEnterTransition
import com.materialmate.app.ui.theme.onboardingExitTransition
import com.materialmate.app.ui.update.GlobalUpdateDialogHost

private enum class AppDestination(
    val label: String,
    val eyebrow: String,
    val title: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector,
    val isFormOrSettings: Boolean = false
) {
    Inbound(
        label = "入库",
        eyebrow = "NEW SPOOL",
        title = "登记入库",
        outlinedIcon = Icons.Outlined.AddCircleOutline,
        filledIcon = Icons.Filled.AddCircle,
        isFormOrSettings = true
    ),
    Consume(
        label = "消耗",
        eyebrow = "PRINT LOG",
        title = "消耗台账",
        outlinedIcon = WorkshopIcons.FilamentNozzleOutlined,
        filledIcon = WorkshopIcons.FilamentNozzleFilled
    ),
    Inventory(
        label = "库存",
        eyebrow = "STOCK ROOM",
        title = "耗材仓库",
        outlinedIcon = Icons.Outlined.Inventory2,
        filledIcon = Icons.Filled.Inventory2
    ),
    Stats(
        label = "数据",
        eyebrow = "INSIGHTS",
        title = "统计洞察",
        outlinedIcon = Icons.Outlined.BarChart,
        filledIcon = Icons.Filled.BarChart
    ),
    Settings(
        label = "设置",
        eyebrow = "WORKSHOP",
        title = "工坊设置",
        outlinedIcon = Icons.Outlined.Settings,
        filledIcon = Icons.Filled.Settings,
        isFormOrSettings = true
    )
}

private fun AppDestination.label(s: AppStrings): String = when (this) {
    AppDestination.Inbound -> s.tabInbound
    AppDestination.Consume -> s.tabConsume
    AppDestination.Inventory -> s.tabInventory
    AppDestination.Stats -> s.tabStats
    AppDestination.Settings -> s.tabSettings
}

private fun AppDestination.eyebrow(s: AppStrings): String = when (this) {
    AppDestination.Inbound -> s.eyebrowInbound
    AppDestination.Consume -> s.eyebrowConsume
    AppDestination.Inventory -> s.eyebrowInventory
    AppDestination.Stats -> s.eyebrowStats
    AppDestination.Settings -> s.eyebrowSettings
}

private fun AppDestination.title(s: AppStrings): String = when (this) {
    AppDestination.Inbound -> s.titleInbound
    AppDestination.Consume -> s.titleConsume
    AppDestination.Inventory -> s.titleInventory
    AppDestination.Stats -> s.titleStats
    AppDestination.Settings -> s.titleSettings
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialMateApp(
    container: AppContainer,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    appLanguage: AppLanguage = AppLanguage.SYSTEM,
    onLanguageChange: (AppLanguage) -> Unit = {},
    dynamicColorEnabled: Boolean = false,
    onDynamicColorChange: (Boolean) -> Unit = {},
    onboardingCompleted: Boolean? = true,
    onCompleteOnboarding: () -> Unit = {}
) {
    val s = appStrings
    val inboundViewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val snackbarHostState = remember { SnackbarHostState() }
    var currentScreen by rememberSaveable { mutableStateOf(AppDestination.Inbound) }
    var statsDetailOpen by rememberSaveable { mutableStateOf(false) }
    var replayingOnboarding by rememberSaveable { mutableStateOf(false) }
    var aiAssistantOpen by rememberSaveable { mutableStateOf(false) }
    var aiSessionNonce by rememberSaveable { mutableStateOf(0) }
    var scaleSyncOpen by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()
    val showOnboarding = replayingOnboarding || onboardingCompleted == false

    // 进入数据页二级详情（采购记录 / 颜色详情）时，隐藏全局标题与悬浮坞。
    val hideGlobalChrome = currentScreen == AppDestination.Stats && statsDetailOpen

    BackHandler(enabled = currentScreen != AppDestination.Inbound && !hideGlobalChrome && !aiAssistantOpen && !scaleSyncOpen && !showOnboarding) {
        currentScreen = AppDestination.Inbound
    }

    val scheme = MaterialTheme.colorScheme
    val overlayActive = showOnboarding || aiAssistantOpen || scaleSyncOpen
    // 打开/重置引导或 AI 全屏对话时，主界面淡退轻缩并屏蔽底层无障碍语义，彻底消除双层叠影与读屏串台。
    val backdropScale = animateFloatAsState(
        targetValue = if (overlayActive) 0.945f else 1f,
        animationSpec = tween(
            durationMillis = if (overlayActive) MotionDurations.OverlayEnter else MotionDurations.OverlayExit + 60,
            easing = if (overlayActive) MotionCurves.EmphasizedAccelerate else MotionCurves.EmphasizedDecelerate
        ),
        label = "onboardingBackdropScale"
    )
    val backdropAlpha = animateFloatAsState(
        targetValue = if (overlayActive) 0f else 1f,
        animationSpec = tween(
            durationMillis = if (overlayActive) 150 else 240,
            delayMillis = if (overlayActive) 0 else 80,
            easing = if (overlayActive) MotionCurves.EmphasizedAccelerate else MotionCurves.EmphasizedDecelerate
        ),
        label = "onboardingBackdropAlpha"
    )

    Box(modifier = Modifier.fillMaxSize().background(scheme.background)) {
        BoxWithConstraints(
            modifier = Modifier
                .fillMaxSize()
                .then(if (overlayActive) Modifier.clearAndSetSemantics {} else Modifier)
                .graphicsLayer {
                    val s = backdropScale.value
                    val a = backdropAlpha.value
                    scaleX = s
                    scaleY = s
                    alpha = a
                    if (s < 0.999f) {
                        val corner = 24.dp.toPx() * ((1f - s) / 0.055f).coerceIn(0f, 1f)
                        shape = RoundedCornerShape(corner)
                        clip = true
                    }
                }
        ) {
            val widthClass = WindowWidthClass.fromWidthDp(maxWidth.value.toInt())
            val useRail = widthClass.useNavigationRail
            val maxContentWidth = adaptiveContentMaxWidth(
                widthClass = widthClass,
                isFormOrSettings = currentScreen.isFormOrSettings
            )

            Row(modifier = Modifier.fillMaxSize()) {
                if (useRail && !hideGlobalChrome) {
                    Row(modifier = Modifier.fillMaxHeight()) {
                        NavigationRail(
                            containerColor = scheme.surfaceContainerLow,
                            contentColor = scheme.onSurface,
                            modifier = Modifier
                                .fillMaxHeight()
                                .windowInsetsPadding(
                                    WindowInsets.displayCutout.only(WindowInsetsSides.Start)
                                )
                        ) {
                            Box(
                                modifier = Modifier
                                    .fillMaxHeight()
                                    .statusBarsPadding()
                                    .navigationBarsPadding(),
                                contentAlignment = Alignment.Center
                            ) {
                                Column(
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally
                                ) {
                                    AppDestination.entries.forEach { destination ->
                                        val isSelected = destination == currentScreen
                                        NavigationRailItem(
                                            selected = isSelected,
                                            onClick = {
                                                if (destination != currentScreen) {
                                                    currentScreen = destination
                                                }
                                            },
                                            icon = {
                                                Icon(
                                                    imageVector = if (isSelected) destination.filledIcon else destination.outlinedIcon,
                                                    contentDescription = destination.label(s),
                                                    modifier = Modifier.size(22.dp)
                                                )
                                            },
                                            label = {
                                                Text(
                                                    text = destination.label(s),
                                                    style = MaterialTheme.typography.labelMedium,
                                                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis
                                                )
                                            },
                                            colors = NavigationRailItemDefaults.colors(
                                                selectedIconColor = scheme.onPrimary,
                                                selectedTextColor = scheme.primary,
                                                indicatorColor = scheme.primary,
                                                unselectedIconColor = scheme.onSurfaceVariant,
                                                unselectedTextColor = scheme.onSurfaceVariant
                                            )
                                        )
                                    }
                                }
                            }
                        }
                        VerticalDivider(
                            thickness = 1.dp,
                            color = scheme.outlineVariant.copy(alpha = 0.7f)
                        )
                    }
                }

                Scaffold(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight(),
                    containerColor = scheme.background,
                    contentWindowInsets = WindowInsets(0, 0, 0, 0),
                    topBar = {
                        if (!hideGlobalChrome) {
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .background(scheme.background)
                                    .statusBarsPadding()
                            ) {
                                AnimatedContent(
                                    targetState = currentScreen,
                                    transitionSpec = { editorialHeaderTransition() },
                                    contentKey = { it.name },
                                    label = "editorialHeader"
                                ) { destination ->
                                    EditorialHeader(
                                        eyebrow = destination.eyebrow(s),
                                        title = destination.title(s),
                                        trailing = {
                                            AiHeaderPill(
                                                label = s.aiButtonLabel,
                                                onClick = {
                                                    aiSessionNonce++
                                                    aiAssistantOpen = true
                                                }
                                            )
                                        }
                                    )
                                }
                            }
                        }
                    },
                    bottomBar = {
                        if (!hideGlobalChrome && !useRail) {
                            FloatingLeafDock(
                                current = currentScreen,
                                onSelect = { destination ->
                                    if (destination != currentScreen) {
                                        currentScreen = destination
                                    }
                                }
                            )
                        }
                    },
                    snackbarHost = {
                        SnackbarHost(
                            hostState = snackbarHostState,
                            modifier = Modifier.then(
                                if (useRail && !hideGlobalChrome) Modifier.navigationBarsPadding() else Modifier
                            )
                        ) { data ->
                            Snackbar(
                                snackbarData = data,
                                shape = RoundedCornerShape(16.dp),
                                containerColor = scheme.inverseSurface,
                                contentColor = scheme.inverseOnSurface,
                                actionColor = scheme.inversePrimary,
                                actionContentColor = scheme.inversePrimary,
                                dismissActionContentColor = scheme.inverseOnSurface
                            )
                        }
                    }
                ) { innerPadding ->
                    val cutoutSides = if (useRail && !hideGlobalChrome) {
                        WindowInsetsSides.End
                    } else {
                        WindowInsetsSides.Horizontal
                    }
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                            .then(
                                if (useRail && !hideGlobalChrome) Modifier.navigationBarsPadding() else Modifier
                            )
                            .windowInsetsPadding(WindowInsets.displayCutout.only(cutoutSides)),
                        contentAlignment = Alignment.TopCenter
                    ) {
                        val contentModifier = if (maxContentWidth != Dp.Unspecified && !hideGlobalChrome) {
                            Modifier
                                .fillMaxHeight()
                                .widthIn(max = maxContentWidth)
                                .fillMaxWidth()
                        } else {
                            Modifier.fillMaxSize()
                        }
                        Box(modifier = contentModifier) {
                            AnimatedContent(
                                targetState = currentScreen,
                                transitionSpec = { mainTabTransition() },
                                contentKey = { it.name },
                                label = "mainTabContent"
                            ) { targetScreen ->
                                pageState.SaveableStateProvider(targetScreen.name) {
                                    when (targetScreen) {
                                        AppDestination.Inbound -> InboundScreen(
                                            viewModel = inboundViewModel,
                                            snackbarHostState = snackbarHostState,
                                            onOpenScale = { scaleSyncOpen = true }
                                        )
                                        AppDestination.Consume -> ConsumeScreen(
                                            container = container,
                                            snackbarHostState = snackbarHostState,
                                            onOpenScale = { scaleSyncOpen = true }
                                        )
                                        AppDestination.Inventory -> InventoryScreen(container, snackbarHostState)
                                        AppDestination.Stats -> StatsScreen(
                                            container = container,
                                            snackbarHostState = snackbarHostState,
                                            onDetailVisibilityChange = { statsDetailOpen = it }
                                        )
                                        AppDestination.Settings -> SettingsScreen(
                                            container = container,
                                            snackbarHostState = snackbarHostState,
                                            themeMode = themeMode,
                                            onThemeModeChange = onThemeModeChange,
                                            appLanguage = appLanguage,
                                            onLanguageChange = onLanguageChange,
                                            dynamicColorEnabled = dynamicColorEnabled,
                                            onDynamicColorChange = onDynamicColorChange,
                                            onOpenOnboarding = { replayingOnboarding = true },
                                            onOpenAiAssistant = {
                                                aiSessionNonce++
                                                aiAssistantOpen = true
                                            },
                                            onOpenScale = { scaleSyncOpen = true }
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = aiAssistantOpen,
            enter = onboardingEnterTransition(),
            exit = onboardingExitTransition(),
            modifier = Modifier.fillMaxSize()
        ) {
            AiAssistantScreen(
                container = container,
                snackbarHostState = snackbarHostState,
                sessionNonce = aiSessionNonce,
                onClose = { aiAssistantOpen = false }
            )
        }

        AnimatedVisibility(
            visible = scaleSyncOpen,
            enter = onboardingEnterTransition(),
            exit = onboardingExitTransition(),
            modifier = Modifier.fillMaxSize()
        ) {
            ScaleSyncScreen(
                container = container,
                onClose = { scaleSyncOpen = false }
            )
        }

        AnimatedVisibility(
            visible = showOnboarding,
            enter = onboardingEnterTransition(),
            exit = onboardingExitTransition(),
            modifier = Modifier.fillMaxSize()
        ) {
            OnboardingOverlay(
                onFinish = {
                    replayingOnboarding = false
                    if (onboardingCompleted == false) {
                        onCompleteOnboarding()
                    }
                }
            )
        }
    }

    // Update prompts are application-level and must appear regardless of the selected tab.
    GlobalUpdateDialogHost(manager = container.updateManager)
}

@Composable
private fun AiHeaderPill(
    label: String,
    onClick: () -> Unit
) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(999.dp),
        color = scheme.primaryContainer,
        border = BorderStroke(1.dp, scheme.primary.copy(alpha = 0.25f)),
        modifier = Modifier.heightIn(min = 38.dp)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            Icon(
                imageVector = Icons.Outlined.AutoAwesome,
                contentDescription = null,
                tint = scheme.primary,
                modifier = Modifier.size(16.dp)
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Bold,
                color = scheme.onPrimaryContainer,
                maxLines = 1,
                softWrap = false
            )
        }
    }
}

/**
 * 悬浮胶囊底坞（Floating Leaf Dock）：
 * 共享单个 GPU 滑动胶囊指示器（`graphicsLayer { translationX }`），
 * 零布局阶段开销、切页指示器顺滑跟手。
 */
@Composable
private fun FloatingLeafDock(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit
) {
    val s = appStrings
    val scheme = MaterialTheme.colorScheme
    val entries = AppDestination.entries
    // 相邻切换（如 入库↔消耗）：GPU 丝滑横移；
    // 跨多页跳转（如 设置→入库）：胶囊在原位轻缩淡出后于目标位浮现，避免深色胶囊横穿中间未选中图标文字。
    val pillIndex = remember { androidx.compose.animation.core.Animatable(current.ordinal.toFloat()) }
    val pillAlpha = remember { androidx.compose.animation.core.Animatable(1f) }
    val pillScale = remember { androidx.compose.animation.core.Animatable(1f) }
    androidx.compose.runtime.LaunchedEffect(current) {
        val target = current.ordinal.toFloat()
        val distance = kotlin.math.abs(target - pillIndex.value)
        if (distance > 1.05f) {
            pillAlpha.animateTo(0f, tween(80, easing = MotionCurves.EmphasizedAccelerate))
            pillIndex.snapTo(target)
            pillScale.snapTo(0.86f)
            pillAlpha.animateTo(1f, tween(170, easing = MotionCurves.EmphasizedDecelerate))
            pillScale.animateTo(1f, MotionSprings.GentlePop)
        } else {
            pillAlpha.snapTo(1f)
            pillScale.snapTo(1f)
            pillIndex.animateTo(target, MotionSprings.SlidingPill)
        }
    }
    val itemGap = 4.dp

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .background(scheme.background)
            .navigationBarsPadding()
            .padding(start = 16.dp, end = 16.dp, top = 6.dp, bottom = 10.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(999.dp),
            color = scheme.surface,
            border = BorderStroke(1.dp, scheme.outlineVariant)
        ) {
            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp)
            ) {
                val count = entries.size
                val gapPx = with(androidx.compose.ui.platform.LocalDensity.current) { itemGap.toPx() }
                val slotWidth = (maxWidth - itemGap * (count - 1)) / count

                // 共享 GPU 指示胶囊（相邻滑动、跨页轻盈瞬移浮现，零 relayout、零穿模重叠）
                Box(
                    modifier = Modifier
                        .width(slotWidth)
                        .height(50.dp)
                        .graphicsLayer {
                            translationX = pillIndex.value * (size.width + gapPx)
                            alpha = pillAlpha.value
                            scaleX = pillScale.value
                            scaleY = pillScale.value
                        }
                        .clip(RoundedCornerShape(999.dp))
                        .background(scheme.primary)
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(itemGap),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    entries.forEach { destination ->
                        val isSelected = destination == current
                        val contentColor by animateColorAsState(
                            targetValue = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                            animationSpec = tween(MotionDurations.Micro, easing = MotionCurves.Standard),
                            label = "dockContent"
                        )
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .heightIn(min = 50.dp)
                                .clip(RoundedCornerShape(999.dp))
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null,
                                    onClick = { onSelect(destination) }
                                )
                                .semantics {
                                    selected = isSelected
                                    role = Role.Tab
                                }
                                .padding(vertical = 6.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isSelected) destination.filledIcon else destination.outlinedIcon,
                                contentDescription = destination.label(s),
                                tint = contentColor,
                                modifier = Modifier.size(21.dp)
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                text = destination.label(s),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                color = contentColor,
                                maxLines = 1,
                                softWrap = false,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }
}
