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
fun AppNav(container: AppContainer, galleryRequests: kotlinx.coroutines.channels.ReceiveChannel<Unit>) {
    val navController = rememberNavController()
    androidx.compose.runtime.LaunchedEffect(navController) {
        for (request in galleryRequests) {
            navController.navigate("gallery") { popUpTo("gallery") { inclusive = true } }
        }
    }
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
                onOpenGallery = { navController.navigate("gallery") },
                onOpenLog = { navController.navigate("log") },
            )
        }
        composable("components") {
            ComponentScreen(container, onOpenGallery = { navController.navigate("gallery") }) { navController.popBackStack() }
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
