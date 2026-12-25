package com.materialmate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateColorAsState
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AddCircle
import androidx.compose.material.icons.filled.BarChart
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.outlined.AddCircleOutline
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
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.consume.ConsumeScreen
import com.materialmate.app.ui.inbound.InboundScreen
import com.materialmate.app.ui.inbound.InboundViewModel
import com.materialmate.app.ui.inventory.InventoryScreen
import com.materialmate.app.ui.onboarding.OnboardingOverlay
import com.materialmate.app.ui.settings.SettingsScreen
import com.materialmate.app.ui.stats.StatsScreen
import com.materialmate.app.ui.theme.EditorialHeader
import com.materialmate.app.ui.theme.WindowWidthClass
import com.materialmate.app.ui.theme.WorkshopIcons
import com.materialmate.app.ui.theme.adaptiveContentMaxWidth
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialMateApp(
    container: AppContainer,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit,
    dynamicColorEnabled: Boolean = false,
    onDynamicColorChange: (Boolean) -> Unit = {},
    onboardingCompleted: Boolean? = true,
    onCompleteOnboarding: () -> Unit = {}
) {
    val inboundViewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val snackbarHostState = remember { SnackbarHostState() }
    var currentScreen by rememberSaveable { mutableStateOf(AppDestination.Inbound) }
    var statsDetailOpen by rememberSaveable { mutableStateOf(false) }
    var replayingOnboarding by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()
    val showOnboarding = replayingOnboarding || onboardingCompleted == false

    // 进入数据页二级详情（采购记录 / 颜色详情）时，隐藏全局标题与悬浮坞。
    val hideGlobalChrome = currentScreen == AppDestination.Stats && statsDetailOpen

    BackHandler(enabled = currentScreen != AppDestination.Inbound && !hideGlobalChrome) {
        currentScreen = AppDestination.Inbound
    }

    val scheme = MaterialTheme.colorScheme
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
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
                                                contentDescription = destination.label,
                                                modifier = Modifier.size(22.dp)
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = destination.label,
                                                style = MaterialTheme.typography.labelMedium,
                                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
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
                            EditorialHeader(
                                eyebrow = currentScreen.eyebrow,
                                title = currentScreen.title
                            )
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
                        pageState.SaveableStateProvider(currentScreen.name) {
                            when (currentScreen) {
                                AppDestination.Inbound -> InboundScreen(inboundViewModel, snackbarHostState)
                                AppDestination.Consume -> ConsumeScreen(container, snackbarHostState)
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
                                    dynamicColorEnabled = dynamicColorEnabled,
                                    onDynamicColorChange = onDynamicColorChange,
                                    onOpenOnboarding = { replayingOnboarding = true }
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showOnboarding) {
        OnboardingOverlay(
            onFinish = {
                replayingOnboarding = false
                if (onboardingCompleted == false) {
                    onCompleteOnboarding()
                }
            }
        )
    }

    // Update prompts are application-level and must appear regardless of the selected tab.
    GlobalUpdateDialogHost(manager = container.updateManager)
}

/**
 * 悬浮胶囊底坞（Floating Leaf Dock）：
 * 完全取代传统通栏 M3 NavigationBar。零阴影纯平白胶囊 + 1dp 细线框，
 * 选中项以鲜叶绿实心胶囊反白高亮，轻量利落、辨识度极高。
 */
@Composable
private fun FloatingLeafDock(
    current: AppDestination,
    onSelect: (AppDestination) -> Unit
) {
    val scheme = MaterialTheme.colorScheme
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
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 6.dp, vertical = 5.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                AppDestination.entries.forEach { destination ->
                    val isSelected = destination == current
                    val bgColor by animateColorAsState(
                        targetValue = if (isSelected) scheme.primary else Color.Transparent,
                        animationSpec = tween(160),
                        label = "dockBg"
                    )
                    val contentColor by animateColorAsState(
                        targetValue = if (isSelected) scheme.onPrimary else scheme.onSurfaceVariant,
                        animationSpec = tween(160),
                        label = "dockContent"
                    )
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 50.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .background(bgColor)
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
                            contentDescription = destination.label,
                            tint = contentColor,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = destination.label,
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                            color = contentColor,
                            maxLines = 1
                        )
                    }
                }
            }
        }
    }
}
