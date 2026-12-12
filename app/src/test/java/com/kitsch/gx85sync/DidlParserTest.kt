package com.kitsch.gx85sync

import com.kitsch.gx85sync.data.DownloadRepository
import com.kitsch.gx85sync.protocol.parseCameraDateTime
import com.kitsch.gx85sync.data.SettingsStore
import com.kitsch.gx85sync.protocol.DidlParser
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.protocol.PlaybackRequiredException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class DidlParserTest {
    private val didl = """
        <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
          xmlns:dc="http://purl.org/dc/elements/1.1/"
          xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
          <item id="1730687" parentID="0" restricted="1">
            <dc:title>173-0687</dc:title>
            <dc:date>2025-09-08T10:00:00+08:00</dc:date>
            <upnp:class>object.item.imageItem</upnp:class>
            <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW_JPG">http://192.168.54.1:50001/DO1730687.JPG</res>
            <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_TN">http://192.168.54.1:50001/DT1730687.JPG</res>
            <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_LRGTN">http://192.168.54.1:50001/DL1730687.JPG</res>
            <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW">http://192.168.54.1:50001/DO1730687.RW2</res>
          </item>
          <item id="1003966" parentID="0" restricted="1">
            <dc:title>100-3966</dc:title>
            <upnp:class>object.item.imageItem</upnp:class>
            <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=UNKNOWN_DATA">http://192.168.54.1:50001/DO1003966.JPG</res>
          </item>
        </DIDL-Lite>
    """.trimIndent()

    private fun soap(didl: String, number: Int = 2, total: Int = 103): String {
        val escaped = didl
            .replace("&", "&amp;")
            .replace("<", "&lt;")
            .replace(">", "&gt;")
        return """
            <?xml version="1.0" encoding="utf-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <u:BrowseResponse xmlns:u="urn:schemas-upnp-org:service:ContentDirectory:1">
                  <Result>__DIDL__</Result>
                  <NumberReturned>$number</NumberReturned>
                  <TotalMatches>$total</TotalMatches>
                  <UpdateID>1</UpdateID>
                </u:BrowseResponse>
              </s:Body>
            </s:Envelope>
        """.trimIndent().replace("__DIDL__", escaped)
    }

    @Test
    fun parsesItemsAndClassifiesNativeVsForeign() {
        val page = DidlParser().parseBrowseResponse(soap(didl))
        assertEquals(2, page.numberReturned)
        assertEquals(103, page.totalMatches)
        assertEquals(2, page.items.size)

        val native = page.items.first { it.id == "1730687" }
        assertTrue(native.isDownloadable)
        assertTrue(native.hasJpg)
        assertTrue(native.hasRaw)
        assertEquals("CAM_RAW_JPG", native.protocolInfo)
        assertEquals("CAM_RAW", native.rawProtocolInfo)
        assertEquals("GX85_1730687.JPG", native.displayName)
        assertEquals("GX85_1730687.RW2", native.rawDisplayName)
        assertEquals("http://192.168.54.1:50001/DO1730687.JPG", native.url)
        assertEquals("http://192.168.54.1:50001/DO1730687.RW2", native.rawUrl)
        assertEquals("http://192.168.54.1:50001/DT1730687.JPG", native.thumbnailUrl)
        assertEquals("http://192.168.54.1:50001/DL1730687.JPG", native.largeThumbnailUrl)
        assertEquals(java.time.Instant.parse("2025-09-08T02:00:00Z").toEpochMilli(), native.capturedAtMillis)
        assertEquals(
            listOf(DownloadFileType.JPG, DownloadFileType.RW2),
            native.availableTypes(DownloadFormat.JPG_AND_RAW),
        )

        val foreign = page.items.first { it.id == "1003966" }
        assertFalse(foreign.isDownloadable)
        assertFalse(foreign.hasJpg)
        assertFalse(foreign.hasRaw)
        assertTrue(foreign.isUnsupported)
        assertNull(foreign.protocolInfo)
        assertNull(foreign.rawUrl)
    }

    @Test
    fun parsesRawOnlyItemAndValidatesHeaders() {
        val rawOnlyDidl = """
            <DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/"
              xmlns:dc="http://purl.org/dc/elements/1.1/"
              xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">
              <item id="1730700" parentID="0" restricted="0">
                <dc:title>173-0700</dc:title>
                <upnp:class>object.item.imageItem</upnp:class>
                <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_TN">http://192.168.54.1:50001/DT1730700.JPG</res>
                <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW">http://192.168.54.1:50001/DO1730700.RW2</res>
              </item>
            </DIDL-Lite>
        """.trimIndent()

        val page = DidlParser().parseBrowseResponse(soap(rawOnlyDidl, number = 1, total = 1))
        val item = page.items.single()
        assertTrue(item.isDownloadable)
        assertFalse(item.hasJpg)
        assertTrue(item.hasRaw)
        assertFalse(item.isDownloadableFor(DownloadFormat.JPG))
        assertTrue(item.isDownloadableFor(DownloadFormat.RAW))
        assertTrue(item.isDownloadableFor(DownloadFormat.JPG_AND_RAW))
        assertEquals(listOf(DownloadFileType.RW2), item.availableTypes(DownloadFormat.JPG_AND_RAW))
        assertEquals("http://192.168.54.1:50001/DO1730700.RW2", item.urlFor(DownloadFileType.RW2))
        assertNull(item.urlFor(DownloadFileType.JPG))

        val rw2Magic = byteArrayOf(0x49, 0x49, 0x55, 0x00)
        val jpgMagic = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE1.toByte())
        assertTrue(DownloadRepository.isValidFileHeader(DownloadFileType.RW2, rw2Magic, 4, 19_525_632L))
        assertFalse(DownloadRepository.isValidFileHeader(DownloadFileType.RW2, jpgMagic, 4, 19_525_632L))
        assertTrue(DownloadRepository.isValidFileHeader(DownloadFileType.JPG, jpgMagic, 4, 3_271_680L))
        assertFalse(DownloadRepository.isValidFileHeader(DownloadFileType.JPG, rw2Magic, 4, 3_271_680L))

        assertNotNull(parseCameraDateTime("2026-11-30T17:37:12"))
        assertNull(parseCameraDateTime("invalid"))

        assertEquals(
            SettingsStore.DEFAULT_RAW_PATH_LABEL,
            SettingsStore.formatTreeUriPath(null),
        )
        assertEquals(
            "内部存储/Pictures/GX85_RAW",
            SettingsStore.formatTreeUriPath(
                "content://com.android.externalstorage.documents/tree/primary%3APictures%2FGX85_RAW",
            ),
        )
        assertEquals(
            "SDCARD/DCIM/RAW",
            SettingsStore.formatTreeUriPath(
                "content://com.android.externalstorage.documents/tree/SDCARD%3ADCIM%2FRAW",
            ),
        )
    }

    @Test
    fun throwsPlaybackRequiredOn701Fault() {
        val fault = """
            <?xml version="1.0"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
              <s:Body>
                <s:Fault>
                  <faultcode>s:Client</faultcode>
                  <faultstring>UPnPError</faultstring>
                  <detail>
                    <UPnPError xmlns="urn:schemas-upnp-org:control-1-0">
                      <errorCode>701</errorCode>
                      <errorDescription>No such object</errorDescription>
                    </UPnPError>
                  </detail>
                </s:Fault>
              </s:Body>
            </s:Envelope>
        """.trimIndent()
        assertThrows(PlaybackRequiredException::class.java) {
            DidlParser().parseBrowseResponse(fault, 500)
        }
    }
}
