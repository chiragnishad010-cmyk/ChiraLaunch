package com.chira.launch.ui.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.Extension
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.Gamepad
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.outlined.Terminal
import androidx.compose.material3.DrawerValue
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalDrawerSheet
import androidx.compose.material3.ModalNavigationDrawer
import androidx.compose.material3.NavigationDrawerItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDrawerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.chira.launch.BuildConfig
import com.chira.launch.ChiraApplication
import com.chira.launch.ui.screens.AccountsScreen
import com.chira.launch.ui.screens.ConsoleScreen
import com.chira.launch.ui.screens.ControlsPreviewScreen
import com.chira.launch.ui.screens.DownloadsScreen
import com.chira.launch.ui.screens.HomeScreen
import com.chira.launch.ui.screens.InstancesScreen
import com.chira.launch.ui.screens.ModsScreen
import com.chira.launch.ui.screens.SettingsScreen
import com.chira.launch.ui.screens.UpdatesScreen
import com.chira.launch.ui.screens.VersionsScreen
import kotlinx.coroutines.launch

enum class ChiraRoute(val route: String, val label: String, val icon: ImageVector) {
    HOME("home", "Home", Icons.Outlined.Home),
    INSTANCES("instances", "Instances", Icons.Outlined.FolderCopy),
    VERSIONS("versions", "Versions", Icons.Outlined.Layers),
    MODS("mods", "Mods", Icons.Outlined.Extension),
    CONTROLS("controls", "Controls", Icons.Outlined.Gamepad),
    ACCOUNTS("accounts", "Accounts", Icons.Outlined.Person),
    DOWNLOADS("downloads", "Downloads", Icons.Outlined.CloudDownload),
    CONSOLE("console", "Console", Icons.Outlined.Terminal),
    UPDATES("updates", "Updates", Icons.Outlined.SystemUpdate),
    SETTINGS("settings", "Settings", Icons.Outlined.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChiraNavHost(
    app: ChiraApplication,
    darkTheme: Boolean,
    onToggleTheme: (Boolean) -> Unit
) {
    val navController = rememberNavController()
    val drawerState = rememberDrawerState(DrawerValue.Closed)
    val scope = rememberCoroutineScope()
    val backStack by navController.currentBackStackEntryAsState()
    val currentRoute = backStack?.destination?.route ?: ChiraRoute.HOME.route
    val activeItem = ChiraRoute.entries.firstOrNull { it.route == currentRoute } ?: ChiraRoute.HOME

    val logs = remember {
        mutableStateListOf(
            "[INFO] ChiraLaunch initialized at ${app.chiraRootDir.absolutePath}",
            "[INFO] Runtime strategy (b): external bionic OpenJDK + GL translator pinned by SHA-256."
        )
    }
    var selectedRenderer by remember { mutableStateOf("mobileglues") }
    var defaultRamMb by remember { mutableStateOf(2048) }
    var downloadThreads by remember { mutableStateOf(12) }
    var githubRepo by remember { mutableStateOf(BuildConfig.GITHUB_REPO) }
    var githubBranch by remember { mutableStateOf(BuildConfig.GITHUB_BRANCH) }

    ModalNavigationDrawer(
        drawerState = drawerState,
        drawerContent = {
            ModalDrawerSheet {
                Text(
                    text = "ChiraLaunch",
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 20.dp)
                )
                ChiraRoute.entries.forEach { dest ->
                    NavigationDrawerItem(
                        label = { Text(dest.label) },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        selected = currentRoute == dest.route,
                        onClick = {
                            scope.launch { drawerState.close() }
                            navController.navigate(dest.route) {
                                popUpTo(ChiraRoute.HOME.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        },
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 2.dp)
                    )
                }
            }
        }
    ) {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text(activeItem.label) },
                    navigationIcon = {
                        IconButton(onClick = { scope.launch { drawerState.open() } }) {
                            Icon(activeItem.icon, contentDescription = "Open menu")
                        }
                    }
                )
            }
        ) { innerPadding ->
            NavHost(
                navController = navController,
                startDestination = ChiraRoute.HOME.route,
                modifier = Modifier.padding(innerPadding)
            ) {
                composable(ChiraRoute.HOME.route) {
                    HomeScreen(
                        app = app,
                        renderer = selectedRenderer,
                        ramMb = defaultRamMb,
                        onLog = { logs.add(it) },
                        onOpenConsole = { navController.navigate(ChiraRoute.CONSOLE.route) },
                        onOpenUpdates = { navController.navigate(ChiraRoute.UPDATES.route) }
                    )
                }
                composable(ChiraRoute.INSTANCES.route) { InstancesScreen(app = app) }
                composable(ChiraRoute.VERSIONS.route) {
                    VersionsScreen(app = app, downloadThreads = downloadThreads, onLog = { logs.add(it) })
                }
                composable(ChiraRoute.MODS.route) { ModsScreen(app = app) }
                composable(ChiraRoute.CONTROLS.route) { ControlsPreviewScreen(onLog = { logs.add(it) }) }
                composable(ChiraRoute.ACCOUNTS.route) { AccountsScreen(app = app, onLog = { logs.add(it) }) }
                composable(ChiraRoute.DOWNLOADS.route) { DownloadsScreen(app = app) }
                composable(ChiraRoute.CONSOLE.route) { ConsoleScreen(logs = logs, onClear = { logs.clear() }) }
                composable(ChiraRoute.UPDATES.route) {
                    UpdatesScreen(
                        app = app,
                        repoSlug = githubRepo,
                        branch = githubBranch,
                        onRepoChange = { githubRepo = it },
                        onBranchChange = { githubBranch = it },
                        onLog = { logs.add(it) }
                    )
                }
                composable(ChiraRoute.SETTINGS.route) {
                    SettingsScreen(
                        darkTheme = darkTheme,
                        onToggleTheme = onToggleTheme,
                        defaultRamMb = defaultRamMb,
                        onRamChange = { defaultRamMb = it },
                        downloadThreads = downloadThreads,
                        onThreadsChange = { downloadThreads = it },
                        renderer = selectedRenderer,
                        onRendererChange = { selectedRenderer = it },
                        onOpenUpdates = { navController.navigate(ChiraRoute.UPDATES.route) }
                    )
                }
            }
        }
    }
}
