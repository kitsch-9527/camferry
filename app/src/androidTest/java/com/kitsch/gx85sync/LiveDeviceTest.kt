package com.kitsch.gx85sync

import android.util.Log
import androidx.test.platform.app.InstrumentationRegistry
import camferry.*
import com.kitsch.gx85sync.data.DownloadStatus
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.InputStream
import java.security.DigestInputStream
import java.security.MessageDigest

/** Opt-in. Reads a physical device and publishes up to one JPEG and one RAW to the phone. */
class LiveDeviceTest {
    private val app = InstrumentationRegistry.getInstrumentation()
        .targetContext.applicationContext as Gx85SyncApp
    private val host = app.container

    private fun digest(input: InputStream): ByteArray {
        val hash = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(65536)
        var size = 0L
        while (true) {
            val n = input.read(buffer)
            if (n < 0) break
            hash.update(buffer, 0, n)
            size += n
        }
        assertTrue(size > 0)
        Log.i("CFLive", "bytes=$size")
        return hash.digest()
    }

    /** Reconnect while the previous album is still visible. No files are published. */
    @Test fun reconnectVisibleAlbum() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val camera = args.getString("camera")
        assumeTrue(args.getString("reconnect") == "true" && !camera.isNullOrBlank())
        val id = PREFIX + camera
        val settings = host.settingsStore
        val previous = settings.selectedPlugin.first()
        check(!host.downloadRepository.busy)
        settings.selectPlugin(id)
        try {
            val inst = InstrumentationRegistry.getInstrumentation()
            inst.startActivitySync(android.content.Intent(app, MainActivity::class.java)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            var session = withTimeout(45_000) { host.sessions.active.first { it != null }!! }
            fun hasPhotos(node: android.view.accessibility.AccessibilityNodeInfo): Boolean {
                if (node.contentDescription?.toString() == "选择照片") return true
                return (0 until node.childCount).any { node.getChild(it)?.let(::hasPhotos) == true }
            }
            repeat(4) { pass ->
                delay(1500)
                withTimeout(25_000) {
                    while (inst.uiAutomation.rootInActiveWindow?.let(::hasPhotos) != true) delay(300)
                }
                if (pass == 3) return@repeat
                val old = session
                session = host.reconnect(old)
                assertNotEquals(old.sessionId, session.sessionId)
                if (session.identityScope != IdentityScope.STABLE) assertNotEquals(old.source, session.source)
                Log.i("CFLive", "visible reconnect ${pass + 1} OK")
            }
            delay(3000)
            assertSame(session, host.sessions.active.value)
            assertTrue(session.list("", null, 30).media.isNotEmpty())
        } finally {
            host.sessions.disconnect()
            settings.selectPlugin(previous)
        }
    }

    @Test fun importAndVerify() = runBlocking {
        val args = InstrumentationRegistry.getArguments()
        val camera = args.getString("camera")
        assumeTrue("Pass -e camera <plugin suffix> to import real files", !camera.isNullOrBlank())
        val id = PREFIX + camera
        val settings = host.settingsStore
        val previous = settings.selectedPlugin.first()
        val queue = host.downloadRepository
        check(!queue.busy)
        settings.selectPlugin(id)
        try {
            app.startActivity(android.content.Intent("dev.camferry.ACTIVATE").setPackage(id)
                .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            delay(1500)
            val session = host.connect(id)
            assertSame(session, host.sessions.active.value)
            val repo = MediaRepository(session, 10)
            var page = repo.load()
            val folderName = args.getString("folder")
            if (folderName != null) {
                while (page.folders.none { it.title == folderName } && page.next != null)
                    page = repo.load(more = true)
                page = repo.load(page.folders.first { it.title == folderName }.id)
            }
            val folders = ArrayDeque(page.folders)
            val visited = mutableSetOf<String>()
            while (page.media.none { it.importable().isNotEmpty() } &&
                folders.isNotEmpty() && visited.size < 16) {
                val folder = folders.removeFirst()
                if (!visited.add(folder.id)) continue
                page = repo.load(folder.id)
                folders.addAll(0, page.folders)
            }
            if (page.next != null) page = repo.load(more = true)
            val items = page.media.flatMap { it.importable() }
            val selected = listOfNotNull(
                items.firstOrNull { it.deliveredFormat == "JPG" },
                items.firstOrNull { it.deliveredFormat != "JPG" },
            )
            assertTrue(selected.isNotEmpty())
            page.media.flatMap { it.previews() }.firstOrNull()?.let { preview ->
                session.open(preview.key, 0).use { assertTrue(it.stream.read() >= 0) }
            }
            session.collectionState(repo.folder)?.total?.let { total ->
                page.total?.let { assertEquals(it, total) }
            }
            // Some cameras regenerate JPEG metadata on every request. Hash the actual transfer.
            val hashes = java.util.concurrent.ConcurrentHashMap<ResourceKey, MessageDigest>()
            val recording = object : Session by session {
                override suspend fun open(key: ResourceKey, offset: Long): Transfer {
                    val transfer = session.open(key, offset)
                    val hash = MessageDigest.getInstance("SHA-256")
                    hashes[key] = hash
                    return transfer.copy(stream = DigestInputStream(transfer.stream, hash))
                }
            }
            val keys = queue.enqueueAssets(recording, selected)
            withTimeout(300_000) { while (queue.busy) delay(200) }
            for ((asset, key) in selected.zip(keys)) {
                val result = requireNotNull(queue.states.value[key])
                assertEquals(result.error, DownloadStatus.SAVED, result.status)
                val saved = requireNotNull(app.contentResolver.openInputStream(requireNotNull(result.uri)))
                    .use(::digest)
                assertArrayEquals(saved, hashes.getValue(asset.key).digest())
                if (asset.role == Role.ORIGINAL) {
                    session.open(asset.key, 0).use { assertArrayEquals(saved, digest(it.stream)) }
                }
                Log.i("CFLive", asset.deliveredFormat + " SHA-256 OK")
            }
            assertEquals(keys, queue.enqueueAssets(session, selected))
            assertFalse(queue.busy)
            host.sessions.disconnect()
            assertNull(host.sessions.active.value)
            val again = host.connect(id)
            assertNotEquals(session.sessionId, again.sessionId)
            again.list("", null, 10)
            Unit
        } finally {
            if (!queue.busy) host.sessions.disconnect()
            settings.selectPlugin(previous)
        }
    }
}
