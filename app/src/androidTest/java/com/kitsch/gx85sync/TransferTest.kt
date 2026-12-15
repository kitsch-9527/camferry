package com.kitsch.gx85sync

import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.ext.junit.runners.AndroidJUnit4
import camferry.*
import com.kitsch.gx85sync.data.DownloadStatus
import com.kitsch.gx85sync.platform.ProviderAdapter
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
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

    private suspend fun checkContract(session: Session, asset: Asset) {
        assertTrue(session.sessionId.isNotBlank())
        assertEquals(session.source, asset.key.source)
        assertNotNull(asset.importType())
        for (limit in listOf(0, MAX_PAGE_SIZE + 1)) {
            assertTrue(runCatching { session.list("", null, limit) }.isFailure)
        }
        val stale = Cursor("expired", "", "1")
        assertTrue(runCatching { session.list("", stale, 1) }.isFailure)
        assertTrue(runCatching { session.open(asset.key.copy(source = session.source.copy(device="other")), 0) }.isFailure)
        assertTrue(runCatching { session.open(asset.key, 1) }.isFailure)
    }

    private suspend fun verify(session: Session, asset: Asset) {
        val queue = host.downloadRepository
        assertEquals(IdentityScope.SESSION, session.identityScope)
        queue.recover(session)
        assertTrue(runCatching { session.open(asset.key.copy(generation = "wrong"),0) }.isFailure)
        checkContract(session, asset)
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

    @Test fun bundledProfilesComeFromPluginManifests() {
        val bundled = host.components.bundled.toMap()
        assertFalse(host.components.profile(PREFIX + "ezshare").experimental)
        assertFalse(host.components.profile(PREFIX + "sony").experimental)
        assertTrue(bundled.keys.containsAll(listOf("ezshare", "gx85", "sony")))
        for ((name, label) in bundled) {
            val profile = host.components.profile(PREFIX + name)
            assertEquals(profile.label + if (profile.experimental) "（实验）" else "", label)
        }
    }

    @Test fun applicationOwnsOneSessionManager() {
        val other = instrumentation.targetContext.applicationContext as Gx85SyncApp
        assertSame(host, other.container)
        assertSame(host.sessions, other.container.sessions)
        assertSame(host.downloadRepository, other.container.downloadRepository)
        assertSame(host.photoCache, other.container.photoCache)
    }

    @Test fun sonyCameraAppOriginals() = runBlocking {
        val raw = ByteArray(130000) { it.toByte() }.apply { byteArrayOf(73,73,42,0).copyInto(this) }
        server().use { web ->
            web.enqueue(MockResponse().setResponseCode(404))
            val adapter = provider("sonycam")
            assertTrue(runCatching { adapter.connect("127.0.0.1:${web.port}/999999/") }.isFailure)
            assertEquals("/999999/api/files",web.takeRequest(5,java.util.concurrent.TimeUnit.SECONDS)?.path)
            web.reply("""{"files":[
                {"path":"DCIM/100MSDCF/DSC0001.JPG","size":${photo.size},"modified":100},
                {"path":"DCIM/100MSDCF/DSC0001.ARW","size":${raw.size},"modified":200},
                {"path":"DCIM/../other/DSC0001.ARW","size":200},
                {"path":"DCIM/100MSDCF/DSC0001.MP4","size":200}
            ]}""")
            adapter.connect("127.0.0.1:${web.port}/123456/").use { session ->
                assertEquals("/123456/api/files",web.takeRequest(5,java.util.concurrent.TimeUnit.SECONDS)?.path)
                val first = session.list("",null,1)
                val second = session.list("",requireNotNull(first.next),1)
                assertNull(second.next)
                val assets = (first.media+second.media).flatMap { it.importable() }
                assertEquals(listOf("ARW","JPG"),assets.map { it.deliveredFormat })
                val queue = host.downloadRepository
                for ((i,bytes) in listOf(raw,photo).withIndex()) {
                    web.enqueue(MockResponse().setBody(Buffer().write(bytes)))
                    val key = queue.enqueue(session,assets[i])
                    withTimeout(20000) { while (queue.busy) delay(100) }
                    val saved = requireNotNull(queue.states.value[key])
                    assertEquals(saved.error,DownloadStatus.SAVED,saved.status)
                    val content = app.contentResolver.openInputStream(requireNotNull(saved.uri))!!.use { it.readBytes() }
                    assertArrayEquals(hash(bytes),hash(content))
                    assertEquals("/123456/files/DCIM/100MSDCF/DSC0001.${assets[i].deliveredFormat}",web.takeRequest(5,java.util.concurrent.TimeUnit.SECONDS)?.path)
                }
            }
        }
    }

    @Test fun sonyPushBatch() = runBlocking {
        server().use { web ->
            web.reply("""<root><device><modelName>ILCE-7S</modelName>
                <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/cds</controlURL></service>
                <service><serviceType>urn:schemas-sony-com:service:XPushList:1</serviceType>
                <controlURL>/push</controlURL></service></device></root>""")
            val session = provider("sony").connect("127.0.0.1:${web.port}/desc")
            session.use {
                assertTrue(Capability.IMPORT_EVENTS in session.capabilities)
                web.reply("""<BrowseResponse><Result><![CDATA[<DIDL-Lite><item id="42">
                    <title>DSC0042.ARW</title>
                    <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/tn</res>
                    <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG" size="${photo.size}">/jpg</res>
                    <res protocolInfo="http-get:*:image/x-sony-arw:*" size="16000">/raw</res>
                    </item><item id="43"><title>DSC0043.JPG</title>
                    <res protocolInfo="http-get:*:image/jpeg:*" size="${photo.size}">/original</res>
                    </item></DIDL-Lite>]]></Result><NumberReturned>2</NumberReturned>
                    <TotalMatches>2</TotalMatches></BrowseResponse>""")
                val media = session.list("", null, 30).media
                val selected = media.flatMap { it.importable() }
                assertEquals(listOf("JPG", "JPG"), selected.map { it.deliveredFormat })
                assertEquals(listOf(Role.ORIGINAL, Role.CONVERTED), selected.map { it.role })
                assertEquals(1, media.last().previews().size)
                fun ack(action: String) = web.reply("<X_${action}Response/>")
                ack("TransferStart")
                ack("GetPushRoot")
                repeat(2) {
                    web.enqueue(MockResponse().setBody(Buffer().write(photo)))
                    ack("TransferProgress")
                }
                ack("TransferEnd")
                val queue = host.downloadRepository
                val keys = queue.enqueueAssets(session, selected)
                withTimeout(20000) { while (queue.busy) delay(100) }
                assertEquals(2, keys.size)
                keys.forEach { key ->
                    val state = requireNotNull(queue.states.value[key])
                    assertEquals(state.error, DownloadStatus.SAVED, state.status)
                    val saved = app.contentResolver.openInputStream(requireNotNull(state.uri))!!.use { it.readBytes() }
                    assertArrayEquals(hash(photo), hash(saved))
                }
                assertEquals("/desc", web.takeRequest().path)
                assertTrue(web.takeRequest().body.readUtf8().contains("<ObjectID>PushRoot</ObjectID>"))
                fun event(action: String): String {
                    val request = requireNotNull(web.takeRequest(3, java.util.concurrent.TimeUnit.SECONDS))
                    assertEquals("/push", request.path)
                    assertTrue(request.getHeader("SOAPACTION").orEmpty().contains("#X_$action"))
                    return request.body.readUtf8()
                }
                event("TransferStart")
                event("GetPushRoot")
                listOf("/original", "/jpg").forEachIndexed { index, path ->
                    assertEquals(path, web.takeRequest().path)
                    val body = event("TransferProgress")
                    assertTrue(body.contains("<NumTotal>2</NumTotal><NumTransferd>${index + 1}</NumTransferd>"))
                }
                assertTrue(event("TransferEnd").contains("<ErrCode>0</ErrCode>"))
                for ((outcome, code) in listOf(ImportEvent.FAILED to 1, ImportEvent.CANCELLED to 2)) {
                    ack("TransferStart")
                    ack("GetPushRoot")
                    ack("TransferEnd")
                    session.notifyImport(ImportEvent.START, 2, 0)
                    session.notifyImport(outcome, 2, 0)
                    event("TransferStart")
                    event("GetPushRoot")
                    assertTrue(event("TransferEnd").contains("<ErrCode>$code</ErrCode>"))
                }
            }
        }
    }

    @Test fun sonyNewestFirstAcrossAlbums() = runBlocking {
        server().use { web ->
            web.reply("""<root><device><modelName>ILCE-7S</modelName>
                <service><serviceType>urn:schemas-upnp-org:service:ContentDirectory:1</serviceType>
                <controlURL>/cds</controlURL></service></device></root>""")
            fun reply(data: String, count: Int) = web.reply("""<BrowseResponse>
                <Result><![CDATA[<DIDL-Lite>$data</DIDL-Lite>]]></Result>
                <NumberReturned>$count</NumberReturned><TotalMatches>$count</TotalMatches></BrowseResponse>""")
            provider("sony").connect("127.0.0.1:${web.port}/desc").use { session ->
                reply("""<container id="older"/><container id="newer"/>""", 2)
                reply("""<item id="1"><title>A.ARW</title>
                    <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG;DLNA.ORG_CI=1">/a.ARW</res></item>
                    <item id="2"><title>B.JPG</title>
                    <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG">/small</res>
                    <res protocolInfo="http-get:*:image/jpeg:*">/original</res></item>""", 2)
                val first = session.list("", null, 2)
                assertTrue(first.folders.isEmpty())
                assertEquals(listOf("B.JPG", "A.ARW"), first.media.map { it.title })
                assertEquals(Role.ORIGINAL, first.media.first().importable().single().role)
                val converted = first.media.last().importable().single()
                assertEquals(Role.CONVERTED, converted.role)
                assertEquals("ARW", converted.sourceFormat)
                assertEquals("JPG", converted.deliveredFormat)
                reply("""<item id="1"><title>C.JPG</title><res protocolInfo="http-get:*:image/jpeg:*">/c</res></item>""", 1)
                val last = session.list("", first.next, 2)
                assertEquals(3, last.total)
                assertNull(last.next)
                assertNotEquals(converted.key.objectId, last.media.single().assets.first().key.objectId)
                web.takeRequest()
                web.takeRequest()
                assertTrue(web.takeRequest().body.readUtf8().contains("<ObjectID>newer</ObjectID>"))
                assertTrue(web.takeRequest().body.readUtf8().contains("<ObjectID>older</ObjectID>"))
            }
        }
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
            val folder = ""
            web.reply(result("""<item id="8"><title>THUMB</title></item>""",2))
            web.reply(result("""<item id="7"><title>DSC.JPG</title>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/thumb</res>
                <res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_LRG" size="${photo.size}">/jpg</res></item>""",2))
            val page = session.list(folder,null,1)
            val media = page.media.single()
            assertTrue(media.originals(setOf("JPG")).isEmpty())
            val asset = media.importable().single()
            assertEquals(Role.DELIVERED,asset.role)
            assertTrue(runCatching { session.list("A&B",page.next,1) }.isFailure)
            web.reply(result("""<item id="8"><title>THUMB</title><res protocolInfo="http-get:*:image/jpeg:DLNA.ORG_PN=JPEG_TN">/tn</res></item>""",2))
            assertTrue(session.list(folder,page.next,1).media.single().importable().isEmpty())
            web.enqueue(MockResponse().setBody(Buffer().write(photo)))
            verify(session,asset)
            assertEquals("/desc.xml",web.takeRequest().path)
            assertTrue(web.takeRequest().body.readUtf8().contains("BrowseDirectChildren"))
            assertTrue(web.takeRequest().body.readUtf8().contains("A&amp;B"))
            assertTrue(web.takeRequest().body.readUtf8().contains("<StartingIndex>1"))
            assertTrue(web.takeRequest().body.readUtf8().contains("<StartingIndex>0"))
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
            web.reply("""<r><folder type="0"><mtime>1700000000000</mtime><name>卡 A</name><path>A:/a +#</path></folder></r>""")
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

    private suspend fun wifiAddress(): InetAddress {
        val cm = app.getSystemService(android.net.ConnectivityManager::class.java)
        // A cold emulator may finish booting before wlan0 acquires an IPv4 address.
        val ready = CompletableDeferred<java.net.InetAddress>()
        val callback = object : android.net.ConnectivityManager.NetworkCallback() {
            override fun onLinkPropertiesChanged(network: android.net.Network, link: android.net.LinkProperties) {
                link.linkAddresses.firstOrNull { it.address is java.net.Inet4Address }
                    ?.let { ready.complete(it.address) }
            }
        }
        cm.registerNetworkCallback(android.net.NetworkRequest.Builder()
            .addTransportType(android.net.NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
        val ip = try {
            withTimeout(45000) { ready.await() }
        } finally {
            cm.unregisterNetworkCallback(callback)
        }
        return ip
    }

    @Test fun lumixPairedShotsKeepEveryFileAcrossPages() = runBlocking {
        val ip = wifiAddress()
        val address = requireNotNull(ip.hostAddress)
        val profile = host.components.profile(PREFIX + "gx85")
        val settings = host.settingsStore
        val previous = settings.option(profile, "officialSession").first()
        val starts = java.util.concurrent.CopyOnWriteArrayList<Int>()
        val ids = (1000001..1000320).map { it.toString() }
        MockWebServer().use { web ->
            web.start(ip, 60606)
            web.dispatcher = object : okhttp3.mockwebserver.Dispatcher() {
                override fun dispatch(request: RecordedRequest): MockResponse {
                    if (request.path!!.endsWith("ddd")) return MockResponse().setBody(
                        "<root><device><manufacturer>Panasonic</manufacturer><modelNumber>DC-S5</modelNumber></device></root>")
                    if (request.method != "POST") return MockResponse().setResponseCode(404)
                    val body = request.body.readUtf8()
                    fun value(tag: String) = body.substringAfter("<$tag>").substringBefore("</$tag>").toInt()
                    val start = value("StartingIndex")
                    val count = value("RequestedCount")
                    if (count > 1) starts.add(start)
                    val groups = ids.drop(start).take(count)
                    val data = groups.joinToString("") { id ->
                        """<item id="$id">
                        <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_RAW_JPG">/DO$id.JPG</res>
                        <res protocolInfo="http-get:*:application/octet-stream;PANASONIC.COM_PN=CAM_RAW">/DO$id.RW2</res>
                        <res protocolInfo="http-get:*:image/jpeg;PANASONIC.COM_PN=CAM_TN">/DT$id.JPG</res>
                        </item>"""
                    }
                    return MockResponse().setBody("""<BrowseResponse>
                        <Result><![CDATA[<DIDL-Lite>$data</DIDL-Lite>]]></Result>
                        <NumberReturned>${groups.size}</NumberReturned><TotalMatches>320</TotalMatches>
                        </BrowseResponse>""")
                }
            }
            try {
                settings.setOption(profile, false, "officialSession")
                val adapter = ProviderAdapter(profile.plugin, app.contentResolver, host.components, app,
                    settings = settings)
                adapter.connect(address).use { session ->
                    assertEquals("LUMIX · DC-S5", session.cameraLabel)
                    for (limit in listOf(30, 50)) {
                        starts.clear()
                        val browser = MediaRepository(session, limit)
                        var page = browser.load()
                        while (page.next != null) page = browser.load(more = true)
                        assertEquals(320, page.total)
                        assertEquals(ids.reversed(), page.media.map { it.assets.first().key.objectId })
                        val files = page.media.flatMap { it.importable() }
                        assertEquals(640, files.map { it.key }.distinct().size)
                        assertEquals(mapOf("JPG" to 320, "RW2" to 320), files.groupingBy { it.deliveredFormat }.eachCount())
                        val photos = page.media.map { media ->
                            com.kitsch.gx85sync.ui.Photo(media, media.assets.first().key.mediaId(),
                                media.title, null, null, null, media.importable().mapNotNull { it.importType() }.toSet())
                        }
                        val plan = com.kitsch.gx85sync.ui.ImportPlan(photos,
                            com.kitsch.gx85sync.protocol.DownloadFormat.JPG_AND_RAW)
                        assertEquals(640, plan.pendingFiles.size)
                        assertEquals((320 - limit downTo 1 step limit).toList() + 0, starts.toList())
                    }
                }
            } finally {
                settings.setOption(profile, previous, "officialSession")
            }
        }
    }

    @Test fun gx85RecordedPages() = runBlocking {
        val ip = wifiAddress()
        val address = requireNotNull(ip.hostAddress)
        fun fixture(name: String) = instrumentation.context.assets.open("gx85/$name.xml")
            .bufferedReader().use { it.readText() }.replace("192.168.54.1:60606","$address:60606").replace("192.168.54.1:50001","$address:60606")
        val profile = host.components.profile(PREFIX + "gx85")
        val settings = host.settingsStore
        val oldId = settings.selectedPlugin.first()
        val oldAddress = settings.address(profile).first()
        val oldOption = settings.option(profile, "officialSession").first()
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
            try {
                settings.selectPlugin(profile.plugin)
                settings.setAddress(profile, address)
                settings.setOption(profile, false, "officialSession")
                val session = host.connect(profile.plugin)
                assertSame(session, host.sessions.active.value)
                assertEquals(IdentityScope.DEVICE_ONLY, session.identityScope)
                assertTrue(Capability.DIRECT_HTTP in session.capabilities)
                assertEquals("LUMIX · DMC-GX85", session.cameraLabel)
                assertEquals("DMC-GX85", session.origin.model)
                val page = session.list("", null, MAX_PAGE_SIZE)
                assertEquals(page.total, session.collectionState("")?.total)
                assertNotNull(page.next)
                val asset = page.media.flatMap { it.importable() }.first { it.deliveredFormat == "JPG" }
                checkContract(session, asset)
                assertEquals(asset.key.mediaId(), asset.importId())
                session.prepare(listOf(asset.key))
                session.open(asset.key,0).use { assertArrayEquals(hash(photo),hash(it.stream.readBytes())) }
                host.downloadRepository.enqueue(session, asset)
                withTimeout(15000) { while (host.downloadRepository.busy) delay(100) }
                val state = host.downloadRepository.states.value.entries.first { it.key.itemId == asset.importId() }.value
                assertEquals(state.error,DownloadStatus.SAVED,state.status)
                val saved = app.contentResolver.openInputStream(requireNotNull(state.uri))!!.use { it.readBytes() }
                assertArrayEquals(hash(photo),hash(saved))
                host.sessions.disconnect()
                assertTrue(runCatching { session.open(asset.key,0) }.isFailure)
            } finally {
                host.sessions.disconnect()
                settings.setAddress(profile, oldAddress)
                settings.setOption(profile, oldOption, "officialSession")
                settings.selectPlugin(oldId)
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
                web.reply("<r><folder><mtime>1700000000000</mtime><name>DCIM</name></folder></r>")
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
            web.reply("<r><folder><mtime>1700000000000</mtime><name>DCIM</name></folder></r>")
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
                web.reply("<r><folder><mtime>1700000000000</mtime><name>DCIM</name></folder></r>")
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
