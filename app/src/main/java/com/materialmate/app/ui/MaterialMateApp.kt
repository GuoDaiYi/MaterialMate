package com.materialmate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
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
import com.materialmate.app.ui.theme.WorkshopIcons
import com.materialmate.app.ui.update.GlobalUpdateDialogHost

private enum class AppDestination(
    val label: String,
    val title: String,
    val outlinedIcon: ImageVector,
    val filledIcon: ImageVector
) {
    Inbound(
        label = "入库",
        title = "登记入库",
        outlinedIcon = Icons.Outlined.AddCircleOutline,
        filledIcon = Icons.Filled.AddCircle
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
        filledIcon = Icons.Filled.Settings
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialMateApp(
    container: AppContainer,
    themeMode: ThemeMode,
    onThemeModeChange: (ThemeMode) -> Unit
) {
    val inboundViewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val snackbarHostState = remember { SnackbarHostState() }
    var currentScreen by rememberSaveable { mutableStateOf(AppDestination.Inbound) }
    var statsDetailOpen by rememberSaveable { mutableStateOf(false) }
    val pageState = rememberSaveableStateHolder()

    // 进入数据页二级详情（采购记录 / 颜色详情）时，隐藏全局顶栏与底部导航栏，
    // 让二级页接管完整返回顶栏，彻底消除「双顶栏 + 底栏常驻」的层级割裂。
    val hideGlobalChrome = currentScreen == AppDestination.Stats && statsDetailOpen

    BackHandler(enabled = currentScreen != AppDestination.Inbound && !hideGlobalChrome) {
        currentScreen = AppDestination.Inbound
    }

    val scheme = MaterialTheme.colorScheme
    Scaffold(
        containerColor = scheme.background,
        contentWindowInsets = if (hideGlobalChrome) WindowInsets(0, 0, 0, 0) else WindowInsets(0, 0, 0, 0),
        topBar = {
            if (!hideGlobalChrome) {
                TopAppBar(
                    title = {
                        Text(
                            text = currentScreen.title,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold
                        )
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = scheme.background,
                        scrolledContainerColor = scheme.background,
                        titleContentColor = scheme.onBackground
                    )
                )
            }
        },
        bottomBar = {
            if (!hideGlobalChrome) {
                Column {
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = scheme.outlineVariant.copy(alpha = 0.7f)
                    )
                    NavigationBar(
                        containerColor = scheme.surface,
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
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium
                                    )
                                },
                                colors = NavigationBarItemDefaults.colors(
                                    selectedIconColor = scheme.primary,
                                    selectedTextColor = scheme.primary,
                                    indicatorColor = scheme.secondaryContainer,
                                    unselectedIconColor = scheme.onSurfaceVariant,
                                    unselectedTextColor = scheme.onSurfaceVariant
                                )
                            )
                        }
                    }
                }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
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
        Box(
            Modifier
                .fillMaxSize()
                .padding(innerPadding)
        ) {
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
                        onThemeModeChange = onThemeModeChange
                    )
                }
            }
        }
    }

    // Update prompts are application-level and must appear regardless of the selected tab.
    GlobalUpdateDialogHost(manager = container.updateManager)
}
