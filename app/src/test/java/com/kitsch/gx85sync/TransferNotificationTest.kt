package com.kitsch.gx85sync

import com.kitsch.gx85sync.data.QueueProgress
import com.kitsch.gx85sync.platform.NetworkOriginal
import com.kitsch.gx85sync.service.*
import okhttp3.mockwebserver.*
import org.junit.Assert.*
import org.junit.Test
import javax.net.SocketFactory

class TransferNotificationTest {
    @Test fun realRawProgress() {
        val p = QueueProgress(true,2,"173-0738.RW2",4156499,19763200)
        assertEquals(21,p.percent())
        assertEquals("173-0738.RW2 · 21% · 4.0/18.8 MiB",p.notificationText())
        assertEquals("173-0738.RW2 · 已接收 4.0 MiB",p.copy(currentTotal=-1).notificationText())
        assertEquals(100,p.copy(currentBytes=19763200).percent())
    }

    @Test fun transfersCameraSizeAndRejectsDifferentHost() {
        MockWebServer().use { server ->
            server.enqueue(MockResponse().addHeader("X-FILE_SIZE","19763200").setChunkedBody("sample",3))
            val url = server.url("/DO1730738.RW2")
            fun open(host: String) = NetworkOriginal.open(SocketFactory.getDefault(), host, url.toString(),
                "Apache-HttpClient","X-FILE_SIZE","X-REC_DATE_TIME", "TEST-42")
            assertThrows(IllegalArgumentException::class.java) { open("192.168.54.1") }
            open(url.host).use { assertEquals(19763200L,it.total) }
            assertEquals("TEST-42", server.takeRequest().getHeader("X-SESSION_ID"))
            assertEquals(1,server.requestCount)
        }
    }
}
