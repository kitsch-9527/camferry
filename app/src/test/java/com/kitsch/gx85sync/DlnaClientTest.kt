package com.kitsch.gx85sync

import com.kitsch.gx85sync.net.Http
import com.kitsch.gx85sync.protocol.DlnaClient
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class DlnaClientTest {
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
    fun sendsPanasonicBrowseAndParsesResponse() = runBlocking {
        val didl = """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
              xmlns:dc="http://purl.org/dc/elements/1.1/"
              xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="1730687" parentID="0" restricted="1">
                <dc:title>173-0687</dc:title>
                <upnp:class>object.item.imageItem</upnp:class>
                <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW_JPG">http://192.168.54.1:50001/DO1730687.JPG</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()
        val escaped = didl
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        val soap = """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                  <Result>__DIDL__</Result>
                  <NumberReturned>1</NumberReturned>
                  <TotalMatches>1</TotalMatches>
                  <UpdateID>0</UpdateID>
                </u:BrowseResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent().replace("__DIDL__", escaped)

        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/xml; charset=utf-8")
                .setBody(soap),
        )

        val page = DlnaClient(Http.client).browse(
            server.url("/Server0/CDS_control").toString(),
            startIndex = 0,
            count = 50,
        )

        assertEquals(1, page.items.size)
        assertEquals("1730687", page.items.first().id)
        assertTrue(page.items.first().isDownloadable)

        val request = server.takeRequest()
        assertEquals("POST", request.method)
        val body = request.body.readUtf8()
        assertTrue(body.contains("<ObjectID>0</ObjectID>"))
        assertTrue(body.contains("<RequestedCount>50</RequestedCount>"))
        assertTrue(body.contains("<pana:X_FromCP>LumixLink2.0</pana:X_FromCP>"))
        assertTrue(
            request.getHeader("SOAPAction")
                .orEmpty()
                .contains("urn:schemas-upnp-org:service:ContentDirectory:1#Browse"),
        )
    }

    @Test
    fun browseAllFetchesBeyond2000Items() = runBlocking {
        val total = 45
        val pages = 45
        for (index in 0 until pages) {
            val id = 1000000 + index
            val didl = """
                <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
                  xmlns:dc="http://purl.org/dc/elements/1.1/"
                  xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
                  <item id="$id" parentID="0" restricted="0">
                    <dc:title>100-$index</dc:title>
                    <upnp:class>object.item.imageItem</upnp:class>
                    <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_ORG">http://192.168.54.1:50001/DO$id.JPG</res>
                  </item>
                </DIDL-Lite>
            """.trimIndent()
            val escaped = didl.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
            val soap = """
                <?xml version="1.0" encoding="utf-8"?>
                <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
                  <s:Body>
                    <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                      <Result>__DIDL__</Result>
                      <NumberReturned>1</NumberReturned>
                      <TotalMatches>$total</TotalMatches>
                      <UpdateID>0</UpdateID>
                    </u:BrowseResponse>
                  </s:Body>
                </s:Envelope>
            """.trimIndent().replace("__DIDL__", escaped)
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/xml; charset=utf-8")
                    .setBody(soap),
            )
        }

        val result = DlnaClient(Http.client).browseAll(server.url("/Server0/CDS_control").toString())
        assertEquals(total, result.items.size)
        assertEquals(total, result.totalMatches)
    }
}
