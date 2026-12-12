package com.kitsch.gx85sync

import com.kitsch.gx85sync.net.Http
import okhttp3.Request
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HttpThumbnailClientTest {

    @Test
    fun thumbnailClient_limitsPerHostConcurrency_andUsesCameraUserAgent() {
        val client = Http.thumbnailClient
        assertTrue(
            "Camera thumbnail client should cap maxRequestsPerHost to 1..2 to avoid choking GX85 HTTP server",
            client.dispatcher.maxRequestsPerHost in 1..2
        )

        MockWebServer().use { server ->
            server.enqueue(MockResponse().setResponseCode(200).setBody("ok"))
            server.start()

            val request = Request.Builder().url(server.url("/DT1730687.JPG")).build()
            client.newCall(request).execute().use { response ->
                assertEquals(200, response.code)
            }

            val recorded = server.takeRequest()
            assertEquals(Http.UA_DOWNLOAD, recorded.getHeader("User-Agent"))
        }
    }
}
