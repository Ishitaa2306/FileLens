package com.example.intelligentfileorganizer.navigation

import android.net.Uri
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.intelligentfileorganizer.data.repository.DuplicateResolutionAction
import com.example.intelligentfileorganizer.ui.components.PrimaryActionButton
import com.example.intelligentfileorganizer.ui.components.SecondaryActionButton
import com.example.intelligentfileorganizer.ui.screens.FileBrowserScreen
import com.example.intelligentfileorganizer.ui.screens.FileViewerScreen
import com.example.intelligentfileorganizer.ui.screens.HomeScreen
import com.example.intelligentfileorganizer.ui.screens.OrganizationHistoryScreen
import com.example.intelligentfileorganizer.ui.screens.RecycleBinScreen
import com.example.intelligentfileorganizer.ui.screens.WelcomeScreen
import com.example.intelligentfileorganizer.util.FileNameUtils
import com.example.intelligentfileorganizer.viewmodel.AppViewModelProvider
import com.example.intelligentfileorganizer.viewmodel.FileBrowserViewModel
import com.example.intelligentfileorganizer.viewmodel.HomeViewModel
import com.example.intelligentfileorganizer.viewmodel.OrganizationHistoryViewModel
import com.example.intelligentfileorganizer.viewmodel.RecycleBinViewModel
import com.example.intelligentfileorganizer.viewmodel.StorageSetupViewModel

private data class BottomNavTab(
    val route: String,
    val label: String,
    val icon: ImageVector
)

private val TopLevelTabs = listOf(
    BottomNavTab(Screen.Home.route, "Home", Icons.Outlined.Home),
    BottomNavTab(Screen.FileBrowser.route, "Folders", Icons.Outlined.FolderOpen),
    BottomNavTab(Screen.OrganizationHistory.route, "History", Icons.Outlined.History),
    BottomNavTab(Screen.RecycleBin.route, "Bin", Icons.Outlined.DeleteOutline)
)

