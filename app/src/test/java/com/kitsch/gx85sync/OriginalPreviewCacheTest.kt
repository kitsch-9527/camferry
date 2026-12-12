package com.kitsch.gx85sync

import camferry.*
import com.kitsch.gx85sync.platform.OriginalPreviewCache
import kotlinx.coroutines.runBlocking
import com.kitsch.gx85sync.platform.PhotoDiskCache
import org.junit.Rule
import org.junit.rules.TemporaryFolder
import org.junit.Assert.*
import org.junit.Test

class OriginalPreviewCacheTest {
    @get:Rule val tmp = TemporaryFolder()
    private val disk by lazy { PhotoDiskCache(tmp.newFolder()) }
    private val key = ResourceKey(Source("adapter", "device", "first"), "folder", "file", "time:4", "jpg")
    private val original = Asset(key, Role.ORIGINAL, "JPG", size = 4)
    private val preview = original.copy(key = key.copy(variant = "large"), role = Role.PREVIEW)
    private val media = Media("photo", Kind.PHOTO, listOf(original, preview))

    @Test fun previewThenImportReadsOriginalOnce() = runBlocking {
        val cache = OriginalPreviewCache(disk)
        cache.register(media, "large")
        var requests = 0
        val bytes = byteArrayOf(-1, -40, -1, 0)
        for (item in listOf(preview, original)) {
            cache.open(item.key) {
                assertEquals(key, it)
                requests++
                Transfer(bytes.inputStream(), 0, 4)
            }.use { assertArrayEquals(bytes, it.stream.readBytes()) }
        }
        assertEquals(1, requests)
    }

    @Test fun thumbnailCannotPopulateOriginalCache() = runBlocking {
        val cache = OriginalPreviewCache(disk)
        cache.register(media, "")
        for (item in listOf(preview, original)) {
            cache.open(item.key) {
                assertEquals(item.key, it)
                Transfer(byteArrayOf(-1,-40,-1,0).inputStream(), 0, 4)
            }.close()
        }
    }

    @Test fun diskReuseSurvivesSessionObjectAndClears() = runBlocking {
        val cache = OriginalPreviewCache(disk)
        cache.register(media, "large")
        val bytes = byteArrayOf(-1, -40, -1, 0)
        cache.open(preview.key) { Transfer(bytes.inputStream(), 0, 4) }.close()
        val again = OriginalPreviewCache(disk)
        again.register(media, "large")
        again.open(key) { error("unnecessary download") }.use { assertArrayEquals(bytes, it.stream.readBytes()) }
        assertEquals(4L, disk.used())
        disk.clear()
        assertEquals(0L, disk.used())
    }

    @Test fun interruptedTransferLeavesNoCache() = runBlocking {
        val cache = OriginalPreviewCache(disk)
        cache.register(media, "large")
        val failure = runCatching { cache.open(preview.key) { Transfer(byteArrayOf(1).inputStream(),0,4) } }
        assertTrue(failure.isFailure)
        assertEquals(0L, disk.used())
    }

    @Test fun coldStartDropsCompleteAndPartialFilesBeforeLookup() = runBlocking {
        val dir = tmp.newFolder()
        val id = "a".repeat(64)
        dir.resolve("$id.photo").writeBytes(ByteArray(4))
        dir.resolve("$id.part").writeBytes(ByteArray(2))
        val fresh = PhotoDiskCache(dir)
        var fetched = false
        fresh.open(id, 4, false, true) {
            fetched = true
            Transfer(ByteArray(4).inputStream(), 0, 4)
        }.close()
        assertTrue(fetched)
        fresh.purgePreviousRuns()
        assertTrue(dir.listFiles()!!.isEmpty())
    }

    @Test fun firstWriteDoesNotWaitForCleanupAndSurvivesIt() = runBlocking {
        val root = tmp.newFolder()
        val bytes = byteArrayOf(-1,-40,-1,0)
        val old = PhotoDiskCache(root)
        val id = "a".repeat(64)
        old.open(id,4,true,true) { Transfer(bytes.inputStream(),0,4) }.close()
        val fresh = PhotoDiskCache(root)
        assertEquals(0L, fresh.used())
        fresh.open(id,4,true,true) { Transfer(bytes.inputStream(),0,4) }.close()
        assertEquals(4L, old.used())
        fresh.purgePreviousRuns()
        assertEquals(0L, old.used())
        fresh.open(id,4,false,true) { error("lost current file") }.use {
            assertArrayEquals(bytes, it.stream.readBytes())
        }
    }

    @Test fun matchOnlyIdentifiedFilesAcrossSessions() {
        val other = key.copy(source = key.source.copy(storage = "second"))
        val identified = original.copy(deviceFingerprint = "same-card")
        assertNotEquals(original.importId(), original.copy(key = other).importId())
        assertEquals(identified.importId(), identified.copy(key = other).importId())
        assertNotEquals(identified.importId(), identified.copy(deviceFingerprint = "other-card").importId())
        assertNotEquals(identified.importId(), identified.copy(key = other.copy(generation = "new:4")).importId())
    }
}
