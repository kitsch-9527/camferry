package com.kitsch.gx85sync.ui.album

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.components.*
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun <T> CameraPicker(
    container: AppContainer,
    photos: List<Photo<T>>,
    deviceName: String?,
    total: Int?,
    busy: Boolean,
    errorMessage: String?,
    notice: String?,
    refresh: () -> Unit,
    next: (() -> Unit)?,
    onReconnect: () -> Unit,
    onBack: () -> Unit,
    submit: (ImportPlan<T>) -> Unit,
    pageKey: Any? = null,
    folderCount: Int = 0,
    header: @Composable ColumnScope.() -> Unit = {},
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val download = rememberDownloadAction()
    val downloads = container.downloadRepository
    val queue = downloads.queue.collectAsState()
    val running by remember(queue) { derivedStateOf { queue.value.running } }
    var importId by rememberSaveable { mutableStateOf<Long?>(null) }
    val store = container.settingsStore
    val grid by store.albumGridMode.collectAsState(true)
    val defaultFormat by store.downloadFormat.collectAsState(DownloadFormat.JPG)
    val rawTree by store.rawTreeUri.collectAsState(null)
    val pickRawDirLauncher =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
            if (uri != null)
                scope.launch {
                    runCatching {
                            context.contentResolver.takePersistableUriPermission(
                                uri,
                                Intent.FLAG_GRANT_READ_URI_PERMISSION or
                                    Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                            )
                            store.setRawTreeUri(uri.toString())
                            container.downloadRepository.clearRawStates()
                        }
                        .onFailure {
                            android.widget.Toast.makeText(
                                    context,
                                    "无法使用该目录",
                                    android.widget.Toast.LENGTH_SHORT,
                                )
                                .show()
                        }
                }
        }
    val go = LocalRoute.current
    var device by remember { mutableStateOf(false) }
    var disconnect by remember { mutableStateOf(false) }
    var picking by rememberSaveable { mutableStateOf(false) }
    var choices by rememberSaveable { mutableStateOf(PhotoChoices()) }
    val selected = choices.selected
    val byId = remember(photos) { photos.associateBy { it.id } }
    val chosenPhotos = remember(selected, photos) { photos.filter { it.id in selected } }
    val selecting = picking || chosenPhotos.isNotEmpty()
    fun toggle(id: String) {
        byId[id]?.let { choices = choices.toggle(it, defaultFormat) }
    }
    var pending by rememberSaveable { mutableStateOf<List<String>>(emptyList()) }
    var preview by remember { mutableStateOf<List<Photo<T>>>(emptyList()) }
    var previewAll by remember { mutableStateOf(false) }
    var initial by remember { mutableIntStateOf(0) }
    var filter by rememberSaveable { mutableStateOf(AlbumFilter.ALL) }
    val visible =
        remember(photos, filter) { photos.filter { filter.accepts(it.formats.isNotEmpty()) } }
    val library = remember(visible) { PhotoLibrary(visible) }
    fun clear() {
        picking = false
        choices = PhotoChoices()
    }
    fun show(items: List<Photo<T>>, item: Photo<T>) {
        initial = items.indexOf(item).coerceAtLeast(0)
        previewAll = items === library.ordered
        preview = items
    }
    androidx.activity.compose.BackHandler(selecting) { clear() }
    val connected = deviceName != null
    val gridState = rememberLazyGridState()
    LaunchedEffect(connected) {
        if (!connected) gridState.scrollToItem(0)
    }
    val thumbnailOrder = remember(gridState) { ThumbnailOrder(gridState) }
    LaunchedEffect(preview.isNotEmpty()) {
        thumbnailOrder.paused = preview.isNotEmpty()
    }
    val footerKey = "load-more-$pageKey"
    val autoLoad = connected && !busy && errorMessage == null &&
        preview.isEmpty() && pending.isEmpty() && next != null
    LaunchedEffect(autoLoad, pageKey) {
        if (autoLoad) {
            snapshotFlow { gridState.layoutInfo.visibleItemsInfo.any { it.key == footerKey } }
                .first { it }
            next.invoke()
        }
    }
    Scaffold(
        topBar = {
            if (!selecting) MainBar(0, refresh)
            else
                TopAppBar(
                    title = {
                        Text(
                            "已选择 ${chosenPhotos.size} 张",
                            style = MaterialTheme.typography.titleMedium,
                        )
                    },
                    navigationIcon = { Action(R.drawable.ic_close, "退出多选") { clear() } },
                    actions = {
                        Action(R.drawable.ic_image, "预览已选照片", chosenPhotos.isNotEmpty()) {
                            val items = chosenPhotos
                            show(items, items.first())
                        }
                        Action(
                            R.drawable.ic_all,
                            "全选已加载的可导入照片",
                            click = {
                                choices = choices.selectAll(photos, defaultFormat)
                            },
                        )
                    },
                )
        },
        bottomBar = {
            if (!selecting) Column {
                importId?.let { id ->
                    ImportStatus(container, id, { importId = null }, { go("tasks") })
                }
                Dock(0)
            }
            else Column {
                if (chosenPhotos.isNotEmpty()) {
                    val modes = chosenPhotos.groupingBy { choices.mode(it, defaultFormat) }.eachCount()
                    Text(modes.entries.joinToString("  ·  ") { (mode, n) ->
                        "${mode.label} $n 张"
                    }, Modifier.padding(horizontal = 16.dp))
                }
                Row(
                    Modifier.fillMaxWidth()
                        .windowInsetsPadding(
                            controlInsets()
                                .only(WindowInsetsSides.Horizontal + WindowInsetsSides.Bottom)
                        )
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    QuietButton(onClick = { choices = PhotoChoices() }) { Text("清空") }
                    PrimaryButton(
                        onClick = { pending = ArrayList(chosenPhotos.map { it.id }) },
                        enabled = connected && chosenPhotos.isNotEmpty(),
                    ) {
                        Text("导入 ${chosenPhotos.size} 张")
                    }
                }
            }
        },
    ) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                busy && photos.isEmpty() ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                else ->
                    LazyVerticalGrid(
                        state = gridState,
                        columns = if (grid) GridCells.Adaptive(100.dp) else GridCells.Fixed(1),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                if (!connected || errorMessage != null) {
                                    Card(
                                        colors =
                                            CardDefaults.cardColors(
                                                containerColor =
                                                    MaterialTheme.colorScheme.errorContainer
                                            )
                                    ) {
                                        Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                            Text(errorMessage ?: "相机连接已中断，已加载的照片和选中项仍可查看。")
                                            Row {
                                                QuietButton(
                                                    onClick = {
                                                        if (connected) refresh() else onReconnect()
                                                    }
                                                ) {
                                                    Text(if (connected) "重试" else "重新连接")
                                                }
                                                if (!connected) {
                                                    QuietButton(onClick = onBack, enabled = !running) {
                                                        Text("直接断开")
                                                    }
                                                }
                                                QuietButton(onClick = { go("log") }) { Text("诊断") }
                                            }
                                        }
                                    }
                                }
                                if (!selecting)
                                    Surface(
                                        shape = RoundedCornerShape(20.dp),
                                        color = MaterialTheme.colorScheme.surfaceContainer,
                                    ) {
                                        Option(
                                            R.drawable.ic_camera,
                                            deviceName ?: "相机",
                                            if (connected) "●  Wi-Fi 已连接" else "相机已断开",
                                        ) {
                                            device = true
                                        }
                                    }
                                AlbumTitle(
                                    "相机相册",
                                    if (folderCount > 0 && photos.isEmpty()) "$folderCount 个文件夹"
                                    else "${total ?: photos.size} 张照片",
                                    grid,
                                    { scope.launch { store.setAlbumGridMode(!grid) } },
                                    if (selecting || !connected || photos.isEmpty()) null
                                    else {
                                        { picking = true }
                                    },
                                )
                                FlowRow(
                                    Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    AlbumFilter.entries.forEach { option ->
                                        FilterChip(
                                            filter == option,
                                            { filter = option },
                                            label = {
                                                Text(listOf("全部", "可导入", "不可导入")[option.ordinal])
                                            },
                                            leadingIcon =
                                                if (filter == option) {
                                                    { Glyph(R.drawable.ic_check) }
                                                } else null,
                                        )
                                    }
                                }
                                header()
                                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                                notice?.let { Text(it) }
                                if (
                                    visible.isEmpty() &&
                                        !busy &&
                                        folderCount == 0 &&
                                        errorMessage == null
                                )
                                    Section(if (photos.isEmpty()) "相机里还没有照片" else "当前筛选条件下暂无照片")
                            }
                        }
                        photos(
                            library,
                            grid,
                            selected,
                            selecting,
                            {
                                picking = true
                                toggle(it)
                            },
                            thumbnailOrder = thumbnailOrder,
                        ) {
                            show(library.ordered, it)
                        }
                        if (next != null)
                            item(key = footerKey, span = { GridItemSpan(maxLineSpan) }) {
                                Column(
                                    Modifier.fillMaxWidth().padding(12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    Text(
                                        if (total == null) "已加载 ${photos.size} 张"
                                        else "已加载 ${photos.size} / $total 张"
                                    )
                                    if (busy) Text("加载中…")
                                    else if (connected && errorMessage != null)
                                        QuietButton(onClick = next) { Text("重试加载") }
                                }
                            }
                    }
            }
        }
    }
    if (device)
        Sheet("相机连接", { device = false }) {
            Option(R.drawable.ic_camera, deviceName ?: "相机", "管理设备与插件") {
                device = false
                go("components")
            }
            Option(R.drawable.ic_wifi, "连接设置", "设备地址与连接选项") {
                device = false
                go("advanced")
            }
            Option(R.drawable.ic_refresh, "刷新相册", "重新读取相机目录") {
                device = false
                refresh()
            }
            Option(R.drawable.ic_close, "断开相机", "释放当前连接") {
                device = false
                disconnect = true
            }
        }
    if (disconnect)
        AlertDialog(
            onDismissRequest = { disconnect = false },
            title = { Text("释放相机访问？") },
            text = { Text(if (running) "请等待导入结束。" else "断开后需要重新连接才能浏览。") },
            confirmButton = {
                PrimaryButton(
                    enabled = !container.downloadRepository.busy,
                    onClick = {
                        disconnect = false
                        clear()
                        onBack()
                    },
                ) {
                    Text("断开")
                }
            },
            dismissButton = { QuietButton(onClick = { disconnect = false }) { Text("取消") } },
        )
    LaunchedEffect(library, previewAll, byId) {
        if (preview.isNotEmpty()) preview = preview.mapNotNull { byId[it.id] }
        if (preview.isNotEmpty() && previewAll) {
            val shown = preview.map { it.id }.toSet()
            preview = preview + library.ordered.filterNot { it.id in shown }
        }
    }
    if (preview.isNotEmpty())
        PhotoViewer(
            preview,
            initial,
            { preview = emptyList() },
            selected,
            allowPrefetch = connected && !running,
            more = if (previewAll && connected && !busy) next else null,
        ) { photo ->
            FormatPicker(listOf(photo), choices.mode(photo, defaultFormat)) {
                choices = choices.choose(photo, it)
            }
            SecondaryButton(enabled = photo.formats.isNotEmpty(), onClick = { toggle(photo.id) }) {
                Text(if (photo.id in selected) "✓ 已选择" else "选择此张")
            }
            PrimaryButton(
                enabled = connected && (photo.formats.isNotEmpty() || chosenPhotos.isNotEmpty()),
                onClick = {
                    pending =
                        if (chosenPhotos.isEmpty()) arrayListOf(photo.id)
                        else ArrayList(chosenPhotos.map { it.id })
                },
            ) {
                Text(if (chosenPhotos.isEmpty()) "导入此张" else "导入 ${chosenPhotos.size} 张")
            }
        }
    if (pending.isNotEmpty()) {
        val pendingSet = remember(pending) { pending.toSet() }
        val chosen = photos.filter { it.id in pendingSet }
        var format by rememberSaveable(pending) { mutableStateOf<DownloadFormat?>(null) }
        val plan = ImportPlan(chosen) { format ?: choices.mode(it, defaultFormat) }
        val jobs = plan.pendingFiles
        val space by
            produceState<Long?>(null, running, format) {
                value =
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        runCatching {
                                val storage =
                                    context.getSystemService(
                                        android.os.storage.StorageManager::class.java
                                    )
                                storage.getAllocatableBytes(
                                    android.os.storage.StorageManager.UUID_DEFAULT
                                )
                            }
                            .getOrNull()
                    }
            }
        val insufficient =
            space?.let { free ->
                val internal = jobs.filter { rawTree == null || !it.second.isRaw }
                internal.isNotEmpty() && (free == 0L || internal.sumOf { (p, t) -> p.sizes[t] ?: 0L } > free)
            } == true
        val skipped = plan.skipped
        val existing = plan.existing
        var error by remember { mutableStateOf<String?>(null) }
        fun start() {
            download {
                val previous = downloads.batches.value.firstOrNull()?.id
                runCatching { submit(plan) }
                    .onSuccess {
                        pending = arrayListOf()
                        preview = emptyList()
                        clear()
                        val latest = downloads.batches.value.firstOrNull()?.id
                        if (latest != previous) importId = latest
                        else android.widget.Toast.makeText(
                            context, "所选文件已加入任务或已保存", android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    .onFailure { error = it.message }
            }
        }
        val permission =
            rememberLauncherForActivityResult(
                ActivityResultContracts.RequestMultiplePermissions()
            ) { result ->
                if (result.values.all { it }) start() else error = "需要存储权限才能保存照片"
            }
        Sheet("确认导入", { pending = arrayListOf() }) {
            Text("已选择 ${chosen.size} 张 · 预计保存 ${jobs.size} 个文件")
            val jpg = jobs.count { !it.second.isRaw }
            if (chosen.none { photo -> photo.formats.any { it.isRaw } }) {
                Text("待导入 JPG $jpg 个")
            } else {
                Text("待导入 JPG $jpg 个 · RAW ${jobs.size - jpg} 个")
                if (chosen.size > 1) {
                    Row(Modifier.fillMaxWidth().clickable { format = null }, verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(format == null, { format = null })
                        Text("按每张照片的选择")
                    }
                    Section("统一格式")
                } else Section("文件格式")
                DownloadFormat.entries.forEach { f ->
                    val available = chosen.any { it.formats.any { type -> type in f.requestedTypes() } }
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable(enabled = available) { format = f }
                            .heightIn(min = 48.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton((format ?: chosen.singleOrNull()?.let { choices.mode(it, defaultFormat) }) == f, { format = f }, enabled = available)
                        Text(f.label)
                    }
                }
            }
            Section("保存位置")
            if (plan.files.any { !it.second.isRaw }) Text("JPG · Pictures/GX85Sync")
            if (plan.files.any { it.second.isRaw }) {
                Text("RAW · " + SettingsStore.formatTreeUriPath(rawTree))
                QuietButton(
                    enabled = !running,
                    onClick = { pickRawDirLauncher.launch(rawTree?.let(Uri::parse)) },
                ) {
                    Text("更改 RAW 目录")
                }
            }
            if (plan.pendingBytes > 0)
                Text(
                    "已知文件大小 · " +
                        android.text.format.Formatter.formatFileSize(context, plan.pendingBytes)
                )
            if (insufficient)
                Text("手机空间不足，请释放空间后重新打开导入面板。", color = MaterialTheme.colorScheme.error)
            if (chosen.any { it.unverified })
                Text("包含来源未核实的相机 JPEG，可能是转换后的图片。", color = MaterialTheme.colorScheme.error)
            if (skipped > 0) Text("将跳过 $skipped 个缺少原件的文件")
            if (existing > 0) Text("$existing 个文件已导入，本次自动跳过。")
            error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                QuietButton(onClick = { pending = arrayListOf() }) { Text("取消") }
                PrimaryButton(
                    enabled = connected && !insufficient && jobs.isNotEmpty(),
                    onClick = {
                        if (android.os.Build.VERSION.SDK_INT < 29)
                            permission.launch(
                                arrayOf(
                                    android.Manifest.permission.READ_EXTERNAL_STORAGE,
                                    android.Manifest.permission.WRITE_EXTERNAL_STORAGE,
                                )
                            )
                        else start()
                    },
                ) {
                    Text(if (jobs.isEmpty() && existing > 0) "已全部导入" else "导入 ${jobs.size} 个文件")
                }
            }
        }
    }
}

