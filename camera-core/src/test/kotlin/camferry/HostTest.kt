package camferry

import org.junit.Assert.*
import org.junit.Test

class HostTest {
    private val host = Component(HOST, 4, 26, 1..1)
    private val plugin = Component(PREFIX + "demo", 1, 26, 1..1, 4)
    private val empty = Inventory(26, host, emptyList())
    private val installed = Inventory(26, host, listOf(plugin))

    @Test fun addPlugin() = assertEquals(Decision.INSTALL, empty.plan(plugin))
    @Test fun upgradePlugin() = assertEquals(Decision.UPDATE, installed.plan(plugin.copy(version = 2)))
    @Test fun upgradeHost() = assertEquals(Decision.UPGRADE, installed.plan(host.copy(version = 5, api = 1..2)))
    @Test fun upgradeCannotBreakEnabledPlugins() =
        assertEquals(Decision.CONFLICT, installed.plan(host.copy(version = 5, api = 2..2)))
    @Test fun disableAndReenable() {
        val disabled = Inventory(26, host, listOf(plugin), setOf(plugin.packageId))
        assertFalse(disabled.enabled(plugin.packageId))
        assertTrue(installed.enabled(plugin.packageId))
        assertEquals(Decision.UPGRADE, disabled.plan(host.copy(version = 5, api = 2..2)))
        assertFalse(Inventory(26, host.copy(api = 2..2), listOf(plugin)).enabled(plugin.packageId))
    }
    @Test fun checkAndroidVersion() = assertEquals(Decision.SYSTEM, empty.plan(plugin.copy(minSdk = 27)))
    @Test fun requireHostUpdate() = assertEquals(Decision.NEED_HOST, empty.plan(plugin.copy(minHost = 5)))
    @Test fun rejectIncompatibleApi() = assertEquals(Decision.INCOMPATIBLE, empty.plan(plugin.copy(api = 2..3)))
    @Test fun noDowngrade() = assertEquals(Decision.OLDER, installed.plan(host.copy(version = 3)))
    @Test fun noReinstall() = assertEquals(Decision.CURRENT, installed.plan(plugin))
    @Test fun busyDuringImport() = assertEquals(Decision.BUSY, empty.plan(plugin, true))
    @Test fun rejectUnknownPackage() {
        assertThrows(IllegalArgumentException::class.java) { plugin.copy(packageId = "other.app") }
    }
    @Test fun rejectDuplicateIds() {
        assertThrows(IllegalArgumentException::class.java) { Inventory(26, host, listOf(plugin, plugin)) }
    }
    @Test fun verifyApk() {
        verifyArtifact(plugin, plugin, true, true)
        assertThrows(IllegalArgumentException::class.java) { verifyArtifact(plugin, plugin, false, true) }
        assertThrows(IllegalArgumentException::class.java) { verifyArtifact(plugin, plugin, true, false) }
        assertThrows(IllegalArgumentException::class.java) { verifyArtifact(plugin, host, true, true) }
    }

    private val card = Source("card", "device", "slot1")
    private val key = ResourceKey(card, "照片 A & B", "shot", "v1", "jpg")
    private val jpg = Asset(key, Role.ORIGINAL, "JPG")
    @Test fun resourceIdentity() {
        val keys = listOf(key, key.copy(folder = "照片 A"), key.copy(generation = "v2"),
            key.copy(source = card.copy(storage = "slot2")), key.copy(variant = "raw"),
            key.copy(source = card.copy(device = "another")))
        assertEquals(keys.size, keys.map { it.digest() }.distinct().size)
    }
    @Test fun neverImportPreviewAsOriginal() {
        val media = Media("shot", Kind.PHOTO, listOf(jpg, jpg.copy(role = Role.PREVIEW),
            jpg.copy(role = Role.CONVERTED, sourceFormat = "ARW")))
        assertEquals(listOf(jpg), media.originals(setOf("JPG")))
        assertTrue(media.copy(kind = Kind.UNKNOWN).originals(setOf("JPG")).isEmpty())
        assertNull(media.capturedAtMillis)
    }
    @Test fun rangeFallback() {
        assertEquals(0L, resumeStart(50, 200, null, true))
        assertEquals(50L, resumeStart(50, 206, 50, true))
        assertThrows(IllegalArgumentException::class.java) { resumeStart(50, 206, 49, true) }
        assertThrows(IllegalArgumentException::class.java) { resumeStart(50, 206, 50, false) }
    }

    @get:org.junit.Rule val directory = org.junit.rules.TemporaryFolder()

    @Test fun restartAndOverlappingPages() {
        val scope = Scope(card, "照片 A & B", 1)
        val first = SyncJournal(directory.root)
        val assets = (0..205).map { jpg.copy(key = key.copy(objectId = "photo $it")) }
        assertTrue(first.commit(scope, null, Changes(assets.take(200), "100:199")))
        val reopened = SyncJournal(directory.root)
        assertEquals("100:199", reopened.checkpoint(scope))
        assertFalse(first.commit(scope, null, Changes(emptyList(), "stale")))
        assertTrue(reopened.commit(scope, "100:199", Changes(assets.drop(199), "100:205")))
        assertEquals(assets, first.pending(scope))
        first.published(scope, assets.last().key)
        reopened.commit(scope, "100:205", Changes(assets.takeLast(1), "101:0"))
        assertEquals(assets.dropLast(1), first.pending(scope))
        assertNull(first.checkpoint(scope.copy(tokenVersion = 2)))
        assertNull(first.checkpoint(scope.copy(source = card.copy(storage = "new"))))
        assertNull(first.checkpoint(scope.copy(query = "RAW")))
    }

    @Test fun failedCommitLeavesQueueAndCheckpointTogether() {
        val scope = Scope(card, "JPG", 1)
        val journal = SyncJournal(directory.root)
        journal.commit(scope, null, Changes(listOf(jpg), "ok"))
        assertThrows(java.io.UTFDataFormatException::class.java) {
            journal.commit(scope, "ok", Changes(emptyList(), "x".repeat(65536)))
        }
        assertEquals("ok", journal.checkpoint(scope))
        assertEquals(listOf(jpg), journal.pending(scope))
    }
}
