package com.kitsch.gx85sync.net

import com.kitsch.gx85sync.core.AppLog
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

object CameraOrientationStore {
    private val byPath = ConcurrentHashMap<String, Int>()

    fun put(encodedPath: String, orientation: Int) {
        if (orientation in 1..8) {
            byPath[encodedPath] = orientation
        }
    }

    fun get(encodedPath: String): Int = byPath[encodedPath] ?: 1
}

object Http {
    const val UA_APP = "GX85Sync/0.1"
    const val UA_BROWSE = "Panasonic MIL DLNA CP UPnP/1.0"
    const val UA_DOWNLOAD = "Apache-HttpClient"

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    val downloadClient: OkHttpClient = client.newBuilder()
        // Abort stalled reads without imposing a whole-file deadline on slow cameras.
        .readTimeout(20, TimeUnit.SECONDS)
        .callTimeout(0, TimeUnit.MILLISECONDS)
        .build()

    /**
     * Dedicated HTTP client for camera thumbnails & previews.
     * Strictly serializes per-host requests (maxRequestsPerHost = 1, matching official ImageApp)
     * so GX85's embedded HTTP server on port 50001 never stalls or drops concurrent sockets.
     */
    val thumbnailClient: OkHttpClient = OkHttpClient.Builder()
        .dispatcher(
            Dispatcher().apply {
                maxRequests = 2
                maxRequestsPerHost = 1
            }
        )
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .addInterceptor { chain ->
            val req = chain.request().newBuilder()
                .header("User-Agent", UA_DOWNLOAD)
                .header("Connection", "close")
                .build()
            val startNs = System.nanoTime()
            val resp = chain.proceed(req)
            val ms = (System.nanoTime() - startNs) / 1_000_000L
            val rotate = resp.header("X-ROTATE_INFO")?.trim()?.toIntOrNull()
            if (rotate != null) {
                CameraOrientationStore.put(req.url.encodedPath, rotate)
            }
            AppLog.d("Thumb", "HTTP ${resp.code} ${ms}ms rot=${rotate ?: "-"} ${req.url.encodedPath}")
            resp
        }
        .build()
}
