package com.snapforge.studio.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material.icons.filled.FolderSpecial
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.CenterAlignedTopAppBar
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.snapforge.studio.ui.components.UpdateAvailableBanner
import com.snapforge.studio.ui.components.UpdateAvailableDialog
import com.snapforge.studio.ui.screens.CreationsHistoryScreen
import com.snapforge.studio.ui.screens.PdfConverterScreen
import com.snapforge.studio.ui.screens.PromptGeneratorScreen
import com.snapforge.studio.ui.screens.SettingsScreen
import com.snapforge.studio.viewmodel.MainViewModel
import kotlinx.coroutines.flow.collectLatest

private enum class StudioDestination(
    val route: String,
    val label: String,
    val icon: ImageVector
) {
    PDF("pdf_converter", "Image → PDF", Icons.Default.PictureAsPdf),
    AI_STUDIO("ai_generator", "AI Studio", Icons.Default.AutoAwesome),
    HISTORY("creations_history", "Creations", Icons.Default.FolderSpecial),
    SETTINGS("settings", "Settings", Icons.Default.Settings)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SnapForgeAppShell(viewModel: MainViewModel) {
    val navController = rememberNavController()
    val snackbarHostState = remember { SnackbarHostState() }

    val pdfState by viewModel.pdfUiState.collectAsStateWithLifecycle()
    val generatorState by viewModel.generatorUiState.collectAsStateWithLifecycle()
    val creations by viewModel.creationsState.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val updateState by viewModel.updateUiState.collectAsStateWithLifecycle()

    LaunchedEffect(viewModel) {
        viewModel.snackbarFlow.collectLatest { message ->
            snackbarHostState.showSnackbar(message)
        }
    }

    UpdateAvailableDialog(
        updateState = updateState,
        onUpdateNow = { viewModel.startOneClickUpdate() },
        onLater = { viewModel.dismissUpdateDialog() }
    )

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: StudioDestination.PDF.route

    fun navigateToTab(destination: StudioDestination) {
        navController.navigate(destination.route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    Scaffold(
        topBar = {
            CenterAlignedTopAppBar(
                title = {
                    Text(
                        text = "SnapForge Studio",
                        fontWeight = FontWeight.Bold
                    )
                },
                actions = {
                    if (currentRoute != StudioDestination.SETTINGS.route) {
                        IconButton(onClick = { navigateToTab(StudioDestination.SETTINGS) }) {
                            if (updateState.availableUpdate != null) {
                                BadgedBox(badge = { Badge() }) {
                                    Icon(
                                        imageVector = Icons.Default.Settings,
                                        contentDescription = "Open Settings"
                                    )
                                }
                            } else {
                                Icon(
                                    imageVector = Icons.Default.Settings,
                                    contentDescription = "Open Settings"
                                )
                            }
                        }
                    }
                },
                colors = TopAppBarDefaults.centerAlignedTopAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface
                )
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                StudioDestination.entries.forEach { dest ->
                    NavigationBarItem(
                        selected = currentRoute == dest.route,
                        onClick = { navigateToTab(dest) },
                        icon = {
                            if (dest == StudioDestination.PDF && pdfState.selectedImages.isNotEmpty()) {
                                BadgedBox(
                                    badge = {
                                        Badge { Text("${pdfState.selectedImages.size}") }
                                    }
                                ) {
                                    Icon(dest.icon, contentDescription = dest.label)
                                }
                            } else if (dest == StudioDestination.SETTINGS && updateState.availableUpdate != null) {
                                BadgedBox(badge = { Badge() }) {
                                    Icon(dest.icon, contentDescription = dest.label)
                                }
                            } else {
                                Icon(dest.icon, contentDescription = dest.label)
                            }
                        },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        Column(modifier = Modifier.padding(innerPadding)) {
            if (updateState.availableUpdate != null && !updateState.showUpdateDialog) {
                UpdateAvailableBanner(
                    updateState = updateState,
                    onOpenDetails = { viewModel.openUpdateDialog() },
                    onUpdateNow = { viewModel.startOneClickUpdate() }
                )
            }
            NavHost(
                navController = navController,
                startDestination = StudioDestination.PDF.route,
                modifier = Modifier.weight(1f)
            ) {
                composable(StudioDestination.PDF.route) {
                    PdfConverterScreen(
                        uiState = pdfState,
                        viewModel = viewModel
                    )
                }
                composable(StudioDestination.AI_STUDIO.route) {
                    PromptGeneratorScreen(
                        uiState = generatorState,
                        settingsState = settingsState,
                        viewModel = viewModel,
                        onNavigateToPdfTab = { navigateToTab(StudioDestination.PDF) },
                        onNavigateToSettings = { navigateToTab(StudioDestination.SETTINGS) }
                    )
                }
                composable(StudioDestination.HISTORY.route) {
                    CreationsHistoryScreen(
                        creations = creations,
                        viewModel = viewModel,
                        onNavigateToPdfTab = { navigateToTab(StudioDestination.PDF) }
                    )
                }
                composable(StudioDestination.SETTINGS.route) {
                    SettingsScreen(
                        settingsState = settingsState,
                        updateState = updateState,
                        viewModel = viewModel
                    )
                }
            }
        }
    }
}
