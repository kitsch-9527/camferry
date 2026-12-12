package com.kitsch.gx85sync

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import camferry.*
import com.kitsch.gx85sync.platform.ProviderAdapter
import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.DownloadFormat
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

/** Explicit phases only. Run on an isolated emulator via scripts/test-m1.sh. */
@RunWith(AndroidJUnit4::class)
class UpgradeTest {
    private val inst = InstrumentationRegistry.getInstrumentation()
    private val app = inst.targetContext.applicationContext as Gx85SyncApp
    private val host = app.container
    private val manager = host.components
    private val settings = host.settingsStore
    private val jpg = inst.context.assets.open("sample.jpg").use { it.readBytes() }
    // Synthetic binary marker, only used for byte-preservation checks, never advertised as a decoded RAW.
    private val raw = byteArrayOf(73,73,85,0) + ByteArray(4096) { it.toByte() }
    private val journal = ImportJournal(File(app.noBackupFilesDir,"imports"))
    private val key = ResourceKey(Source(PREFIX+"demo","demo","card"),"照片 A & B","1","v1","jpg")
    private val demoFile = ConnectionProfile.legacy(PREFIX+"demo").origin.fileName(key.digest(),"JPG")
    private val photoId = "a".repeat(64)
    private val gx = ConnectionProfile.gx85.origin
    private val names = listOf("demo","gx85","sony","ezshare")
    private val sony = PREFIX+"sony"
    private val card = PREFIX+"ezshare"
    private fun version(code: Long) {
        assertEquals(HOST+".qa",app.packageName)
        assertEquals(code,manager.inventory().host.version)
    }

    @Test fun seed() = runBlocking {
        version(9)
        settings.setCameraIp("192.168.54.77")
        settings.setUseAccCtrl(false)
        settings.setDownloadFormat(DownloadFormat.JPG_AND_RW2)
        settings.setAlbumGridMode(false)
        File(app.filesDir,"m1-uuid").writeText(settings.getOrCreateAccCtrlUuid())
        for ((type,bytes) in listOf(DownloadFileType.JPG to jpg,DownloadFileType.RW2 to raw)) {
            val pending = host.mediaStore.createPending(gx.fileName(photoId,type.extension),type,null)
            requireNotNull(host.mediaStore.openOutputStream(pending)).use { it.write(bytes) }
            host.mediaStore.finalize(pending,null)
            settings.markDownloaded(photoId,type)
        }
        for (id in listOf(sony,card)) {
            val origin = manager.profile(id).origin
            val pending = host.mediaStore.createPending(origin.fileName(photoId,"JPG"),DownloadFileType.JPG,null)
            requireNotNull(host.mediaStore.openOutputStream(pending)).use { it.write(jpg) }
            host.mediaStore.finalize(pending,null)
        }
        repeat(12) { index ->
            val name = gx.fileName(index.toString().padStart(64,'0'),"JPG")
            val pending = host.mediaStore.createPending(name,DownloadFileType.JPG,null)
            requireNotNull(host.mediaStore.openOutputStream(pending)).use { it.write(jpg) }
            host.mediaStore.finalize(pending,null)
        }
        settings.setAddress(manager.profile(sony),"http://192.168.122.22:8000/desc")
        settings.setAddress(manager.profile(card),"192.168.4.33")
        settings.selectPlugin(card)
        assertEquals(5,manager.inventory().installed.size)
        manager.enable(sony,false)
        manager.automatic(false)
        journal.store(ImportRecord(key,"JPG",demoFile,"test",jpg.size.toLong(),key.digest(),false))
    }

    private suspend fun existing() {
        assertEquals("192.168.54.77",settings.cameraIp.first())
        assertFalse(settings.useAccCtrl.first())
        assertFalse(settings.albumGridMode.first())
        assertEquals(DownloadFormat.JPG_AND_RW2,settings.downloadFormat.first())
        assertEquals(File(app.filesDir,"m1-uuid").readText(),settings.getOrCreateAccCtrlUuid())
        assertTrue(photoId in settings.downloadedIds.first())
        assertTrue(photoId in settings.downloadedRawIds.first())
        for ((type,bytes) in listOf(DownloadFileType.JPG to jpg,DownloadFileType.RW2 to raw)) {
            val uri = requireNotNull(host.mediaStore.findByName(gx.fileName(photoId,type.extension),type,null))
            assertArrayEquals(bytes,requireNotNull(app.contentResolver.openInputStream(uri)).use { it.readBytes() })
        }
        val groups = host.localGalleryRepository.scanAllGroups(null)
        val origins = listOf(gx, ConnectionProfile.legacy(sony).origin, ConnectionProfile.legacy(card).origin)
        val all = com.kitsch.gx85sync.ui.gallery.GalleryUiState(allGroups = groups)
        val expected = if (groups.any { it.jpg?.displayName == demoFile }) 16 else 15
        assertEquals(expected,all.filteredGroups.size)
        assertEquals(expected+1,all.visibleFiles)
        for (origin in origins) {
            val row = groups.single { it.origin == origin && it.jpg?.displayName == origin.fileName(photoId,"JPG") }
            assertEquals(origin == gx,row.hasRaw)
            val state = com.kitsch.gx85sync.ui.gallery.GalleryUiState(allGroups = groups,origin = origin)
            assertEquals(if (origin == gx) 13 else 1,state.filteredGroups.size)
            assertTrue(row in state.filteredGroups)
        }
    }