@Composable
private fun <T> FormatPicker(
    photos: List<Photo<T>>,
    preferred: DownloadFormat,
    onSelect: (DownloadFormat) -> Unit,
) {
    if (photos.isEmpty()) return
    val types = remember(photos) { photos.flatMap { it.formats }.toSet() }
    if (types.isEmpty() || types == setOf(DownloadFileType.JPG)) return
    val active = preferred.forSelection(types)
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.CenterHorizontally),
    ) {
        DownloadFormat.entries.forEach { format ->
            FilterChip(
                selected = format == active,
                onClick = { onSelect(format) },
                enabled = format.requestedTypes().any(types::contains) && format.forSelection(types) == format,
                label = { Text(format.label) },
            )
        }
    }
}

enum class AlbumFilter {
    ALL, DOWNLOADABLE, UNSUPPORTED;

    fun accepts(importable: Boolean) = when (this) {
        ALL -> true
        DOWNLOADABLE -> importable
        UNSUPPORTED -> !importable
    }
}

@Composable
private fun ImportStatus(container: AppContainer, id: Long, dismiss: () -> Unit, openTasks: () -> Unit) {
    val batches by container.downloadRepository.batches.collectAsState()
    val batch = batches.firstOrNull { it.id == id }
    LaunchedEffect(id, batch?.active) {
        if (batch == null) dismiss()
        else if (!batch.active) {
            kotlinx.coroutines.delay(if (batch.failed > 0) 6000L else 3000L)
            dismiss()
        }
    }
    if (batch == null) return
    Surface(
        onClick = openTasks,
        modifier = Modifier.fillMaxWidth(),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Column {
            if (batch.active) LinearProgressIndicator(
                progress = { batch.progress },
                modifier = Modifier.fillMaxWidth(),
            )
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(horizontal = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                val label = when {
                    batch.active -> "正在导入"
                    batch.failed > 0 -> "${batch.failed} 个失败"
                    batch.cancelled > 0 -> "已取消"
                    else -> "导入完成"
                }
                Text("$label · 已保存 ${batch.saved}/${batch.files.size}", Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium)
                Text("查看任务", color = MaterialTheme.colorScheme.primary,
                    style = MaterialTheme.typography.labelLarge)
            }
        }
    }
}
