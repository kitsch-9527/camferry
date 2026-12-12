package com.kitsch.gx85sync.ui.settings

import coil.imageLoader
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(container: AppContainer, onBack: () -> Unit, storage: Boolean) {
    val context = LocalContext.current
    val downloadFormat by
        container.settingsStore.downloadFormat.collectAsState(initial = DownloadFormat.JPG)
    val rawTreeUri by container.settingsStore.rawTreeUri.collectAsState(initial = null)
    var message by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    val pickRawDirLauncher =
        rememberLauncherForActivityResult(contract = ActivityResultContracts.OpenDocumentTree()) {
            uri ->
            if (uri != null) {
                val flags =
                    Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
                runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                    .onFailure {
                        message = "无法保留目录权限，请重新选择可写目录。"
                        return@rememberLauncherForActivityResult
                    }
                scope.launch {
                    container.settingsStore.setRawTreeUri(uri.toString())
                    container.downloadRepository.clearRawStates()
                    message = "已设置 RAW 下载目录：${SettingsStore.formatTreeUriPath(uri.toString())}"
                }
            }
        }


    val queue by container.downloadRepository.queue.collectAsState()
    var reset by remember { mutableStateOf(false) }
    if (reset)
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { reset = false },
            title = { Text("恢复默认目录？") },
            text = { Text("已导入的 RAW 文件将保留在原目录。") },
            confirmButton = {
                PrimaryButton(
                    enabled = !queue.running,
                    onClick = {
                        reset = false
                        scope.launch {
                            container.settingsStore.setRawTreeUri(null)
                            container.downloadRepository.clearRawStates()
                            message = "RAW 保存位置已恢复默认"
                        }
                    },
                ) {
                    Text("恢复默认")
                }
            },
            dismissButton = { QuietButton(onClick = { reset = false }) { Text("取消") } },
        )
    var confirm by remember { mutableStateOf(false) }
    Scaffold(topBar = { SubBar(if (storage) "导入与存储" else "连接设置", onBack) }) { padding ->
        Column(
            modifier =
                Modifier.padding(padding).verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (!storage) {
                val id by container.settingsStore.selectedPlugin.collectAsState("")
                val profile = remember(id) { if (id.isBlank()) null else runCatching { container.components.profile(id) }.getOrNull() }
                val session by container.sessions.active.collectAsState()
                val idle = !queue.running && queue.remaining == 0
                if (profile == null) Text("请先在插件管理中选用设备协议")
                else {
                    Text(profile.label, style = MaterialTheme.typography.titleMedium)
                    if (profile.kind != camferry.AddressKind.NONE) {
                        val saved by remember(profile) { container.settingsStore.address(profile) }
                            .collectAsState(profile.defaultAddress)
                        var input by remember(profile, saved) { mutableStateOf(saved) }
                        OutlinedTextField(value = input, onValueChange = { input = it },
                            label = { Text("设备地址") }, singleLine = true)
                        PrimaryButton(enabled = idle, onClick = {
                            scope.launch {
                                runCatching { container.settingsStore.setAddress(profile, input) }
                                    .onSuccess { container.disconnect(); message = "地址已保存，请重新连接" }
                                    .onFailure { message = it.message }
                            }
                        }) { Text("保存地址") }
                        SecondaryButton(onClick = { input = profile.defaultAddress }) { Text("恢复默认") }
                    }
                    profile.switches.forEach { control ->
                        val checked by remember(profile, control.key) {
                            container.settingsStore.option(profile, control.key)
                        }.collectAsState(control.default)
                        Text(control.label)
                        Switch(checked = checked, enabled = idle, onCheckedChange = { value ->
                            scope.launch {
                                container.settingsStore.setOption(profile, value, control.key)
                                container.disconnect()
                            }
                        })
                    }
                }
                SecondaryButton(enabled = idle && session != null, onClick = { container.disconnect() }) {
                    Text("断开设备连接")
                }
            } else {
                PhotoCacheSettings(container, queue.running || queue.remaining > 0)
                Text("JPG · 系统相册", style = MaterialTheme.typography.titleMedium)
                Text("Pictures/GX85Sync")
                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("默认导入格式", style = MaterialTheme.typography.titleMedium)
                        androidx.compose.foundation.layout.FlowRow(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            DownloadFormat.entries.forEach { format ->
                                FilterChip(
                                    selected = downloadFormat == format,
                                    onClick = {
                                        scope.launch {
                                            container.settingsStore.setDownloadFormat(format)
                                        }
                                    },
                                    label = { Text(format.label) },
                                )
                            }
                        }
                        Text(
                            "导入时可单独更改格式，不影响这里的默认设置。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("RAW 保存位置", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = SettingsStore.formatTreeUriPath(rawTreeUri),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            "可自由指定手机上的任意文件夹保存 RAW 文件；未指定时默认写入 Pictures/GX85Sync（若系统相册不支持则自动回退到 Download/GX85Sync）。JPG 仍固定保存到系统相册 Pictures/GX85Sync。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        ActionGroup {
                            PrimaryButton(
                                enabled = !queue.running,
                                onClick = { pickRawDirLauncher.launch(rawTreeUri?.toUri()) },
                            ) {
                                Text("选择目录")
                            }
                            SecondaryButton(
                                onClick = { reset = true },
                                enabled = !queue.running && rawTreeUri != null,
                            ) {
                                Text("恢复默认")
                            }
                        }
                    }
                }

                Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
                    Column(
                        modifier = Modifier.padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("导入记录", style = MaterialTheme.typography.titleMedium)
                        Text(
                            "用于跳过已导入的 JPG / RAW 照片，不删除相册里的文件。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        SecondaryButton(
                            onClick = { confirm = true },
                            enabled = !container.downloadRepository.busy,
                        ) {
                            Text("清除导入记录")
                        }
                        if (confirm)
                            androidx.compose.material3.AlertDialog(
                                onDismissRequest = { confirm = false },
                                title = { Text("清除导入记录？") },
                                text = { Text("已保存的照片会保留。") },
                                confirmButton = {
                                    PrimaryButton(
                                        onClick = {
                                            confirm = false
                                            scope.launch {
                                                container.settingsStore.clearDownloadedIds()
                                                container.downloadRepository.clearSaved()
                                                message = "已清除导入记录"
                                            }
                                        }
                                    ) {
                                        Text("清除")
                                    }
                                },
                                dismissButton = {
                                    QuietButton(onClick = { confirm = false }) { Text("取消") }
                                },
                            )
                    }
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

@Composable
private fun PhotoCacheSettings(container: AppContainer, busy: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cache = container.photoCache
    var usage by remember { mutableStateOf("正在计算…") }
    var clearing by remember { mutableStateOf(false) }
    var result by remember { mutableStateOf("") }
    suspend fun measure() {
        usage = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            fun size(bytes: Long) = android.text.format.Formatter.formatShortFileSize(context, bytes)
            "已使用 ${size(cache.used())} · 上限 ${size(cache.limit())}"
        }
    }
    LaunchedEffect(cache) { measure() }
    Card(Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("照片缓存", style = MaterialTheme.typography.titleMedium)
            Text(usage)
            Text("应用冷启动时自动清空照片缓存。空间不足时优先清理最久未查看的文件。清理不会删除已导入的照片或导入记录。",
                style = MaterialTheme.typography.bodySmall)
            SecondaryButton(enabled = !busy && !clearing, onClick = {
                clearing = true
                result = ""
                scope.launch {
                    try {
                        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                            cache.clear()
                        }
                        context.imageLoader.memoryCache?.clear()
                        result = "已清理照片缓存"
                    } catch (error: java.io.IOException) {
                        result = "部分缓存未能清理，请稍后重试"
                    } finally {
                        clearing = false
                        measure()
                    }
                }
            }) { Text(if (clearing) "正在清理…" else "清理缓存") }
            if (result.isNotBlank()) Text(result, style = MaterialTheme.typography.bodySmall)
        }
    }
}
