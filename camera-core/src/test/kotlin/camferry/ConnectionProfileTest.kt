package camferry

import org.junit.Assert.*
import org.junit.Test

class ConnectionProfileTest {
    private val sony = ConnectionProfile.legacy(PREFIX+"sony")
    @Test fun modelAndPluginDefineStableNamespace() {
        assertNotEquals(sony.namespace,sony.copy(model="ILCE-7SM2").namespace)
        assertNotEquals(sony.namespace,sony.copy(plugin=PREFIX+"demo").namespace)
        assertEquals(sony.namespace,sony.copy(label="new").namespace)
    }
    @Test fun addressRules() {
        assertEquals("192.168.122.1",sony.normalize(" "))
        assertEquals("http://192.168.1.2:8000/desc",sony.normalize(" http://192.168.1.2:8000/desc "))
        assertThrows(IllegalArgumentException::class.java) { ConnectionProfile.gx85.normalize("192.168.1.2:8000") }
        assertThrows(IllegalArgumentException::class.java) { ConnectionProfile.legacy(PREFIX+"ezshare").normalize("192.168.1.2/desc") }
        listOf("http://user@192.168.1.2","192.168.1.2/?token=bad","192.168.1.300","not-ip","192.168.1.2:65536").forEach {
            assertThrows(IllegalArgumentException::class.java) { sony.normalize(it) }
        }
    }
}
