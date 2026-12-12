package com.kitsch.gx85sync.net

import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.protocol.Gx85Defaults
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException

data class SsdpResult(
    val location: String,
    val usn: String?,
    val server: String?,
    val sourceIp: String?,
)

class SsdpClient {
    fun discover(
        cameraIp: String = Gx85Defaults.CAMERA_IP,
        timeoutMs: Int = 2500,
    ): SsdpResult? {
        val message = buildString {
            append("M-SEARCH * HTTP/1.1\r\n")
            append("HOST: ${Gx85Defaults.SSDP_GROUP}:${Gx85Defaults.SSDP_PORT}\r\n")
            append("MAN: \"ssdp:discover\"\r\n")
            append("MX: 2\r\n")
            append("ST: ${Gx85Defaults.ST_MEDIA_SERVER}\r\n")
            append("\r\n")
        }
        AppLog.d("SSDP", "单播 M-SEARCH -> $cameraIp:${Gx85Defaults.SSDP_PORT}")
        return runCatching {
            DatagramSocket().use { socket ->
                socket.soTimeout = timeoutMs
                val address = InetAddress.getByName(cameraIp)
                val request = DatagramPacket(
                    message.toByteArray(Charsets.US_ASCII),
                    message.toByteArray(Charsets.US_ASCII).size,
                    address,
                    Gx85Defaults.SSDP_PORT,
                )
                socket.send(request)
                val buffer = ByteArray(8192)
                val started = System.currentTimeMillis()
                while (System.currentTimeMillis() - started < timeoutMs) {
                    val response = DatagramPacket(buffer, buffer.size)
                    try {
                        socket.receive(response)
                    } catch (_: SocketTimeoutException) {
                        break
                    }
                    val text = String(response.data, 0, response.length, Charsets.ISO_8859_1)
                    if (!text.startsWith("HTTP/1.1 200") && !text.startsWith("HTTP/1.0 200")) {
                        continue
                    }
                    val headers = parseHeaders(text)
                    val location = headers["location"]?.trim()?.trim('"')
                        ?.takeIf { it.isNotBlank() }
                        ?: continue
                    AppLog.d("SSDP", "LOCATION=$location USN=${headers["usn"]}")
                    return@use SsdpResult(
                        location = location,
                        usn = headers["usn"],
                        server = headers["server"],
                        sourceIp = response.address.hostAddress,
                    )
                }
                null
            }
        }.onFailure {
            AppLog.w("SSDP", "单播失败: ${it.message}")
        }.getOrNull()
    }

    private fun parseHeaders(text: String): Map<String, String> {
        val result = linkedMapOf<String, String>()
        text.split("\r\n").drop(1).forEach { line ->
            val index = line.indexOf(':')
            if (index > 0) {
                val key = line.substring(0, index).trim().lowercase()
                val value = line.substring(index + 1).trim()
                if (value.isNotEmpty()) result[key] = value
            }
        }
        return result
    }
}
