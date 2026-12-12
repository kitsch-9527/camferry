package com.kitsch.gx85sync

import android.app.Application
import coil.ImageLoader
import coil.ImageLoaderFactory
import coil.disk.DiskCache
import coil.memory.MemoryCache
import com.kitsch.gx85sync.core.AppContainer
import com.kitsch.gx85sync.data.Rw2CoilDecoder
import com.kitsch.gx85sync.net.Http

class Gx85SyncApp : Application(), ImageLoaderFactory {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        com.kitsch.gx85sync.core.AppLog.output = { android.util.Log.d("GX85Sync", it) }
        container = AppContainer(this)
    }

    override fun newImageLoader(): ImageLoader {
        return ImageLoader.Builder(this)
            .okHttpClient(Http.thumbnailClient)
            .components {
                add(Rw2CoilDecoder.Factory())
            }
            .respectCacheHeaders(false)
            .allowRgb565(true)
            .memoryCache {
                MemoryCache.Builder(this)
                    .maxSizePercent(0.20)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(cacheDir.resolve("thumb_cache"))
                    .maxSizeBytes(100L * 1024L * 1024L)
                    .build()
            }
            .crossfade(120)
            .build()
    }
}
