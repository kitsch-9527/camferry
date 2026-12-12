package com.kitsch.gx85sync.ui.connect

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.ui.Alignment
import androidx.compose.ui.semantics.Role
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    container: AppContainer,
    onComponents: () -> Unit,
    onOpenLog: () -> Unit,
    viewModel: ConnectViewModel = viewModel(factory = AppViewModelFactory(container)),
) {
    val network by viewModel.network.collectAsState()
    val activeSession by container.sessions.active.collectAsState()
    var attempted by rememberSaveable { mutableStateOf<String?>(null) }
    LaunchedEffect(network.network, activeSession) {
        if (activeSession != null) attempted = activeSession?.source?.adapter + "@" + network.network
        else if (!network.connected) attempted = null
    }
    activeSession?.let { session ->
        key(session.sessionId) { com.kitsch.gx85sync.ui.album.FolderAlbum(container, session) }
        return
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val selected by container.settingsStore.selectedPlugin.collectAsState(initial = "")
    val manager = container.components
    var profiles by remember { mutableStateOf(emptyList<camferry.ConnectionProfile>()) }
    LifecycleResumeEffect(manager) {
        val inventory = manager.inventory()
        profiles = inventory.installed.keys.filter(inventory::enabled)
            .mapNotNull { id -> runCatching { manager.profile(id) }.getOrNull() }
            .sortedBy { it.label }
        onPauseOrDispose {}
    }
    val active = profiles.firstOrNull { it.plugin == selected }
    var connecting by remember { mutableStateOf(false) }
    var attempt by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    var pluginError by remember(selected) { mutableStateOf<String?>(null) }
    fun connectSelected() {
        if (connecting) return
        connecting = true
        pluginError = null
        attempt = scope.launch(start = kotlinx.coroutines.CoroutineStart.LAZY) {
            try {
                container.connect(selected)
            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                pluginError = if (error is IllegalArgumentException && error.message?.startsWith("Unknown authority") == true)
                    "系统未启动插件，请重新查找相机并允许打开插件"
                else error.message ?: "请检查相机 Wi-Fi 和插件设置"
            } finally {
                if (attempt === coroutineContext[kotlinx.coroutines.Job]) connecting = false
            }
        }
        attempt?.start()
    }
    val activation =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            if (it.resultCode == android.app.Activity.RESULT_OK) connectSelected()
        }
    fun detect() {
        if (!container.components.inventory().enabled(selected)) {
            onComponents()
            return
        }
        if (connecting) return
        val intent = android.content.Intent("dev.camferry.ACTIVATE").setPackage(selected)
        if (intent.resolveActivity(context.packageManager) != null) activation.launch(intent)
        else connectSelected()
    }
    var waitingForWifi by rememberSaveable(selected) { mutableStateOf(false) }
    fun chooseWifi() {
        waitingForWifi = true
        viewModel.openWifiSettings()
    }
    var help by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(waitingForWifi, network, active) {
        if (active != null && network.connected &&
            network.cameraIp == active.networkHost(container.settingsStore.address(active).first())) {
            val endpoint = selected + "@" + network.network
            if (waitingForWifi) {
                waitingForWifi = false
                help = false
                attempted = endpoint
                detect()
            } else if (active.autoConnect && attempted != endpoint && !help) {
                attempted = endpoint
                detect()
            }
        }
    }
    val loading = connecting
    val failed = pluginError != null
    Scaffold(topBar = { MainBar(0, ::detect) }, bottomBar = { Dock(0) }) { pad ->
        Box(Modifier.padding(pad)) {
            Empty(
                if (loading) R.drawable.ic_wifi else R.drawable.ic_camera,
                when {
                    loading -> "正在查找相机"
                    failed -> "找不到相机"
                    else -> "连接你的相机"
                },
                when {
                    loading -> "正在连接设备，请留意设备上的授权提示。"
                    failed -> pluginError.orEmpty()
                    else -> "开启相机的 Wi-Fi，把手机连到相机热点，即可浏览和导入照片。"
                },
            ) {
                if (loading) {
                    CircularProgressIndicator()
                    QuietButton(onClick = { attempt?.cancel(); connecting = false }) { Text("取消") }
                    QuietButton(onClick = onComponents) { Text("插件管理") }
                } else {
                    PrimaryButton(onClick = { if (failed && network.connected) detect() else if (failed) chooseWifi() else help = true }) {
                        Glyph(R.drawable.ic_wifi, size = 19.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(if (failed) "重新连接" else "连接相机")
                    }
                    QuietButton(onClick = { help = true }) {
                        Text(active?.let { "选择插件 · ${it.label}" } ?: "选择插件")
                    }
                    QuietButton(onClick = onComponents) { Text("插件管理") }
                    if (failed) QuietButton(onClick = onOpenLog) { Text("连接诊断") }
                }
            }
        }
    }
    if (help)
        Sheet("连接相机", { help = false }) {
            var saving by remember { mutableStateOf(false) }
            var saveError by remember { mutableStateOf(false) }
            val queue by container.downloadRepository.queue.collectAsState()
            val busy = queue.running || queue.remaining > 0
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text("选择插件", Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
                QuietButton(onClick = { help = false; onComponents() }) { Text("插件管理") }
            }
            if (profiles.isEmpty()) {
                Text("没有可用插件，请先在插件管理中安装或启用。")
                return@Sheet
            }
            Column(Modifier.selectableGroup()) {
                profiles.forEach { profile ->
                    val checked = profile.plugin == selected
                    Row(
                        Modifier.fillMaxWidth().heightIn(min = 48.dp).selectable(
                            selected = checked,
                            enabled = !busy && !saving,
                            role = Role.RadioButton,
                            onClick = {
                                if (!checked) {
                                    saving = true
                                    saveError = false
                                    scope.launch {
                                        try {
                                            container.settingsStore.selectPlugin(profile.plugin)
                                        } catch (error: java.io.IOException) {
                                            saveError = true
                                        } finally {
                                            saving = false
                                        }
                                    }
                                }
                            },
                        ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(checked, onClick = null, enabled = !busy)
                        Spacer(Modifier.width(12.dp))
                        Text(profile.label + if (profile.experimental) "（实验）" else "")
                    }
                }
            }
            if (saveError) Text("选择未保存，请重试", color = MaterialTheme.colorScheme.error)
            if (busy) Text("传输结束后可切换插件")
            HorizontalDivider()
            Text("打开相机 Wi-Fi，再将手机连接到相机热点。")
            PrimaryButton(
                onClick = {
                    chooseWifi()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("打开 Wi-Fi 设置")
            }
            TonalButton(
                enabled = active != null && !saving && !busy,
                onClick = {
                    help = false
                    detect()
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("已连接，查找相机")
            }
        }
}
