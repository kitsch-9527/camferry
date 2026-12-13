package com.kitsch.gx85sync

import com.kitsch.gx85sync.data.CameraLink
import com.kitsch.gx85sync.data.CameraRepository
import com.kitsch.gx85sync.net.SsdpClient
import com.kitsch.gx85sync.protocol.*
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.*
import org.junit.Test

class LumixSyncTest {
    private fun camera(server: MockWebServer): CameraRepository {
        val client = OkHttpClient.Builder().addInterceptor { chain ->
            val req = chain.request()
            chain.proceed(req.newBuilder().url(req.url.newBuilder()
                .host(server.hostName).port(server.port).build()).build())
        }.build()
        return CameraRepository({ CameraLink(true, null) }, SsdpClient(), DescriptionParser(),
            DlnaClient(client), client, discover = { null })
    }

    private fun device(model: String) =
        "<root><device><manufacturer>Panasonic</manufacturer><modelNumber>$model</modelNumber></device></root>"

    private fun page(id: Int, total: Int = 1) = """
        <response><Result><![CDATA[<DIDL-Lite><item id="$id">
        <creationDate>2026-02-03T12:30:00+08:00</creationDate>
        <res>DT$id.JPG</res><res>/DL$id.JPG</res><res>DO$id.RW2</res>
        <res>DO$id.JPG</res><res protocolInfo="PANASONIC.COM_PN=CAM_ORG">http://other.example/x.JPG</res>
        </item></DIDL-Lite>]]></Result><NumberReturned>1</NumberReturned>
        <TotalMatches>$total</TotalMatches></response>
    """.trimIndent()

    private fun MockWebServer.reply(body: String, status: Int = 200) =
        enqueue(MockResponse().setResponseCode(status).setBody(body))

    private fun MockWebServer.grant(token: String) {
        reply("ok,01020304")
        reply("ok,Camera,remote,encrypted,$token")
        repeat(4) { reply("<camrply><result>ok</result></camrply>") }
    }

    @Test fun syncGrantsAreRenewedPerPhotoAndNeverReleasedBetweenFiles() {
        MockWebServer().use { server ->
            server.start()
            val repo = camera(server)
            server.reply(device("DC-S5M2"))
            server.grant("first")
            server.reply("", 404)
            server.reply("<info><total_content_number>3</total_content_number></info>")
            server.reply(page(1))
            server.reply(page(3))
            for (i in 1..2) {
                server.grant("photo$i")
                server.reply(page(1))
            }
            runBlocking {
                val info = repo.connect("192.168.54.1")
                assertTrue(repo.startOfficialSession(info, "ABCD", "test"))
                assertTrue(repo.requiresFileGrant)
                val page = repo.browseLatestPage(1, 1)
                assertEquals(3, page.totalMatches)
                val photo = page.items.single()
                assertEquals("http://192.168.54.1:50001/DO3.JPG", photo.url)
                assertTrue(photo.hasRaw && photo.hasJpg)
                assertNotNull(photo.capturedAtMillis)
                assertTrue(photo.thumbnailUrl!!.endsWith("/DT3.JPG"))
                assertTrue(photo.largeThumbnailUrl!!.endsWith("/DL3.JPG"))
                for (i in 1..2) {
                    repo.prepareFile()
                    assertEquals("photo$i", repo.access?.id)
                }
            }
            val calls = List(server.requestCount) { server.takeRequest() }
            assertEquals(25, calls.size)
            assertTrue(calls[7].getHeader("SOAPAction")!!.contains("GetProtocolInfo"))
            assertTrue(calls.none { "req_acc_can" in it.path.orEmpty() })
            assertTrue(calls[10].body.readUtf8().contains("<StartingIndex>2</StartingIndex>"))
            for (start in listOf(1, 11, 18)) {
                assertEquals("req_acc_g", calls[start].requestUrl!!.queryParameter("type"))
                assertNull(calls[start].getHeader("X-SESSION_ID"))
                val approval = calls[start + 1].requestUrl!!
                assertEquals("req_acc_e", approval.queryParameter("type"))
                assertEquals("40404040", approval.queryParameter("value"))
                assertTrue(calls[start + 2].path!!.contains("capability"))
                assertTrue(calls[start + 3].path!!.contains("getstate"))
                assertTrue(calls[start + 4].path!!.contains("curmenu"))
                assertTrue(calls[start + 5].path!!.contains("playmode"))
            }
            assertEquals("photo1", calls[17].getHeader("X-SESSION_ID"))
            assertEquals("photo2", calls[24].getHeader("X-SESSION_ID"))
        }
    }

    @Test fun challengeUnsupportedUsesNormalApprovalAndRetriesDeniedPageOnce() {
        MockWebServer().use { server ->
            server.start()
            val repo = camera(server)
            server.reply(device("DC-G100D"))
            server.reply("err_non_support")
            server.reply("ok,Camera,remote,open")
            repeat(4) { server.reply("ok") }
            server.reply("ok")
            server.reply("", 403)
            server.grant("renewed")
            server.reply(page(2))
            runBlocking {
                assertTrue(repo.startOfficialSession(repo.connect("192.168.54.1"), "ABCD", "phone"))
                assertEquals("2", repo.browseLatestPage(1, 1, 1).items.single().id)
            }
            val calls = List(server.requestCount) { server.takeRequest() }
            assertEquals("req_acc", calls[2].requestUrl!!.queryParameter("type"))
            assertEquals("renewed", calls.last().getHeader("X-SESSION_ID"))
            assertEquals(calls[8].body.readUtf8(), calls.last().body.readUtf8())
        }
    }

