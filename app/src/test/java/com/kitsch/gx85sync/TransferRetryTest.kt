package com.kitsch.gx85sync

import com.kitsch.gx85sync.platform.retryTransfer
import org.junit.Assert.assertEquals
import org.junit.Test
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

class TransferRetryTest {
    @Test fun recoversFromTimeout() {
        val waits = mutableListOf<Long>()
        val result = retryTransfer({ waits.add(it) }) {
            if (waits.isEmpty()) throw SocketTimeoutException()
            "ok"
        }
        assertEquals("ok", result)
        assertEquals(listOf(500L), waits)
    }

    @Test fun stopsAfterThreeAttempts() {
        var calls = 0
        val error = runCatching { retryTransfer({}) { calls++; throw SocketTimeoutException() } }.exceptionOrNull()
        assertEquals(SocketTimeoutException::class.java, error?.javaClass)
        assertEquals(3, calls)
    }

    @Test(expected = SSLHandshakeException::class) fun noTlsRetry() {
        retryTransfer({ error("unexpected retry") }) { throw SSLHandshakeException("certificate") }
    }
}
