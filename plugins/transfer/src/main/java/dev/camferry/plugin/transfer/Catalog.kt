package dev.camferry.plugin.transfer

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
internal data class Ref(val folder: String, val id: String, val generation: String, val variant: String)

internal abstract class Catalog(val client: OkHttpClient, val base: HttpUrl) {
    val token = UUID.randomUUID().toString()
    private val links = mutableMapOf<Ref, HttpUrl>()
    abstract fun identify(): String
    abstract fun list(folder: String, start: Int, limit: Int): JSONObject

    fun connect(): JSONObject = JSONObject().put("session", token).put("device", identify())
        .put("storage", "card").put("identityScope", "SESSION").put("boundTransfer", true)

    fun link(path: String): HttpUrl {
        val url = requireNotNull(base.resolve(path))
        require(url.scheme == "http" && url.host == base.host && url.username.isEmpty() &&
            url.password.isEmpty()) { "资源地址不属于当前相机" }
        return url
    }

    fun read(url: HttpUrl, soap: Pair<String, String>? = null): Element {
        val builder = Request.Builder().url(url).header("User-Agent", "")
        if (soap != null) builder.header("SOAPACTION", "\""+soap.first+"\"")
            .post(soap.second.toRequestBody("text/xml; charset=utf-8".toMediaType()))
        return client.newCall(builder.build()).execute().use { response ->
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
        fun add(variant: String, role: String, path: String, size: Long? = null) {
            if (path.isBlank()) return
            require(id.isNotBlank() && generation.isNotBlank())
            val key = Ref(folder, id, generation, variant)
            links[key] = link(path)
            assets.put(JSONObject().put("id", id).put("generation", generation).put("variant", variant)
                .put("format", "JPG").put("role", role).put("size", size?.takeIf { it > 0 }))
        }
    }

    fun resolve(ref: Ref) = requireNotNull(links[ref]) { "照片已失效，请刷新目录" }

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
    private val folders = linkedMapOf<String, Pair<String, String>>()

    override fun identify(): String {
        val probe = runCatching { read(link("/client?command=devicemac")) }.getOrNull()
        legacy = probe != null && (probe.field("mac").isNotBlank() ||
            (probe.localName == "mac" && probe.textContent.isNotBlank()) || probe.hasAttribute("mac"))
        if (!legacy) {
            val cgi = read(link("/pdclient.cgi"))
            require((cgi.field("dataversion").ifBlank { cgi.getAttribute("dataversion") }).toIntOrNull() != null) {
                "未识别到 ezShare 卡"
            }
        }
        return if (legacy) "ezshare-client" else "ezshare-cgi"
    }

    private fun command(name: String, vararg params: Pair<String,String>): Element {
        val url = link(if (legacy) "/client" else "/pdclient.cgi").newBuilder().addQueryParameter("command",name)
        for ((k,v) in params) url.addQueryParameter(k,v)
        if (legacy) url.addQueryParameter("time",System.currentTimeMillis().toString())
        return read(url.build())
    }

    override fun list(folder: String, start: Int, limit: Int): JSONObject {
        if (folder.isEmpty()) {
            if (start == 0) {
                val dirs = command("GetFolders","FolderType" to "0").nodes("folder")
                folders.clear()
                for (dir in dirs) {
                    val title = dir.field("name")
                    val path = if (legacy) title else dir.field("path")
                    require(path.isNotBlank())
                    val flag = dir.getAttribute("type").ifBlank { "0" }
                    folders["$flag:$path"] = title to flag
                }
            }
            val entries = JSONArray()
            folders.entries.drop(start).take(limit).forEach { (id, info) ->
                entries.put(JSONObject().put("id",id).put("title",info.first.ifBlank { id }))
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
            if (node.getAttribute("type") !in listOf("", "0") ||
                name.substringAfterLast('.').lowercase() !in setOf("jpg","jpeg")) continue
            val row = Row(folder,name,name,node.field("createTime").ifBlank { name } + ":" + node.field("fileSize"))
            row.add("thumb","PREVIEW",node.field("thumbURL"))
            row.add("jpg","ORIGINAL",node.field("imgURL"))
            items.put(row.json)
        }
        return page(JSONArray(), items, (start + 1).takeIf { rows.size == limit })
    }
}
