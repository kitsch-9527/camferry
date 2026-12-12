package com.kitsch.gx85sync.ui

import androidx.compose.runtime.Composable
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.ui.album.AlbumScreen
import com.kitsch.gx85sync.ui.connect.ConnectScreen
import com.kitsch.gx85sync.ui.gallery.GalleryScreen
import com.kitsch.gx85sync.ui.log.LogScreen
import com.kitsch.gx85sync.ui.settings.SettingsScreen

@Composable
fun AppNav(container: AppContainer) {
    val navController = rememberNavController()
    NavHost(
        navController = navController,
        startDestination = "connect",
    ) {
        composable("connect") {
            ConnectScreen(
                onComponents = { navController.navigate("components") },
                container = container,
                onOpenAlbum = { navController.navigate("album") },
                onOpenGallery = { navController.navigate("gallery") },
                onOpenSettings = { navController.navigate("settings") },
                onOpenLog = { navController.navigate("log") },
            )
        }
        composable("gallery") {
            GalleryScreen(
                container = container,
                onBack = { navController.popBackStack() },
            )
        }
        composable("album") {
            AlbumScreen(
                container = container,
                onBack = { navController.popBackStack() },
                onOpenLog = { navController.navigate("log") },
            )
        }
        composable("components") {
            ComponentScreen(container) { navController.popBackStack() }
        }
        composable("settings") {
            SettingsScreen(
                onComponents = { navController.navigate("components") },
                container = container,
                onBack = { navController.popBackStack() },
                onOpenLog = { navController.navigate("log") },
            )
        }
        composable("log") {
            LogScreen(onBack = { navController.popBackStack() })
        }
    }
}
