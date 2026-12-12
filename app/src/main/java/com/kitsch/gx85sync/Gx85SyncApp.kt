package com.kitsch.gx85sync

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import com.kitsch.gx85sync.platform.SessionPreview
import coil.memory.MemoryCache
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.RawCoilDecoder

class Gx85SyncApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        com.kitsch.gx85sync.core.AppLog.output = { android.util.Log.d("GX85Sync", com.kitsch.gx85sync.core.diagnostic(it)) }
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .components {
                add(SessionPreview.CacheKey)
                add(SessionPreview.Factory)
                add(container.metadata)
                add(RawCoilDecoder.Factory())
            }
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizeBytes(minOf(48L * 1024 * 1024, Runtime.getRuntime().maxMemory() / 8).toInt())
                    .build()
            }
            .diskCache(null)
            .crossfade(120)
            .build()
    }
}
