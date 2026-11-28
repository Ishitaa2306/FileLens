package com.example.intelligentfileorganizer.navigation

sealed class Screen(val route: String) {
    object Welcome : Screen("welcome")
    object Home : Screen("home")
    object FileBrowser : Screen("file_browser")
    object FileViewer : Screen("file_viewer")
    object OrganizationHistory : Screen("organization_history")
    object RecycleBin : Screen("recycle_bin")
}
