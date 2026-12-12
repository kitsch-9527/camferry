package com.kitsch.gx85sync.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.GalleryFilter
import com.kitsch.gx85sync.data.LocalPhotoGroup
import com.kitsch.gx85sync.protocol.CameraPaging
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class GalleryUiState(
    val loading: Boolean = false,
    val allGroups: List<LocalPhotoGroup> = emptyList(),
    val origin: camferry.PhotoOrigin? = null,
    val filter: GalleryFilter = GalleryFilter.ALL,
    val isGridMode: Boolean = true,
    val currentPage: Int = 1,
    val pageSize: Int = CameraPaging.DEFAULT_PAGE_SIZE,
    val previewGroup: LocalPhotoGroup? = null,
) {
    val filteredGroups: List<LocalPhotoGroup>
        get() = allGroups.filter { origin == null || it.origin == origin }.let { groups -> when (filter) {
            GalleryFilter.ALL -> groups
            GalleryFilter.JPG_ONLY -> groups.filter { it.hasJpg }
            GalleryFilter.RAW_ONLY -> groups.filter { it.hasRaw }
            GalleryFilter.PAIRED -> groups.filter { it.hasJpg && it.hasRaw }
        } }

    val totalPages: Int
        get() {
            val total = filteredGroups.size
            if (total == 0) return 1
            return (total + pageSize - 1) / pageSize
        }

    val clampedPage: Int
        get() = currentPage.coerceIn(1, totalPages)

    val pageGroups: List<LocalPhotoGroup>
        get() {
            val list = filteredGroups
            if (list.isEmpty()) return emptyList()
            val start = (clampedPage - 1) * pageSize
            val end = minOf(start + pageSize, list.size)
            return if (start < list.size) list.subList(start, end) else emptyList()
        }
}

class GalleryViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = _state.asStateFlow()

    init {
        viewModelScope.launch {
            container.settingsStore.galleryGridMode.collect { grid ->
                _state.update { it.copy(isGridMode = grid) }
            }
        }
        refresh()
    }

    fun refresh() {
        if (_state.value.loading) return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            val rawTreeUri = container.settingsStore.rawTreeUri.first()
            val groups = container.localGalleryRepository.scanAllGroups(rawTreeUri)
            _state.update {
                it.copy(
                    loading = false,
                    allGroups = groups,
                    origin = it.origin?.takeIf { origin -> groups.any { group -> group.origin == origin } },
                    previewGroup = null,
                    currentPage = it.currentPage.coerceIn(1, maxOf(1, (groups.size + it.pageSize - 1) / it.pageSize)),
                )
            }
        }
    }

    fun selectOrigin(origin: camferry.PhotoOrigin?) {
        _state.update { it.copy(origin = origin, currentPage = 1, previewGroup = null) }
    }

    fun setFilter(filter: GalleryFilter) {
        _state.update { it.copy(filter = filter, currentPage = 1, previewGroup = null) }
    }

    fun toggleViewMode() {
        val next = !_state.value.isGridMode
        _state.update { it.copy(isGridMode = next) }
        viewModelScope.launch {
            container.settingsStore.setGalleryGridMode(next)
        }
    }

    fun nextPage() {
        _state.update { current ->
            if (current.clampedPage < current.totalPages) {
                current.copy(currentPage = current.clampedPage + 1)
            } else {
                current
            }
        }
    }

    fun prevPage() {
        _state.update { current ->
            if (current.clampedPage > 1) {
                current.copy(currentPage = current.clampedPage - 1)
            } else {
                current
            }
        }
    }

    fun openPreview(group: LocalPhotoGroup) {
        _state.update { it.copy(previewGroup = group) }
    }

    fun closePreview() {
        _state.update { it.copy(previewGroup = null) }
    }
}
