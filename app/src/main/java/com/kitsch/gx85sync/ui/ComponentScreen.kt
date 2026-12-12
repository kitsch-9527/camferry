package com.kitsch.gx85sync.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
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
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import camferry.*
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.DownloadKey
import com.kitsch.gx85sync.platform.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ComponentScreen(container: AppContainer, onOpenGallery: () -> Unit, back: () -> Unit) {
    val manager = container.components
    val context = LocalContext.current
    val owner = LocalLifecycleOwner.current
    val scope = rememberCoroutineScope()
    val download = rememberDownloadAction()
    val downloads = container.downloadRepository
    val queue by downloads.queue.collectAsState()
    val states by downloads.states.collectAsState()
    var inventory by remember { mutableStateOf(manager.inventory()) }
    var repo by remember { mutableStateOf(manager.repository) }
    var automatic by remember { mutableStateOf(manager.automatic) }
    var releases by remember { mutableStateOf(emptyList<Release>()) }
    var staged by remember { mutableStateOf<Staged?>(null) }
    var loading by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var session by remember { mutableStateOf<Session?>(null) }
    var editing by remember { mutableStateOf<ConnectionProfile?>(null) }
    var page by remember { mutableStateOf<Page?>(null) }
    var folder by remember { mutableStateOf("") }
    var activating by remember { mutableStateOf<String?>(null) }
    val blocked = activating != null || loading || queue.running || queue.remaining > 0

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
        container.cameraRepository.disconnect()
        page = null
        folder = ""
        val remote = ProviderAdapter(id, context.contentResolver, manager, context)
        val connected = withContext(Dispatchers.IO) {
            val profile = manager.profile(id)
            remote.connect(container.settingsStore.address(profile).first())
        }
        session = connected
        downloads.recover(connected)
        folder = ""
        page = withContext(Dispatchers.IO) { connected.list("", null, 30) }
    }
    val activate = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val id = activating
        activating = null
        if (id != null && result.resultCode == android.app.Activity.RESULT_OK) connectPlugin(id)
        else message = "协议启动已取消"
    }
    fun refresh(force: Boolean) = perform {
        releases = withContext(Dispatchers.IO) { manager.catalog(repo.trim(), force) }
        if (releases.isEmpty()) message = "目录中暂时没有组件"
    }
    fun browse(active: Session, path: String, cursor: Cursor? = null) = perform {
        page = withContext(Dispatchers.IO) { active.list(path, cursor, 30) }
        folder = path
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) perform {
            staged = withContext(Dispatchers.IO) {
                requireNotNull(context.contentResolver.openInputStream(uri)).use { manager.stage(it) }
            }
        }
    }
    val legacyStorage = arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
    var awaitingStorage by remember { mutableStateOf<Pair<Session,List<Asset>>?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { grants ->
        val pending = awaitingStorage
        awaitingStorage = null
        if (legacyStorage.any { grants[it] != true }) message = "保存照片需要存储权限"
        else if (pending != null && pending.first === session) {
            message = ""
            downloads.enqueueAssets(pending.first,pending.second)
        }
    }
    fun importAssets(active: Session, assets: List<Asset>) {
        message = ""
        if (Build.VERSION.SDK_INT < 29 && legacyStorage.any {
                context.checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }) {
            awaitingStorage = active to assets
            permission.launch(legacyStorage)
        } else download { downloads.enqueueAssets(active,assets) }
    }
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val previous = inventory
                inventory = manager.inventory()
                if ((previous.installed.keys - inventory.installed.keys).isNotEmpty()) message = "协议已删除"
                staged?.let { if (inventory.plan(it.component) == Decision.CURRENT) {
                    it.file.delete()
                    staged = null
                    message = "安装完成"
                } }
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose {
            owner.lifecycle.removeObserver(observer)
            session?.let { active -> container.releaseAfterTransfers(active) }
        }
    }
    LaunchedEffect(Unit) {
        if (automatic && repo.isNotBlank()) refresh(false)
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text("应用与协议") }, navigationIcon = {
            TextButton(onClick = back) { Text("返回") }
        })
    }) { insets ->
        Column(Modifier.padding(insets).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth())
            if (message.isNotBlank()) Text(message)
            val active = session
            if (active != null) {
                Text(active.origin.display, style = MaterialTheme.typography.titleMedium)
                if (active.identityScope == IdentityScope.SESSION) Text("存储卡身份未确认，仅本次连接内去重")
                Row {
                    TextButton(onClick = onOpenGallery) { Text("本地相册") }
                    TextButton(onClick = { browse(active, "") }, enabled = !blocked) { Text("根目录") }
                    TextButton(enabled = !blocked, onClick = {
                        container.releaseAfterTransfers(active)
                        session = null
                        page = null
                    }) { Text("断开") }
                }
                page?.folders?.forEach { entry ->
                    OutlinedButton(onClick = { browse(active, entry.id) }, enabled = !blocked) { Text(entry.title) }
                }
                val batch = page?.media.orEmpty().flatMap { it.importable() }.distinctBy { it.key }
                if (batch.size > 1) {
                    if (batch.any { it.role != Role.ORIGINAL }) Text("本页包含未经原件验证的相机 JPEG")
                    Button(enabled = !blocked, onClick = { importAssets(active,batch) }) {
                        Text("导入本页 ${batch.size} 个文件")
                    }
                }
                page?.media?.forEach { item ->
                    Text(item.title)
                    val available = item.importable()
                    if (available.isEmpty()) Text("暂无可导入的原件")
                    available.forEach { asset ->
                        val state = states[DownloadKey(asset.key.digest(),
                            com.kitsch.gx85sync.protocol.DownloadFileType.valueOf(asset.deliveredFormat))]
                        Button(enabled = !blocked, onClick = { importAssets(active,listOf(asset)) }) {
                            Text(if (asset.role != Role.ORIGINAL) "导入相机 JPEG（来源未核实）" else "导入 ${asset.deliveredFormat}")
                        }
                        state?.let { Text(it.error ?: if (it.uri != null) "已保存" else "正在导入") }
                    }
                }
                page?.next?.let { next ->
                    Button(enabled = !blocked, onClick = { browse(active, folder, next) }) { Text("下一页") }
                }
                return@Column
            }

            Text("CamFerry · 构建 ${inventory.host.version}", style = MaterialTheme.typography.titleLarge)
            Text("已安装协议")
            val plugins = inventory.installed.values.filterNot { it.isHost }
            plugins.forEach { plugin ->
                val id = plugin.packageId
                val enabled = id !in inventory.disabled
                val profile = remember(plugin) { manager.profile(id) }
                val address by remember(profile) { container.settingsStore.address(profile) }
                    .collectAsState(initial = profile.defaultAddress)
                val experimental = if (id == PREFIX+"sony" || id == PREFIX+"ezshare") " · 实验" else ""
                Text("${profile.label}$experimental · 构建 ${plugin.version}")
                if (profile.kind != AddressKind.NONE) {
                    TextButton(enabled = !blocked, onClick = { editing = profile }) {
                        Text("连接设置 · ${address.ifBlank { "默认地址" }}")
                    }
                }
                Row {
                    Button(enabled = !blocked && inventory.enabled(id), onClick = {
                        if (id == com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN) {
                            scope.launch {
                                container.settingsStore.selectPlugin(id)
                                back()
                            }
                            return@Button
                        }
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
                    }) { Text(if (id == com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN) "返回后在首页检测" else "连接") }
                    TextButton(enabled = !blocked, onClick = {
                        perform {
                            if (enabled && id == com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN) {
                                container.cameraRepository.disconnect()
                            }
                            withContext(Dispatchers.IO) { manager.enable(id, !enabled) }
                            inventory = manager.inventory()
                        }
                    }) { Text(if (enabled) "停用" else "启用") }
                    TextButton(enabled = !blocked, onClick = {
                        message = ""
                        context.startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$id")))
                    }) { Text("删除协议") }
                }
            }
            editing?.let { profile ->
                val saved by remember(profile) { container.settingsStore.address(profile) }
                    .collectAsState(initial = profile.defaultAddress)
                var input by remember(profile, saved) { mutableStateOf(saved) }
                val error = runCatching { profile.normalize(input) }.exceptionOrNull()?.message
                AlertDialog(onDismissRequest = { editing = null },
                    title = { Text("${profile.label} 连接设置") },
                    text = {
                        Column {
                            Text(profile.model)
                            OutlinedTextField(input, { input = it }, singleLine = true,
                                label = { Text(if (profile.kind == AddressKind.DESCRIPTION) "IP 或设备描述地址" else "设备地址") },
                                isError = error != null)
                            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                            TextButton(onClick = { input = "" }) { Text("恢复默认 ${profile.defaultAddress}") }
                        }
                    },
                    confirmButton = {
                        Button(enabled = error == null && !blocked, onClick = {
                            val value = input
                            perform {
                                container.settingsStore.setAddress(profile, value)
                                editing = null
                            }
                        }) { Text("保存") }
                    },
                    dismissButton = { TextButton(onClick = { editing = null }) { Text("取消") } })
            }
            HorizontalDivider()
            Text("更新来源", style = MaterialTheme.typography.titleMedium)
            OutlinedTextField(repo, { repo = it; releases = emptyList() }, singleLine = true,
                label = { Text("GitHub 用户名/仓库名") }, enabled = !loading)
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("打开此页时每天检查一次", Modifier.weight(1f))
                Switch(automatic, { value ->
                    perform {
                        withContext(Dispatchers.IO) { manager.automatic(value) }
                        automatic = value
                    }
                }, enabled = !blocked)
            }
            Row {
                Button(enabled = !blocked && repo.isNotBlank(), onClick = { refresh(true) }) { Text("检查更新") }
                TextButton(enabled = !blocked, onClick = { picker.launch(arrayOf("*/*")) }) { Text("选择本地 APK") }
            }
            releases.forEach { release ->
                val decision = inventory.plan(release.component)
                val title = if (release.component.isHost) "CamFerry" else release.component.packageId.substringAfterLast('.')
                Text("$title · 构建 ${release.component.version}")
                Button(enabled = !blocked && decision in ComponentManager.installable, onClick = {
                    perform { staged = withContext(Dispatchers.IO) { manager.download(release) } }
                }) { Text(decision.title) }
            }
            staged?.let { apk ->
                val decision = inventory.plan(apk.component)
                AlertDialog(onDismissRequest = { staged = null; apk.file.delete() },
                    title = { Text(decision.title) },
                    text = { Text("${apk.component.packageId}\n构建 ${apk.component.version}\n${message}") },
                    confirmButton = {
                        Button(enabled = !blocked && decision in ComponentManager.installable, onClick = {
                            perform {
                                if (!context.packageManager.canRequestPackageInstalls()) {
                                    context.startActivity(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                        Uri.parse("package:${context.packageName}")))
                                } else context.startActivity(manager.installIntent(apk, downloads.busy))
                            }
                        }) { Text("继续安装") }
                    }, dismissButton = {
                        TextButton(onClick = { staged = null; apk.file.delete() }) { Text("关闭") }
                    })
            }
        }
    }
}
