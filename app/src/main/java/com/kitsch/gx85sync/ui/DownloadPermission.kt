package com.kitsch.gx85sync.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.edit

/** Only prompt on explicit import. Denial never blocks the download. */
@Composable
fun rememberDownloadAction(): (() -> Unit) -> Unit {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("sync_notices", Context.MODE_PRIVATE) }
    var pending by remember { mutableStateOf<(() -> Unit)?>(null) }
    val permission =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
            val action = pending
            pending = null
            action?.invoke()
        }
    return { action ->
        if (
            Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                    PackageManager.PERMISSION_GRANTED &&
                !prefs.getBoolean("requested", false)
        ) {
            pending = action
            prefs.edit { putBoolean("requested", true) }
            permission.launch(Manifest.permission.POST_NOTIFICATIONS)
        } else if (pending == null) action()
    }
}
