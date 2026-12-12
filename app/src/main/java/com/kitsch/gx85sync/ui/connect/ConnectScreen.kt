package com.kitsch.gx85sync.ui.connect

import android.Manifest
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.compose.runtime.rememberCoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import camferry.Decision
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.ActivityResultLauncher
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.data.SessionPhase
import com.kitsch.gx85sync.data.SessionStatus
import com.kitsch.gx85sync.ui.AppViewModelFactory
import com.kitsch.gx85sync.ui.components.ErrorCard
import com.kitsch.gx85sync.ui.components.InfoRow
import com.kitsch.gx85sync.ui.components.LogPreview

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ConnectScreen(
    container: AppContainer,
    onOpenAlbum: () -> Unit,
    onOpenGallery: () -> Unit,
    onOpenSettings: () -> Unit,
    onComponents: () -> Unit,
    onOpenLog: () -> Unit,
    viewModel: ConnectViewModel = viewModel(factory = AppViewModelFactory(container)),
) {
    val state by viewModel.state.collectAsState()
    val logs by AppLog.lines.collectAsState()
    val context = LocalContext.current
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { }
    LaunchedEffect(Unit) {
        requestOptionalPermissions(context, permissionLauncher)
    }

    val activation = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        if (it.resultCode == android.app.Activity.RESULT_OK) viewModel.refresh()
    }
    fun detect() {
        val id = com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN
        if (!container.components.inventory().enabled(id)) {
            onComponents()
            return
        }
        val intent = android.content.Intent("dev.camferry.ACTIVATE").setPackage(id)
        if (intent.resolveActivity(context.packageManager) != null) activation.launch(intent)
        else viewModel.refresh()
    }
    var notices by remember { mutableStateOf(emptyList<String>()) }
    val scope = rememberCoroutineScope()
    LifecycleResumeEffect(Unit) {
        val job = scope.launch {
            val manager = container.components
            if (manager.automatic) {
                notices = withContext(Dispatchers.IO) {
                    runCatching {
                        val inventory = manager.inventory()
                        manager.catalog(manager.repository, false).mapNotNull { release ->
                            val component = release.component
                            val name = component.packageId.substringAfterLast('.')
                            when (inventory.plan(component)) {
                                Decision.UPGRADE -> "发现新版本 · CamFerry 构建 ${component.version}"
                                Decision.INSTALL -> "发现新协议 · $name"
                                Decision.UPDATE -> "协议可更新 · $name"
                                else -> null
                            }
                        }
                    }.getOrDefault(emptyList())
                }
            } else notices = emptyList()
        }
        onPauseOrDispose { job.cancel() }
    }

    val storageLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions(),
    ) { grants ->
        if (grants.values.all { it } && grants.isNotEmpty()) {
            if (Manifest.permission.WRITE_EXTERNAL_STORAGE in grants) onOpenAlbum() else onOpenGallery()
        } else {
            android.widget.Toast.makeText(context, "请在系统设置中允许存储权限后重试", android.widget.Toast.LENGTH_LONG).show()
        }
    }
    fun openPhotos(importing: Boolean) {
        val permission = if (importing) Manifest.permission.WRITE_EXTERNAL_STORAGE
            else Manifest.permission.READ_EXTERNAL_STORAGE
        if (Build.VERSION.SDK_INT < 29 &&
            ContextCompat.checkSelfPermission(context, permission) != PackageManager.PERMISSION_GRANTED
        ) {
            storageLauncher.launch(arrayOf(permission))
        } else if (importing) {
            onOpenAlbum()
        } else {
            onOpenGallery()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("CamFerry") },
                actions = {
                    TextButton(onClick = { openPhotos(false) }) { Text("本地相册") }
                    TextButton(onClick = onOpenSettings) { Text("设置") }
                    TextButton(onClick = onOpenLog) { Text("日志") }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            notices.forEach { notice ->
                OutlinedButton(onClick = onComponents, modifier = Modifier.fillMaxWidth()) { Text(notice) }
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("相机连接", style = MaterialTheme.typography.titleMedium)
                    val status = when {
                        state.loading -> "检测中…"
                        state.camera != null -> "已连接"
                        else -> "未连接"
                    }
                    InfoRow("状态", status)
                    InfoRow("Wi-Fi", state.network.ssid ?: if (state.network.connected) "已连接（名称不可用）" else "未连接相机网络")
                    InfoRow("手机 IP", state.network.phoneIp ?: "-")
                    InfoRow("相机 IP", state.cameraIp)
                    InfoRow("相机型号", state.camera?.displayName ?: "-")
                    InfoRow("固件", state.camera?.firmware ?: "-")
                    InfoRow("类别", state.camera?.camCategory ?: "-")

                }
            }

            if (state.error != null) {
                ErrorCard(
                    message = state.error.orEmpty(),
                    onRetry = ::detect,
                )
            }

            if (state.session.phase != SessionPhase.IDLE) {
                SessionCard(
                    status = state.session,
                    onRetry = ::detect,
                )
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("使用步骤", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "1. 手机 Wi-Fi 连接 GX85-xxxx（无外网是正常的）",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "2. 相机按播放键（▶）进入回放，否则相册会返回 701",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "3. 点“检测相机”，成功后进入相册",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text(
                        "首次连接会模拟官方 App 的 accctrl 握手；相机屏幕若提示“接受远程控制”，请按“允许/OK”。如果相机在 Playback on TV 模式，可以关闭 accctrl。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "提示：其他相机拍摄的照片会被相机标记为 UNKNOWN_DATA，Wi-Fi 下载会 404；这类照片请用读卡器。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Button(
                    onClick = ::detect,
                    enabled = !state.loading,
                    modifier = Modifier.weight(1f),
                ) {
                    Text(if (state.loading) "检测中…" else "检测相机")
                }
                OutlinedButton(
                    onClick = viewModel::openWifiSettings,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("打开 Wi-Fi 设置")
                }
            }

            if (state.camera != null) {
                OutlinedButton(
                    onClick = viewModel::disconnect,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text("断开相机（释放 accctrl）")
                }
            }

            Button(
                onClick = { openPhotos(true) },
                enabled = state.canOpenAlbum,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text("进入相册")
            }

            LogPreview(
                lines = logs,
                onOpenLog = onOpenLog,
            )
        }
    }
}

