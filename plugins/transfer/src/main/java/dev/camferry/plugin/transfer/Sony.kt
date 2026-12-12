package dev.camferry.plugin.transfer

import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject

/** Read-only ContentDirectory mode. A large JPEG may be a camera-rendered RAW. */
internal class Sony(client: OkHttpClient, base: HttpUrl) : Catalog(client, base) {
    private lateinit var control: HttpUrl
    private lateinit var service: String
    private var root = "0"
    private val containers = mutableSetOf("")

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
        if (services.any { it.field("serviceType").contains(":XPushList:") }) root = "PushRoot"
        return description.field("UDN").ifBlank { model }
    }

    override fun list(folder: String, start: Int, limit: Int): JSONObject {
        require(folder in containers)
        val id = folder.ifEmpty { root }.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;")
        val body = """<?xml version="1.0" encoding="UTF-8"?>
            <s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">
            <s:Body><u:Browse xmlns:u="$service"><ObjectID>$id</ObjectID>
            <BrowseFlag>BrowseDirectChildren</BrowseFlag><Filter>*</Filter>
            <StartingIndex>$start</StartingIndex><RequestedCount>$limit</RequestedCount>
            <SortCriteria/></u:Browse></s:Body></s:Envelope>""".trimIndent()
        val response = read(control, "$service#Browse" to body)
        val count = response.field("NumberReturned").toInt()
        val total = response.field("TotalMatches").toInt()
        require(count in 0..limit && total >= 0)
        val folders = JSONArray()
        val items = JSONArray()
        if (count == 0) return page(folders, items, null)
        val data = xml(response.field("Result"))
        for (dir in data.nodes("container")) {
            val key = dir.getAttribute("id")
            require(key.isNotBlank())
            containers.add(key)
            folders.put(JSONObject().put("id",key).put("title",dir.field("title").ifBlank { key }))
        }
        val children = data.nodes("item")
        require(folders.length() + children.size == count)
        for (item in children) {
            val key = item.getAttribute("id")
            val title = item.field("title").ifBlank { key }
            val resources = item.nodes("res").filter {
                it.getAttribute("protocolInfo").lowercase().contains(":image/jpeg:")
            }
            if (item.field("class").let { it.isNotEmpty() && !it.contains("imageItem") }) continue
            val row = Row(folder,key,title,item.field("date").ifBlank { title })
            for ((index, res) in resources.withIndex()) {
                val info = res.getAttribute("protocolInfo")
                val profile = Regex("DLNA.ORG_PN=([A-Za-z0-9_]+)").find(info)?.groupValues?.get(1)
                val preview = profile in setOf("JPEG_TN","JPEG_SM","JPEG_MED")
                if (!preview && profile != "JPEG_LRG" && profile != null) continue
                row.add("${profile ?: "jpeg"}-$index",if (preview) "PREVIEW" else "DELIVERED",
                    res.textContent.trim(),res.getAttribute("size").toLongOrNull())
            }
            items.put(row.json)
        }
        return page(folders,items,(start + count).takeIf { it < total })
    }
}
