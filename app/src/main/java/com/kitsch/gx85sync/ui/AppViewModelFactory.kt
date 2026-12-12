package com.kitsch.gx85sync.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.ui.album.AlbumViewModel
import com.kitsch.gx85sync.ui.connect.ConnectViewModel
import com.kitsch.gx85sync.ui.gallery.GalleryViewModel

class AppViewModelFactory(
    private val container: AppContainer,
) : ViewModelProvider.Factory {
    @Suppress("UNCHECKED_CAST")
    override fun <T : ViewModel> create(modelClass: Class<T>): T = when {
        modelClass.isAssignableFrom(ConnectViewModel::class.java) ->
            ConnectViewModel(container) as T
        modelClass.isAssignableFrom(AlbumViewModel::class.java) ->
            AlbumViewModel(container) as T
        modelClass.isAssignableFrom(GalleryViewModel::class.java) ->
            GalleryViewModel(container) as T
        else -> throw IllegalArgumentException("Unknown ViewModel: $modelClass")
    }
}
