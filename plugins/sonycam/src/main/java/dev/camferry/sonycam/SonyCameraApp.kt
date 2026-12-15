package dev.camferry.sonycam

import dev.camferry.plugin.transfer.*

import camferry.FailureKind
import camferry.ProviderFailure
import com.kitsch.gx85sync.protocol.DownloadFileType
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/** CamFerry on the camera serves a read-only snapshot for the duration of its Direct session. */
internal class SonyCameraApp(client: OkHttpClient, base: HttpUrl, private val camera: CameraPairing.Body?) : Catalog(client,base) {
    private data class Entry(val path: String, val size: Long, val modified: Long, val type: DownloadFileType)
    private lateinit var photos: List<Entry>

    override fun identify(): String {
        val request = Request.Builder().url(link("api/files")).build()
        client.newCall(request).execute().use { response ->
            if (response.code == 503) throw ProviderFailure(FailureKind.INVALID_RESPONSE,
                "相机尚未读完存储卡，请查看机身状态并重试")
            if (response.code == 404) throw ProviderFailure(FailureKind.INVALID_RESPONSE,
                "配对已失效，请在机身按一次 Fn 添加手机")
            check(response.code == 200)
            val source = requireNotNull(response.body).source()
            require(!source.request(8L * 1024 * 1024 + 1))
            val files = JSONObject(source.readUtf8()).getJSONArray("files")
            val pathPattern = Regex("DCIM/[A-Za-z0-9_]{8}/[A-Za-z0-9_-]{1,64}[.](ARW|JPE?G)",RegexOption.IGNORE_CASE)
            photos = (0 until files.length()).mapNotNull { i ->
                val file = files.getJSONObject(i)
                val path = file.getString("path")
                if (!pathPattern.matches(path)) return@mapNotNull null
                val size = file.getLong("size")
                if (size <= 0) return@mapNotNull null
                Entry(path,size,file.optLong("modified"),requireNotNull(DownloadFileType.fromName(path)))
            }.distinctBy { it.path }.sortedWith(compareByDescending<Entry> { it.modified }.thenByDescending { it.path })
        }
        return camera?.id ?: "ILCE-7S"
    }

    override fun connect(): JSONObject = super.connect().also {
        if (camera!=null) it.put("cameraLabel","CamFerry · "+camera.label)
    }

    override fun list(folder: String, start: Int, limit: Int): JSONObject {
        require(folder.isEmpty() && start <= photos.size)
        val end = minOf(photos.size,start+limit)
        val items = JSONArray()
        for (file in photos.subList(start,end)) {
            val row = Row("",file.path,file.path.substringAfterLast('/'),"${file.modified}:${file.size}")
            if (file.modified > 0) row.json.put("capturedAt",file.modified)
            val path = "files/"+file.path
            if (file.type.isRaw) {
                row.add("embedded-small","PREVIEW",path)
                row.add("embedded-large","PREVIEW",path)
            } else {
                if (file.size >= 66*1024) row.add("jpeg-small","PREVIEW",path)
                row.add("jpeg-large","PREVIEW",path,file.size)
                row.json.put("fullPreview","jpeg-large")
            }
            row.add(file.type.extension.lowercase(),"ORIGINAL",path,file.size,file.type)
            items.put(row.json)
        }
        return page(JSONArray(),items,end.takeIf { it < photos.size }).put("total",photos.size)
    }
}
