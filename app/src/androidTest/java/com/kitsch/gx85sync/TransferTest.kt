package com.kitsch.gx85sync

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import camferry.*
import com.kitsch.gx85sync.data.DownloadStatus
import com.kitsch.gx85sync.platform.ProviderAdapter
import kotlinx.coroutines.*
import okhttp3.mockwebserver.*
import okio.Buffer
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.net.InetAddress
import java.security.MessageDigest

/** Run on an emulator with the two same-signer debug APKs. HTTP stays on device. */
@RunWith(AndroidJUnit4::class)
class TransferTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val app = instrumentation.targetContext.applicationContext as Gx85SyncApp
    private val host = app.container
    private val photo = instrumentation.context.assets.open("sample.jpg").use { it.readBytes() }
    private fun hash(data: ByteArray) = MessageDigest.getInstance("SHA-256").digest(data)
    private fun provider(name: String) = ProviderAdapter(PREFIX + name,app.contentResolver,host.components,app)
    private fun server() = MockWebServer().apply { start(InetAddress.getByName("127.0.0.1"),0) }
    private fun MockWebServer.reply(xml: String) = enqueue(MockResponse().setBody(xml))

    private suspend fun verify(session: Session, asset: Asset) {
        val queue = host.downloadRepository
        assertEquals(IdentityScope.SESSION, session.identityScope)
        queue.recover(session)
        assertTrue(runCatching { session.open(asset.key.copy(generation = "wrong"),0) }.isFailure)
        assertTrue(runCatching { session.open(asset.key.copy(source = session.source.copy(device="other")),0) }.isFailure)
        assertTrue(runCatching { session.open(asset.key,1) }.isFailure)
        val key = queue.enqueue(session,asset)
        withTimeout(20000) { while (queue.busy) delay(100) }
        val state = requireNotNull(queue.states.value[key])
        assertEquals(state.error, DownloadStatus.SAVED,state.status)
        val saved = app.contentResolver.openInputStream(requireNotNull(state.uri))!!.use { it.readBytes() }
        assertArrayEquals(hash(photo),hash(saved))
        assertFalse(File(app.noBackupFilesDir,"imports/${asset.key.digest()}.job").exists())
        assertEquals(key,queue.enqueue(session,asset))
        assertFalse(queue.busy)
        session.close()
        assertTrue(runCatching { session.list("",null,1) }.isFailure)
    }

    @Test fun sonyBrowseAndSave() = runBlocking {
        server().use { web ->
            val adapter = provider("sony")
            val address = "127.0.0.1:${web.port}/desc.xml"
            val desc = """<root><device><modelName>SonyImagingDevice</modelName><UDN>uuid:test</UDN>
                <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/cds</controlURL></service></device></root>"""
            web.reply(desc)
            val session = adapter.connect(address)
            fun result(data: String,total: Int) = """<BrowseResponse><Result><![CDATA[<DIDL-Lite>$data</DIDL-Lite>]]></Result>
                <NumberReturned>1</NumberReturned><TotalMatches>$total</TotalMatches></BrowseResponse>"""
            web.reply(result("""<container id="A&amp;B"><title>相册</title></container>""",1))
            val folder = session.list("",null,1).folders.single().id
            web.reply(result("""<item id="7"><title>DSC.JPG</title>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/thumb</res>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG" size="${photo.size}">/jpg</res></item>""",2))
            val page = session.list(folder,null,1)
            val media = page.media.single()
            assertTrue(media.originals(setOf("JPG")).isEmpty())
            val asset = media.importable().single()
            assertEquals(Role.DELIVERED,asset.role)
            assertTrue(runCatching { session.list("",page.next,1) }.isFailure)
            web.reply(result("""<item id="8"><title>THUMB</title><res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/tn</res></item>""",2))
            assertTrue(session.list(folder,page.next,1).media.single().importable().isEmpty())
            web.enqueue(MockResponse().setBody(Buffer().write(photo)))
            verify(session,asset)
            assertEquals("/desc.xml",web.takeRequest().path)
            assertTrue(web.takeRequest().body.readUtf8().contains("BrowseDirectChildren"))
            assertTrue(web.takeRequest().body.readUtf8().contains("A&amp;B"))
            assertTrue(web.takeRequest().body.readUtf8().contains("<StartingIndex>1"))
            assertEquals("/jpg",web.takeRequest().path)
            web.reply(desc)
            adapter.connect(address).use { assertNotEquals(session.source,it.source) }
        }
    }

    private suspend fun ez(cgi: Boolean) {
        server().use { web ->
            if (cgi) {
                web.enqueue(MockResponse().setResponseCode(404))
                web.reply("<r><dataversion>1</dataversion></r>")
            } else web.reply("<r><mac>test-card</mac></r>")
            val session = provider("ezshare").connect("127.0.0.1:${web.port}")
            web.reply("""<r><folder type="0"><name>卡 A</name><path>A:/a +#</path></folder></r>""")
            val folder = session.list("",null,30).folders.single()
            web.reply("""<r><photo type="0"><name>IMG.JPG</name><createTime>42</createTime>
                <imgURL>/file?a=1&amp;b=2</imgURL></photo><file type="9"><name>clip.mp4</name></file></r>""")
            val asset = session.list(folder.id,null,30).media.single().importable().single()
            assertEquals(Role.ORIGINAL,asset.role)
            web.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range","bytes 0-${photo.lastIndex}/${photo.size}")
                .setBody(Buffer().write(photo)))
            verify(session,asset)
            assertEquals("/client?command=devicemac",web.takeRequest().path)
            if (cgi) assertEquals("/pdclient.cgi",web.takeRequest().path)
            assertTrue(web.takeRequest().path!!.contains("GetFolders"))
            val files = web.takeRequest().requestUrl!!
            assertEquals(if (cgi) "A:/a +#" else "卡 A",files.queryParameter("folderDir"))
            assertEquals(!cgi,files.queryParameter("time") != null)
            assertEquals("1",files.queryParameter("pageId"))
            val file = web.takeRequest()
            assertEquals("/file?a=1&b=2",file.path)
            assertEquals("bytes=0-",file.getHeader("Range"))
        }
    }
    @Test fun ezShareClient() = runBlocking { ez(false) }
    @Test fun ezShareCgi() = runBlocking { ez(true) }

    @Test fun gx85RecordedPages() = runBlocking {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        val network = cm.allNetworks.first { cm.getNetworkCapabilities(it)?.hasTransport(
            android.net.NetworkCapabilities.TRANSPORT_WIFI) == true }
        val ip = requireNotNull(cm.getLinkProperties(network)).linkAddresses.first {
            it.address is java.net.Inet4Address }.address
        val address = requireNotNull(ip.hostAddress)
        fun fixture(name: String) = instrumentation.context.assets.open("gx85/$name.xml")
            .bufferedReader().use { it.readText() }.replace("192.168.54.1:60606","$address:60606").replace("192.168.54.1:50001","$address:60606")
        val bridge = host.cameraRepository
        MockWebServer().use { web ->
            web.start(ip,60606)
            web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse = when {
                    request.method == "POST" -> MockResponse().setBody(fixture("first"))
                    request.path!!.endsWith("ddd") -> MockResponse().setBody(fixture("device"))
                    request.path!!.endsWith(".JPG") -> MockResponse().setBody(Buffer().write(photo))
                    else -> MockResponse().setResponseCode(404)
                }
            }
            assertTrue(host.networkMonitor.refresh(address).connected)
            bridge.connect(address,false)
            try {
                val session = requireNotNull(bridge.active)
                assertEquals(IdentityScope.DEVICE_ONLY,session.identityScope)
                val page = bridge.browseLatestPage(1,10,158)
                val row = page.items.first { it.hasJpg }
                val asset = session.list("",null,10).media.flatMap { it.importable() }
                    .first { it.key.objectId == row.remoteId && it.deliveredFormat == "JPG" }
                assertEquals(row.id,asset.key.mediaId())
                session.prepare(listOf(asset.key))
                session.open(asset.key,0).use { assertArrayEquals(hash(photo),hash(it.stream.readBytes())) }
                host.downloadRepository.enqueue(row)
                withTimeout(15000) { while (host.downloadRepository.busy) delay(100) }
                val state = host.downloadRepository.states.value.entries.first { it.key.itemId == row.id }.value
                assertEquals(state.error,DownloadStatus.SAVED,state.status)
                val saved = app.contentResolver.openInputStream(requireNotNull(state.uri))!!.use { it.readBytes() }
                assertArrayEquals(hash(photo),hash(saved))
                bridge.disconnect()
                assertTrue(runCatching { session.open(asset.key,0) }.isFailure)
            } finally {
                bridge.disconnect()
            }
        }
    }

    @Test fun rejectForeignUrlsAndInvalidDevice() = runBlocking {
        server().use { web ->
            val address = "127.0.0.1:${web.port}"
            web.reply("<html><title>Not a camera</title></html>")
            assertTrue(runCatching { provider("sony").connect("$address/desc") }.isFailure)
            web.reply("<r><mac>mock</mac></r>")
            provider("ezshare").connect(address).use { session ->
                web.reply("<r><folder><name>DCIM</name></folder></r>")
                val folder = session.list("",null,30).folders.single()
                web.reply("<r><photo><name>X.jpg</name><imgURL>http://192.0.2.1/photo</imgURL></photo></r>")
                assertTrue(runCatching { session.list(folder.id,null,30) }.isFailure)
            }
        }
    }

    @Test fun truncatedPhotoRetriesWithoutPublishingPartialData() = runBlocking {
        server().use { web ->
            web.reply("<r><mac>mock</mac></r>")
            val session = provider("ezshare").connect("127.0.0.1:${web.port}")
            web.reply("<r><folder><name>DCIM</name></folder></r>")
            val folder = session.list("",null,30).folders.single()
            web.reply("<r><photo><name>X.jpg</name><imgURL>/test</imgURL></photo></r>")
            val asset = session.list(folder.id,null,30).media.single().importable().single()
            web.enqueue(MockResponse().setBody(Buffer().write(photo))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY))
            web.enqueue(MockResponse().setResponseCode(206).setHeader("Content-Range","bytes 1-2/3")
                .setBody("xx"))
            web.enqueue(MockResponse().setBody(Buffer().write(photo)))
            verify(session,asset)
            assertEquals(6,web.requestCount)
        }
    }

    @Test fun batchDeduplicatesAndRejectsPreview() = runBlocking {
        server().use { web ->
            web.reply("<r><mac>mock</mac></r>")
            provider("ezshare").connect("127.0.0.1:${web.port}").use { session ->
                web.reply("<r><folder><name>DCIM</name></folder></r>")
                val folder = session.list("",null,30).folders.single()
                web.reply("""<r><photo><name>A.jpg</name><thumbURL>/tn</thumbURL><imgURL>/a</imgURL></photo>
                    <photo><name>B.jpg</name><imgURL>/b</imgURL></photo></r>""")
                val rows = session.list(folder.id,null,30).media
                val queue = host.downloadRepository
                val assets = rows.flatMap { it.importable() }
                assertTrue(runCatching { queue.enqueueAssets(session,rows.first().assets) }.isFailure)
                assertFalse(queue.busy)
                repeat(2) { web.enqueue(MockResponse().setBody(Buffer().write(photo))) }
                val keys = queue.enqueueAssets(session,assets + assets)
                assertEquals(2,keys.size)
                withTimeout(15000) { while (queue.busy) delay(100) }
                for (key in keys) {
                    val result = requireNotNull(queue.states.value[key])
                    assertEquals(DownloadStatus.SAVED,result.status)
                    val bytes = app.contentResolver.openInputStream(requireNotNull(result.uri))!!.use { it.readBytes() }
                    assertArrayEquals(hash(photo),hash(bytes))
                }
                assertEquals(5,web.requestCount)
            }
        }
    }
}
