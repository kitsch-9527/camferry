package camferry

import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class MediaRepositoryTest {
    private val source = Source(PREFIX + "other", "body", "card")
    private fun asset(id: String) = Asset(ResourceKey(source, "", id, "v", "opaque"), Role.ORIGINAL, "JPG")
    private fun row(id: String) = Media(id, Kind.PHOTO, listOf(asset(id)))
    private val next = Cursor("token", "", "opaque/page+1")
    private val replies = ArrayDeque<Page>()
    private val seen = mutableListOf<Cursor?>()
    private val browser = MediaRepository(object : Session {
        override val sessionId = "token"
        override val origin = PhotoOrigin(PREFIX + "other", "body")
        override val source = this@MediaRepositoryTest.source
        override fun close() {}
        override suspend fun list(folder: String, cursor: Cursor?, limit: Int): Page {
            seen.add(cursor)
            return replies.removeFirst()
        }
        override suspend fun open(key: ResourceKey, offset: Long): Transfer = error("unexpected open")
    })

    @Test fun flatAndMixedCollectionsShareOpaquePagination() = runBlocking {
        val album = Folder("sub", "DCIM")
        replies.add(Page(listOf(album), listOf(row("a")), next, 2))
        replies.add(Page(listOf(album), listOf(row("a"), row("b")), null))
        browser.load()
        val page = browser.load(more = true)
        assertEquals(listOf(album), page.folders)
        assertEquals(listOf("a", "b"), page.media.map { it.title })
        assertEquals(2, page.total)
        assertSame(page, browser.load(more = true))
        assertEquals(listOf(null, next), seen)
        replies.add(Page(emptyList(), listOf(row("c")), null))
        assertEquals("c", browser.load("sub").media.single().title)
        assertNull(browser.page.total)
    }

    @Test fun rejectsWrongFolderSessionAndCyclicCursorsWithoutLosingData() = runBlocking {
        val initial = Page(emptyList(), listOf(row("a")), next)
        replies.add(initial)
        browser.load()
        for (bad in listOf(next.copy(folder = "other"), next.copy(session = "old"), next)) {
            replies.add(initial.copy(next = bad))
            assertTrue(runCatching { browser.load(more = true) }.isFailure)
            assertEquals(initial, browser.page)
        }
    }

    @Test fun cardPreviewsWithKnownAndUnknownLengthsSortInEitherOrder() {
        val thumbnail = asset("image").copy(role = Role.PREVIEW)
        val full = thumbnail.copy(key = thumbnail.key.copy(variant = "full"), size = 4_227_072L)
        val expected = listOf(thumbnail, full)
        for (assets in listOf(expected, expected.reversed())) {
            assertEquals(expected, Media("photo", Kind.PHOTO, assets).previews())
        }
    }

    @Test fun previewOrderDoesNotDependOnVariantNames() {
        val original = asset("a")
        val big = original.copy(role = Role.PREVIEW, previewRank = 2, key = original.key.copy(variant = "a"))
        val small = big.copy(previewRank = 1, key = big.key.copy(variant = "z"))
        val media = Media("photo", Kind.PHOTO, listOf(big, original, small))
        assertEquals(listOf(small, big), media.previews())
        assertEquals(listOf(original), media.importable())
    }
}
