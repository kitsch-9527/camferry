package dev.camferry.plugin.transfer

import com.kitsch.gx85sync.protocol.DownloadFileType

import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.w3c.dom.Element
import org.xml.sax.InputSource
import java.io.StringReader
import java.io.OutputStream
import java.util.UUID
import javax.xml.parsers.DocumentBuilderFactory

internal fun xml(text: String): Element {
    require(!text.contains("<!DOCTYPE", true) && !text.contains("<!ENTITY", true))
    return DocumentBuilderFactory.newInstance().apply {
        isNamespaceAware = true
        isExpandEntityReferences = false
    }.newDocumentBuilder().parse(InputSource(StringReader(text))).documentElement
}

internal fun Element.nodes(tag: String): List<Element> {
    val list = getElementsByTagNameNS("*", tag)
    return List(list.length) { list.item(it) as Element }
}

internal fun Element.field(tag: String) = nodes(tag).firstOrNull()?.textContent?.trim().orEmpty()
// The legacy card returns a DOS date in the high word and time in the low word.
internal fun String.fatTime(): Long? {
    val n = toLongOrNull()?.takeIf { it in 1..0xffffffffL }?.toInt() ?: return null
    return runCatching {
        java.time.LocalDateTime.of(1980 + (n ushr 25), n ushr 21 and 15, n ushr 16 and 31,
            n ushr 11 and 31, n ushr 5 and 63, (n and 31) * 2)
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli()
    }.getOrNull()
}

internal fun String.folderTimestamp(): Long? {
    toLongOrNull()?.let { value ->
        return when (value) {
            in 1L..9_999_999_999L -> value * 1000
            in 10_000_000_000L..253402300799999L -> value
            else -> null
        }
    }
    return runCatching { java.time.OffsetDateTime.parse(this).toInstant().toEpochMilli() }.getOrNull()
        ?: runCatching { java.time.LocalDateTime.parse(replace(' ', 'T'))
            .atZone(java.time.ZoneId.systemDefault()).toInstant().toEpochMilli() }.getOrNull()
}

internal fun Element.modifiedTime(fat: Boolean = false) = sequenceOf("modifyTime", "modifiedTime", "lastModified", "mtime")
    .mapNotNull {
        val value = field(it).ifBlank { getAttribute(it) }
        if (fat && (value.toLongOrNull() ?: 0L) in 1L..0xffffffffL) value.fatTime() else value.folderTimestamp()
    }.firstOrNull()

internal data class Ref(val folder: String, val id: String, val generation: String, val variant: String)

internal abstract class Catalog(val client: OkHttpClient, val base: HttpUrl) {
    val rawHeaders = android.util.LruCache<HttpUrl, camferry.EmbeddedPreview>(256)
    val token = UUID.randomUUID().toString()
    private val links = mutableMapOf<Ref, HttpUrl>()
    abstract fun identify(): String
    abstract fun list(folder: String, start: Int, limit: Int): JSONObject

    open fun connect(): JSONObject = JSONObject().put("session", token).put("device", identify())
        .put("storage", "card").put("identityScope", "SESSION")
        .put("capabilities", JSONArray().put("BOUND_TRANSFER"))

    fun link(path: String): HttpUrl {
        val url = requireNotNull(base.resolve(path))
        require(url.scheme == "http" && url.host == base.host && url.username.isEmpty() &&
            url.password.isEmpty()) { "资源地址不属于当前相机" }
        return url
    }

    fun read(url: HttpUrl, soap: Pair<String, String>? = null, deadline: Long? = null): Element {
        val builder = Request.Builder().url(url).header("User-Agent", "")
        if (soap != null) builder.header("SOAPACTION", "\""+soap.first+"\"")
            .post(soap.second.toRequestBody("text/xml; charset=utf-8".toMediaType()))
        val call = client.newCall(builder.build())
        if (deadline != null) call.timeout().deadlineNanoTime(deadline)
        return call.execute().use { response ->
            check(response.code == 200) { "设备响应 HTTP ${response.code}" }
            val source = requireNotNull(response.body).source()
            require(!source.request(4L * 1024 * 1024 + 1)) { "目录过大" }
            val bytes = source.readByteArray()
            val text = bytes.toString(Charsets.UTF_8)
            xml((if ('\uFFFD' in text) bytes.toString(charset("GB18030")) else text).removePrefix("\uFEFF"))
        }
    }

