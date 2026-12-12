package com.kitsch.gx85sync

import com.kitsch.gx85sync.net.Http
import com.kitsch.gx85sync.protocol.CamCgiClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class CamCgiClientTest {
    private lateinit var server: MockWebServer

    @Before
    fun setUp() {
        server = MockWebServer()
        server.start()
    }

    @After
    fun tearDown() {
        server.shutdown()
    }

    @Test
    fun parsesCsvPendingThenOkAndSendsOfficialQuery() = runBlocking {
        val url = server.url("/cam.cgi").toString()
        val client = CamCgiClient(Http.client)

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain")
                .setBody("ok_under_research,GX85-ABCDEF,remote,open"),
        )
        val pending = client.requestAccess(url, "4D454930-0100-1000-8001-000000000001", "PGU110")
        assertTrue(pending.isPending)
        assertEquals("GX85-ABCDEF", pending.cameraSsid)
        assertEquals("remote", pending.usecase)
        assertEquals("open", pending.accessMode)

        val firstRequest = server.takeRequest()
        val path = firstRequest.path.orEmpty()
        assertTrue(path.contains("mode=accctrl"))
        assertTrue(path.contains("type=req_acc"))
        assertTrue(path.contains("value=4D454930-0100-1000-8001-000000000001"))
        assertTrue(path.contains("value2=PGU110"))

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/plain")
                .setBody("ok,GX85-ABCDEF,remote,encrypted"),
        )
        val ok = client.requestAccess(url, "4D454930-0100-1000-8001-000000000001", "PGU110")
        assertTrue(ok.isOk)
        assertEquals("encrypted", ok.accessMode)
    }

    @Test
    fun parsesXmlResultsAndReleaseQuery() = runBlocking {
        val url = server.url("/cam.cgi").toString()
        val client = CamCgiClient(Http.client)

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/xml")
                .setBody("<?xml version=\"1.0\"?><camrply><result>ok</result></camrply>"),
        )
        val release = client.release(url, "UUID-1")
        assertTrue(release.isOk)
        val request = server.takeRequest()
        assertTrue(request.path.orEmpty().contains("type=req_acc_can"))
        assertTrue(request.path.orEmpty().contains("value=UUID-1"))
    }

    @Test
    fun retriesPlayModeOnReject() = runBlocking {
        val url = server.url("/cam.cgi").toString()
        val client = CamCgiClient(Http.client)

        server.enqueue(
            MockResponse().setBody("<?xml version=\"1.0\"?><camrply><result>err_reject</result></camrply>"),
        )
        server.enqueue(
            MockResponse().setBody("<?xml version=\"1.0\"?><camrply><result>ok</result></camrply>"),
        )

        val result = client.playMode(url)
        assertTrue(result.isOk)
        val first = server.takeRequest()
        assertTrue(first.path.orEmpty().contains("mode=camcmd"))
        assertTrue(first.path.orEmpty().contains("value=playmode"))
    }
}
