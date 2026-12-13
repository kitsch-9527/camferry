package com.kitsch.gx85sync.platform

import camferry.Transfer
import com.kitsch.gx85sync.protocol.CameraHttpException
import okhttp3.OkHttpClient
import okhttp3.Request
import java.net.Proxy
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit
import javax.net.SocketFactory

/** Use the camera Wi-Fi socket only for this request. Never follow a plugin URL off the selected camera. */
internal object NetworkOriginal {
    private val client = OkHttpClient.Builder().followRedirects(false).followSslRedirects(false)
        .proxy(Proxy.NO_PROXY).readTimeout(20, TimeUnit.SECONDS).build()

    fun open(sockets: SocketFactory, address: String, url: String, agent: String,
             lengthHeader: String, dateHeader: String, cameraSession: String? = null): Transfer {
        val request = Request.Builder().url(url).header("User-Agent", agent)
            .header("Accept-Encoding", "identity").header("Connection", "close").build()
        require(request.url.scheme == "http" && request.url.host == address && request.url.username.isEmpty() && request.url.password.isEmpty())
        val authorized = if (cameraSession == null) request else {
            require(cameraSession.length in 1..256 && cameraSession.all { it in '!'..'~' })
            request.newBuilder().header("X-SESSION_ID", cameraSession).build()
        }
        val response = client.newBuilder().socketFactory(sockets).build().newCall(authorized).execute()
        try {
            if (response.code != 200) throw CameraHttpException(response.code,"HTTP ${response.code}")
            val body = requireNotNull(response.body)
            val total = response.header(lengthHeader)?.trim()?.toLongOrNull()?.takeIf { it > 0 }
                ?: body.contentLength().takeIf { it >= 0 }
            val date = response.header(dateHeader)?.let { value ->
                runCatching { LocalDateTime.parse(value.trim()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            }
            return Transfer(body.byteStream(), 0, total, date)
        } catch (error: Exception) {
            response.close()
            throw error
        }
    }
}