    @Test fun upgradedHost() = runBlocking {
        version(10)
        existing()
        val inventory = manager.inventory()
        val bad = com.kitsch.gx85sync.platform.Release(inventory.host,"https://github.com/","0".repeat(64))
        assertTrue(runCatching { manager.stage(byteArrayOf(1,2,3).inputStream()) }.isFailure)
        assertTrue(runCatching {
            File(app.applicationInfo.sourceDir).inputStream().use { manager.stage(it,bad) }
        }.isFailure)
        assertTrue(File(app.cacheDir,"updates").listFiles().orEmpty().isEmpty())
        assertFalse(manager.automatic)
        assertFalse(inventory.enabled(sony))
        for (name in names) {
            val installed = inventory.installed.getValue(PREFIX+name)
            assertEquals(1L,installed.version)
            assertEquals(Decision.UPDATE, inventory.plan(installed.copy(version=2)))
            assertEquals(Decision.BUSY, inventory.plan(installed.copy(version=2),true))
        }
        assertEquals(card,settings.selectedPlugin.first())
        assertEquals("http://192.168.122.22:8000/desc",settings.address(manager.profile(sony)).first())
        assertEquals("192.168.4.33",settings.address(manager.profile(card)).first())
        val session = ProviderAdapter(key.source.adapter,app.contentResolver,manager,app).connect("")
        session.use {
            assertEquals(key,journal.records(it.source).single().resource)
            host.downloadRepository.recover(it)
            withTimeout(15000) { while (host.downloadRepository.busy) delay(100) }
            assertTrue(journal.records(it.source).isEmpty())
            val file = requireNotNull(host.mediaStore.findByName(demoFile,DownloadFileType.JPG,null))
            assertArrayEquals(jpg,requireNotNull(app.contentResolver.openInputStream(file)).use { data -> data.readBytes() })
        }
        Unit
    }

    @Test fun upgraded() = runBlocking {
        version(10)
        existing()
        val inventory = manager.inventory()
        for (name in names) {
            val plugin = inventory.installed.getValue(PREFIX+name)
            assertEquals(2L,plugin.version)
            assertEquals(Decision.CURRENT,inventory.plan(plugin))
            assertEquals(Decision.OLDER,inventory.plan(plugin.copy(version=1)))
        }
        assertFalse(inventory.enabled(sony))
        manager.enable(sony,true)
        assertTrue(manager.inventory().enabled(sony))
        val profile = manager.profile(sony)
        assertEquals("http://192.168.122.22:8000/desc",settings.address(profile).first())
        assertEquals("192.168.4.33",settings.address(manager.profile(card)).first())
        assertEquals("192.168.122.1",settings.address(profile.copy(model="other")).first())
        settings.setAddress(profile.copy(model="other"),"192.168.1.45")
        assertEquals("http://192.168.122.22:8000/desc",settings.address(profile).first())
        settings.setAddress(profile,"")
        assertEquals("192.168.122.1",settings.address(profile).first())
        assertEquals("192.168.4.33",settings.address(manager.profile(card)).first())
        assertEquals("192.168.54.77",settings.cameraIp.first())
    }

    @Test fun removed() = runBlocking {
        version(10)
        existing()
        assertFalse(card in manager.inventory().installed)
        assertEquals(Decision.INSTALL,manager.inventory().plan(Component(card,2,26,1..1,8)))
    }
    @Test fun reinstalled() = runBlocking {
        version(10)
        assertTrue(manager.inventory().enabled(card))
        assertEquals("192.168.4.33",settings.address(manager.profile(card)).first())
        existing()
    }
}
