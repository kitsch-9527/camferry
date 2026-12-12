package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.DownloadFileType.*
import com.kitsch.gx85sync.protocol.DownloadFormat
import com.kitsch.gx85sync.ui.*
import com.kitsch.gx85sync.ui.album.AlbumFilter
import com.kitsch.gx85sync.core.diagnostic
import org.junit.Assert.*
import org.junit.Test

class PhotoLibraryTest {
    @Test fun mixedSelectionSkipsExistingOriginalOnly() {
        val photo = jpg.copy(formats = setOf(JPG, ARW))
        val plan = ImportPlan(listOf(photo), DownloadFormat.JPG_AND_RAW)
        assertEquals(1, plan.existing)
        assertEquals(listOf(photo to ARW), plan.pendingFiles)
        assertEquals(0L, plan.pendingBytes)
        assertTrue(ImportPlan(listOf(photo), DownloadFormat.JPG).pendingFiles.isEmpty())
    }

    @Test fun allRegisteredFormatsRoundTripThroughLibraryAndImport() {
        for (type in com.kitsch.gx85sync.protocol.DownloadFileType.entries) {
            val photo = jpg.copy(formats = setOf(type), saved = emptySet())
            val choice = DownloadFormat.JPG.forSelection(photo.formats)
            assertEquals(type.isRaw, choice == DownloadFormat.RAW)
            val plan = ImportPlan(listOf(photo), choice)
            assertEquals(type, plan.files.single().second)
            assertEquals(0, plan.skipped)
            assertEquals(type, com.kitsch.gx85sync.data.LocalGalleryRepository.detectType("photo." + type.extension.lowercase()))
        }
    }

    private val jpg =
        Photo("a", "1", "jpg", null, null, 1000L, setOf(JPG), setOf(JPG), mapOf(JPG to 2048L))
    private val raw = jpg.copy(id = "2", formats = setOf(RW2), saved = emptySet())
    private val unsupported = jpg.copy(id = "3", formats = emptySet(), capturedAt = null)

    @Test
    fun selectionIsIndependentOfFormat() {
        assertTrue(AlbumFilter.DOWNLOADABLE.accepts(raw.formats.isNotEmpty()))
        assertTrue(AlbumFilter.UNSUPPORTED.accepts(unsupported.formats.isNotEmpty()))
        assertFalse(AlbumFilter.DOWNLOADABLE.accepts(false))
        val plan = ImportPlan(listOf(jpg, raw, jpg), DownloadFormat.JPG_AND_RAW)
        assertEquals(2, plan.skipped)
        assertEquals(2, plan.files.size)
        assertEquals(1, plan.existing)
        assertEquals(2048L, plan.knownBytes)
    }

    @Test
    fun galleryAndViewerHaveTheSameOrder() {
        val library = PhotoLibrary(listOf(jpg, unsupported, raw))
        assertEquals(listOf(jpg, raw, unsupported), library.ordered)
        assertEquals("日期未知", library.sections.keys.last())
    }

    @Test
    fun exportOmitsDynamicData() {
        val text =
            diagnostic(
                "12:00:00.000 W/Network connected=false phoneIp=10.1.2.3 SSID=PRIVATE /etc/file"
            )
        assertEquals("12:00:00.000 W/Network connected=false [详情已隐藏]", text)
        assertEquals("[隐藏未识别记录]", diagnostic("device name"))
    }
}
