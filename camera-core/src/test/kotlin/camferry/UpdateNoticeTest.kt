package camferry

import org.junit.Assert.*
import org.junit.Test

class UpdateNoticeTest {
    private val host = Component(HOST, 1000000, 26, 1..1)
    private val gx = host.copy(packageId = PREFIX + "gx85")
    private val app = host.copy(version = 1000002)
    private val plugin = gx.copy(version = 1000002)

    @Test fun directUpgradeThenBundledPluginOnly() {
        val catalog = listOf(plugin, app, plugin.copy(packageId = PREFIX + "sony"))
        assertEquals(listOf(app, plugin), Inventory(26, host, listOf(gx)).pendingUpdates(catalog))
        assertEquals(listOf(plugin), Inventory(26, app, listOf(gx)).pendingUpdates(listOf(plugin)))
        assertTrue(Inventory(26, app, listOf(plugin)).pendingUpdates(catalog).isEmpty())
    }

    @Test fun newestCompatibleUpdateWins() {
        val options = listOf(gx, plugin, plugin, plugin.copy(version = 1000003, minSdk = 30))
        assertEquals(listOf(plugin), Inventory(26, app, listOf(gx)).pendingUpdates(options))
    }

    @Test fun waitUntilBackOnlineAndIdle() {
        assertFalse(shouldCheckUpdates(true, true, false, true))
        assertFalse(shouldCheckUpdates(false, false, false, true))
        assertFalse(shouldCheckUpdates(true, false, true, true))
        assertFalse(shouldCheckUpdates(true, false, false, false))
        assertTrue(shouldCheckUpdates(true, false, false, true))
    }
}