    inner class Row(val folder: String, val id: String, title: String, val generation: String) {
        private val assets = JSONArray()
        val json = JSONObject().put("title", title).put("kind", "PHOTO").put("assets", assets)
        fun add(variant: String, role: String, path: String, size: Long? = null, format: DownloadFileType = DownloadFileType.JPG,
                previewRank: Int? = null, sourceFormat: String? = null) {
            if (path.isBlank()) return
            require(id.isNotBlank() && generation.isNotBlank())
            val key = Ref(folder, id, generation, variant)
            links[key] = link(path)
            assets.put(JSONObject().put("id", id).put("generation", generation).put("variant", variant)
                .put("sourceFormat", sourceFormat).put("previewRank", previewRank).put("format", format.extension).put("role", role).put("size", size?.takeIf { it > 0 }))
        }
    }

    fun resolve(ref: Ref) = requireNotNull(links[ref]) { "照片已失效，请刷新目录" }

    open fun streamAsset(ref: Ref, url: HttpUrl, output: OutputStream) = stream(url, output)

    fun stream(url: HttpUrl, output: OutputStream) {
        val request = Request.Builder().url(url).header("Accept-Encoding","identity")
            .header("User-Agent","Android Browser").apply {
                if (this@Catalog is EzShare) header("Range","bytes=0-")
            }.build()
        client.newCall(request).execute().use { r ->
            val body = requireNotNull(r.body)
            val length = body.contentLength()
            if (r.code == 206) {
                val range = requireNotNull(Regex("bytes 0-([0-9]+)/([0-9]+)").matchEntire(r.header("Content-Range").orEmpty()))
                require(range.groupValues[1].toLong() + 1 == length && range.groupValues[2].toLong() == length)
            } else check(r.code == 200) { "读取失败 HTTP ${r.code}" }
            val actual = body.byteStream().copyTo(output)
            check(actual > 0 && (length < 0 || actual == length))
        }
    }

    fun page(folders: JSONArray, items: JSONArray, next: Int?) = JSONObject()
        .put("folders", folders).put("items", items).put("next", next?.toString())
}

internal class EzShare(client: OkHttpClient, base: HttpUrl) : Catalog(client, base) {
    private var legacy = false

    override fun streamAsset(ref: Ref, url: HttpUrl, output: OutputStream) {
        val size = ref.generation.substringAfterLast(':').toLongOrNull()
        if (!legacy || size == null || size <= 2L * 1024 * 1024 || ref.variant == "thumb") {
            return stream(url, output)
        }
        // A broken card socket should cost at most one chunk. Validate before publishing bytes.
        var offset = 0L
        while (offset < size) {
            val end = minOf(size, offset + 1024 * 1024) - 1
            val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
                .header("User-Agent", "Android Browser").header("Range", "bytes=$offset-$end").build()
            fun readChunk() = client.newCall(request).execute().use { response ->
                val body = requireNotNull(response.body)
                check(response.code == 206 && response.header("Content-Range") == "bytes $offset-$end/$size")
                check(body.contentLength() == end - offset + 1)
                body.source().readByteArray(end - offset + 1)
            }
            val bytes = try { readChunk() } catch (_: java.io.IOException) { readChunk() }
            output.write(bytes)
            offset = end + 1
        }
    }

    private var fingerprint: String? = null
    private val times = mutableMapOf<String, Long?>()
    private val folders = linkedMapOf<String, Pair<String, String>>()

    override fun identify(): String {
        val probe = runCatching { read(link("/client?command=devicemac")) }.getOrNull()
        legacy = probe != null && (probe.field("mac").isNotBlank() ||
            (probe.localName == "mac" && probe.textContent.isNotBlank()) || probe.hasAttribute("mac"))
        if (legacy && probe != null) {
            val mac = probe.field("mac").ifBlank { probe.getAttribute("mac") }
                .ifBlank { if (probe.localName == "mac") probe.textContent else "" }
                .replace(":", "").replace("-", "").trim().lowercase()
            if (mac.matches(Regex("[0-9a-f]{12}")) && mac.toSet().size > 1 && mac != "020000000000") {
                fingerprint = java.security.MessageDigest.getInstance("SHA-256")
                    .digest(mac.toByteArray()).joinToString("") { "%02x".format(it) }
            }
        }
        if (!legacy) {
            val cgi = read(link("/pdclient.cgi"))
            require((cgi.field("dataversion").ifBlank { cgi.getAttribute("dataversion") }).toIntOrNull() != null) {
                "未识别到 ezShare 卡"
            }
        }
        return if (legacy) "ezshare-client" else "ezshare-cgi"
    }

