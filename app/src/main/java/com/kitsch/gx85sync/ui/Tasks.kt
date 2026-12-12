package com.kitsch.gx85sync.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.*
import com.kitsch.gx85sync.ui.components.*

@Composable
fun Tasks(container: AppContainer, requested: Long?, consume: () -> Unit) {
    val downloads = container.downloadRepository
    val batches by downloads.batches.collectAsState()
    val go = LocalRoute.current
    var detail by rememberSaveable { mutableStateOf<Long?>(null) }
    var cancel by remember { mutableStateOf<Long?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(requested) {
        if (requested != null) {
            detail = requested.takeIf { it > 0 }
            consume()
        }
    }
    BackHandler(detail != null) { detail = null }
    Scaffold(
        topBar = { if (detail == null) MainBar(2) else SubBar("任务详情") { detail = null } },
        bottomBar = { if (detail == null) Dock(2) },
    ) { pad ->
        Box(Modifier.padding(pad)) {
            val shown = batches.filter { detail == null || it.id == detail }
            if (shown.isEmpty())
                Empty(
                    R.drawable.ic_tasks,
                    if (detail != null) "任务不可用" else "暂无导入任务",
                    "这里显示本次运行期间的导入进度和结果。",
                ) {
                    PrimaryButton(onClick = { go(if (detail == null) "camera" else "gallery") }) {
                        Text(if (detail == null) "前往相机" else "查看已导入")
                    }
                }
            else
                key(detail) {
                    LazyColumn(
                        contentPadding = PaddingValues(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        shown.forEach { batch ->
                            item(key = batch.id) {
                                Card(Modifier.fillMaxWidth()) {
                                    Column(
                                        Modifier.padding(16.dp),
                                        verticalArrangement = Arrangement.spacedBy(10.dp),
                                    ) {
                                        val total = batch.files.size
                                        val current =
                                            batch.states.values.firstOrNull {
                                                it.status == DownloadStatus.DOWNLOADING
                                            }
                                        val fraction =
                                            current
                                                ?.takeIf { it.totalBytes > 0 }
                                                ?.let { it.bytesRead.toFloat() / it.totalBytes }
                                                ?: 0f
                                        val progress =
                                            ((batch.saved +
                                                    batch.failed +
                                                    batch.cancelled +
                                                    fraction) / total)
                                                .coerceIn(0f, 1f)
                                        Text(
                                            when {
                                                batch.active -> "正在导入 · ${(progress*100).toInt()}%"
                                                batch.failed > 0 -> "${batch.failed} 个文件导入失败"
                                                batch.cancelled > 0 -> "已取消"
                                                else -> "导入完成"
                                            },
                                            style = MaterialTheme.typography.titleLarge,
                                        )
                                        Text("已保存 ${batch.saved} / $total 个文件")
                                        if (batch.active)
                                            LinearProgressIndicator(
                                                progress = { progress },
                                                modifier = Modifier.fillMaxWidth(),
                                            )
                                        ActionGroup {
                                            if (detail == null)
                                                QuietButton(onClick = { detail = batch.id }) {
                                                    Text("查看详情")
                                                }
                                            if (batch.active)
                                                QuietButton(onClick = { cancel = batch.id }) {
                                                    Text("取消导入")
                                                }
                                            else if (batch.failed > 0)
                                                PrimaryButton(
                                                    onClick = {
                                                        runCatching {
                                                                downloads.retryFailed(batch.id)
                                                            }
                                                            .onSuccess { detail = null }
                                                            .onFailure { error = it.message }
                                                    }
                                                ) {
                                                    Text("重试失败项")
                                                }
                                            else if (batch.saved > 0)
                                                PrimaryButton(onClick = { go("gallery") }) {
                                                    Text("查看已导入")
                                                }
                                        }
                                    }
                                }
                            }
                            if (detail != null) {
                                item { Section("文件明细") }
                                items(batch.files.keys.toList()) { key ->
                                    val state = batch.states.getValue(key)
                                    ListItem(
                                        content = { Text(batch.files.getValue(key)) },
                                        supportingContent = {
                                            Text(
                                                when (state.status) {
                                                    DownloadStatus.SAVED -> "已保存"
                                                    DownloadStatus.FAILED -> state.error ?: "导入失败"
                                                    DownloadStatus.DOWNLOADING -> "正在导入"
                                                    DownloadStatus.QUEUED -> "等待导入"
                                                    DownloadStatus.CANCELLED -> "已取消"
                                                    DownloadStatus.UNSUPPORTED -> "不可导入"
                                                }
                                            )
                                        },
                                    )
                                }
                            }
                        }
                    }
                }
        }
    }
    cancel?.let { id ->
        AlertDialog(
            onDismissRequest = { cancel = null },
            title = { Text("取消这次导入？") },
            text = { Text("已经保存的文件会保留。") },
            confirmButton = {
                PrimaryButton(
                    onClick = {
                        downloads.cancel(id)
                        cancel = null
                    }
                ) {
                    Text("取消导入")
                }
            },
            dismissButton = { QuietButton(onClick = { cancel = null }) { Text("继续导入") } },
        )
    }
    error?.let {
        AlertDialog(
            onDismissRequest = { error = null },
            title = { Text("无法重试") },
            text = { Text(it) },
            confirmButton = { QuietButton(onClick = { error = null }) { Text("知道了") } },
        )
    }
}
