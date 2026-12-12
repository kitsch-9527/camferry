package com.kitsch.gx85sync.ui.gallery

import android.content.Intent
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.kitsch.gx85sync.R
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.GalleryFilter
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.components.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GalleryScreen(
    container: AppContainer,
    onBack: () -> Unit,
    viewModel: GalleryViewModel = viewModel(factory = AppViewModelFactory(container)),
) {
    val state by viewModel.state.collectAsState()
    val pageGroups = state.filteredGroups
    LifecycleResumeEffect(Unit) {
        viewModel.refresh()
        onPauseOrDispose {}
    }

    val library = remember(pageGroups) { PhotoLibrary(pageGroups.map { it.photo() }) }
    val context = LocalContext.current
    val permission = android.Manifest.permission.READ_EXTERNAL_STORAGE
    val launcher =
        androidx.activity.compose.rememberLauncherForActivityResult(
            androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
        ) {
            if (it) viewModel.refresh()
        }
    Scaffold(topBar = { MainBar(1, viewModel::refresh) }, bottomBar = { Dock(1) }) { pad ->
        Box(Modifier.fillMaxSize().padding(pad)) {
            when {
                android.os.Build.VERSION.SDK_INT < 29 &&
                    context.checkSelfPermission(permission) !=
                        android.content.pm.PackageManager.PERMISSION_GRANTED ->
                    Empty(R.drawable.ic_gallery, "需要存储权限", "允许后可以查看已导入的照片。") {
                        PrimaryButton(onClick = { launcher.launch(permission) }) { Text("授权并继续") }
                    }
                state.allGroups.isEmpty() && state.loading ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.allGroups.isEmpty() ->
                    Empty(R.drawable.ic_gallery, "还没有已导入的照片", "从相机导入后，你可以在这里离线查看。") {
                        PrimaryButton(onClick = onBack) { Text("前往相机") }
                    }
                else ->
                    LazyVerticalGrid(
                        if (state.isGridMode) GridCells.Adaptive(100.dp) else GridCells.Fixed(1),
                        contentPadding = PaddingValues(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item(span = { GridItemSpan(maxLineSpan) }) {
                            Column {
                                AlbumTitle(
                                    "手机相册",
                                    "${pageGroups.size} 张照片 · 可离线查看",
                                    state.isGridMode,
                                    viewModel::toggleViewMode,
                                )
                                val origins =
                                    remember(state.allGroups) {
                                        state.allGroups
                                            .map { it.origin }
                                            .distinct()
                                            .sortedBy { it.display }
                                    }
                                if (origins.size > 1) {
                                    Row(
                                        Modifier.fillMaxWidth()
                                            .horizontalScroll(rememberScrollState())
                                            .padding(horizontal = 12.dp),
                                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        FilterChip(
                                            selected = state.origin == null,
                                            onClick = { viewModel.selectOrigin(null) },
                                            label = { Text("全部机型") },
                                        )
                                        origins.forEach { origin ->
                                            FilterChip(
                                                selected = state.origin == origin,
                                                onClick = { viewModel.selectOrigin(origin) },
                                                label = { Text(origin.display) },
                                            )
                                        }
                                    }
                                }
                                FlowRow(
                                    modifier = Modifier.fillMaxWidth(),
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

                                if (pageGroups.isEmpty()) Section("当前筛选条件下暂无照片")
                            }
                        }
                        photos(library, state.isGridMode) { viewModel.openPreview(it.source) }
                    }
            }
        }
    }
    state.previewGroup?.let { group ->
        val snapshot = remember(group.key) { library.ordered }
        var raw by remember { mutableStateOf(false) }
        PhotoViewer(
            snapshot,
            snapshot.indexOfFirst { it.id == group.key },
            viewModel::closePreview,
            preloadLocalPages = true,
            information = { photo ->
                val group = photo.source
                val file = (if (raw) group.raw else null) ?: group.thumbnailFile
                if (file != null) key(file.uri) { PhotoInfoAction(file) }
            },
            preview = { if (raw) it.source.raw?.uri ?: it.preview else it.preview },
        ) { photo ->
            val current = photo.source
            val file = (if (raw) current.raw else null) ?: current.thumbnailFile
            if (current.hasRaw && current.hasJpg)
                QuietButton(onClick = { raw = !raw }) { Text(if (raw) "切换 JPG" else "切换 RAW") }
            if (file != null) {
                fun send(share: Boolean) {
                    val intent =
                        if (share)
                            Intent(Intent.ACTION_SEND)
                                .setType(file.type.mimeType)
                                .putExtra(Intent.EXTRA_STREAM, file.uri)
                        else Intent(Intent.ACTION_VIEW).setDataAndType(file.uri, file.type.mimeType)
                    intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    runCatching {
                            context.startActivity(
                                Intent.createChooser(intent, if (share) "分享照片" else "打开照片")
                            )
                        }
                        .onFailure {
                            android.widget.Toast.makeText(
                                    context,
                                    "没有可用的应用",
                                    android.widget.Toast.LENGTH_SHORT,
                                )
                                .show()
                        }
                }
                QuietButton(onClick = { send(false) }) { Text("打开") }
                PrimaryButton(onClick = { send(true) }) { Text("分享") }
            }
        }
    }
}
