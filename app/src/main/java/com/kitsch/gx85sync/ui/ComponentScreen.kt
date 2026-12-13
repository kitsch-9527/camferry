package com.kitsch.gx85sync.ui

import android.content.Intent
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import camferry.*
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.platform.*
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComponentScreen(container: AppContainer, updates: Boolean, back: () -> Unit) {
    val go = LocalRoute.current
    val manager = container.components
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val downloads = container.downloadRepository
    var staged by remember { mutableStateOf<Staged?>(null) }
    val runDownload = rememberDownloadAction()
    val installer = container.packageDownload
    val transfer by installer.state.collectAsState()
    val current = transfer?.takeIf { updates || !it.release.component.isHost }
    LaunchedEffect(current?.ready) { current?.ready?.let { staged = it } }
    fun closeStage() {
        if (staged == current?.ready) installer.dismiss() else staged?.file?.delete()
        staged = null
    }
    val queue by downloads.queue.collectAsState()
    var inventory by remember { mutableStateOf(manager.inventory()) }
    var automatic by remember { mutableStateOf(manager.automatic) }
    val releases by manager.releases.collectAsState()
    val link by container.networkMonitor.state.collectAsState()
    val pending = LocalUpdates.current
    val localVersions by produceState(emptyList<Component>(), manager) {
        value = withContext(Dispatchers.IO) { manager.bundledDetails.map { it.third } }
    }
    val localUpdates = pending.filter { it in localVersions }
    val bundled by produceState(emptyList<Pair<String, String>>(), manager) {
        value = withContext(Dispatchers.IO) { manager.bundled }
    }
    val selected by container.settingsStore.selectedPlugin.collectAsState(initial = "")
    var syncing by remember { mutableStateOf(false) }
    var syncStatus by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var editing by remember { mutableStateOf<ConnectionProfile?>(null) }
    var activating by remember { mutableStateOf<String?>(null) }
    val blocked =
        (transfer != null && transfer?.failure == null && transfer?.ready == null) ||
            activating != null ||
            loading ||
            queue.running ||
            queue.remaining > 0

    fun perform(action: suspend () -> Unit) {
        if (loading) return
        loading = true
        message = ""
        scope.launch {
            try {
                action()
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                message = error.message ?: "操作失败，请重试"
            } finally {
                loading = false
            }
        }
    }
    fun connectPlugin(id: String) = perform {
        if (downloads.busy) error("请等待传输完成")
        container.settingsStore.selectPlugin(id)
        container.connect(id)
        go("camera")
    }
    val activate =
        rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result
            ->
            val id = activating
            activating = null
            if (id != null && result.resultCode == android.app.Activity.RESULT_OK) connectPlugin(id)
            else message = "协议启动已取消"
        }
    // A remote catalog request must never disable local settings or selection.
    fun refresh() {
        if (syncing) return
        syncing = true
        syncStatus = ""
        scope.launch {
            try {
                val latest = withContext(Dispatchers.IO) {
                    manager.catalog(true) { container.networkMonitor.refresh().connected }
                }
                val count = if (updates) inventory.pendingUpdates(localVersions + latest.map { it.component }).size
                    else latest.count { !it.component.isHost }
                syncStatus = when {
                    updates && count == 0 -> "应用和已安装插件均无可用更新"
                    updates -> "共 $count 项可更新"
                    count == 0 -> "目录中暂无可用版本"
                    else -> "同步完成，共 $count 个插件"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                syncStatus = when (error) {
                    is java.io.InterruptedIOException -> "同步超时，请检查网络后重试"
                    is java.io.IOException -> "无法访问更新源，请连接互联网后重试"
                    is IllegalArgumentException -> "更新目录格式有误"
                    else -> "同步失败，请稍后重试"
                }
            } finally {
                syncing = false
            }
        }
    }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null)
                perform {
                    staged =
                        withContext(Dispatchers.IO) {
                            requireNotNull(context.contentResolver.openInputStream(uri)).use {
                                manager.stage(it)
                            }
                        }
                }
        }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val previous = inventory
                inventory = manager.inventory()
                if ((previous.installed.keys - inventory.installed.keys).isNotEmpty())
                    message = "协议已删除"
                staged?.let {
                    if (inventory.plan(it.component) == Decision.CURRENT) {
                        closeStage()
                        message = "安装完成"
                    }
                }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    Scaffold(topBar = { SubBar(if (updates) "应用更新" else "插件管理", back) }) { insets ->
        Column(
            Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (loading || activating != null) {
                LinearProgressIndicator(Modifier.fillMaxWidth())
                Text(if (activating != null) "正在启动插件…" else "正在处理，请稍候…")
            }
            if (queue.running || queue.remaining > 0) Text("传输结束后可切换插件或更改设置")
            if (message.isNotBlank()) Text(message)
            if (!updates) {
                Section("已安装插件")
                val plugins = inventory.installed.values.filterNot { it.isHost }
                if (plugins.isEmpty()) Text("在下方「可离线安装」中选择你的设备。安装只需一次，之后即可连接相机。")
                plugins.sortedByDescending { it.packageId == selected && inventory.enabled(selected) }.forEach { plugin ->
                    val id = plugin.packageId
                    val chosen = id == selected && inventory.enabled(id)
                    val enabled = id !in inventory.disabled
                    val profile = remember(plugin) { manager.profile(id) }
                    val address by
                        remember(profile) { container.settingsStore.address(profile) }
                            .collectAsState(initial = profile.defaultAddress)
                    val experimental = if (profile.experimental) " · 实验" else ""
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = if (chosen) MaterialTheme.colorScheme.secondaryContainer
                                else MaterialTheme.colorScheme.surfaceContainer
                        ),
                    ) {
                        Column(Modifier.padding(14.dp)) {
                            Text(
                                "${profile.label}$experimental · 构建 ${plugin.version}",
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                when {
                                    !enabled -> "已停用"
                                    !inventory.enabled(id) -> "与当前版本不兼容"
                                    chosen -> "当前使用"
                                    else -> "已启用"
                                },
                                style = MaterialTheme.typography.labelLarge,
                            )
                            if (profile.kind != AddressKind.NONE) {
                                QuietButton(enabled = !blocked, onClick = { editing = profile }) {
                                    Text("修改设置 · ${address.ifBlank { "默认地址" }}")
                                }
                            }
                            ActionGroup {
                                if (inventory.enabled(id) && !chosen) {
                                    PrimaryButton(
                                        enabled = !blocked,
                                        onClick = {
                                            perform {
                                                container.settingsStore.selectPlugin(id)
                                                container.disconnect()
                                                message = "已选用 ${profile.label}"
                                            }
                                        },
                                    ) { Text("选用") }
                                } else if (chosen) PrimaryButton(
                                    enabled = !blocked,
                                    onClick = {
                                        val intent = Intent("dev.camferry.ACTIVATE").setPackage(id)
                                        val target = intent.resolveActivity(context.packageManager)
                                        if (target == null) connectPlugin(id)
                                        else {
                                            activating = id
                                            try {
                                                activate.launch(intent.setComponent(target))
                                            } catch (error: RuntimeException) {
                                                activating = null
                                                message = "无法启动协议，请检查系统启动限制"
                                            }
                                        }
                                    },
                                ) {
                                    Text("连接")
                                }
                                QuietButton(
                                    enabled = !blocked,
                                    onClick = {
                                        perform {
                                            if (
                                                enabled &&
                                                    container.sessions.active.value
                                                        ?.source
                                                        ?.adapter == id
                                            )
                                                container.disconnect()
                                            withContext(Dispatchers.IO) {
                                                manager.enable(id, !enabled)
                                            }
                                            inventory = manager.inventory()
                                        }
                                    },
                                ) {
                                    Text(if (enabled) "停用" else "启用")
                                }
                                QuietButton(
                                    enabled = !blocked,
                                    onClick = {
                                        message = ""
                                        context.startActivity(
                                            Intent(Intent.ACTION_DELETE, "package:$id".toUri())
                                        )
                                    },
                                ) {
                                    Text("移除")
                                }
                            }
                        }
                    }
                }
                editing?.let { profile ->
                    val saved by
                        remember(profile) { container.settingsStore.address(profile) }
                            .collectAsState(initial = profile.defaultAddress)
                    var input by remember(profile, saved) { mutableStateOf(saved) }
                    val error = runCatching { profile.normalize(input) }.exceptionOrNull()?.message
                    AlertDialog(
                        onDismissRequest = { editing = null },
                        title = { Text("${profile.label} 连接设置") },
                        text = {
                            Column {
                                Text(profile.model)
                                OutlinedTextField(
                                    input,
                                    { input = it },
                                    singleLine = true,
                                    label = {
                                        Text(
                                            if (profile.kind == AddressKind.DESCRIPTION)
                                                "IP 或设备描述地址"
                                            else "设备地址"
                                        )
                                    },
                                    isError = error != null,
                                )
                                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                                QuietButton(onClick = { input = "" }) {
                                    Text("恢复默认 ${profile.defaultAddress}")
                                }
                            }
                        },
                        confirmButton = {
                            PrimaryButton(
                                enabled = error == null && !blocked,
                                onClick = {
                                    val value = input
                                    perform {
                                        container.settingsStore.setAddress(profile, value)
                                        if (container.sessions.active.value?.source?.adapter == profile.plugin)
                                            container.disconnect()
                                        message = "${profile.label} 设置已保存"
                                        editing = null
                                    }
                                },
                            ) {
                                Text("保存")
                            }
                        },
                        dismissButton = { QuietButton(onClick = { editing = null }) { Text("取消") } },
                    )
                }
                val available = bundled.filterNot { (id, _) -> PREFIX + id in inventory.installed }
                if (available.isNotEmpty()) {
                    HorizontalDivider()
                    Section("可离线安装")
                }
                for ((id, label) in available) {
                    SecondaryButton(
                        enabled = !blocked,
                        onClick = {
                            perform {
                                staged =
                                    withContext(Dispatchers.IO) {
                                        context.assets.open("plugins/$id.apk").use {
                                            manager.stage(it)
                                        }
                                    }
                            }
                        },
                    ) {
                        Text("安装 $label")
                    }
                }
            }
            if (updates || current != null) Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (updates) Text(
                        "影渡 CamFerry · 构建 ${inventory.host.version}",
                        style = MaterialTheme.typography.titleLarge,
                    )
                    if (updates) {
                        val channel =
                            androidx.compose.ui.res.stringResource(
                                com.kitsch.gx85sync.R.string.catalog_channel
                            )
                        Text("更新通道 · " + if (channel == "stable") "稳定版" else "测试版 $channel")
                    }
                    current?.let { job ->
                        when {
                            job.failure != null -> {
                                Text(job.failure, color = MaterialTheme.colorScheme.error)
                                PrimaryButton(onClick = { installer.start(job.release) }) {
                                    Text("重试下载")
                                }
                            }
                            job.ready != null -> Text("安装包已验证")
                            else -> {
                                Text("正在下载 " + (job.percent?.let { "$it%" } ?: ""))
                                if (job.percent != null)
                                    LinearProgressIndicator(
                                        progress = { job.percent / 100f },
                                        modifier = Modifier.fillMaxWidth(),
                                    )
                                else LinearProgressIndicator(Modifier.fillMaxWidth())
                            }
                        }
                    }
                }
            }
            HorizontalDivider()
            if (!updates) {
                Section("在线插件目录")
                Text("手动同步可查找新插件和更新，需要连接互联网。")
            }
            if (updates) {
                Text("更新来源", style = MaterialTheme.typography.titleMedium)
                Text(manager.repository, style = MaterialTheme.typography.bodyMedium)
                Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                    Text("启动时自动检查更新（每天一次）", Modifier.weight(1f))
                    Switch(
                        automatic,
                        { value ->
                            perform {
                                withContext(Dispatchers.IO) { manager.automatic(value) }
                                automatic = value
                            }
                        },
                        enabled = !blocked,
                    )
                }
            }
            ActionGroup {
                PrimaryButton(
                    enabled = !syncing && !link.connected,
                    onClick = { refresh() },
                ) {
                    Text(if (syncing) "同步中…" else if (updates) "检查更新" else "同步插件")
                }
                QuietButton(
                    enabled = !blocked && transfer?.ready == null,
                    onClick = { picker.launch(arrayOf("*/*")) },
                ) {
                    Text("选择本地 APK")
                }
            }
            if (syncing) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (link.connected) Text("已连接相机 Wi-Fi，暂缓联网检查。断开后可继续检查。")
            else if (syncStatus.isNotBlank()) Text(syncStatus)
            if (updates) Section("应用与插件更新")
            for (item in localUpdates) {
                val id = item.packageId.removePrefix(PREFIX)
                PrimaryButton(
                    enabled = !blocked && transfer == null,
                    onClick = {
                        perform {
                            staged = withContext(Dispatchers.IO) {
                                context.assets.open("plugins/$id.apk").use { manager.stage(it) }
                            }
                        }
                    },
                ) { Text("更新 ${item.productName()} 插件至 ${item.releaseLabel()}（离线）") }
            }
            releases
                .filter { release ->
                    val item = release.component
                    item !in localUpdates && (if (updates) item.isHost || item in pending else !item.isHost)
                }
                .forEach { release ->
                    val decision = inventory.plan(release.component)
                    val title =
                        if (release.component.isHost) "影渡"
                        else release.component.packageId.substringAfterLast('.')
                    Text("$title · ${release.component.releaseLabel()}")
                    if (release.notes.isNotBlank()) Text(release.notes)
                    PrimaryButton(
                        enabled =
                            !blocked &&
                                (transfer == null || transfer?.failure != null) &&
                                !link.connected && decision in ComponentManager.installable,
                        onClick = { runDownload { installer.start(release) } },
                    ) {
                        Text(decision.title)
                    }
                }
            staged?.let { apk ->
                val decision = inventory.plan(apk.component)
                val name = if (apk.component.isHost) "影渡" else
                    bundled.firstOrNull { PREFIX + it.first == apk.component.packageId }?.second
                        ?: apk.component.packageId.substringAfterLast('.')
                val product = if (apk.component.isHost) name else "$name 插件"
                val label = listOfNotNull(product, apk.versionName).joinToString(" · ")
                val canInstall = decision in ComponentManager.installable
                val needsPermission = canInstall && !context.packageManager.canRequestPackageInstalls()
                AlertDialog(
                    onDismissRequest = { closeStage() },
                    title = { Text(when (decision) {
                        Decision.INSTALL -> "安装 $label"
                        Decision.UPDATE, Decision.UPGRADE -> "更新 $label"
                        else -> decision.title
                    }) },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (canInstall) Text(
                                if (needsPermission) "在系统设置中允许影渡安装应用，再返回这里继续安装。"
                                else "请在接下来的系统安装界面确认安装。"
                            )
                            if (!canInstall) Text(label)
                            if (message.isNotBlank()) Text(message)
                        }
                    },
                    confirmButton = {
                        PrimaryButton(
                            enabled = !blocked && decision in ComponentManager.installable,
                            onClick = {
                                perform {
                                    if (!context.packageManager.canRequestPackageInstalls()) {
                                        context.startActivity(
                                            Intent(
                                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                "package:${context.packageName}".toUri(),
                                            )
                                        )
                                    } else
                                        context.startActivity(
                                            manager.installIntent(apk, downloads.busy)
                                        )
                                }
                            },
                        ) {
                            Text(if (needsPermission) "去系统设置" else "继续安装")
                        }
                    },
                    dismissButton = { QuietButton(onClick = { closeStage() }) { Text("关闭") } },
                )
            }
        }
    }
}
