package com.materialmate.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AddCircleOutline
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.BrightnessAuto
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.materialmate.app.data.settings.ThemeMode
import com.materialmate.app.di.AppContainer
import com.materialmate.app.ui.inbound.InboundScreen
import com.materialmate.app.ui.inventory.InventoryScreen
import com.materialmate.app.ui.settings.SettingsScreen
import com.materialmate.app.ui.stats.StatsScreen

private enum class AppDestination(
    val route: String,
    val label: String,
    val title: String,
    val icon: ImageVector
) {
    Inbound("inbound", "入库", "登记入库", Icons.Outlined.AddCircleOutline),
    Inventory("inventory", "库存", "库存管理", Icons.Outlined.Inventory2),
    Stats("stats", "数据", "数据统计", Icons.Outlined.BarChart),
    Settings("settings", "设置", "设置", Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MaterialMateApp(
    container: AppContainer,
    themeMode: ThemeMode,
    onToggleTheme: () -> Unit
) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val currentRoute = currentDestination?.route ?: AppDestination.Inbound.route
    val currentScreen = AppDestination.entries.firstOrNull { it.route == currentRoute }
        ?: AppDestination.Inbound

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
                    val selected = currentDestination?.hierarchy?.any {
                        it.route == destination.route
                    } == true
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (!selected) {
                                if (destination == AppDestination.Inbound) {
                                    navController.navigate(destination.route) {
                                        popUpTo(AppDestination.Inbound.route) { inclusive = true }
                                        launchSingleTop = true
                                    }
                                } else {
                                    navController.navigate(destination.route) {
                                        popUpTo(AppDestination.Inbound.route) { saveState = true }
                                        launchSingleTop = true
                                        restoreState = true
                                    }
                                }
                            }
                        },
                        icon = { Icon(destination.icon, contentDescription = destination.label) },
                        label = { Text(destination.label) }
                    )
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.Inbound.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(AppDestination.Inbound.route) {
                InboundScreen(container = container, snackbarHostState = snackbarHostState)
            }
            composable(AppDestination.Inventory.route) {
                InventoryScreen(container = container, snackbarHostState = snackbarHostState)
            }
            composable(AppDestination.Stats.route) {
                StatsScreen(container = container, snackbarHostState = snackbarHostState)
            }
            composable(AppDestination.Settings.route) {
                SettingsScreen(container = container, snackbarHostState = snackbarHostState)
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