@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    incomingUri: Uri? = null,
    initialFileName: String? = null,
    initialMimeType: String? = null,
    incomingIsShare: Boolean = false,
    onIncomingUriConsumed: () -> Unit = {},
    openHistoryRequest: Boolean = false,
    onOpenHistoryConsumed: () -> Unit = {},
    openExistingFileIdRequest: Long? = null,
    onOpenExistingFileIdConsumed: () -> Unit = {},
    pendingDuplicateIdRequest: String? = null,
    onPendingDuplicateIdConsumed: () -> Unit = {}
) {
    val homeViewModel: HomeViewModel = viewModel(factory = AppViewModelProvider.Factory)
    val pendingReviews by homeViewModel.pendingReviews.collectAsStateWithLifecycle()
    val pendingDownloadDuplicates by homeViewModel.pendingDuplicateDownloads.collectAsStateWithLifecycle()
    val pendingImportDuplicate by homeViewModel.pendingImportDuplicate.collectAsStateWithLifecycle()

    var viewerUri by rememberSaveable { mutableStateOf("") }
    var viewerFileName by rememberSaveable { mutableStateOf("") }
    var viewerMimeType by rememberSaveable { mutableStateOf("") }

    val openViewer: (String, String, String) -> Unit = { uri, name, mimeType ->
        viewerUri = uri
        viewerFileName = name
        viewerMimeType = mimeType
        navController.navigate(Screen.FileViewer.route) {
            launchSingleTop = true
        }
    }

    val navigateToTab: (String) -> Unit = { route ->
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            val rawName = initialFileName ?: (incomingUri.lastPathSegment?.substringAfterLast('/') ?: "Document")
            val rawMime = initialMimeType ?: ""
            if (incomingIsShare) {
                homeViewModel.handleIncomingUri(incomingUri, promptOnDuplicate = true) { organizedFile ->
                    openViewer(organizedFile.documentUri, organizedFile.storedName, organizedFile.mimeType)
                }
            } else {
                // Immediately route to viewer with the incoming URI so the user never sees intermediate folders or waits
                openViewer(incomingUri.toString(), rawName, rawMime)
                homeViewModel.handleIncomingUri(incomingUri) { organizedFile ->
                    // Update viewer with managed copy information once copied & organized
                    viewerUri = organizedFile.documentUri
                    viewerFileName = organizedFile.storedName
                    viewerMimeType = organizedFile.mimeType
                }
            }
            onIncomingUriConsumed()
        }
    }

    LaunchedEffect(openHistoryRequest) {
        if (openHistoryRequest) {
            navigateToTab(Screen.OrganizationHistory.route)
            onOpenHistoryConsumed()
        }
    }

    LaunchedEffect(openExistingFileIdRequest) {
        val fileId = openExistingFileIdRequest
        if (fileId != null && fileId > 0L) {
            homeViewModel.loadFileById(fileId) { existing ->
                openViewer(existing.documentUri, existing.storedName, existing.mimeType)
            }
            onOpenExistingFileIdConsumed()
        }
    }

    LaunchedEffect(pendingDuplicateIdRequest) {
        val dupId = pendingDuplicateIdRequest
        if (!dupId.isNullOrBlank()) {
            homeViewModel.promoteDuplicateToFront(dupId)
            onPendingDuplicateIdConsumed()
        }
    }

    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = navBackStackEntry?.destination
    val topLevelRoutes = TopLevelTabs.map { it.route }.toSet()
    val showBottomBar = currentDestination?.route in topLevelRoutes

    // 3-Option Duplicate File Dialog (Downloads monitoring or Import File)
    val activeDownloadDuplicate = pendingDownloadDuplicates.firstOrNull()
    val activeImportDuplicate = pendingImportDuplicate
    if (activeImportDuplicate != null) {
        DuplicateFileDialog(
            fileName = activeImportDuplicate.metadata.displayName,
            sizeBytes = activeImportDuplicate.metadata.sizeBytes,
            existingFolderPath = activeImportDuplicate.existingFolderPath,
            onStillDownload = {
                homeViewModel.resolveImportDuplicate(
                    action = DuplicateResolutionAction.STILL_DOWNLOAD,
                    onOpenExisting = { existing ->
                        openViewer(existing.documentUri, existing.storedName, existing.mimeType)
                    }
                )
            },
            onOpenExisting = {
                homeViewModel.resolveImportDuplicate(
                    action = DuplicateResolutionAction.OPEN_EXISTING,
                    onOpenExisting = { existing ->
                        openViewer(existing.documentUri, existing.storedName, existing.mimeType)
                    }
                )
            },
            onCancel = {
                homeViewModel.resolveImportDuplicate(
                    action = DuplicateResolutionAction.CANCEL,
                    onOpenExisting = {}
                )
            }
        )
    } else if (activeDownloadDuplicate != null) {
        DuplicateFileDialog(
            fileName = activeDownloadDuplicate.fileName,
            sizeBytes = activeDownloadDuplicate.sizeBytes,
            existingFolderPath = activeDownloadDuplicate.existingFolderPath,
            onStillDownload = {
                homeViewModel.resolveDownloadDuplicate(
                    duplicateId = activeDownloadDuplicate.id,
                    action = DuplicateResolutionAction.STILL_DOWNLOAD,
                    onOpenExisting = {},
                    onStillDownloaded = { saved ->
                        openViewer(saved.documentUri, saved.storedName, saved.mimeType)
                    }
                )
            },
            onOpenExisting = {
                homeViewModel.resolveDownloadDuplicate(
                    duplicateId = activeDownloadDuplicate.id,
                    action = DuplicateResolutionAction.OPEN_EXISTING,
                    onOpenExisting = { existing ->
                        openViewer(existing.documentUri, existing.storedName, existing.mimeType)
                    }
                )
            },
            onCancel = {
                homeViewModel.resolveDownloadDuplicate(
                    duplicateId = activeDownloadDuplicate.id,
                    action = DuplicateResolutionAction.CANCEL,
                    onOpenExisting = {}
                )
            }
        )
    }

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        bottomBar = {
            if (showBottomBar) {
                FileLensBottomBar(
                    tabs = TopLevelTabs,
                    selectedRoute = currentDestination?.route,
                    hasPendingReviews = pendingReviews.isNotEmpty(),
                    onTabSelected = { tab ->
                        if (currentDestination?.hierarchy?.any { it.route == tab.route } != true) {
                            navigateToTab(tab.route)
                        }
                    }
                )
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = Screen.Home.route,
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            enterTransition = { fadeIn(animationSpec = tween(180)) },
            exitTransition = { fadeOut(animationSpec = tween(140)) },
            popEnterTransition = { fadeIn(animationSpec = tween(180)) },
            popExitTransition = { fadeOut(animationSpec = tween(140)) }
        ) {
            composable(Screen.Welcome.route) {
                val storageSetupViewModel: StorageSetupViewModel =
                    viewModel(factory = AppViewModelProvider.Factory)
                WelcomeScreen(
                    viewModel = storageSetupViewModel,
                    onStorageConfigured = {
                        homeViewModel.refreshStatus()
                        navController.navigate(Screen.Home.route) {
                            popUpTo(Screen.Welcome.route) { inclusive = true }
                        }
                    },
                    onNavigateBack = if (navController.previousBackStackEntry != null) {
                        { navController.popBackStack() }
                    } else null
                )
            }

            composable(Screen.Home.route) {
                HomeScreen(
                    viewModel = homeViewModel,
                    onNavigateToSetup = {
                        navController.navigate(Screen.Welcome.route)
                    },
                    onNavigateToBrowser = {
                        navigateToTab(Screen.FileBrowser.route)
                    },
                    onNavigateToHistory = {
                        navigateToTab(Screen.OrganizationHistory.route)
                    },
                    onNavigateToRecycleBin = {
                        navigateToTab(Screen.RecycleBin.route)
                    },
                    onOpenFile = { file ->
                        openViewer(file.documentUri, file.storedName, file.mimeType)
                    }
                )
            }

            composable(Screen.FileBrowser.route) {
                val fileBrowserViewModel: FileBrowserViewModel =
                    viewModel(factory = AppViewModelProvider.Factory)
                FileBrowserScreen(
                    viewModel = fileBrowserViewModel,
                    onNavigateBack = {
                        if (!navController.popBackStack()) {
                            navigateToTab(Screen.Home.route)
                        }
                    },
                    onNavigateToSetup = {
                        navController.navigate(Screen.Welcome.route)
                    },
                    onOpenFile = { file ->
                        openViewer(file.documentUri, file.storedName, file.mimeType)
                    }
                )
            }

            composable(Screen.FileViewer.route) {
                FileViewerScreen(
                    documentUri = viewerUri,
                    fileName = viewerFileName,
                    mimeType = viewerMimeType,
                    onNavigateBack = { navController.popBackStack() }
                )
            }

            composable(Screen.OrganizationHistory.route) {
                val organizationHistoryViewModel: OrganizationHistoryViewModel =
                    viewModel(factory = AppViewModelProvider.Factory)
                OrganizationHistoryScreen(
                    viewModel = organizationHistoryViewModel,
                    onNavigateBack = {
                        if (!navController.popBackStack()) {
                            navigateToTab(Screen.Home.route)
                        }
                    }
                )
            }

            composable(Screen.RecycleBin.route) {
                val recycleBinViewModel: RecycleBinViewModel =
                    viewModel(factory = AppViewModelProvider.Factory)
                RecycleBinScreen(
                    viewModel = recycleBinViewModel,
                    onNavigateBack = {
                        if (!navController.popBackStack()) {
                            navigateToTab(Screen.Home.route)
                        }
                    },
                    onOpenFile = { file ->
                        openViewer(file.documentUri, file.storedName, file.mimeType)
                    }
                )
            }
        }
    }
}

