package com.example.ui.navigation

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Dashboard
import androidx.compose.material.icons.outlined.DriveFolderUpload
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DriveFolderUpload
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.R
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.UpdateSettingsDialog
import com.example.ui.components.openTrustedUpdateUrl
import com.example.ui.screens.DashboardScreen
import com.example.ui.screens.HistoryScreen
import com.example.ui.screens.ImportSetupScreen
import com.example.ui.state.MainViewModel
import com.example.ui.state.UiEvent

const val ROUTE_DASHBOARD = "dashboard"
const val ROUTE_IMPORT_SETUP = "import_setup"
const val ROUTE_HISTORY = "history"

private data class NavDestination(
    val route: String,
    val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestination(
        route = ROUTE_DASHBOARD,
        labelRes = R.string.nav_dashboard,
        selectedIcon = Icons.Rounded.Dashboard,
        unselectedIcon = Icons.Outlined.Dashboard,
        testTag = "nav_tab_dashboard"
    ),
    NavDestination(
        route = ROUTE_IMPORT_SETUP,
        labelRes = R.string.nav_import,
        selectedIcon = Icons.Rounded.DriveFolderUpload,
        unselectedIcon = Icons.Outlined.DriveFolderUpload,
        testTag = "nav_tab_import"
    ),
    NavDestination(
        route = ROUTE_HISTORY,
        labelRes = R.string.nav_history,
        selectedIcon = Icons.Rounded.History,
        unselectedIcon = Icons.Outlined.History,
        testTag = "nav_tab_history"
    )
)

