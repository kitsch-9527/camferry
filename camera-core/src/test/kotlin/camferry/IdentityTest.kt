package camferry

import org.junit.Assert.*
import org.junit.Test

class IdentityTest {
    private val source = Source("p","body","card")
    private val key = ResourceKey(source,"A","1","v1","jpg")

    @Test fun groupingPreservesSourceFolderAndGeneration() {
        val raw = key.copy(variant = "raw")
        assertEquals(key.mediaId(), raw.mediaId())
        assertNotEquals(key.digest(),raw.digest())
        for (other in listOf(key.copy(source=source.copy(adapter="q")), key.copy(source=source.copy(device="b")),
            key.copy(source=source.copy(storage="2")),key.copy(folder="B"),key.copy(generation="v2"),
            key.copy(objectId="2"))) assertNotEquals(key.mediaId(),other.mediaId())
    }

    @Test fun sessionOnlyIdentityIsOpaque() {
        val token = "secret-token"
        val scoped = source.scoped(IdentityScope.SESSION,token)
        assertFalse(scoped.storage.contains(token))
        assertNotEquals(scoped, source.scoped(IdentityScope.SESSION,"another"))
        assertEquals(source, source.scoped(IdentityScope.STABLE,"another"))
    }

    @Test fun unverifiedDeliveryCannotCountAsOriginal() {
        val jpeg = Asset(key,Role.DELIVERED,"JPG")
        val media = Media("shot",Kind.PHOTO,listOf(jpeg, jpeg.copy(role=Role.PREVIEW),jpeg.copy(deliveredFormat="ARW")))
        assertEquals(listOf(jpeg),media.importable())
        assertTrue(media.originals(setOf("JPG")).isEmpty())
        assertTrue(media.copy(kind=Kind.VIDEO).importable().isEmpty())
    }

    @Test fun staleCleanupIsLimitedToSamePluginAndSessionKeys() {
        val directory = java.nio.file.Files.createTempDirectory("scope-test").toFile()
        try {
            val journal = ImportJournal(directory)
            val active = source.scoped(IdentityScope.SESSION,"current")
            val expired = source.scoped(IdentityScope.SESSION,"old")
            for (s in listOf(active,expired,source,expired.copy(adapter="other"))) {
                journal.store(ImportRecord(key.copy(source=s),"JPG","file","label",null,"1",false))
            }
            assertEquals(expired,journal.expiredSessions(active).single().resource.source)
        } finally {
            directory.deleteRecursively()
        }
    }
}
