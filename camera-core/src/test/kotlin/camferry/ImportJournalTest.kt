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

    @Test fun replayTwoRealRawImportsAfterProcessDeathAndFreezing() {
        val events = javaClass.getResource("/gx85/recovery.csv")!!.readText().lines()
            .drop(1).filter { it.isNotBlank() }
        var journal = store()
        for (row in events) {
            val (_, event, id, count) = row.split(',')
            val bytes = count.toLong()
            val raw = job(id,"RW2",19763200)
            when (event) {
                "queue" -> journal.store(raw)
                "interrupted" -> {
                    assertFalse(matchesTransferSize(raw.size, null, bytes))
                    journal.store(raw.copy(pending = "content://media/external/images/media/42"))
                    journal = store()
                }
                "reopened" -> {
                    val recovered = journal.records(source)
                    assertEquals(setOf("1730737","1730738"), recovered.map { it.itemId }.toSet())
                    assertEquals("1730738", recovered.single { it.pending.isNotEmpty() }.itemId)
                }
                "timeout", "aborted" -> {
                    assertFalse(matchesTransferSize(raw.size, null, bytes))
                    assertTrue(journal.records(source).any { it.resource == raw.resource })
                }
                "verified" -> {
                    assertTrue(matchesTransferSize(raw.size, null, bytes))
                    journal.finish(raw.resource)
                    assertFalse(store().records(source).any { it.resource == raw.resource })
                }
                else -> fail("Unexpected event $event")
            }
        }
        assertTrue(store().records(source).isEmpty())
    }
}