    private fun command(name: String, vararg params: Pair<String,String>, deadline: Long? = null): Element {
        val url = link(if (legacy) "/client" else "/pdclient.cgi").newBuilder().addQueryParameter("command",name)
        for ((k,v) in params) url.addQueryParameter(k,v)
        if (legacy) url.addQueryParameter("time",System.currentTimeMillis().toString())
        return read(url.build(), deadline = deadline)
    }

    override fun list(folder: String, start: Int, limit: Int): JSONObject {
        if (folder.isEmpty()) {
            if (start == 0) {
                val dirs = command("GetFolders","FolderType" to "0").nodes("folder")
                folders.clear()
                times.clear()
                for (dir in dirs) {
                    val title = dir.field("name")
                    val path = if (legacy) title else dir.field("path")
                    require(path.isNotBlank())
                    val flag = dir.getAttribute("type").ifBlank { "0" }
                    times["$flag:$path"] = dir.modifiedTime(legacy)
                    folders["$flag:$path"] = title to flag
                }
            }
            val entries = JSONArray()
            val deadline = System.nanoTime() + 1_200_000_000L
            folders.entries.drop(start).take(limit).forEach { (id, info) ->
                val entry = JSONObject().put("id",id).put("title",info.first.ifBlank { id })
                    .put("modifiedAt", times[id])
                // Legacy listings omit directory timestamps. Never label a photo date as mtime.
                if (legacy && times[id] == null && System.nanoTime() < deadline) {
                    val first = runCatching {
                        command("GetFiles", "folderDir" to id.substringAfter(':'), "showFileType" to "0",
                            "pageId" to "1", "pageNum" to "1", "folderFlag" to info.second, deadline = deadline)
                            .nodes("photo").firstOrNull()?.field("createTime")?.fatTime()
                    }.getOrNull()
                    entry.put("firstPhotoAt", first)
                }
                entries.put(entry)
            }
            return page(entries, JSONArray(), (start + limit).takeIf { it < folders.size })
        }
        val info = requireNotNull(folders[folder])
        val args = mutableListOf("folderDir" to folder.substringAfter(':'), "showFileType" to "0",
            "pageId" to (start+1).toString(), "pageNum" to limit.toString())
        if (legacy) args.add("folderFlag" to info.second)
        val root = command("GetFiles", *args.toTypedArray())
        val rows = root.nodes("photo") + root.nodes("file")
        require(rows.size <= limit)
        val items = JSONArray()
        for (node in rows) {
            val name = node.field("name")
            if (node.getAttribute("type") !in listOf("", "0")) continue
            val format = DownloadFileType.fromName(name) ?: continue
            val row = Row(folder,name,name,node.field("createTime").ifBlank { name } + ":" + node.field("fileSize"))
            if (legacy) row.json.put("capturedAt", node.field("createTime").fatTime())
            if ((node.field("createTime").toLongOrNull() ?: 0) > 0 && (node.field("fileSize").toLongOrNull() ?: 0) > 0)
                row.json.put("deviceFingerprint", fingerprint)
            if (format.isRaw && node.field("imgURL").isNotBlank()) {
                row.add("embedded-small", "PREVIEW", node.field("imgURL"))
                row.add("embedded-large", "PREVIEW", node.field("imgURL"))
            } else if (node.field("imgURL").isNotBlank()) {
                val thumb = node.field("thumbURL")
                val size = node.field("fileSize").toLongOrNull()
                if (thumb.isNotBlank()) {
                    val variant = if (legacy && size != null && size >= 66 * 1024) "jpeg-small" else "thumb"
                    row.add(variant, "PREVIEW", thumb)
                }
                row.add("jpeg-large", "PREVIEW", node.field("imgURL"), size)
                row.json.put("fullPreview", "jpeg-large")
            } else row.add("thumb", "PREVIEW", node.field("thumbURL"))
            row.add(format.extension.lowercase(), "ORIGINAL", node.field("imgURL"),
                node.field("fileSize").toLongOrNull(), format)
            items.put(row.json)
        }
        return page(JSONArray(), items, (start + 1).takeIf { rows.size == limit })
    }
}
