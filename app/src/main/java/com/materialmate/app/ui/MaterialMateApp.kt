package com.materialmate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.heading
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
import com.materialmate.app.ui.settings.SettingsScreen
import com.materialmate.app.ui.stats.StatsScreen
import com.materialmate.app.ui.theme.WindowWidthClass
import com.materialmate.app.ui.theme.WorkshopIcons
import com.materialmate.app.ui.theme.adaptiveContentMaxWidth
import com.materialmate.app.ui.update.GlobalUpdateDialogHost

private enum class AppDestination(
    val label: String,
    val title: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector,
    val isFormOrSettings: Boolean = false
) {
    Inbound(
        label = "入库",
        title = "登记入库",
        outlinedIcon = Icons.Outlined.AddCircleOutline,
        filledIcon = Icons.Filled.AddCircle,
        isFormOrSettings = true
    ),
    Consume(
        label = "消耗",
        title = "登记消耗",
        outlinedIcon = WorkshopIcons.FilamentNozzleOutlined,
        filledIcon = WorkshopIcons.FilamentNozzleFilled
    ),
    Inventory(
        label = "库存",
        title = "库存管理",
        outlinedIcon = Icons.Outlined.Inventory2,
        filledIcon = Icons.Filled.Inventory2
    ),
    Stats(
        label = "数据",
        title = "数据统计",
        outlinedIcon = Icons.Outlined.BarChart,
        filledIcon = Icons.Filled.BarChart
    ),
    Settings(
        label = "设置",
        title = "设置",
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
    onDynamicColorChange: (Boolean) -> Unit = {}
) {
    val inboundViewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val snackbarHostState = remember { SnackbarHostState() }
    var currentScreen by rememberSaveable { mutableStateOf(AppDestination.Inbound) }
    var statsDetailOpen by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    LaunchedEffect(currentScreen) {
        // 切换一级页面时重置顶栏滚动位移，避免上一个页面的滚动状态带到新页面。
        scrollBehavior.state.contentOffset = 0f
    }

    // 进入数据页二级详情（采购记录 / 颜色详情）时，隐藏全局顶栏与导航组件，
    // 让二级页接管完整返回顶栏，彻底消除「双顶栏 + 导航常驻」的层级割裂。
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
                NavigationRail(
                    containerColor = scheme.surfaceContainer,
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
                        androidx.compose.foundation.layout.Column(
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
                                        selectedIconColor = scheme.onSecondaryContainer,
                                        selectedTextColor = scheme.onSurface,
                                        indicatorColor = scheme.secondaryContainer,
                                        unselectedIconColor = scheme.onSurfaceVariant,
                                        unselectedTextColor = scheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
                    }
                }
            }

            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .nestedScroll(scrollBehavior.nestedScrollConnection),
                containerColor = scheme.background,
                contentWindowInsets = WindowInsets(0, 0, 0, 0),
                topBar = {
                    if (!hideGlobalChrome) {
                        TopAppBar(
                            title = {
                                Text(
                                    text = currentScreen.title,
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.semantics { heading() }
                                )
                            },
                            scrollBehavior = scrollBehavior,
                            colors = TopAppBarDefaults.topAppBarColors(
                                containerColor = scheme.background,
                                scrolledContainerColor = scheme.surfaceContainer,
                                titleContentColor = scheme.onBackground
                            )
                        )
                    }
                },
                bottomBar = {
                    if (!hideGlobalChrome && !useRail) {
                        NavigationBar(
                            containerColor = scheme.surfaceContainer,
                            tonalElevation = 0.dp
                        ) {
                            AppDestination.entries.forEach { destination ->
                                val isSelected = destination == currentScreen
                                NavigationBarItem(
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
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = scheme.onSecondaryContainer,
                                        selectedTextColor = scheme.onSurface,
                                        indicatorColor = scheme.secondaryContainer,
                                        unselectedIconColor = scheme.onSurfaceVariant,
                                        unselectedTextColor = scheme.onSurfaceVariant
                                    )
                                )
                            }
                        }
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
                                    onDynamicColorChange = onDynamicColorChange
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    // Update prompts are application-level and must appear regardless of the selected tab.
    GlobalUpdateDialogHost(manager = container.updateManager)
}
