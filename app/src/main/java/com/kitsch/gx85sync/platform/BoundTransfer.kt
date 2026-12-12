package com.kitsch.gx85sync.platform

import android.content.*
import android.os.*
import android.system.Os
import android.system.OsConstants
import android.system.StructPollfd
import java.io.FilterInputStream
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

/** Hold the provider process while a foreground import owns its read end. */
internal class BoundTransfer(private val context: Context, private val id: String) : ServiceConnection {
    private val connected = CountDownLatch(1)
    @Volatile private var binder: IBinder? = null
    override fun onServiceConnected(name: ComponentName, service: IBinder) {
        binder = service
        connected.countDown()
    }
    override fun onServiceDisconnected(name: ComponentName) { binder = null }

    fun open(descriptor: () -> ParcelFileDescriptor): java.io.InputStream {
        val intent = Intent("dev.camferry.TRANSFER").setPackage(id)
        val bound = context.bindService(intent, this, Context.BIND_AUTO_CREATE or Context.BIND_IMPORTANT)
        try {
            if (bound && !connected.await(5, TimeUnit.SECONDS)) throw IOException("协议服务启动超时")
            val fd = descriptor()
            return object : FilterInputStream(ParcelFileDescriptor.AutoCloseInputStream(fd)) {
                private val closed = java.util.concurrent.atomic.AtomicBoolean()
                private val poll = StructPollfd().apply {
                    this.fd = fd.fileDescriptor
                    events = OsConstants.POLLIN.toShort()
                }
                override fun read(bytes: ByteArray, offset: Int, len: Int): Int {
                    if (len == 0) return 0
                    val deadline = SystemClock.elapsedRealtime() + 25_000
                    while (Os.poll(arrayOf(poll), 1500) == 0) {
                        if (SystemClock.elapsedRealtime() >= deadline) throw SocketTimeoutException("协议数据超时")
                        if (bound && binder?.pingBinder() != true) throw IOException("协议服务已断开")
                    }
                    return super.read(bytes, offset, len)
                }

                override fun close() {
                    if (!closed.compareAndSet(false, true)) return
                    try { super.close() } finally { if (bound) context.unbindService(this@BoundTransfer) }
                }
            }
        } catch (failure: Throwable) {
            if (bound) context.unbindService(this)
            throw failure
        }
    }
}
