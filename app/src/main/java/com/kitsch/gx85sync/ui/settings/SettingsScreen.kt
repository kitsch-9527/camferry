package com.kitsch.gx85sync.ui.settings

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.core.HostDefaults
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenLog: () -> Unit,
    onComponents: () -> Unit,
) {
    val context = LocalContext.current
    val savedIp by container.settingsStore.cameraIp.collectAsState(initial = HostDefaults.CAMERA_IP)
    val useAccCtrl by container.settingsStore.useAccCtrl.collectAsState(initial = true)
    val downloadFormat by container.settingsStore.downloadFormat.collectAsState(initial = DownloadFormat.JPG)
    val rawTreeUri by container.settingsStore.rawTreeUri.collectAsState(initial = null)
    var ip by remember { mutableStateOf(savedIp) }
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val pickRawDirLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .onFailure { AppLog.w("Settings", "持久化目录权限失败: ${it.message}") }
            scope.launch {
                container.settingsStore.setRawTreeUri(uri.toString())
                container.downloadRepository.clearRawStates()
                message = "已设置 RAW 下载目录：${SettingsStore.formatTreeUriPath(uri.toString())}"
            }
        }
    }

    LaunchedEffect(savedIp) {
        ip = savedIp
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("设置") },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                },
                actions = {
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
            OutlinedButton(onClick = onComponents, modifier = Modifier.fillMaxWidth()) {
                Text("应用与协议 · 检查更新")
            }
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text("GX85 相机地址", style = MaterialTheme.typography.titleMedium)
                    OutlinedTextField(
                        value = ip,
                        onValueChange = { ip = it },
                        label = { Text("相机 IP") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Uri,
                            imeAction = ImeAction.Done,
                        ),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        "GX85 直连模式默认是 192.168.54.1。只有当相机通过路由器连接时才需要改。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                scope.launch {
                                    val failure = runCatching { container.settingsStore.setCameraIp(ip) }.exceptionOrNull()
                                    if (failure != null) {
                                        android.widget.Toast.makeText(context, failure.message, android.widget.Toast.LENGTH_SHORT).show()
                                        return@launch
                                    }
                                    onBack()
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("保存并返回")
                        }
                        OutlinedButton(
                            onClick = { ip = HostDefaults.CAMERA_IP },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("恢复默认")
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text("GX85 官方 App 模式（accctrl）", style = MaterialTheme.typography.titleMedium)
                            Text(
                                "向相机发送 accctrl 请求，模拟官方 Image App。相机会弹“接受远程控制”，按允许/OK。若相机在 Playback on TV 模式，可以关闭。",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(
                            checked = useAccCtrl,
                            onCheckedChange = { enabled ->
                                scope.launch { container.settingsStore.setUseAccCtrl(enabled) }
                            },
                        )
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("GX85 默认下载格式", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        DownloadFormat.entries.forEach { format ->
                            FilterChip(
                                selected = downloadFormat == format,
                                onClick = {
                                    scope.launch { container.settingsStore.setDownloadFormat(format) }
                                },
                                label = { Text(format.label) },
                            )
                        }
                    }
                    Text(
                        "支持直接下载 GX85 的 RW2 原始 RAW（单张约 18–20 MB）。在相册页也可以随时切换。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("GX85 RAW (RW2) 下载路径", style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = SettingsStore.formatTreeUriPath(rawTreeUri),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        "可自由指定手机上的任意文件夹保存 .RW2 文件；未指定时默认写入 Pictures/GX85Sync（若系统相册不支持则自动回退到 Download/GX85Sync）。JPG 仍固定保存到系统相册 Pictures/GX85Sync。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Button(
                            onClick = {
                                pickRawDirLauncher.launch(rawTreeUri?.let { Uri.parse(it) })
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("选择目录")
                        }
                        OutlinedButton(
                            onClick = {
                                scope.launch {
                                    container.settingsStore.setRawTreeUri(null)
                                    container.downloadRepository.clearRawStates()
                                    message = "RAW 下载路径已恢复默认"
                                }
                            },
                            enabled = rawTreeUri != null,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("恢复默认")
                        }
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("下载记录", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "用于跳过已下载的 JPG / RW2 照片，不删除相册里的文件。",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.settingsStore.clearDownloadedIds()
                                message = "已清除下载记录（照片文件保留）"
                            }
                        },
                    ) {
                        Text("清除已下载记录")
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text("调试", style = MaterialTheme.typography.titleMedium)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        OutlinedButton(
                            onClick = onOpenLog,
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("查看日志")
                        }
                        OutlinedButton(
                            onClick = { AppLog.clear() },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text("清空日志")
                        }
                    }
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                container.cameraRepository.releaseSession()
                                message = "已释放相机 accctrl 会话"
                            }
                        },
                    ) {
                        Text("释放相机访问")
                    }
                }
            }

            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Text("协议说明", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "发现：单播 M-SEARCH -> 192.168.54.1:1900，优先使用 SSDP LOCATION；失败时回退 /<MAC>/Server0/ddd 和 /Lumix/Server0/ddd。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "相册：60606 /Server0/CDS_control，必须带 pana:X_FromCP=LumixLink2.0；相机在 rec 模式返回 701。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    Text(
                        "下载：直接使用 DIDL 里的 <res> URL（通常 50001），支持 CAM_* 的 JPG 与 CAM_RAW 的 RW2；UNKNOWN_DATA 是其他相机照片，会 404。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }

            if (message != null) {
                Text(
                    text = message.orEmpty(),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
