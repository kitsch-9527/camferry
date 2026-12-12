package com.kitsch.gx85sync.platform

import java.io.EOFException
import java.io.IOException
import java.net.SocketException
import java.net.SocketTimeoutException

// Only repeat idempotent GitHub reads. Never retry integrity or certificate errors.
internal fun <T> retryTransfer(wait: (Long) -> Unit = { Thread.sleep(it) }, read: () -> T): T {
    for (delay in listOf(500L, 1500L)) {
        try {
            return read()
        } catch (error: IOException) {
            if (error !is SocketTimeoutException && error !is SocketException && error !is EOFException) throw error
            wait(delay)
        }
    }
    return read()
}
