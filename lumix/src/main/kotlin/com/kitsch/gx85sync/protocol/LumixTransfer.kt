package com.kitsch.gx85sync.protocol

import camferry.Transfer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.kitsch.gx85sync.net.Http
import okhttp3.Request

class CameraAccess(val host: String, val id: String)

// Only the selected camera may receive the optional approval token.
fun okhttp3.OkHttpClient.cameraCall(request: Request, access: CameraAccess?): okhttp3.Call {
    val url = request.url
    val builder = request.newBuilder()
        .header("Accept-Encoding", "identity").header("Connection", "close")
    if (access != null) {
        require(url.scheme == "http" && url.host == access.host && url.username.isEmpty() && url.password.isEmpty())
        builder.header("X-SESSION_ID", access.id)
    }
    return newBuilder().followRedirects(false).followSslRedirects(false).build().newCall(builder.build())
}

fun openLumixOriginal(url: String, access: CameraAccess? = null): Transfer {
    val request = Request.Builder().url(url).header("User-Agent", Http.UA_DOWNLOAD).build()
    val response = Http.downloadClient.cameraCall(request, access).execute()
    try {
        if (!response.isSuccessful) throw CameraHttpException(response.code, "HTTP ${response.code}")
        val body = response.body
        val total = response.header("X-FILE_SIZE")?.toLongOrNull()?.takeIf { it > 0 }
            ?: body.contentLength().takeIf { it >= 0 }
        return Transfer(body.byteStream(), 0, total, parseCameraDateTime(response.header("X-REC_DATE_TIME")))
    } catch (error: Exception) {
        response.close()
        throw error
    }
}

fun parseCameraDateTime(header: String?): Long? {
    val cleaned = header?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val formatter = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", Locale.US).apply {
        timeZone = TimeZone.getDefault()
        isLenient = false
    }
    return runCatching { formatter.parse(cleaned)?.time }.getOrNull()
}

// Sync bodies can reset pooled clients on the media port. Keep each grant on one
// unproxied request to the approved camera, with no redirects or transparent gzip.
fun openSyncPhoto(
    url: String, host: String, access: CameraAccess?, onRotation: ((String?) -> Unit)? = null,
): Transfer {
    val target = Request.Builder().url(url).build().url
    require(target.scheme == "http" && target.host == host && target.username.isEmpty() && target.password.isEmpty())
    require(access == null || access.host == host)
    val connection = target.toUrl().openConnection(java.net.Proxy.NO_PROXY) as java.net.HttpURLConnection
    try {
        connection.apply {
            instanceFollowRedirects = false
            useCaches = false
            connectTimeout = 5000
            readTimeout = 20000
            setRequestProperty("User-Agent", Http.UA_BROWSE)
            setRequestProperty("Accept-Encoding", "identity")
            setRequestProperty("Accept", "*/*")
            setRequestProperty("Connection", "close")
            if (access != null) setRequestProperty("X-SESSION_ID", access.id)
        }
        val status = connection.responseCode
        if (status != 200) throw CameraHttpException(status, "原片 HTTP $status")
        val total = connection.getHeaderField("X-FILE_SIZE")?.trim()?.toLongOrNull()?.takeIf { it > 0 }
            ?: connection.contentLengthLong.takeIf { it >= 0 }
        onRotation?.invoke(connection.getHeaderField("X-ROTATE_INFO"))
        val date = parseCameraDateTime(connection.getHeaderField("X-REC_DATE_TIME"))
        val stream = object : java.io.FilterInputStream(connection.inputStream) {
            override fun close() {
                try { super.close() } finally { connection.disconnect() }
            }
        }
        return Transfer(stream, 0, total, date)
    } catch (failure: Exception) {
        connection.disconnect()
        throw failure
    }
}
