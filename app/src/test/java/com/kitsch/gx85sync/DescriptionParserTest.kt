package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.DescriptionParser
import com.kitsch.gx85sync.protocol.NotLumixException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Test

class DescriptionParserTest {
    private val xml = """
        <?xml version="1.0"?>
        <root xmlns="urn:schemas-upnp-org:device-1-0" xmlns:pana="urn:schemas-panasonic-com:pana">
          <device>
            <deviceType>urn:schemas-upnp-org:device:MediaServer:1</deviceType>
            <friendlyName>GX85-ABCDEF</friendlyName>
            <manufacturer>Panasonic</manufacturer>
            <modelName>LUMIX</modelName>
            <modelNumber>DMC-GX85</modelNumber>
            <UDN>uuid:4D454930-0100-1000-8000-020000ABCDEF</UDN>
            <pana:X_AdditionalFunction>CPRemoteView</pana:X_AdditionalFunction>
            <pana:X_FirmVersion>1.30</pana:X_FirmVersion>
            <pana:X_CamCategory>MirrorlessILC</pana:X_CamCategory>
            <serviceList>
              <service>
                <serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <serviceId>urn:upnp-org:serviceId:ContentDirectory</serviceId>
                <controlURL>http://192.168.54.1:60606/Server0/CDS_control</controlURL>
              </service>
            </serviceList>
          </device>
        </root>
    """.trimIndent()

    @Test
    fun parsesGx85Description() {
        val info = DescriptionParser().parse(
            xml,
            "http://192.168.54.1:60606/020000ABCDEF/Server0/ddd",
        )
        assertEquals("DMC-GX85", info.modelNumber)
        assertEquals("LUMIX", info.modelName)
        assertEquals("Panasonic", info.manufacturer)
        assertEquals("1.30", info.firmware)
        assertEquals("MirrorlessILC", info.camCategory)
        assertEquals(
            "http://192.168.54.1:60606/Server0/CDS_control",
            info.cdsControlUrl,
        )
        assertEquals("192.168.54.1", info.host)
    }

    @Test
    fun rejectsNonLumixDevice() {
        val other = xml.replace("Panasonic", "Canon")
        assertThrows(NotLumixException::class.java) {
            DescriptionParser().parse(
                other,
                "http://192.168.54.1:60606/020000ABCDEF/Server0/ddd",
            )
        }
    }
}
