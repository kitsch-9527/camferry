package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.*
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class Gx85ReplayTest {
    private fun fixture(name: String) = javaClass.getResource("/gx85/$name.xml")!!.readText()
    @Test fun capturedFaultAndPages() {
        MockWebServer().use { server ->
            for (name in listOf("701","first","last")) server.enqueue(MockResponse()
                .setResponseCode(if (name == "701") 500 else 200).setBody(fixture(name)))
            val url = server.url("/Server0/CDS_control").toString()
            val client = DlnaClient(OkHttpClient())
            assertThrows(PlaybackRequiredException::class.java) { runBlocking { client.probeTotalMatches(url) } }
            runBlocking {
                val first = client.browseLatestPage(url,1,10,158)
                assertEquals(16, first.totalPages)
                assertEquals(10, first.items.size)
                assertEquals("1730749", first.items.first().id)
                assertEquals("1730741",first.items[2].id)
                assertTrue(first.items.first().hasRaw && first.items.first().hasJpg)
                val last = client.browseLatestPage(url,16,10,158)
                assertEquals(8,last.items.size)
                assertEquals(158,last.totalMatches)
            }
            server.takeRequest()
            assertTrue(server.takeRequest().body.readUtf8().contains("<StartingIndex>148</StartingIndex>"))
            assertTrue(server.takeRequest().body.readUtf8().contains("<RequestedCount>8</RequestedCount>"))
        }
    }
}
