package com.kitsch.gx85sync.ui.gallery

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import com.kitsch.gx85sync.data.GalleryFilter
import com.kitsch.gx85sync.data.LocalPhotoGroup
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.ui.AppViewModelFactory
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    viewModel: GalleryViewModel = viewModel(factory = AppViewModelFactory(container)),
) {
    val state by viewModel.state.collectAsState()
    val pageGroups = state.pageGroups

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Column {
                        Text("已同步相册（离线）")
                        Text(
                            text = "第 ${state.clampedPage}/${state.totalPages} 页 · 共 ${state.filteredGroups.size} 组",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                        onClick = viewModel::refresh,
                        enabled = !state.loading,
                    ) {
                        Text("刷新")
                    }
                },
            )
        },
        bottomBar = {
            if (state.filteredGroups.isNotEmpty()) {
                Surface(tonalElevation = 4.dp) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .navigationBarsPadding()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        OutlinedButton(
                            onClick = viewModel::prevPage,
                            enabled = state.clampedPage > 1,
                        ) {
                            Text("上一页")
                        }
                        Text(
                            text = "第 ${state.clampedPage} / ${state.totalPages} 页",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        OutlinedButton(
                            onClick = viewModel::nextPage,
                            enabled = state.clampedPage < state.totalPages,
                        ) {
                            Text("下一页")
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
            val origins = remember(state.allGroups) { state.allGroups.map { it.origin }.distinct().sortedBy { it.display } }
            if (origins.isNotEmpty()) {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(selected = state.origin == null, onClick = { viewModel.selectOrigin(null) },
                        label = { Text("全部机型") })
                    origins.forEach { origin ->
                        FilterChip(selected = state.origin == origin, onClick = { viewModel.selectOrigin(origin) },
                            label = { Text(origin.display) })
                    }
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                GalleryFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = state.filter == filter,
                        onClick = { viewModel.setFilter(filter) },
                        label = { Text(filter.label) },
                    )
                }
            }

            when {
                state.loading && state.allGroups.isEmpty() -> {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                }

                pageGroups.isEmpty() -> {
                    Box(
                        Modifier
                            .fillMaxSize()
                            .padding(24.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "暂无已同步照片（连接相机下载 JPG 或 RAW 后即可在此离线查看）",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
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
                        items(pageGroups, key = { it.key }) { group ->
                            LocalGridCard(
                                group = group,
                                onClick = { viewModel.openPreview(group) },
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
                        items(pageGroups, key = { it.key }) { group ->
                            LocalListRow(
                                group = group,
                                onClick = { viewModel.openPreview(group) },
                            )
                        }
                    }
                }
            }
        }
    }

    state.previewGroup?.let { preview ->
        val index = pageGroups.indexOfFirst { it.key == preview.key }.coerceAtLeast(0)
        LocalPhotoViewerDialog(
            groups = pageGroups,
            initialIndex = index,
            onDismiss = viewModel::closePreview,
        )
    }
}

@Composable
private fun LocalGridCard(
    group: LocalPhotoGroup,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val file = group.thumbnailFile
    val request = remember(group.key, file?.uri) {
        ImageRequest.Builder(context)
            .data(file?.uri)
            .size(256, 256)
            .diskCacheKey("local_thumb_${group.key}_${file?.type?.name}")
            .memoryCacheKey("local_thumb_${group.key}_${file?.type?.name}")
            .crossfade(120)
            .build()
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Column {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(4f / 3f)
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            ) {
                AsyncImage(
                    model = request,
                    contentDescription = group.key,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(6.dp),
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(6.dp),
                ) {
                    Text(
                        text = group.formatBadge,
                        color = Color.White,
                        style = MaterialTheme.typography.labelSmall,
                        modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            Text(
                text = group.key,
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            )
        }
    }
}

@Composable
private fun LocalListRow(
    group: LocalPhotoGroup,
    onClick: () -> Unit,
) {
    val context = LocalContext.current
    val file = group.thumbnailFile
    val request = remember(group.key, file?.uri) {
        ImageRequest.Builder(context)
            .data(file?.uri)
            .size(256, 256)
            .diskCacheKey("local_thumb_${group.key}_${file?.type?.name}")
            .memoryCacheKey("local_thumb_${group.key}_${file?.type?.name}")
            .crossfade(120)
            .build()
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            AsyncImage(
                model = request,
                contentDescription = group.key,
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .size(64.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
            )
            Column(
                modifier = Modifier.weight(1f),
                verticalArrangement = Arrangement.spacedBy(2.dp),
            ) {
                Text(
                    text = group.key,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                val sizeDesc = buildString {
                    group.jpg?.let { append("JPG ${formatBytes(it.sizeBytes)}") }
                    if (group.hasJpg && group.hasRaw) append(" · ")
                    group.raw?.let { append("RAW ${formatBytes(it.sizeBytes)}") }
                }
                Text(
                    text = sizeDesc,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = file?.sourceLabel.orEmpty(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun LocalPhotoViewerDialog(
    groups: List<LocalPhotoGroup>,
    initialIndex: Int,
    onDismiss: () -> Unit,
) {
    if (groups.isEmpty()) return
    val pagerState = rememberPagerState(
        initialPage = initialIndex.coerceIn(0, groups.lastIndex),
        pageCount = { groups.size },
    )
    val group = groups[pagerState.currentPage]
    var viewingRaw by remember(group.key) { mutableStateOf(!group.hasJpg && group.hasRaw) }
    val activeFile = if (viewingRaw && group.raw != null) group.raw else (group.jpg ?: group.raw)
    val context = LocalContext.current
    var currentPageScale by remember(pagerState.currentPage) { mutableFloatStateOf(1f) }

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
                val pageGroup = groups[page]
                val pageFile = if (page == pagerState.currentPage && viewingRaw && pageGroup.raw != null) {
                    pageGroup.raw
                } else {
                    pageGroup.jpg ?: pageGroup.raw
                }

                var scale by remember(pageGroup.key, pageFile?.uri) { mutableFloatStateOf(1f) }
                var offset by remember(pageGroup.key, pageFile?.uri) { mutableStateOf(Offset.Zero) }
                val transformState = rememberTransformableState { zoomChange, panChange, _ ->
                    val nextScale = (scale * zoomChange).coerceIn(1f, 5f)
                    scale = nextScale
                    if (page == pagerState.currentPage) currentPageScale = nextScale
                    offset = if (nextScale > 1f) offset + panChange else Offset.Zero
                }

                val request = remember(pageFile?.uri) {
                    ImageRequest.Builder(context)
                        .data(pageFile?.uri)
                        .crossfade(120)
                        .build()
                }

                AsyncImage(
                    model = request,
                    contentDescription = pageFile?.displayName,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(pageGroup.key, pageFile?.uri) {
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

            // Top bar with JPG/RAW toggle when paired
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
                        text = group.origin.display,
                        color = Color.White,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = "${pagerState.currentPage + 1}/${groups.size} · ${if (activeFile?.type == DownloadFileType.RW2) "RAW 预览" else "JPEG"} · ${formatBytes(activeFile?.sizeBytes ?: 0L)}",
                        color = Color.LightGray,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
                if (group.hasJpg && group.hasRaw) {
                    TextButton(onClick = { viewingRaw = !viewingRaw }) {
                        Text(if (viewingRaw) "切JPG" else "切RAW", color = Color.White)
                    }
                } else {
                    Spacer(Modifier.size(48.dp))
                }
            }

            // Bottom bar
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .background(Color.Black.copy(alpha = 0.65f))
                    .padding(start = 12.dp, end = 12.dp, top = 10.dp, bottom = 24.dp)
                    .align(Alignment.BottomCenter),
                contentAlignment = Alignment.Center,
            ) {
                activeFile?.let { file ->
                    Button(
                        onClick = {
                            val share = Intent(Intent.ACTION_SEND).apply {
                                type = file.type.mimeType
                                putExtra(Intent.EXTRA_STREAM, file.uri)
                                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            }
                            context.startActivity(Intent.createChooser(share, "分享 ${file.displayName}"))
                        },
                    ) {
                        Text("分享")
                    }
                }
            }
        }
    }
}

private fun formatBytes(bytes: Long): String {
    if (bytes <= 0L) return "0 B"
    val mb = bytes / (1024.0 * 1024.0)
    return if (mb >= 1.0) {
        String.format(Locale.US, "%.1f MB", mb)
    } else {
        String.format(Locale.US, "%.0f KB", bytes / 1024.0)
    }
}
