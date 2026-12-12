package com.kitsch.gx85sync.ui.album

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.rememberTransformableState
import androidx.compose.foundation.gestures.transformable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.viewmodel.compose.viewModel
import coil.compose.AsyncImage
import coil.request.ImageRequest
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.data.CameraRotateTransformation
import com.kitsch.gx85sync.data.DownloadKey
import com.kitsch.gx85sync.data.DownloadState
import com.kitsch.gx85sync.data.DownloadStatus
import com.kitsch.gx85sync.data.SessionPhase
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.protocol.MediaItem
import com.kitsch.gx85sync.ui.AppViewModelFactory
import com.kitsch.gx85sync.ui.components.ErrorCard
import com.kitsch.gx85sync.ui.components.InfoRow
import kotlinx.coroutines.delay
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AlbumScreen(
    container: AppContainer,
    onBack: () -> Unit,
    onOpenLog: () -> Unit,
    viewModel: AlbumViewModel = viewModel(factory = AppViewModelFactory(container)),
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val camera by container.cameraRepository.camera.collectAsState()
    val queueProgress by container.downloadRepository.queue.collectAsState()
    val pickRawDirLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            val flags = Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION
            runCatching { context.contentResolver.takePersistableUriPermission(uri, flags) }
                .onFailure { AppLog.w("Album", "持久化 RAW 目录权限失败: ${it.message}") }
            viewModel.setRawTreeUri(uri.toString())
        }
    }

    LaunchedEffect(state.refreshNotice) {
        if (state.refreshNotice != null) {
            delay(2200)
            viewModel.clearRefreshNotice()
        }
    }

    val visibleItems = remember(state.items, state.filter, state.downloadFormat) {
        when (state.filter) {
            AlbumFilter.ALL -> state.items
            AlbumFilter.DOWNLOADABLE -> state.items.filter { it.isDownloadableFor(state.downloadFormat) }
            AlbumFilter.UNSUPPORTED -> state.items.filter { !it.isDownloadableFor(state.downloadFormat) }
        }
    }
    val downloadableCount = remember(state.items, state.downloadFormat) {
        state.items.count { it.isDownloadableFor(state.downloadFormat) }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text(camera?.friendlyName ?: "相机同步")
                        if (state.totalMatches > 0) {
                            Text(
                                text = "第 ${state.currentPage}/${state.totalPages} 页 · 共 ${state.totalMatches} 张",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                },
                navigationIcon = {
                    TextButton(onClick = onBack) { Text("返回") }
                },
                actions = {
                    TextButton(onClick = viewModel::toggleViewMode) {
                        Text(if (state.isGridMode) "列表" else "宫格")
                    }
                    TextButton(
                        onClick = viewModel::quickRefresh,
                        enabled = !state.loading && !state.refreshing,
                    ) {
                        Text(if (state.refreshing) "刷新中" else "快刷")
                    }
                    TextButton(onClick = onOpenLog) { Text("日志") }
                },
            )
        },
        bottomBar = {
            Surface(tonalElevation = 4.dp) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (state.selected.isNotEmpty()) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "已选 ${state.selected.size} 张",
                                style = MaterialTheme.typography.titleSmall,
                                modifier = Modifier.weight(1f),
                            )
                            TextButton(onClick = viewModel::clearSelection) { Text("清空") }
                            Button(onClick = viewModel::downloadSelected) { Text("同步选中") }
                        }
                    }
                    if (state.totalMatches > 0) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            OutlinedButton(
                                onClick = viewModel::prevPage,
                                enabled = state.currentPage > 1 && !state.loading,
                            ) {
                                Text("上一页")
                            }
                            Text(
                                text = "第 ${state.currentPage} / ${state.totalPages} 页",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            OutlinedButton(
                                onClick = viewModel::nextPage,
                                enabled = state.currentPage < state.totalPages && !state.loading,
                            ) {
                                Text("下一页")
                            }
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            if (state.refreshing) {
                LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
            }
            if (queueProgress.running) {
                Surface(
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        val pct = if (queueProgress.currentTotal > 0) {
                            ((queueProgress.currentBytes * 100) / queueProgress.currentTotal).coerceIn(0, 100).toInt()
                        } else {
                            -1
                        }
                        val detail = buildString {
                            append("正在同步 ${queueProgress.currentTitle ?: "照片"}")
                            if (pct >= 0) append(" $pct%")
                            if (queueProgress.currentTotal > 0) {
                                append(
                                    String.format(
                                        Locale.US,
                                        " (%.1f/%.1f MB)",
                                        queueProgress.currentBytes / (1024.0 * 1024.0),
                                        queueProgress.currentTotal / (1024.0 * 1024.0),
                                    ),
                                )
                            }
                            append(" · 剩余 ${queueProgress.remaining}")
                        }
                        Text(
                            text = detail,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        if (pct >= 0) {
                            LinearProgressIndicator(
                                progress = { pct / 100f },
                                modifier = Modifier.fillMaxWidth(),
                            )
                        } else {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
            state.refreshNotice?.let { notice ->
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = notice,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                    )
                }
            }

            // Format & filter bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    DownloadFormat.entries.forEach { format ->
                        FilterChip(
                            selected = state.downloadFormat == format,
                            onClick = { viewModel.setDownloadFormat(format) },
                            label = { Text(format.label) },
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    if (downloadableCount > 0) {
                        TextButton(onClick = viewModel::selectAllDownloadable) {
                            Text("全选本页")
                        }
                    }
                }
                if (state.downloadFormat != DownloadFormat.JPG) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "RAW 目录: ${SettingsStore.formatTreeUriPath(state.rawTreeUri)}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(onClick = { pickRawDirLauncher.launch(null) }) {
                            Text("更改")
                        }
                    }
                }
            }

            when {
                state.loading && state.items.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            CircularProgressIndicator()
                            Text("正在加载第 ${state.currentPage} 页（每页 ${state.pageSize} 张）…")
                        }
                    }
                }

                state.needsPlayback -> {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Card {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text("相机未处于回放模式（701）", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "请按相机上的播放键（▶）或点击下方按钮重新申请访问控制并切到回放模式。",
                                    style = MaterialTheme.typography.bodySmall,
                                )
                                Button(onClick = viewModel::requestAccessAndReload) {
                                    Text("重新申请并刷新")
                                }
                            }
                        }
                    }
                }

                state.error != null -> {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        ErrorCard(state.error ?: "未知错误")
                        Button(onClick = viewModel::quickRefresh) { Text("重试") }
                    }
                }

                visibleItems.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text("当前页暂无照片", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                state.isGridMode -> {
                    LazyVerticalGrid(
                        columns = GridCells.Fixed(2),
                        contentPadding = PaddingValues(12.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(visibleItems, key = { it.id }) { item ->
                            MediaGridCard(
                                item = item,
                                format = state.downloadFormat,
                                selected = item.id in state.selected,
                                savedJpg = state.isSaved(item.id, DownloadFileType.JPG),
                                savedRaw = state.isSaved(item.id, DownloadFileType.RW2),
                                savedUri = state.savedUris[item.id],
                                jpgState = state.downloadStates[DownloadKey(item.id, DownloadFileType.JPG)],
                                rawState = state.downloadStates[DownloadKey(item.id, DownloadFileType.RW2)],
                                onOpenPreview = { viewModel.openPreview(item) },
                                onToggleSelect = { viewModel.toggleSelected(item.id) },
                            )
                        }
                    }
                }

                else -> {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        items(visibleItems, key = { it.id }) { item ->
                            MediaListRow(
                                item = item,
                                format = state.downloadFormat,
                                selected = item.id in state.selected,
                                savedJpg = state.isSaved(item.id, DownloadFileType.JPG),
                                savedRaw = state.isSaved(item.id, DownloadFileType.RW2),
                                savedUri = state.savedUris[item.id],
                                jpgState = state.downloadStates[DownloadKey(item.id, DownloadFileType.JPG)],
                                rawState = state.downloadStates[DownloadKey(item.id, DownloadFileType.RW2)],
                                onOpenPreview = { viewModel.openPreview(item) },
                                onToggleSelect = { viewModel.toggleSelected(item.id) },
                                onDownload = { viewModel.downloadOne(item) },
                            )
                        }
                    }
                }
            }
        }
    }

    // Full-screen progressive large-image preview dialog
    state.previewItem?.let { currentPreview ->
        val index = visibleItems.indexOfFirst { it.id == currentPreview.id }.coerceAtLeast(0)
        CameraPhotoPreviewDialog(
            items = visibleItems,
            initialIndex = index,
            format = state.downloadFormat,
            savedUris = state.savedUris,
            isSaved = { id, type -> state.isSaved(id, type) },
            downloadStates = state.downloadStates,
            onDownload = viewModel::downloadOne,
            onDismiss = viewModel::closePreview,
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaGridCard(
    item: MediaItem,
    format: DownloadFormat,
    selected: Boolean,
    savedJpg: Boolean,
    savedRaw: Boolean,
    savedUri: Uri?,
    jpgState: DownloadState?,
    rawState: DownloadState?,
    onOpenPreview: () -> Unit,
    onToggleSelect: () -> Unit,
) {
    val context = LocalContext.current
    val downloadable = item.isDownloadableFor(format)
    val remoteThumb = item.thumbnailUrl ?: item.largeThumbnailUrl
    val thumbRequest = remember(item.id, savedUri, remoteThumb) {
        ImageRequest.Builder(context)
            .data(savedUri ?: remoteThumb)
            .size(256, 256)
            .apply {
                if (savedUri == null && remoteThumb != null) {
                    transformations(CameraRotateTransformation(remoteThumb))
                }
            }
            .diskCacheKey(if (savedUri != null) "local_jpg_${item.id}" else "cam_tn_${item.id}")
            .memoryCacheKey(if (savedUri != null) "local_jpg_${item.id}" else "cam_tn_${item.id}")
            .crossfade(120)
            .build()
    }
    val activeProgress = listOfNotNull(jpgState, rawState)
        .firstOrNull { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpenPreview,
                onLongClick = { if (downloadable) onToggleSelect() },
            ),
        colors = CardDefaults.cardColors(
            containerColor = if (selected) {
                MaterialTheme.colorScheme.primaryContainer
            } else {
                MaterialTheme.colorScheme.surfaceVariant
            },
        ),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                if (savedUri != null || remoteThumb != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text(
                        text = "无预览",
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.align(Alignment.Center),
                    )
                }

                if (downloadable) {
                    Checkbox(
                        checked = selected,
                        onCheckedChange = { onToggleSelect() },
                        modifier = Modifier.align(Alignment.TopStart),
                    )
                }

                // Format + synced badge
                Surface(
                    color = Color.Black.copy(alpha = 0.62f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    val badge = when {
                        item.hasRaw && item.url != null -> "JPG+RAW"
                        item.hasRaw -> "RAW"
                        else -> "JPG"
                    }
                    val syncedMark = if (savedJpg || savedRaw) " ✓" else ""
                    Text(
                        text = "$badge$syncedMark",
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }

                if (activeProgress != null) {
                    LinearProgressIndicator(
                        progress = { activeProgress.progressFraction() },
                        modifier = Modifier
                            .fillMaxWidth()
                            .align(Alignment.BottomCenter),
                    )
                }
            }
            Text(
                text = item.title,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MediaListRow(
    item: MediaItem,
    format: DownloadFormat,
    selected: Boolean,
    savedJpg: Boolean,
    savedRaw: Boolean,
    savedUri: Uri?,
    jpgState: DownloadState?,
    rawState: DownloadState?,
    onOpenPreview: () -> Unit,
    onToggleSelect: () -> Unit,
    onDownload: () -> Unit,
) {
    val context = LocalContext.current
    val downloadable = item.isDownloadableFor(format)
    val remoteThumb = item.thumbnailUrl ?: item.largeThumbnailUrl
    val thumbRequest = remember(item.id, savedUri, remoteThumb) {
        ImageRequest.Builder(context)
            .data(savedUri ?: remoteThumb)
            .size(256, 256)
            .apply {
                if (savedUri == null && remoteThumb != null) {
                    transformations(CameraRotateTransformation(remoteThumb))
                }
            }
            .diskCacheKey(if (savedUri != null) "local_jpg_${item.id}" else "cam_tn_${item.id}")
            .memoryCacheKey(if (savedUri != null) "local_jpg_${item.id}" else "cam_tn_${item.id}")
            .crossfade(120)
            .build()
    }
    val activeProgress = listOfNotNull(jpgState, rawState)
        .firstOrNull { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = onOpenPreview,
                onLongClick = { if (downloadable) onToggleSelect() },
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            if (downloadable) {
                Checkbox(
                    checked = selected,
                    onCheckedChange = { onToggleSelect() },
                )
            }
            Box(
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                contentAlignment = Alignment.Center,
            ) {
                if (savedUri != null || remoteThumb != null) {
                    AsyncImage(
                        model = thumbRequest,
                        contentDescription = item.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxSize(),
                    )
                } else {
                    Text("无图", style = MaterialTheme.typography.labelSmall)
                }
            }
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = item.title,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val badge = when {
                    item.hasRaw && item.url != null -> "JPG + RAW"
                    item.hasRaw -> "RAW"
                    else -> "JPG"
                }
                val statusText = buildString {
                    append(badge)
                    if (savedJpg) append(" · JPG已同步")
                    if (savedRaw) append(" · RAW已同步")
                }
                Text(
                    text = statusText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (activeProgress != null) {
                    LinearProgressIndicator(
                        progress = { activeProgress.progressFraction() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
            if (downloadable) {
                OutlinedButton(onClick = onDownload) {
                    Text(if (savedJpg || savedRaw) "重下" else "同步")
                }
            }
        }
    }
}

private fun DownloadState.progressFraction(): Float =
    if (totalBytes > 0L) (bytesRead.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

@Composable
private fun CameraPhotoPreviewDialog(
    items: List<MediaItem>,
    initialIndex: Int,
    format: DownloadFormat,
    savedUris: Map<String, Uri>,
    isSaved: (String, DownloadFileType) -> Boolean,
    downloadStates: Map<DownloadKey, DownloadState>,
    onDownload: (MediaItem) -> Unit,
    onDismiss: () -> Unit,
) {
    if (items.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, items.lastIndex),
        pageCount = { items.size },
    )
    val item = items[pagerState.currentPage]
    val context = LocalContext.current

    var currentPageScale by remember(pagerState.currentPage) { mutableFloatStateOf(1f) }
    val savedUri = savedUris[item.id]
    val jpgState = downloadStates[DownloadKey(item.id, DownloadFileType.JPG)]
    val rawState = downloadStates[DownloadKey(item.id, DownloadFileType.RW2)]
    val activeProgress = listOfNotNull(jpgState, rawState)
        .firstOrNull { it.status == DownloadStatus.DOWNLOADING || it.status == DownloadStatus.QUEUED }
    val alreadySaved = isSaved(item.id, DownloadFileType.JPG) || isSaved(item.id, DownloadFileType.RW2)

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            HorizontalPager(
                state = pagerState,
                userScrollEnabled = currentPageScale <= 1.05f,
                modifier = Modifier.fillMaxSize(),
            ) { page ->
                val pageItem = items[page]
                val pageSavedUri = savedUris[pageItem.id]
                val largeUrl = pageSavedUri ?: pageItem.largeThumbnailUrl ?: pageItem.url ?: pageItem.thumbnailUrl
                val thumbKey = if (pageSavedUri != null) "local_jpg_${pageItem.id}" else "cam_tn_${pageItem.id}"
                val largeKey = if (pageSavedUri != null) "local_full_${pageItem.id}" else "cam_lrgtn_${pageItem.id}"

                var scale by remember(pageItem.id) { mutableFloatStateOf(1f) }
                var offset by remember(pageItem.id) { mutableStateOf(Offset.Zero) }
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                    scale = nextScale
                    if (page == pagerState.currentPage) currentPageScale = nextScale
                    offset = if (nextScale > 1f) offset + panChange else Offset.Zero
                }

                val largeRequest = remember(pageItem.id, largeUrl) {
                    ImageRequest.Builder(context)
                        .data(largeUrl)
                        .apply {
                            if (pageSavedUri == null && largeUrl is String) {
                                transformations(CameraRotateTransformation(largeUrl))
                            }
                        }
                        .placeholderMemoryCacheKey(thumbKey)
                        .diskCacheKey(largeKey)
                        .memoryCacheKey(largeKey)
                        .crossfade(150)
                        .build()
                }

                AsyncImage(
                    model = largeRequest,
                    contentDescription = pageItem.title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageItem.id) {
                            detectTapGestures(
                                onDoubleTap = {
                                    if (scale > 1.2f) {
                                        scale = 1f
                                        offset = Offset.Zero
                                    } else {
                                        scale = 2.5f
                                    }
                                    if (page == pagerState.currentPage) currentPageScale = scale
                                },
                            )
                        }
                        .transformable(transformState, enabled = scale > 1.05f)
                        .graphicsLayer(
                            scaleX = scale,
                            scaleY = scale,
                            translationX = offset.x,
                            translationY = offset.y,
                        ),
                )
            }

            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                TextButton(onClick = onDismiss) {
                    Text("关闭", color = Color.White)
                }
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        text = item.title,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${pagerState.currentPage + 1} / ${items.size} · ${if (savedUri != null) "本地原图" else "相机高清预览"} · 左右滑动切图",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                Spacer(Modifier.size(48.dp))
            }

            // Bottom bar
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp)
                    .align(Alignment.BottomCenter),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                if (activeProgress != null) {
                    LinearProgressIndicator(
                        progress = { activeProgress.progressFraction() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (item.isDownloadableFor(format)) {
                    Button(onClick = { onDownload(item) }) {
                        Text(if (alreadySaved) "已同步（重下）" else "同步此张")
                    }
                }
            }
        }
    }
}
