package com.kitsch.gx85sync.protocol

import camferry.Transfer
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone
import com.kitsch.gx85sync.net.Http
import okhttp3.Request
import java.io.IOException

fun openLumixOriginal(url: String): Transfer {
    val request = Request.Builder().url(url).header("User-Agent", Http.UA_DOWNLOAD).build()
    val response = Http.downloadClient.newCall(request).execute()
    try {
        if (!response.isSuccessful) throw CameraHttpException(response.code, "HTTP ${response.code}")
        val body = response.body ?: throw IOException("响应没有 body")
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
