package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.*
import com.kitsch.gx85sync.data.CameraLink
import com.kitsch.gx85sync.data.CameraRepository
import com.kitsch.gx85sync.net.SsdpClient
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Gx85ReplayTest {
    private fun fixture(name: String) = javaClass.getResource("/gx85/$name.xml")!!.readText()
    @Test fun capturedFaultAndPages() {
        MockWebServer().use { server ->
            for (name in listOf("701","first","last")) server.enqueue(MockResponse()
                .setResponseCode(if (name == "701") 500 else 200).setBody(fixture(name)))
            val url = server.url("/Server0/CDS_control").toString()
            val client = DlnaClient(OkHttpClient())
            assertThrows(PlaybackRequiredException::class.java) { runBlocking { client.probeTotalMatches(url) } }
            runBlocking {
                val first = client.browseLatestPage(url,1,10,158)
                assertEquals(16, first.totalPages)
                assertEquals(10, first.items.size)
                assertEquals("1730749", first.items.first().id)
                assertEquals("1730741",first.items[2].id)
                assertTrue(first.items.first().hasRaw && first.items.first().hasJpg)
                val last = client.browseLatestPage(url,16,10,158)
                assertEquals(8,last.items.size)
                assertEquals(158,last.totalMatches)
            }
            server.takeRequest()
            assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>148</StartingIndex>"))
            assertTrue(server.takeRequest().body.readUtf8().contains("<RequestedCount>8</RequestedCount>"))
        }
    }

    @Test fun realIdleSessionReentersPlaybackAndRetriesOnce() {
        MockWebServer().use { server ->
            for (name in listOf("device", "701", "play", "first")) {
                server.enqueue(MockResponse().setResponseCode(if (name == "701") 500 else 200)
                    .setBody(fixture(name)))
            }
            server.start()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val req = chain.request()
                chain.proceed(req.newBuilder().url(req.url.newBuilder()
                    .host(server.hostName).port(server.port).build()).build())
            }.build()
            var connected = true
            val camera = CameraRepository({ CameraLink(connected, null) }, SsdpClient(),
                DescriptionParser(), DlnaClient(client), client, discover = { null })
            runBlocking {
                val info = camera.connect("192.168.54.1")
                assertEquals("DMC-GX85",info.displayName)
                assertEquals("1.30",info.firmware)
                assertEquals(10,camera.browseLatestPage(1,10,158).items.size)
            }
            assertEquals(4,server.requestCount)
            server.takeRequest()
            val browse = server.takeRequest()
            assertTrue(server.takeRequest().path!!.contains("value=playmode"))
            assertEquals(browse.body.readUtf8(),server.takeRequest().body.readUtf8())
            connected = false
            assertThrows(NoCameraNetworkException::class.java) { runBlocking { camera.probeTotalMatches() } }
            assertEquals(4,server.requestCount)
        }
    }

    @Test fun mediaRequestsStayOnApprovedCamera() {
        MockWebServer().use { server ->
            val url = server.url("/DT1.JPG")
            val access = CameraAccess(url.host, "TEST-42")
            val request = okhttp3.Request.Builder().url(url).build()
            val client = com.kitsch.gx85sync.net.Http.thumbnailClient
            assertThrows(IllegalArgumentException::class.java) {
                client.cameraCall(request, CameraAccess("192.168.54.1", "wrong"))
            }
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/other"))
            client.cameraCall(request, access).execute().use { assertEquals(302, it.code) }
            server.enqueue(MockResponse().setBody("original"))
            openLumixOriginal(server.url("/DO1.JPG").toString(), access).use {
                assertEquals("original", it.stream.reader().readText())
            }
            repeat(2) {
                val sent = server.takeRequest()
                assertEquals("TEST-42", sent.getHeader("X-SESSION_ID"))
                assertEquals("identity", sent.getHeader("Accept-Encoding"))
            }
        }
    }

    @Test fun approvedSessionSurvivesPlaybackFaults() {
        MockWebServer().use { server ->
            for (name in listOf("device", "access", "play", "701", "701", "play", "701", "play", "first")) {
                server.enqueue(MockResponse().setResponseCode(if (name == "701") 500 else 200)
                    .setBody(if (name == "access") "ok,Camera,remote,encrypted,TEST-42" else fixture(name)))
            }
            server.start()
            val client = OkHttpClient.Builder().addInterceptor { chain ->
                val request = chain.request()
                chain.proceed(request.newBuilder().url(request.url.newBuilder()
                    .host(server.hostName).port(server.port).build()).build())
            }.build()
            val camera = CameraRepository({ CameraLink(true, null) }, SsdpClient(),
                DescriptionParser(), DlnaClient(client), client, discover = { null })
            runBlocking {
                val info = camera.connect("192.168.54.1")
                assertTrue(camera.startOfficialSession(info, "test", "test"))
            }
            assertThrows(PlaybackRequiredException::class.java) {
                runBlocking { camera.probeTotalMatches() }
            }
            assertEquals(4, server.requestCount)
            assertThrows(PlaybackRequiredException::class.java) {
                runBlocking { camera.browseLatestPage(1, 10, 158) }
            }
            assertEquals(7, server.requestCount)
            val requests = List(7) { server.takeRequest() }
            assertTrue(requests.none { it.path.orEmpty().contains("req_acc_can") })
            assertTrue(requests.take(2).all { it.getHeader("X-SESSION_ID") == null })
            assertTrue(requests.drop(2).all { it.getHeader("X-SESSION_ID") == "TEST-42" })
            runBlocking { camera.releaseSession() }
            assertTrue(server.takeRequest().path.orEmpty().contains("req_acc_can"))
            runBlocking { camera.probeTotalMatches() }
            assertNull(server.takeRequest().getHeader("X-SESSION_ID"))
        }
    }
}
