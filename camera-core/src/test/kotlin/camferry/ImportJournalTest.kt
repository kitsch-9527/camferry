package camferry

import org.junit.Assert.*
import org.junit.Test
import org.junit.Rule
import org.junit.rules.TemporaryFolder

class ImportJournalTest {
    @get:Rule val folder = TemporaryFolder()
    private val source = Source("dev.camferry.plugin.gx85","redacted","card")
    private fun store() = ImportJournal(folder.root)
    private fun job(id: String, format: String, size: Long) = ImportRecord(
        ResourceKey(source,"",id,"1",format), format,"GX85_$id.$format",id,size,id,true)

    @Test fun interruptedRawIsRecoverableOnlyForOriginalDevice() {
        val raw = job("1730741","RW2",19425280)
        store().store(raw)
        val pending = raw.copy(pending="content://media/external/images/media/42")
        store().store(pending)
        assertEquals(pending, store().records(source).single())
        assertTrue(store().records(source.copy(device="other")).isEmpty())
        assertTrue(store().records(source.copy(storage="other")).isEmpty())
        store().finish(raw.resource)
        assertTrue(store().records(source).isEmpty())
    }

    @Test fun interruptedGx85TransferCannotBePublished() {
        assertFalse(matchesTransferSize(null, 19425280L, 5090063L))
        assertFalse(matchesTransferSize(19425280L, 5090063L, 5090063L))
        assertTrue(matchesTransferSize(null, 19425280L, 19425280L))
        assertTrue(matchesTransferSize(19425280L, null, 19425280L))
    }

    @Test fun realBatchKeepsRawAndJpgIndependentAcrossRestart() {
        val batch = listOf(job("1730749","JPG",3734528),job("1730749","RW2",19601920),
            job("1730747","JPG",3577856),job("1730747","RW2",19628032))
        repeat(2) { batch.forEach(store()::store) }
        store().finish(batch.first().resource)
        assertEquals(batch.drop(1).toSet(), store().records(source).toSet())
    }
}
