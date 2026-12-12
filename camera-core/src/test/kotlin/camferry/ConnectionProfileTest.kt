package camferry

import org.junit.Assert.*
import org.junit.Test

class ConnectionProfileTest {
    private val sony = ConnectionProfile(PREFIX+"sony", "body", "Camera", "192.168.122.1", AddressKind.DESCRIPTION)
    @Test fun modelAndPluginDefineStableNamespace() {
        assertNotEquals(sony.namespace,sony.copy(model="ILCE-7SM2").namespace)
        assertNotEquals(sony.namespace,sony.copy(plugin=PREFIX+"demo").namespace)
        assertEquals(sony.namespace,sony.copy(label="new").namespace)
    }
    @Test fun monitorUsesSelectedEndpoint() {
        assertEquals("192.168.4.1", sony.copy(defaultAddress = "192.168.4.1", kind = AddressKind.HTTP).networkHost(""))
        assertEquals("192.168.1.2", sony.networkHost("http://192.168.1.2:8000/desc"))
        assertNull(sony.copy(kind = AddressKind.NONE).networkHost(""))
    }

    @Test fun switchesKeepDefaultsAndRejectCollisions() {
        val extra = PluginSwitch("compact", "小图", false)
        val profile = sony.copy(switches = listOf(PluginSwitch("officialSession", "兼容模式"), extra))
        assertEquals(listOf(true, false), profile.switches.map { it.default })
        assertThrows(IllegalArgumentException::class.java) { sony.copy(switches = listOf(extra, extra)) }
        assertThrows(IllegalArgumentException::class.java) { sony.copy(switches = listOf(extra.copy(key = "bad.key"))) }
    }

    @Test fun addressRules() {
        assertEquals("192.168.122.1",sony.normalize(" "))
        assertEquals("http://192.168.1.2:8000/desc",sony.normalize(" http://192.168.1.2:8000/desc "))
        assertThrows(IllegalArgumentException::class.java) { sony.copy(kind = AddressKind.IPV4).normalize("192.168.1.2:8000") }
        assertThrows(IllegalArgumentException::class.java) { sony.copy(defaultAddress = "192.168.4.1", kind = AddressKind.HTTP).normalize("192.168.1.2/desc") }
        listOf("http://user@192.168.1.2","192.168.1.2/?token=bad","192.168.1.300","not-ip","192.168.1.2:65536").forEach {
            assertThrows(IllegalArgumentException::class.java) { sony.normalize(it) }
        }
    }
}
