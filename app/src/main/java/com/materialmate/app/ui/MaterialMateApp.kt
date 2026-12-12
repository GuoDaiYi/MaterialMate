package com.materialmate.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.WaterDrop
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Snackbar
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.viewmodel.compose.viewModel
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.consume.ConsumeScreen
import com.materialmate.app.ui.inbound.InboundScreen
import com.materialmate.app.ui.inbound.InboundViewModel
import com.materialmate.app.ui.inventory.InventoryScreen
import com.materialmate.app.ui.settings.SettingsScreen
import com.materialmate.app.ui.stats.StatsScreen

private enum class AppDestination(
    val label: String,
    val title: String,
    val icon: ImageVector
) {
    Inbound("入库", "登记入库", Icons.Outlined.AddCircleOutline),
    Consume("消耗", "登记消耗", Icons.Outlined.WaterDrop),
    Inventory("库存", "库存管理", Icons.Outlined.Inventory2),
    Stats("数据", "数据统计", Icons.Outlined.BarChart),
    Settings("设置", "设置", Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialMateApp(
    container: AppContainer,
    themeMode: ThemeMode,
    onToggleTheme: () -> Unit
) {
    val inboundViewModel: InboundViewModel = viewModel(factory = InboundViewModel.factory(container))
    val snackbarHostState = remember { SnackbarHostState() }
    var currentScreen by rememberSaveable { mutableStateOf(AppDestination.Inbound) }
    val pageState = rememberSaveableStateHolder()

    BackHandler(enabled = currentScreen != AppDestination.Inbound) {
        currentScreen = AppDestination.Inbound
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(text = currentScreen.title) },
                actions = {
                    IconButton(onClick = onToggleTheme) {
                        Icon(
                            imageVector = themeIcon(themeMode),
                            contentDescription = "当前外观：${themeLabel(themeMode)}，点击切换"
                        )
                    }
                }
            )
        },
        bottomBar = {
            NavigationBar {
                AppDestination.entries.forEach { destination ->
                    NavigationBarItem(
                        selected = destination == currentScreen,
                        onClick = {
                            if (destination != currentScreen) {
                                // 未提交的入库草稿在切换标签后保留，只有入库成功时才由 ViewModel 重置
                                currentScreen = destination
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) }
                    )
                }
            }
        },
        snackbarHost = {
            SnackbarHost(snackbarHostState) { data ->
                Snackbar(
                    snackbarData = data,
                    containerColor = Color.Black,
                    contentColor = Color.White,
                    actionColor = Color.Transparent,
                    actionContentColor = Color(0xFFFFD180),
                    dismissActionContentColor = Color.White
                )
            }
        }
    ) { innerPadding ->
        Box(Modifier.padding(innerPadding)) {
            pageState.SaveableStateProvider(currentScreen.name) {
                when (currentScreen) {
                    AppDestination.Inbound -> InboundScreen(inboundViewModel, snackbarHostState)
                    AppDestination.Consume -> ConsumeScreen(container, snackbarHostState)
                    AppDestination.Inventory -> InventoryScreen(container, snackbarHostState)
                    AppDestination.Stats -> StatsScreen(container, snackbarHostState)
                    AppDestination.Settings -> SettingsScreen(container, snackbarHostState)
                }
            }
        }
    }
}

private fun themeIcon(mode: ThemeMode): ImageVector = when (mode) {
    ThemeMode.SYSTEM -> Icons.Outlined.BrightnessAuto
    ThemeMode.LIGHT -> Icons.Outlined.LightMode
    ThemeMode.DARK -> Icons.Outlined.DarkMode
}

private fun themeLabel(mode: ThemeMode): String = when (mode) {
    ThemeMode.SYSTEM -> "跟随系统"
    ThemeMode.LIGHT -> "浅色"
    ThemeMode.DARK -> "深色"
}
