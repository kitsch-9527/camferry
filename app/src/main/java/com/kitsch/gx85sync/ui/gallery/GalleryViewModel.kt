package com.kitsch.gx85sync.ui.gallery

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.GalleryFilter
import com.kitsch.gx85sync.data.LocalPhotoGroup
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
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
    val previewGroup: LocalPhotoGroup? = null,
) {
    val filteredGroups = allGroups.filter {
        (origin == null || it.origin == origin) && when (filter) {
            GalleryFilter.ALL -> true
            GalleryFilter.JPG_ONLY -> it.hasJpg
            GalleryFilter.RAW_ONLY -> it.hasRaw
            GalleryFilter.PAIRED -> it.hasJpg && it.hasRaw
        }
    }
    val visibleFiles = filteredGroups.sumOf { (if (it.hasJpg) 1 else 0) + (if (it.hasRaw) 1 else 0) }
}

class GalleryViewModel(
    private val container: AppContainer,
) : ViewModel() {
    private val _state = MutableStateFlow(GalleryUiState())
    val state: StateFlow<GalleryUiState> = _state.asStateFlow()

    private val refreshes = Channel<Unit>(Channel.CONFLATED)

    init {
        viewModelScope.launch {
            container.settingsStore.galleryGridMode.collect { grid ->
                _state.update { it.copy(isGridMode = grid) }
            }
        }
        viewModelScope.launch {
            container.downloadRepository.published.collect {
                refresh()
                kotlinx.coroutines.delay(750)
            }
        }
        viewModelScope.launch {
            container.downloadRepository.queue.map { it.running }.distinctUntilChanged().collect { running ->
                if (!running) refresh()
            }
        }
        viewModelScope.launch {
            for (signal in refreshes) {
                _state.update { it.copy(loading = true) }
                val tree = container.settingsStore.rawTreeUri.first()
                val groups = container.localGalleryRepository.scanAllGroups(tree)
                _state.update { current ->
                    current.copy(
                        loading = false,
                        allGroups = groups,
                        origin = current.origin?.takeIf { origin -> groups.any { it.origin == origin } },
                        previewGroup = current.previewGroup?.let { old -> groups.find { it.key == old.key } },
                    )
                }
            }
        }
    }

    fun refresh() { refreshes.trySend(Unit) }

    fun selectOrigin(origin: camferry.PhotoOrigin?) {
        _state.update { it.copy(origin = origin, previewGroup = null) }
    }

    fun setFilter(filter: GalleryFilter) {
        _state.update { it.copy(filter = filter, previewGroup = null) }
    }

    fun toggleViewMode() {
        val next = !_state.value.isGridMode
        _state.update { it.copy(isGridMode = next) }
        viewModelScope.launch {
            container.settingsStore.setGalleryGridMode(next)
        }
    }

    fun openPreview(group: LocalPhotoGroup) {
        _state.update { it.copy(previewGroup = group) }
    }

    fun closePreview() {
        _state.update { it.copy(previewGroup = null) }
    }
}
