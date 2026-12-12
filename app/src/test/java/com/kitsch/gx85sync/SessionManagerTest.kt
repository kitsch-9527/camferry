package com.kitsch.gx85sync

import camferry.*
import com.kitsch.gx85sync.core.SessionManager
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class SessionManagerTest {
    private class Fake(override val sessionId: String) : Session {
        override val origin = PhotoOrigin(PREFIX + "sample", "sample")
        override val source = Source(PREFIX + "sample", "body", "card")
        var closed = 0
        override fun close() { closed++ }
        override suspend fun list(folder: String, cursor: Cursor?, limit: Int) =
            Page(emptyList(), emptyList(), null)
        override suspend fun open(key: ResourceKey, offset: Long): Transfer = error("unexpected read")
    }

    @Test fun concurrentConnectionsHaveOneOwnerAndStaleCloseIsIgnored() = runBlocking {
        val manager = SessionManager { false }
        val sessions = (1..24).map { Fake(it.toString()) }
        sessions.map { session ->
            async(Dispatchers.Default) { manager.connect({ yield(); session }) }
        }.awaitAll()
        val current = requireNotNull(manager.active.value)
        sessions.filter { it !== current }.forEach {
            assertEquals(1, it.closed)
            manager.disconnect(it)
        }
        assertSame(current, manager.active.value)
        manager.disconnect()
        manager.disconnect()
        assertNull(manager.active.value)
        assertTrue(sessions.all { it.closed == 1 })
    }

    @Test fun delayedReconnectCannotReplaceNewSession() = runBlocking {
        val manager = SessionManager { false }
        val old = manager.connect({ Fake("old") })
        val active = manager.connect({ Fake("new") })
        var opened = false
        assertTrue(runCatching {
            manager.connect({ opened = true; Fake("stale") }, expected = old)
        }.isFailure)
        assertFalse(opened)
        assertSame(active, manager.active.value)
    }

    @Test fun transferProtectsActiveSession() = runBlocking {
        var busy = false
        val manager = SessionManager { busy }
        val first = manager.connect({ Fake("a") })
        busy = true
        assertTrue(runCatching { manager.connect({ Fake("b") }) }.isFailure)
        assertTrue(runCatching { manager.disconnect() }.isFailure)
        assertSame(first, manager.active.value)
    }

    @Test fun rejectedCandidateNeverRecoversOrLeaks() = runBlocking {
        val manager = SessionManager { false }
        val candidate = Fake("new")
        var recovered = false
        assertTrue(runCatching {
            manager.connect({ candidate }, { error("network changed") }, { recovered = true })
        }.isFailure)
        assertFalse(recovered)
        assertEquals(1, candidate.closed)
        assertNull(manager.active.value)
    }

    @Test fun cancelledBinderCallClosesReturnedToken() = runBlocking {
        val manager = SessionManager { false }
        val candidate = Fake("cancelled")
        val gate = CompletableDeferred<Unit>()
        val job = launch(start = CoroutineStart.UNDISPATCHED) {
            manager.connect({ gate.await(); candidate })
        }
        job.cancel()
        gate.complete(Unit)
        job.join()
        assertEquals(1, candidate.closed)
        assertNull(manager.active.value)
    }

    @Test fun minimalProviderNeedsNoExtensions() = runBlocking {
        val session = Fake("minimal")
        assertTrue(session.capabilities.isEmpty())
        assertNull(session.collectionState(""))
        assertNull(session.list("", null, 10).total)
        val key = ResourceKey(session.source, "", "object", "version", "opaque")
        val original = Asset(key, Role.ORIGINAL, "JPG")
        assertEquals(key.mediaId(), original.importId())
        assertEquals(original.importId(), original.copy(key = key.copy(variant = "raw"), deliveredFormat = "ARW").importId())
        assertFalse(original.copy(role = Role.PREVIEW).canImport())
        assertTrue(runCatching { session.prepare(listOf(key.copy(source = session.source.copy(device = "other")))) }.isFailure)
    }
}