    @Test fun cachedControlPathAndShortPages() {
        MockWebServer().use { server ->
            val url = server.url("/Server0/CDS_control").toString()
            server.reply("", 404)
            server.reply(page(1, 2))
            server.reply(page(2, 2))
            val result = runBlocking { DlnaClient(OkHttpClient()).browseLatestPage(url, 1, 2, 2) }
            assertEquals(listOf("2", "1"), result.items.map { it.id })
            assertEquals("/Server0/CDS_control", server.takeRequest().path)
            repeat(2) { assertEquals("/Lumix/Server0/CDS_control", server.takeRequest().path) }
        }
    }

    @Test fun syncMediaUsesOneRequestAndRejectsForeignHostAndRedirects() {
        MockWebServer().use { server ->
            val url = server.url("/DO1.JPG")
            val access = CameraAccess(url.host, "token")
            assertThrows(IllegalArgumentException::class.java) { openSyncPhoto(url.toString(), "other", access) }
            server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", "/elsewhere"))
            assertThrows(CameraHttpException::class.java) { openSyncPhoto(url.toString(), url.host, access) }
            server.reply("sample")
            openSyncPhoto(url.toString(), url.host, access).use {
                assertEquals(6L, it.total)
                assertEquals("sample", it.stream.reader().readText())
            }
            assertEquals(2, server.requestCount)
            repeat(2) {
                val req = server.takeRequest()
                assertEquals("token", req.getHeader("X-SESSION_ID"))
                assertEquals("identity", req.getHeader("Accept-Encoding"))
            }
        }
    }

    @Test fun embeddedDirectoryAndModelSelection() {
        val xml = page(12).replace("<![CDATA[", "").replace("]]>", "")
        assertEquals("12", DidlParser().parseBrowseResponse(xml, cameraHost = "192.168.54.1").items.single().id)
        for (name in listOf("DC-G100D", "DC-S5M2", "DC-S5M2X", "DC-GH6", "DC-G9M2", "DC-S9")) {
            assertTrue(DescriptionParser().parse(device(name), "http://192.168.54.1/ddd").prefersSync)
        }
        for (name in listOf("DMC-GX85", "DC-GX9", "DMC-GX7", "DMC-LX10", "DC-GH5")) {
            assertFalse(DescriptionParser().parse(device(name), "http://192.168.54.1/ddd").prefersSync)
        }
    }

    @Test fun missingThumbnailDerivedOnlyFromCameraOriginal() {
        val xml = page(88).replace("<res>DT88.JPG</res><res>/DL88.JPG</res>", "")
        val photo = DidlParser().parseBrowseResponse(xml, cameraHost = "192.168.54.1").items.single()
        assertEquals("http://192.168.54.1:50001/DT88.JPG", photo.thumbnailUrl)
        assertTrue(photo.hasJpg && photo.hasRaw)
        val foreign = xml.replace("<res>DO88.RW2</res>", "").replace("<res>DO88.JPG</res>", "")
        assertTrue(DidlParser().parseBrowseResponse(foreign, cameraHost = "192.168.54.1").items.isEmpty())
    }

    @Test fun refreshResumesAtDeniedOffsetAndIsBounded() {
        MockWebServer().use { server ->
            val url = server.url("/Server0/CDS_control").toString()
            val client = DlnaClient(OkHttpClient())
            server.reply(page(1, 2))
            server.reply("", 403)
            server.reply(page(2, 2))
            var renewals = 0
            val result = runBlocking { client.browseLatestPage(url, 1, 2, 2) { renewals++ } }
            assertEquals(1, renewals)
            assertEquals(2, result.items.size)
            server.takeRequest()
            repeat(2) { assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>1</StartingIndex>")) }
            repeat(2) { server.reply("", 403) }
            assertThrows(CameraHttpException::class.java) {
                runBlocking { client.browseLatestPage(url, 1, 2, 2) { renewals++ } }
            }
            assertEquals(2, renewals)
        }
    }

    @Test fun oversizedTailIsRepairedWithoutDuplicatingOlderRows() {
        MockWebServer().use { server ->
            val url = server.url("/Server0/CDS_control").toString()
            server.reply(page(2, 55).replace("<NumberReturned>1", "<NumberReturned>70"))
            server.reply(page(55, 55))
            val result = runBlocking { DlnaClient(OkHttpClient()).browseLatestPage(url, 1, 1, 55) }
            assertEquals("55", result.items.single().id)
            assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>54</StartingIndex>"))
            assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>5</StartingIndex>"))
        }
    }

    @Test fun fullScanAdvancesByGroupsNotExpandedFiles() {
        MockWebServer().use { server ->
            val url = server.url("/Server0/CDS_control").toString()
            val ids = (1000001..1000320).toList()
            for (group in ids.chunked(50)) {
                val rows = group.joinToString("") { id ->
                    """<item id="$id"><res>http://192.168.54.1:50001/DO$id.JPG</res>
                    <res>http://192.168.54.1:50001/DO$id.RW2</res></item>"""
                }
                server.reply("""<BrowseResponse><Result><![CDATA[<DIDL-Lite>$rows</DIDL-Lite>]]></Result>
                    <NumberReturned>${group.size}</NumberReturned><TotalMatches>320</TotalMatches></BrowseResponse>""")
            }
            val scan = runBlocking { DlnaClient(OkHttpClient()).browseAll(url) }
            assertEquals(320, scan.totalMatches)
            assertEquals(ids, scan.items.map { it.id.toInt() })
            assertTrue(scan.items.all { it.hasJpg && it.hasRaw })
            assertEquals(7, server.requestCount)
            for (start in 0..300 step 50) {
                assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>$start</StartingIndex>"))
            }
        }
    }
}