@Composable
private fun DuplicateFileDialog(
    fileName: String,
    sizeBytes: Long,
    existingFolderPath: String,
    onStillDownload: () -> Unit,
    onOpenExisting: () -> Unit,
    onCancel: () -> Unit
) {
    val cleanFolder = existingFolderPath.replace(" / ", " › ").ifBlank { "FileLens storage" }
    val sizeText = FileNameUtils.formatFileSize(sizeBytes)
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(18.dp),
        title = {
            Text(
                text = "File already downloaded",
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "“$fileName” ($sizeText) is already downloaded in $cleanFolder. Do you want to download it again?",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(modifier = Modifier.height(2.dp))
                PrimaryActionButton(
                    text = "Still Download",
                    icon = Icons.Outlined.Download,
                    onClick = onStillDownload,
                    modifier = Modifier.fillMaxWidth()
                )
                SecondaryActionButton(
                    text = "Open Existing File",
                    icon = Icons.Outlined.Visibility,
                    onClick = onOpenExisting,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onCancel) {
                Text("Cancel", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    )
}

@Composable
private fun FileLensBottomBar(
    tabs: List<BottomNavTab>,
    selectedRoute: String?,
    hasPendingReviews: Boolean,
    onTabSelected: (BottomNavTab) -> Unit
) {
    Column(
        modifier = Modifier
            .background(MaterialTheme.colorScheme.surface)
            .navigationBarsPadding()
    ) {
        HorizontalDivider(color = MaterialTheme.colorScheme.outline)
        NavigationBar(
            containerColor = MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
            windowInsets = WindowInsets(0, 0, 0, 0)
        ) {
            tabs.forEach { tab ->
                val selected = selectedRoute == tab.route
                NavigationBarItem(
                    selected = selected,
                    onClick = { onTabSelected(tab) },
                    icon = {
                        Box {
                            Icon(
                                imageVector = tab.icon,
                                contentDescription = tab.label,
                                modifier = Modifier.size(22.dp)
                            )
                            if (tab.route == Screen.OrganizationHistory.route && hasPendingReviews) {
                                Box(
                                    modifier = Modifier
                                        .size(7.dp)
                                        .align(Alignment.TopEnd)
                                        .background(MaterialTheme.colorScheme.primary, CircleShape)
                                )
                            }
                        }
                    },
                    label = {
                        Text(
                            text = tab.label,
                            style = MaterialTheme.typography.labelMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    },
                    colors = NavigationBarItemDefaults.colors(
                        selectedIconColor = MaterialTheme.colorScheme.primary,
                        selectedTextColor = MaterialTheme.colorScheme.primary,
                        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
                        unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                        unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                )
            }
        }
    }
}