@Composable
fun BussidAppShell(
    viewModel: MainViewModel,
    openHistorySignal: Int,
    navController: NavHostController = rememberNavController()
) {
    val context = LocalContext.current
    val snackbarHostState = remember { SnackbarHostState() }

    val dashboardState by viewModel.dashboardState.collectAsStateWithLifecycle()
    val setupState by viewModel.setupState.collectAsStateWithLifecycle()
    val batches by viewModel.batches.collectAsStateWithLifecycle()
    val activeProgress by viewModel.activeProgress.collectAsStateWithLifecycle()
    val rollingBackBatchId by viewModel.rollingBackBatchId.collectAsStateWithLifecycle()
    val isExportingBundle by viewModel.isExportingBundle.collectAsStateWithLifecycle()
    val bundleExportResult by viewModel.bundleExportResult.collectAsStateWithLifecycle()
    val isDarkTheme by viewModel.isDarkTheme.collectAsStateWithLifecycle()
    val updateSettings by viewModel.updateSettings.collectAsStateWithLifecycle()
    val updateResult by viewModel.updateResult.collectAsStateWithLifecycle()
    val activeUpdateDialog by viewModel.activeUpdateDialog.collectAsStateWithLifecycle()
    var showUpdateSettingsDialog by remember { mutableStateOf(false) }

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: ROUTE_DASHBOARD

    fun navigateTo(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    // Handle notification tap routing straight to History.
    LaunchedEffect(openHistorySignal) {
        if (openHistorySignal > 0) {
            navigateTo(ROUTE_HISTORY)
        }
    }

    // Collect one-shot snackbar & navigation events.
    LaunchedEffect(viewModel) {
        viewModel.events.collect { event ->
            when (event) {
                is UiEvent.ShowMessage -> snackbarHostState.showSnackbar(event.message)
                is UiEvent.RollbackCompleted -> snackbarHostState.showSnackbar(
                    context.getString(
                        R.string.rollback_result_snackbar,
                        event.result.deletedCount,
                        event.result.missingCount
                    )
                )
                UiEvent.NavigateToHistory -> navigateTo(ROUTE_HISTORY)
            }
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val useNavigationRail = maxWidth >= 700.dp

        Scaffold(
            contentWindowInsets = WindowInsets.safeDrawing,
            containerColor = MaterialTheme.colorScheme.background,
            snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
            bottomBar = {
                if (!useNavigationRail) {
                    Column {
                        HorizontalDivider(
                            thickness = 1.dp,
                            color = com.example.ui.theme.BussidThemeTokens.status.border
                        )
                        NavigationBar(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                            tonalElevation = 0.dp
                        ) {
                            TopLevelDestinations.forEach { dest ->
                                val selected = currentRoute == dest.route
                                val showActiveDot = dest.route == ROUTE_HISTORY && activeProgress.isActive
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { navigateTo(dest.route) },
                                    colors = NavigationBarItemDefaults.colors(
                                        selectedIconColor = MaterialTheme.colorScheme.primary,
                                        selectedTextColor = MaterialTheme.colorScheme.primary,
                                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                    ),
                                    icon = {
                                        BadgedBox(
                                            badge = {
                                                if (showActiveDot) {
                                                    Badge(containerColor = MaterialTheme.colorScheme.primary)
                                                }
                                            }
                                        ) {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = stringResource(dest.labelRes)
                                            )
                                        }
                                    },
                                    label = { Text(stringResource(dest.labelRes)) },
                                    modifier = Modifier.testTag(dest.testTag)
                                )
                            }
                        }
                    }
                }
            }
        ) { innerPadding ->
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
            ) {
                if (useNavigationRail) {
                    NavigationRail(
                        containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                    ) {
                        TopLevelDestinations.forEach { dest ->
                            val selected = currentRoute == dest.route
                            val showActiveDot = dest.route == ROUTE_HISTORY && activeProgress.isActive
                            NavigationRailItem(
                                selected = selected,
                                onClick = { navigateTo(dest.route) },
                                colors = NavigationRailItemDefaults.colors(
                                    selectedIconColor = MaterialTheme.colorScheme.primary,
                                    selectedTextColor = MaterialTheme.colorScheme.primary,
                                    indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                                    unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                                    unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                                ),
                                icon = {
                                    BadgedBox(
                                        badge = {
                                            if (showActiveDot) {
                                                Badge(containerColor = MaterialTheme.colorScheme.primary)
                                            }
                                        }
                                    ) {
                                        Icon(
                                            imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                            contentDescription = stringResource(dest.labelRes)
                                        )
                                    }
                                },
                                label = { Text(stringResource(dest.labelRes)) },
                                modifier = Modifier.testTag(dest.testTag)
                            )
                        }
                    }
                    VerticalDivider(
                        thickness = 1.dp,
                        color = com.example.ui.theme.BussidThemeTokens.status.border
                    )
                }

                NavHost(
                    navController = navController,
                    startDestination = ROUTE_DASHBOARD,
                    modifier = Modifier.weight(1f)
                ) {
                    composable(ROUTE_DASHBOARD) {
                        DashboardScreen(
                            state = dashboardState,
                            isDarkTheme = isDarkTheme,
                            currentVersion = viewModel.currentVersionName,
                            updateSettings = updateSettings,
                            updateCheckResult = updateResult,
                            onToggleTheme = viewModel::toggleTheme,
                            onNewImportClick = { navigateTo(ROUTE_IMPORT_SETUP) },
                            onOpenHistoryClick = { navigateTo(ROUTE_HISTORY) },
                            onCheckUpdatesClick = { viewModel.checkForUpdates(autoPrompt = false) },
                            onConfigureUpdatesClick = { showUpdateSettingsDialog = true },
                            onViewUpdateClick = { update -> viewModel.openUpdateDialog(update) }
                        )
                    }

                    composable(ROUTE_IMPORT_SETUP) {
                        ImportSetupScreen(
                            state = setupState,
                            isImportRunning = activeProgress.isActive,
                            processorName = viewModel.processorName,
                            onSelectSourceType = viewModel::selectSourceType,
                            onFolderPicked = { uri -> viewModel.onFolderSelected(context, uri) },
                            onFilesPicked = { uris -> viewModel.onMultipleFilesSelected(context, uris) },
                            onZipPicked = { uri -> viewModel.onZipSelected(context, uri) },
                            onPlaylistNameChange = viewModel::updatePlaylistName,
                            onDedupeToggle = viewModel::setDeduplicateBySha256,
                            onSanitizeToggle = viewModel::setSanitizeFilenames,
                            onCollisionPolicyChange = viewModel::setCollisionPolicy,
                            onChunkOptionChange = viewModel::setChunkOption,
                            onNotificationDeniedChange = viewModel::setNotificationPermissionDenied,
                            onSharedAudioPermissionChanged = viewModel::setSharedAudioReadGranted,
                            onStartImport = { viewModel.startBulkImport(context) }
                        )
                    }

                    composable(ROUTE_HISTORY) {
                        HistoryScreen(
                            progress = activeProgress,
                            batches = batches,
                            rollingBackBatchId = rollingBackBatchId,
                            isExportingBundle = isExportingBundle,
                            bundleExportResult = bundleExportResult,
                            onPause = { viewModel.pauseImport(context) },
                            onResume = { viewModel.resumeImport(context) },
                            onCancel = { viewModel.cancelImport(context) },
                            onDismissProgress = viewModel::dismissCompletedProgress,
                            onConfirmRollback = viewModel::rollbackBatch,
                            onExportBundle = { uri, batch, name -> viewModel.exportBundle(uri, batch, name) },
                            onDismissBundleResult = viewModel::dismissBundleExportResult
                        )
                    }
                }
            }
        }
    }

    if (showUpdateSettingsDialog) {
        UpdateSettingsDialog(
            settings = updateSettings,
            onDismiss = { showUpdateSettingsDialog = false },
            onSave = { repo, autoCheck ->
                showUpdateSettingsDialog = false
                viewModel.saveUpdateSettings(repo, autoCheck)
            }
        )
    }

    activeUpdateDialog?.let { update ->
        UpdateAvailableDialog(
            update = update,
            onDismiss = viewModel::dismissUpdateDialog,
            onOpenDownload = { url ->
                viewModel.dismissUpdateDialog()
                openTrustedUpdateUrl(context, url)
            }
        )
    }
}