@Composable
private fun SessionCard(
    status: SessionStatus,
    onRetry: () -> Unit,
) {
    val isError = status.phase == SessionPhase.FAILED
    val isProgress = status.phase == SessionPhase.REQUESTING ||
        status.phase == SessionPhase.WAITING_CONFIRM
    val container = if (isError) {
        MaterialTheme.colorScheme.errorContainer
    } else {
        MaterialTheme.colorScheme.secondaryContainer
    }
    val content = if (isError) {
        MaterialTheme.colorScheme.onErrorContainer
    } else {
        MaterialTheme.colorScheme.onSecondaryContainer
    }
    val title = when (status.phase) {
        SessionPhase.REQUESTING -> "正在请求相机访问权限…"
        SessionPhase.WAITING_CONFIRM -> "等待相机确认"
        SessionPhase.READY -> "官方 App 模式已连接"
        SessionPhase.SKIPPED -> "按 DLNA 模式继续"
        SessionPhase.FAILED -> "访问权限失败"
        SessionPhase.IDLE -> return
    }
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = container),
        shape = RoundedCornerShape(16.dp),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                color = content,
            )
            Text(
                text = status.message,
                style = MaterialTheme.typography.bodyMedium,
                color = content,
            )
            if (status.usecase != null) {
                Text(
                    text = "usecase: ${status.usecase}",
                    style = MaterialTheme.typography.bodySmall,
                    color = content,
                )
            }
            if (isProgress) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (isError) {
                Button(onClick = onRetry) {
                    Text("重试")
                }
            }
        }
    }
}

private fun requestOptionalPermissions(
    context: Context,
    launcher: ActivityResultLauncher<Array<String>>,
) {
    val permissions = buildList {
        if (Build.VERSION.SDK_INT >= 33) {
            add(Manifest.permission.NEARBY_WIFI_DEVICES)
            add(Manifest.permission.POST_NOTIFICATIONS)
        } else {
            add(Manifest.permission.ACCESS_COARSE_LOCATION)
            add(Manifest.permission.ACCESS_FINE_LOCATION)
        }
    }
    if (permissions.any {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
    ) {
        launcher.launch(permissions.toTypedArray())
    }
}
