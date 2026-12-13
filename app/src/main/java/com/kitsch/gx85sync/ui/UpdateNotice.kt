package com.kitsch.gx85sync.ui

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.core.content.edit
import androidx.lifecycle.compose.LifecycleResumeEffect
import camferry.*
import com.kitsch.gx85sync.core.AppContainer
import kotlinx.coroutines.*

internal val LocalUpdates = compositionLocalOf { emptyList<Component>() }

internal fun Component.productName() = when (packageId) {
    HOST -> "影渡"
    PREFIX + "gx85" -> "松下 LUMIX"
    PREFIX + "sony" -> "Sony"
    PREFIX + "ezshare" -> "ez Share"
    else -> packageId.removePrefix(PREFIX)
}

internal fun Component.releaseLabel() = if (version >= 1_000_000)
    "${version / 1_000_000}.${version / 1000 % 1000}.${version % 1000}" else "构建 $version"

@Composable
internal fun rememberUpdates(container: AppContainer, busy: Boolean, home: Boolean, open: () -> Unit): List<Component> {
    val manager = container.components
    val automatic by manager.autoChecks.collectAsState()
    val releases by manager.releases.collectAsState()
    val link by container.networkMonitor.state.collectAsState()
    val prefs = remember { container.appContext.getSharedPreferences("update-notices", 0) }
    var resumed by remember { mutableStateOf(false) }
    var inventory by remember { mutableStateOf(manager.inventory()) }
    LifecycleResumeEffect(manager) {
        inventory = manager.inventory()
        resumed = true
        onPauseOrDispose { resumed = false }
    }
    val local by produceState(emptyList<Component>(), manager) {
        value = withContext(Dispatchers.IO) { manager.bundledDetails.map { it.third } }
    }
    val pending = remember(local, releases, inventory) {
        inventory.pendingUpdates(local + releases.map { it.component })
    }
    LaunchedEffect(link.connected) { if (link.connected) manager.pauseCatalog() }
    LaunchedEffect(resumed, automatic, link.connected, busy) {
        if (!shouldCheckUpdates(automatic, link.connected, busy, resumed)) return@LaunchedEffect
        // Allow the selected camera's network callback to deliver its initial state.
        delay(1200)
        try {
            withContext(Dispatchers.IO) {
                manager.catalog(false) { container.networkMonitor.refresh().connected }
            }
        } catch (cancel: CancellationException) {
            throw cancel
        } catch (_: Exception) {
            // Offline startup never blocks camera access. Manual checks show the error.
        }
    }

    // Remember each advertised package independently so installing one does not re-prompt for the rest.
    fun key(item: Component) = "${inventory.host.version}/${item.packageId}"
    var dismissed by remember { mutableStateOf(false) }
    if (home && resumed && automatic && !busy && !link.connected && !dismissed &&
        pending.any { prefs.getLong(key(it), 0) < it.version }) {
        fun dismiss() {
            prefs.edit { pending.forEach { putLong(key(it), it.version) } }
            dismissed = true
        }
        AlertDialog(
            onDismissRequest = ::dismiss,
            title = { Text(if (pending.any { it.isHost }) "发现新版本" else "插件有更新") },
            text = { Text(pending.joinToString("\n") { "${it.productName()}  ${it.releaseLabel()}" } +
                if (pending.all { it in local }) "\n\n可使用应用自带的安装包更新插件。" else "") },
            confirmButton = { TextButton(onClick = { dismiss(); open() }) { Text("查看更新") } },
            dismissButton = { TextButton(onClick = ::dismiss) { Text("稍后") } },
        )
    }
    return pending
}
