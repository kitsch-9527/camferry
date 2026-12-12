package com.kitsch.gx85sync.ui.album

import android.net.Uri
import camferry.ConnectionProfile
import camferry.origin
import android.os.Build
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.data.DownloadKey
import com.kitsch.gx85sync.data.DownloadState
import com.kitsch.gx85sync.data.DownloadStatus
import com.kitsch.gx85sync.data.SessionStatus
import com.kitsch.gx85sync.protocol.CameraPaging
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.protocol.MediaItem
import com.kitsch.gx85sync.protocol.PlaybackRequiredException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

enum class AlbumFilter {
    ALL,
    DOWNLOADABLE,
    UNSUPPORTED,
}

data class AlbumUiState(
    val loading: Boolean = false,
    val refreshing: Boolean = false,
    val refreshNotice: String? = null,
    val items: List<MediaItem> = emptyList(),
    val currentPage: Int = 1,
    val totalPages: Int = 1,
    val pageSize: Int = CameraPaging.DEFAULT_PAGE_SIZE,
    val totalMatches: Int = 0,
    val isGridMode: Boolean = true,
    val previewItem: MediaItem? = null,
    val error: String? = null,
    val needsPlayback: Boolean = false,
    val filter: AlbumFilter = AlbumFilter.ALL,
    val downloadFormat: DownloadFormat = DownloadFormat.JPG,
    val rawTreeUri: String? = null,
    val selected: Set<String> = emptySet(),
    val downloadStates: Map<DownloadKey, DownloadState> = emptyMap(),
    val downloadedIds: Set<String> = emptySet(),
    val downloadedRawIds: Set<String> = emptySet(),
    val savedUris: Map<String, Uri> = emptyMap(),
    val session: SessionStatus = SessionStatus(),
) {
    fun isSaved(itemId: String, type: DownloadFileType): Boolean = when (type) {
        DownloadFileType.JPG -> itemId in downloadedIds ||
            savedUris[itemId] != null ||
            downloadStates[DownloadKey(itemId, DownloadFileType.JPG)]?.status == DownloadStatus.SAVED

        DownloadFileType.RW2 -> itemId in downloadedRawIds ||
            downloadStates[DownloadKey(itemId, DownloadFileType.RW2)]?.status == DownloadStatus.SAVED
    }
}

class AlbumViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(AlbumUiState())
    val state: StateFlow<AlbumUiState> = _state.asStateFlow()

    private val pageCache = LinkedHashMap<Int, List<MediaItem>>()
    private val selectedItemsById = LinkedHashMap<String, MediaItem>()

    init {
        viewModelScope.launch {
            container.cameraRepository.session.collect { session ->
                _state.update { it.copy(session = session) }
            }
        }
        viewModelScope.launch {
            container.settingsStore.albumGridMode.collect { grid ->
                _state.update { it.copy(isGridMode = grid) }
            }
        }
        viewModelScope.launch {
            container.settingsStore.downloadFormat.collect { format ->
                selectedItemsById.entries.retainAll { (_, item) -> item.isDownloadableFor(format) }
                _state.update { current ->
                    current.copy(
                        downloadFormat = format,
                        selected = selectedItemsById.keys.toSet(),
                    )
                }
            }
        }
        viewModelScope.launch {
            container.downloadRepository.states.collect { states ->
                val sessionJpgUris = states.mapNotNull { (key, value) ->
                    if (key.fileType == DownloadFileType.JPG) {
                        value.uri?.let { key.itemId to it }
                    } else {
                        null
                    }
                }.toMap()
                _state.update {
                    it.copy(
                        downloadStates = states,
                        savedUris = it.savedUris + sessionJpgUris,
                    )
                }
            }
        }
        viewModelScope.launch {
            container.settingsStore.downloadedIds.collect { ids ->
                // Bulk query MediaStore once instead of N+1 per-item queries
                val byName = withContext(Dispatchers.IO) {
                    container.mediaStore.listSavedJpgUrisByName()
                }
                val uris = buildMap {
                    for (id in ids) {
                        if (!id.matches(Regex("[a-f0-9]{64}"))) continue
                        val name = ConnectionProfile.gx85.origin.fileName(id,"JPG").uppercase(Locale.US)
                        byName[name]?.let { put(id, it) }
                    }
                }
                val sessionJpgUris = _state.value.downloadStates.mapNotNull { (key, value) ->
                    if (key.fileType == DownloadFileType.JPG) {
                        value.uri?.let { key.itemId to it }
                    } else {
                        null
                    }
                }.toMap()
                _state.update {
                    it.copy(
                        downloadedIds = ids,
                        savedUris = uris + sessionJpgUris,
                    )
                }
            }
        }
        viewModelScope.launch {
            container.settingsStore.downloadedRawIds.collect { ids ->
                _state.update { it.copy(downloadedRawIds = ids) }
            }
        }
        viewModelScope.launch {
            container.settingsStore.rawTreeUri.collect { uri ->
                _state.update { it.copy(rawTreeUri = uri) }
            }
        }
        loadPage(1, forceReload = true)
    }

    fun load() {
        quickRefresh()
    }

    fun loadPage(page: Int, forceReload: Boolean = false) {
        val current = _state.value
        if (current.loading) return
        val targetPage = page.coerceAtLeast(1)

        if (!forceReload && pageCache.containsKey(targetPage) && current.totalMatches > 0) {
            val cached = pageCache[targetPage].orEmpty()
            _state.update {
                it.copy(
                    currentPage = targetPage,
                    items = cached,
                    error = null,
                    needsPlayback = false,
                )
            }
            return
        }

        viewModelScope.launch {
            _state.update { it.copy(loading = true, error = null, needsPlayback = false) }
            val knownTotal = if (forceReload) null else current.totalMatches.takeIf { it > 0 }
            runCatching {
                container.cameraRepository.browseLatestPage(
                    page = targetPage,
                    pageSize = current.pageSize,
                    knownTotal = knownTotal,
                )
            }.onSuccess { result ->
                pageCache[result.page] = result.items
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        items = result.items,
                        currentPage = result.page,
                        totalPages = result.totalPages,
                        totalMatches = result.totalMatches,
                        error = null,
                        needsPlayback = false,
                    )
                }
                AppLog.d("Album", "分页加载 第 ${result.page}/${result.totalPages} 页，本页 ${result.items.size} 项（共 ${result.totalMatches}）")
            }.onFailure { error ->
                handleLoadError(error)
            }
        }
    }

    /**
     * Fast refresh: probes TotalMatches first (1 lightweight Browse), avoids full SD scan.
     */
    fun quickRefresh() {
        val current = _state.value
        if (current.loading || current.refreshing) return
        viewModelScope.launch {
            _state.update { it.copy(refreshing = true, error = null, needsPlayback = false, refreshNotice = null) }
            runCatching {
                val oldTotal = current.totalMatches
                val newTotal = container.cameraRepository.probeTotalMatches()
                val targetPage = if (newTotal != oldTotal) 1 else current.currentPage
                if (newTotal != oldTotal) {
                    pageCache.clear()
                }
                val result = container.cameraRepository.browseLatestPage(
                    page = targetPage,
                    pageSize = current.pageSize,
                    knownTotal = newTotal,
                )
                Triple(oldTotal, newTotal, result)
            }.onSuccess { (oldTotal, newTotal, result) ->
                pageCache[result.page] = result.items
                val notice = when {
                    oldTotal == 0 -> null
                    newTotal > oldTotal -> "发现 +${newTotal - oldTotal} 张新照片"
                    newTotal < oldTotal -> "相机照片已更新（共 $newTotal 张）"
                    else -> "已是最新"
                }
                _state.update {
                    it.copy(
                        loading = false,
                        refreshing = false,
                        refreshNotice = notice,
                        items = result.items,
                        currentPage = result.page,
                        totalPages = result.totalPages,
                        totalMatches = result.totalMatches,
                        error = null,
                        needsPlayback = false,
                    )
                }
            }.onFailure { error ->
                handleLoadError(error)
            }
        }
    }

    fun nextPage() {
        val current = _state.value
        if (current.currentPage < current.totalPages) {
            loadPage(current.currentPage + 1)
        }
    }

    fun prevPage() {
        val current = _state.value
        if (current.currentPage > 1) {
            loadPage(current.currentPage - 1)
        }
    }

    fun toggleViewMode() {
        val next = !_state.value.isGridMode
        _state.update { it.copy(isGridMode = next) }
        viewModelScope.launch {
            container.settingsStore.setAlbumGridMode(next)
        }
    }

    fun openPreview(item: MediaItem) {
        _state.update { it.copy(previewItem = item) }
    }

    fun closePreview() {
        _state.update { it.copy(previewItem = null) }
    }

    fun clearRefreshNotice() {
        _state.update { it.copy(refreshNotice = null) }
    }

    private fun handleLoadError(error: Throwable) {
        val playback = error is PlaybackRequiredException
        if (!playback) {
            AppLog.e("Album", "加载相册失败", error)
        }
        _state.update {
            it.copy(
                loading = false,
                refreshing = false,
                needsPlayback = playback,
                error = if (playback) null else (error.message ?: "加载相册失败"),
            )
        }
    }

    fun setFilter(filter: AlbumFilter) {
        _state.update { it.copy(filter = filter) }
    }

    fun setDownloadFormat(format: DownloadFormat) {
        viewModelScope.launch {
            container.settingsStore.setDownloadFormat(format)
        }
    }

    fun setRawTreeUri(uri: String?) {
        viewModelScope.launch {
            container.settingsStore.setRawTreeUri(uri)
            container.downloadRepository.clearRawStates()
        }
    }

    fun toggleSelected(id: String) {
        val current = _state.value
        val item = current.items.firstOrNull { it.id == id } ?: selectedItemsById[id] ?: return
        if (!item.isDownloadableFor(current.downloadFormat)) return
        if (id in selectedItemsById) {
            selectedItemsById.remove(id)
        } else {
            selectedItemsById[id] = item
        }
        _state.update { it.copy(selected = selectedItemsById.keys.toSet()) }
    }

    fun selectAllDownloadable() {
        val current = _state.value
        for (item in current.items) {
            if (item.isDownloadableFor(current.downloadFormat)) {
                selectedItemsById[item.id] = item
            }
        }
        _state.update { it.copy(selected = selectedItemsById.keys.toSet()) }
    }

    fun clearSelection() {
        selectedItemsById.clear()
        _state.update { it.copy(selected = emptySet()) }
    }

    fun downloadSelected() {
        val format = _state.value.downloadFormat
        val items = selectedItemsById.values.filter { it.isDownloadableFor(format) }
        if (items.isEmpty()) return
        container.downloadRepository.enqueue(items, format)
        selectedItemsById.clear()
        _state.update {
            it.copy(
                selected = emptySet(),
                refreshNotice = "已加入同步队列：${items.size} 张（${format.label}）",
            )
        }
    }

    fun downloadOne(item: MediaItem) {
        val format = _state.value.downloadFormat
        container.downloadRepository.enqueue(item, format)
        _state.update {
            it.copy(refreshNotice = "已开始同步：${item.title}（${format.label}）")
        }
    }

    fun requestAccessAndReload() {
        viewModelScope.launch {
            val camera = container.cameraRepository.camera.value ?: return@launch
            val useAccCtrl = container.settingsStore.useAccCtrl.first()
            if (useAccCtrl) {
                runCatching { container.cameraRepository.connect(camera.host, true) }
                    .onFailure { error ->
                        _state.update { it.copy(error = error.message) }
                        return@launch
                    }
            }
            pageCache.clear()
            loadPage(1, forceReload = true)
        }
    }
}
