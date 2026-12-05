package com.stardewhub.app.ui.navigation

import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ScaffoldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.stardewhub.app.R
import com.stardewhub.app.ui.manager.ModManagerScreen
import com.stardewhub.app.ui.settings.SettingsScreen
import com.stardewhub.app.ui.setup.GameSetupScreen
import com.stardewhub.app.ui.smapi.SmapiInstallerScreen
import com.stardewhub.app.ui.smapi.SmapiLogScreen
import com.stardewhub.app.ui.storage.FileDemoScreen
import com.stardewhub.app.ui.store.ModStoreScreen

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StardewHubNavHost() {
    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route

    val currentTab = BottomTab.entries.firstOrNull { it.route == currentRoute }
    val showChrome = currentTab != null

    Scaffold(
        contentWindowInsets = if (showChrome) {
            ScaffoldDefaults.contentWindowInsets
        } else {
            WindowInsets(0, 0, 0, 0)
        },
        topBar = {
            if (currentTab != null) {
                TopAppBar(
                    title = {
                        Text(
                            text = when (currentTab) {
                                BottomTab.MOD_STORE -> stringResource(R.string.store_title)
                                BottomTab.MOD_MANAGER -> stringResource(R.string.manager_title)
                                BottomTab.SMAPI_INSTALLER -> stringResource(R.string.smapi_title)
                                BottomTab.GAME_SETUP -> stringResource(R.string.setup_title)
                            }
                        )
                    },
                    actions = {
                        IconButton(onClick = { navController.navigate(Routes.SETTINGS) }) {
                            Icon(
                                imageVector = Icons.Default.Settings,
                                contentDescription = stringResource(R.string.nav_settings)
                            )
                        }
                    }
                )
            }
        },
        bottomBar = {
            if (showChrome) {
                NavigationBar {
                    BottomTab.entries.forEach { tab ->
                        val selected = currentRoute == tab.route
                        NavigationBarItem(
                            selected = selected,
                            onClick = {
                                navController.navigate(tab.route) {
                                    popUpTo(navController.graph.findStartDestination().id) {
                                        saveState = true
                                    }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            },
                            icon = { Icon(tab.icon, contentDescription = stringResource(tab.labelRes)) },
                            label = { Text(stringResource(tab.labelRes), maxLines = 1) }
                        )
                    }
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = BottomTab.MOD_STORE.route,
            modifier = Modifier.padding(innerPadding)
        ) {
            composable(BottomTab.MOD_STORE.route) {
                ModStoreScreen()
            }

            composable(BottomTab.MOD_MANAGER.route) {
                ModManagerScreen()
            }

            composable(BottomTab.SMAPI_INSTALLER.route) {
                SmapiInstallerScreen(
                    onOpenLogViewer = { navController.navigate(Routes.SMAPI_LOG) }
                )
            }

            composable(BottomTab.GAME_SETUP.route) {
                GameSetupScreen(
                    onOpenFileDemo = { navController.navigate(Routes.FILE_DEMO) }
                )
            }

            composable(Routes.SMAPI_LOG) {
                SmapiLogScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.FILE_DEMO) {
                FileDemoScreen(onBack = { navController.popBackStack() })
            }

            composable(Routes.SETTINGS) {
                SettingsScreen(onBack = { navController.popBackStack() })
            }
        }
    }
}
