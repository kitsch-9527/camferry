package com.kitsch.gx85sync.ui.log

import android.content.*
import android.widget.Toast
import androidx.activity.compose.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.core.diagnostic
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.*

@Composable
fun LogScreen(onBack: () -> Unit) {
    val logs by AppLog.lines.collectAsState()
    val recording by AppLog.recording.collectAsState()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var snapshot by remember { mutableStateOf<String?>(null) }
    var clear by remember { mutableStateOf(false) }
    val text = snapshot.orEmpty()
    fun toast(message: String) {
        Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
    }
    val save =
        rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/plain")) {
            uri ->
            if (uri != null && text.isNotEmpty())
                scope.launch {
                    val success =
                        withContext(Dispatchers.IO) {
                            runCatching {
                                    requireNotNull(
                                            context.contentResolver.openOutputStream(uri, "wt")
                                        )
                                        .bufferedWriter()
                                        .use { it.write(text) }
                                }
                                .isSuccess
                        }
                    toast(if (success) "已导出脱敏日志" else "保存失败，请重试")
                }
        }
    fun back() {
        if (snapshot != null) snapshot = null else onBack()
    }
    BackHandler(snapshot != null) { back() }
    Scaffold(topBar = { SubBar(if (snapshot == null) "连接诊断" else "脱敏日志", ::back) }) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (snapshot == null) {
                Card(Modifier.fillMaxWidth()) {
                    Column(
                        Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(
                            if (recording) "正在记录" else "连接日志",
                            style = MaterialTheme.typography.titleLarge,
                        )
                        Text("${logs.size} 条记录 · 记录一次连接问题，再预览要导出的内容。")
                        PrimaryButton(onClick = { AppLog.recording.value = !recording }) {
                            Text(if (recording) "停止记录" else "开始记录")
                        }
                    }
                }
                Option(R.drawable.ic_list, "预览并导出脱敏日志", "仅保留时间、级别、模块和事件类型") {
                    snapshot = logs.joinToString("\n", transform = ::diagnostic)
                }
            } else {
                Text("已隐藏设备信息、网络地址、路径和其他自由文本。复制和导出使用当前快照。")
                val lines = remember(text) { text.lines() }
                LazyColumn(
                    Modifier.weight(1f)
                        .fillMaxWidth()
                        .background(MaterialTheme.colorScheme.surfaceContainer)
                        .padding(12.dp)
                ) {
                    if (text.isEmpty()) item { Text("暂无诊断记录") }
                    else
                        items(lines) {
                            Text(
                                it,
                                fontFamily = FontFamily.Monospace,
                                style = MaterialTheme.typography.bodySmall,
                            )
                        }
                }
                ActionGroup {
                    QuietButton(enabled = text.isNotEmpty(), onClick = { clear = true }) {
                        Text("清空")
                    }
                    QuietButton(
                        enabled = text.isNotEmpty(),
                        onClick = {
                            context
                                .getSystemService(ClipboardManager::class.java)
                                .setPrimaryClip(ClipData.newPlainText("影渡", text))
                            toast("已复制脱敏日志")
                        },
                    ) {
                        Text("复制")
                    }
                    PrimaryButton(
                        enabled = text.isNotEmpty(),
                        onClick = { save.launch("影渡-诊断日志.txt") },
                    ) {
                        Text("导出脱敏日志")
                    }
                    QuietButton(
                        enabled = text.isNotEmpty(),
                        onClick = {
                            context.startActivity(
                                Intent.createChooser(
                                    Intent(Intent.ACTION_SEND)
                                        .setType("text/plain")
                                        .putExtra(Intent.EXTRA_TEXT, text),
                                    "报告问题",
                                )
                            )
                        },
                    ) {
                        Text("报告问题")
                    }
                }
            }
        }
    }
    if (clear)
        AlertDialog(
            onDismissRequest = { clear = false },
            title = { Text("清空日志？") },
            confirmButton = {
                PrimaryButton(
                    onClick = {
                        AppLog.clear()
                        snapshot = null
                        clear = false
                    }
                ) {
                    Text("清空")
                }
            },
            dismissButton = { QuietButton(onClick = { clear = false }) { Text("取消") } },
        )
}
