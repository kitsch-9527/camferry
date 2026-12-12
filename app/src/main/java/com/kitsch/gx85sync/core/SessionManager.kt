package com.kitsch.gx85sync.core

import android.net.Network
import camferry.Capability
import camferry.Session
import com.kitsch.gx85sync.net.CameraNetworkMonitor
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One owner per Application. Serialize provider calls that replace a remote token. */
class SessionManager(private val busy: () -> Boolean) {
    private val lock = Mutex()
    private val current = MutableStateFlow<Session?>(null)
    val active = current.asStateFlow()

    @Volatile var network: Network? = null
        private set

    suspend fun monitorNetwork(session: Session, monitor: CameraNetworkMonitor) {
        while (currentCoroutineContext().isActive && current.value === session && network != null) {
            withContext(Dispatchers.IO) { monitor.refresh() }
            delay(2500)
        }
    }

    suspend fun watchDirectory(
        session: Session,
        folder: String,
        total: () -> Int?,
        loading: () -> Boolean,
        refresh: () -> Unit,
        reconnect: () -> Unit,
    ) {
        if (Capability.DIRECTORY_STATE !in session.capabilities) return
        var revision: String? = null
        while (currentCoroutineContext().isActive && current.value === session) {
            delay(15_000)
            if (busy() || loading() || current.value !== session) continue
            val state = try {
                withContext(Dispatchers.IO) { session.collectionState(folder) }
            } catch (cancel: CancellationException) {
                throw cancel
            } catch (_: Exception) {
                if (current.value === session && !busy()) reconnect()
                return
            } ?: continue
            if (busy() || loading() || current.value !== session) continue
            val count = total()
            val changed = state.revision != null && revision != null && state.revision != revision
            revision = state.revision
            if (changed || (count != null && state.total != null && state.total != count)) refresh()
        }
    }

    suspend fun connect(
        open: suspend () -> Session,
        validate: suspend (Session) -> Unit = {},
        recover: suspend (Session) -> Unit = {},
        connectedNetwork: Network? = null,
        expected: Session? = null,
    ): Session = lock.withLock {
        check(!busy()) { "请等待传输完成" }
        val previous = current.value
        check(expected == null || previous === expected) { "连接已切换" }
        var candidate: Session? = null
        try {
            previous?.release()
            currentCoroutineContext().ensureActive()
            val connected = withContext(NonCancellable) { open().also { candidate = it } }
            currentCoroutineContext().ensureActive()
            validate(connected)
            currentCoroutineContext().ensureActive()
            withContext(NonCancellable) {
                recover(connected)
                network = connectedNetwork
                current.value = connected
            }
            connected
        } catch (failure: Throwable) {
            network = null
            current.value = null
            candidate?.release()
            throw failure
        }
    }

    suspend fun disconnect(expected: Session? = active.value) = lock.withLock {
        if (expected == null || current.value !== expected) return@withLock
        check(!busy()) { "请等待传输完成" }
        network = null
        current.value = null
        expected.release()
    }

    private suspend fun Session.release() = withContext(NonCancellable) {
        runCatching { close() }.onFailure { AppLog.w("Session", "释放连接失败") }
        Unit
    }
}
