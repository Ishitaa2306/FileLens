package com.example.intelligentfileorganizer.navigation

import android.net.Uri
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.example.intelligentfileorganizer.domain.model.FileItem
import com.example.intelligentfileorganizer.ui.screens.FileBrowserScreen
import com.example.intelligentfileorganizer.ui.screens.FileViewerScreen
import com.example.intelligentfileorganizer.ui.screens.HomeScreen
import com.example.intelligentfileorganizer.ui.screens.OrganizationHistoryScreen
import com.example.intelligentfileorganizer.ui.screens.RecycleBinScreen
import com.example.intelligentfileorganizer.ui.screens.WelcomeScreen
import com.example.intelligentfileorganizer.viewmodel.RecycleBinViewModel
import com.example.intelligentfileorganizer.viewmodel.FileViewerViewModel
import com.example.intelligentfileorganizer.viewmodel.AppViewModelProvider
import com.example.intelligentfileorganizer.viewmodel.FileBrowserViewModel
import com.example.intelligentfileorganizer.viewmodel.HomeViewModel
import com.example.intelligentfileorganizer.viewmodel.OrganizationHistoryViewModel
import com.example.intelligentfileorganizer.viewmodel.StorageSetupViewModel

@Composable
fun AppNavigation(
    navController: NavHostController = rememberNavController(),
    incomingUri: Uri? = null,
    initialFileName: String? = null,
    initialMimeType: String? = null,
    onIncomingUriConsumed: () -> Unit = {}
) {
    val homeViewModel: HomeViewModel = viewModel(factory = AppViewModelProvider.Factory)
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

    LaunchedEffect(incomingUri) {
        if (incomingUri != null) {
            val rawName = initialFileName ?: (incomingUri.lastPathSegment?.substringAfterLast('/') ?: "Document")
            val rawMime = initialMimeType ?: ""
            // Immediately route to viewer with the incoming URI so the user never sees intermediate folders or waits
            openViewer(incomingUri.toString(), rawName, rawMime)
            homeViewModel.handleIncomingUri(incomingUri) { organizedFile ->
                // Update viewer with managed copy information once copied & organized
                viewerUri = organizedFile.documentUri
                viewerFileName = organizedFile.storedName
                viewerMimeType = organizedFile.mimeType
            }
            onIncomingUriConsumed()
        }
    }

    NavHost(
        navController = navController,
        startDestination = Screen.Home.route
    ) {
        composable(Screen.Welcome.route) {
            val storageSetupViewModel: StorageSetupViewModel =
                viewModel(factory = AppViewModelProvider.Factory)
            val homeViewModel: HomeViewModel = viewModel(factory = AppViewModelProvider.Factory)
            WelcomeScreen(
                viewModel = storageSetupViewModel,
                onStorageConfigured = {
                    homeViewModel.refreshStatus()
                    navController.navigate(Screen.Home.route) {
                        popUpTo(Screen.Welcome.route) { inclusive = true }
                    }
                }
            )
        }

        composable(Screen.Home.route) {
            val fileBrowserViewModel: FileBrowserViewModel =
                viewModel(factory = AppViewModelProvider.Factory)
            val organizationHistoryViewModel: OrganizationHistoryViewModel =
                viewModel(factory = AppViewModelProvider.Factory)
            HomeScreen(
                viewModel = homeViewModel,
                onNavigateToSetup = {
                    navController.navigate(Screen.Welcome.route)
                },
                onNavigateToBrowser = {
                    fileBrowserViewModel.loadRoot()
                    navController.navigate(Screen.FileBrowser.route)
                },
                onNavigateToHistory = {
                    organizationHistoryViewModel.loadFolders()
                    navController.navigate(Screen.OrganizationHistory.route)
                },
                onNavigateToRecycleBin = {
                    navController.navigate(Screen.RecycleBin.route)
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
                    navController.popBackStack()
                },
                onNavigateToSetup = {
                    navController.navigate(Screen.Welcome.route)
                },
                onOpenFile = { file ->
                    openViewer(file.documentUri, file.storedName, file.mimeType)
                },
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
                onNavigateBack = { navController.popBackStack() }
            )
        }

        composable(Screen.RecycleBin.route) {
            val recycleBinViewModel: RecycleBinViewModel =
                viewModel(factory = AppViewModelProvider.Factory)
            RecycleBinScreen(
                viewModel = recycleBinViewModel,
                onNavigateBack = { navController.popBackStack() },
                onOpenFile = { file ->
                    openViewer(file.documentUri, file.storedName, file.mimeType)
                }
            )
        }
    }
}

