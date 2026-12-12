package dev.camferry.plugin.transfer

import camferry.ImportEvent
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element

/** Read-only ContentDirectory mode. A large JPEG may be a camera-rendered RAW. */
internal class Sony(client: OkHttpClient, base: HttpUrl) : Catalog(client, base) {
    private lateinit var control: HttpUrl
    private lateinit var service: String
    private val pushService = "urn:schemas-sony-com:service:XPushList:1"
    private var pushControl: HttpUrl? = null
    private var transferring = false
    private var root = "0"

    override fun connect(): JSONObject = super.connect().also {
        if (pushControl != null) it.getJSONArray("capabilities").put("IMPORT_EVENTS")
    }

    private fun push(action: String, fields: String = "") {
        val body = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/"
            s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            <s:Body><u:$action xmlns:u="$pushService">$fields</u:$action></s:Body></s:Envelope>"""
        val response = read(requireNotNull(pushControl), "$pushService#$action" to body,
            System.nanoTime() + 3_000_000_000L)
        check(response.localName == "${action}Response" || response.nodes("${action}Response").isNotEmpty())
    }

    fun notifyImport(event: ImportEvent, total: Int, saved: Int) {
        require(total > 0 && saved in 0..total)
        if (event == ImportEvent.START) {
            check(!transferring)
            push("X_TransferStart")
            transferring = true
            push("X_GetPushRoot")
        } else if (transferring) {
            if (event == ImportEvent.PROGRESS) {
                // The spelling is part of Sony's wire format.
                push("X_TransferProgress", "<NumTotal>$total</NumTotal><NumTransferd>$saved</NumTransferd>")
                return
            }
            transferring = false
            val code = when (event) {
                ImportEvent.COMPLETE -> if (saved == total) 0 else 1
                ImportEvent.CANCELLED -> 2
                else -> 1
            }
            push("X_TransferEnd", "<ErrCode>$code</ErrCode>")
        }
    }
    private data class Position(val id: String, val end: Int? = null)
    private var pending = listOf<Position>()
    private var visited = emptySet<String>()
    private var cursor = 0

    override fun identify(): String {
        val description = read(base)
        val model = description.field("modelName")
        require(model.startsWith("SonyImaging") || model == "ILCE-7S" ||
            description.field("modelNumber") == "ILCE-7S") { "未识别到 Sony 相机" }
        val services = description.nodes("service")
        val cds = requireNotNull(services.firstOrNull {
            it.field("serviceType").matches(Regex("urn:schemas-upnp-org:service:ContentDirectory:[0-9]+"))
        }) { "请在相机选择发送到智能手机" }
        service = cds.field("serviceType")
        val path = cds.field("controlURL")
        require(path.isNotBlank())
        control = link(path)
        services.firstOrNull { it.field("serviceType") == pushService }?.let { push ->
            root = "PushRoot"
            val endpoint = push.field("controlURL").trim()
            if (endpoint.isNotEmpty()) pushControl = link(endpoint)
        }
        return description.field("UDN").ifBlank { model }
    }

    override fun list(folder: String, start: Int, limit: Int): JSONObject {
        require(folder.isEmpty() && (start == 0 || start == cursor))
        // Commit traversal state only after the entire page succeeds.
        val stack = ArrayDeque(if (start == 0) listOf(Position(root)) else pending)
        val seen = if (start == 0) mutableSetOf(root) else visited.toMutableSet()
        val photos = JSONArray()
        while (stack.isNotEmpty() && photos.length() < limit) {
            val position = stack.removeLast()
            val remaining = limit - photos.length()
            // Sony lists oldest first, both for dates and for the photos within each date.
            val first = if (position.end == null) browse(position.id, 0, remaining) else null
            val end = position.end ?: requireNotNull(first).field("TotalMatches").toInt()
            require(end >= 0)
            if (end == 0) continue
            val offset = (end - remaining).coerceAtLeast(0)
            val response = if (offset == 0 && first != null) first
                else browse(position.id, offset, end - offset)
            val dirs = mutableListOf<Element>()
            val children = mutableListOf<Element>()
            var received = 0
            var chunk = response
            while (true) {
                val data = xml(chunk.field("Result"))
                dirs.addAll(data.nodes("container"))
                children.addAll(data.nodes("item"))
                val returned = chunk.field("NumberReturned").toInt()
                require(returned in 1..(end - offset - received))
                received += returned
                require(dirs.size + children.size == received)
                if (received == end - offset) break
                chunk = browse(position.id, offset + received, end - offset - received)
            }
            if (offset > 0) stack.addLast(Position(position.id, offset))
            for (dir in dirs) {
                val key = dir.getAttribute("id")
                require(key.isNotBlank())
                if (seen.add(key)) stack.addLast(Position(key))
            }
            appendPhotos(position.id, children.asReversed(), photos)
        }
        pending = stack.toList()
        visited = seen
        cursor = Math.addExact(start, photos.length())
        return page(JSONArray(), photos, cursor.takeIf { stack.isNotEmpty() })
            .put("total", cursor.takeIf { stack.isEmpty() })
    }

    private fun browse(objectId: String, offset: Int, limit: Int): Element {
        val id = objectId.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
        val body = """<?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            <s:Body><u:Browse xmlns:u="$service"><ObjectID>$id</ObjectID>
            <BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter>
            <StartingIndex>$offset</StartingIndex><RequestedCount>$limit</RequestedCount>
            <SortCriteria/></u:Browse></s:Body></s:Envelope>""".trimIndent()
        return read(control, "$service#Browse" to body)
    }

    private fun appendPhotos(parent: String, children: List<Element>, items: JSONArray) {
        for (item in children) {
            val key = item.getAttribute("id")
            val title = item.field("title").ifBlank { key }
            val resources = item.nodes("res").filter {
                it.getAttribute("protocolInfo").split(':').getOrNull(2).equals("image/jpeg", true) &&
                    it.textContent.isNotBlank()
            }
            if (resources.isEmpty()) continue
            if (item.field("class").let { it.isNotEmpty() && !it.contains("imageItem") }) continue
            require(key.isNotBlank())
            val row = Row("", "${parent.length}:$parent$key", title, item.field("date").ifBlank { title })
            val rawSource = title.endsWith(".ARW", ignoreCase = true)
            val originalJpeg = resources.firstOrNull {
                val info = it.getAttribute("protocolInfo")
                !info.contains("DLNA.ORG_CI=1") &&
                    (!info.contains("DLNA.ORG_PN=") || info.contains("DLNA.ORG_PN=PN_ORIGINAL"))
            }
            val date = item.field("date")
            val capturedAt = runCatching { java.time.OffsetDateTime.parse(date).toInstant().toEpochMilli() }
                .getOrNull() ?: runCatching { java.time.LocalDateTime.parse(date).atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
            row.json.put("capturedAt", capturedAt)
            var hasPreview = false
            var delivered: Element? = null
            for ((index, res) in resources.withIndex()) {
                val info = res.getAttribute("protocolInfo")
                val profile = Regex("DLNA.ORG_PN=([A-Za-z0-9_]+)").find(info)?.groupValues?.get(1)
                if (res === originalJpeg) {
                    row.add("original-$index", if (rawSource) "CONVERTED" else "ORIGINAL",
                        res.textContent.trim(), res.getAttribute("size").toLongOrNull(),
                        sourceFormat = if (rawSource) "ARW" else null)
                    delivered = res
                    continue
                }
                val preview = profile in setOf("JPEG_TN","JPEG_SM","JPEG_MED") ||
                    (profile == "JPEG_LRG" && originalJpeg != null)
                if (!preview && profile != "JPEG_LRG" && profile != null) continue
                if (preview) hasPreview = true else delivered = res
                val rank = when (profile) {
                    "JPEG_TN" -> 0
                    "JPEG_SM" -> 1
                    "JPEG_MED" -> 2
                    "JPEG_LRG" -> 3
                    else -> null
                }
                val role = when {
                    preview -> "PREVIEW"
                    rawSource -> "CONVERTED"
                    else -> "DELIVERED"
                }
                row.add("${profile ?: "jpeg"}-$index", role,
                    res.textContent.trim(), res.getAttribute("size").toLongOrNull(), previewRank = rank,
                    sourceFormat = if (rawSource && !preview) "ARW" else null)
            }
            if (!hasPreview && delivered != null) {
                row.add("jpeg-preview", "PREVIEW", delivered.textContent.trim(),
                    delivered.getAttribute("size").toLongOrNull())
            }
            items.put(row.json)
        }
    }
}
