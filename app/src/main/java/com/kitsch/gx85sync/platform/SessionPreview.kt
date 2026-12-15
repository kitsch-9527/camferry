package com.kitsch.gx85sync.platform

import camferry.Asset
import camferry.Role
import camferry.Session
import coil.ImageLoader
import coil.decode.DataSource
import coil.decode.ImageSource
import coil.fetch.Fetcher
import coil.fetch.SourceResult
import coil.key.Keyer
import coil.request.Options
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okio.Buffer
import okio.buffer
import kotlinx.coroutines.ensureActive
import okio.source

/** Keep the same service binding and session checks as an original read until the preview is buffered. */
internal data class SessionPreview(val session: Session, val asset: Asset) {
    init { require(asset.role == Role.PREVIEW && asset.key.source == session.source) }

    val memoryKey by lazy { "preview/${session.sessionId}/${asset.key.digest()}" }

    object CacheKey : Keyer<SessionPreview> {
        override fun key(data: SessionPreview, options: Options) =
            data.memoryKey
    }

    object Factory : Fetcher.Factory<SessionPreview> {
        override fun create(data: SessionPreview, options: Options, imageLoader: ImageLoader) =
            Fetcher {
                try {
                    fetchPreview(data, options)
                } catch (error: Exception) {
                    if (error !is kotlinx.coroutines.CancellationException)
                        com.kitsch.gx85sync.core.logReadFailure(true, error)
                    throw error
                }
            }

        private suspend fun fetchPreview(data: SessionPreview, options: Options) =
                withContext(Dispatchers.IO) {
                    val transfer = data.session.open(data.asset.key, 0)
                    if (transfer.stream is java.io.FileInputStream) {
                        return@withContext SourceResult(ImageSource(transfer.stream.source().buffer(), options.context),
                            "image/jpeg", DataSource.DISK)
                    }
                    val bytes = transfer.use {
                        val buffer = Buffer()
                        transfer.stream.source().use { source ->
                            while (true) {
                                ensureActive()
                                if (source.read(buffer, 8192) < 0) break
                                check(buffer.size <= 32L * 1024 * 1024) { "预览文件过大" }
                            }
                        }
                        buffer
                    }
                    SourceResult(ImageSource(bytes, options.context), "image/jpeg", DataSource.NETWORK)
                }
    }
}
