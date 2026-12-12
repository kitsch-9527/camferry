package dev.camferry.plugin.gx85

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import android.os.*
import camferry.API
import com.kitsch.gx85sync.data.*
import com.kitsch.gx85sync.net.*
import com.kitsch.gx85sync.protocol.*
import kotlinx.coroutines.runBlocking
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.OutputStream
import java.net.InetAddress
import java.util.UUID
import java.util.concurrent.Executors

class GxProvider : ContentProvider() {
    private val cm by lazy { requireNotNull(context).getSystemService(ConnectivityManager::class.java) }
    private val engine = CameraRepository({ ip -> CameraLink(wifi(ip) != null, null) },
        SsdpClient(), DescriptionParser(), DlnaClient(Http.client), Http.client)
    private val previews = Executors.newSingleThreadExecutor()
    private val originals = Executors.newSingleThreadExecutor()
    private val items = mutableMapOf<String, MediaItem>()
    private var token = ""
    private var device = ""

    private fun wifi(ip: String): android.net.Network? {
        require(ip.split('.').let { it.size == 4 && it.all { part -> part.toIntOrNull() in 0..255 } })
        val address = InetAddress.getByName(ip)
        return cm.allNetworks.firstOrNull { n ->
            cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                cm.getLinkProperties(n)?.routes?.any { it.destination.prefixLength > 0 && it.matches(address) } == true
        }
    }

    override fun onCreate() = true

    @Synchronized override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        requireNotNull(context).enforceCallingPermission(requireNotNull(readPermission), "CamFerry only")
        val args = requireNotNull(extras)
        return try {
            val result = runBlocking {
                if (method == "connect") return@runBlocking connect(args)
                check(token.isNotEmpty() && token == args.getString("session")) { "相机会话已失效，请重新连接" }
                when (method) {
                    "list" -> list(args)
                    "original" -> {
                        val id = requireNotNull(args.getString("id"))
                        if (id !in items) engine.browseAll().items.forEach { items[it.id] = it }
                        val item = requireNotNull(items[id]) { "相机文件已移除" }
                        require(item.generation == args.getString("generation"))
                        val type = DownloadFileType.valueOf(requireNotNull(args.getString("variant")))
                        val url = requireNotNull(item.urlFor(type))
                        require(Uri.parse(url).host == engine.camera.value?.host)
                        JSONObject().put("url",url).put("agent",Http.UA_DOWNLOAD)
                            .put("lengthHeader","X-FILE_SIZE").put("dateHeader","X-REC_DATE_TIME")
                    }
                    "probe" -> JSONObject().put("total",engine.probeTotalMatches())
                    "close" -> {
                        closeCamera()
                        JSONObject()
                    }
                    else -> error("不支持的操作")
                }
            }
            Bundle().apply { putString("result", result.toString()) }
        } catch (e: Exception) {
            Bundle().apply { putString("error", e.message ?: "相机请求失败") }
        }
    }

    private suspend fun closeCamera() {
        token = ""
        items.clear()
        try { engine.disconnect() } finally {
            cm.bindProcessToNetwork(null)
            listOf(Http.client,Http.downloadClient,Http.thumbnailClient).forEach { it.connectionPool.evictAll() }
        }
    }

    private suspend fun connect(args: Bundle): JSONObject {
        require(args.getInt("api") == API)
        val ip = args.getString("address").orEmpty().ifBlank { Gx85Defaults.CAMERA_IP }
        closeCamera()
        val network = requireNotNull(wifi(ip)) { "请连接相机 Wi-Fi" }
        check(cm.bindProcessToNetwork(network))
        try {
            val camera = engine.connect(ip)
            if (args.getBoolean("official",true)) {
                val uuid = args.getString("uuid") ?: UUID.randomUUID().toString()
                val ready = engine.startOfficialSession(camera,uuid,Build.MODEL)
                check(ready || engine.session.value.phase == SessionPhase.SKIPPED) { engine.session.value.message }
            }
            device = requireNotNull(camera.udn ?: camera.friendlyName)
            token = UUID.randomUUID().toString()
            return JSONObject().put("session",token).put("device",device).put("storage","card")
                .put("name",camera.friendlyName).put("model",camera.displayName)
                .put("firmware",camera.firmware).put("category",camera.camCategory)
                .put("networkTransfer",true)
                .put("official",engine.session.value.phase == SessionPhase.READY)
        } catch (e: Exception) {
            closeCamera()
            throw e
        }
    }

    private suspend fun list(args: Bundle): JSONObject {
        val limit = args.getInt("limit")
        require(limit in 1..100 && args.getString("folder").isNullOrEmpty())
        val page = args.getString("cursor")?.toInt() ?: 1
        val result = engine.browseLatestPage(page,limit,args.getInt("total",-1).takeIf { it >= 0 })
        val media = JSONArray()
        for (item in result.items) {
            items[item.id] = item
            val assets = JSONArray()
            fun asset(variant: String, role: String, format: String) {
                assets.put(JSONObject().put("id",item.id).put("generation",item.generation)
                    .put("variant",variant).put("role",role).put("format",format))
            }
            item.availableTypes(DownloadFormat.JPG_AND_RW2).forEach { asset(it.extension,"ORIGINAL",it.extension) }
            if (item.thumbnailUrl != null) asset("thumb","PREVIEW","JPG")
            if (item.largeThumbnailUrl != null) asset("large","PREVIEW","JPG")
            media.put(JSONObject().put("title",item.title).put("id",item.id)
                .put("generation",item.generation).put("kind","PHOTO").put("assets",assets))
        }
        return JSONObject().put("folders",JSONArray()).put("items",media).put("total",result.totalMatches)
            .put("page",result.page).put("pages",result.totalPages)
            .put("next", if (result.page < result.totalPages) (result.page+1).toString() else null)
    }

    @Synchronized override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor {
        require(mode == "r" && uri.path == "/asset" && token.isNotEmpty() && uri.getQueryParameter("session") == token)
        val id = requireNotNull(uri.getQueryParameter("id"))
        // Recovery after a process restart must resolve the ID from the camera again.
        if (id !in items) runBlocking { engine.browseAll().items.forEach { items[it.id] = it } }
        val item = requireNotNull(items[id]) { "相机文件已移除" }
        require(item.generation == uri.getQueryParameter("generation"))
        val variant = requireNotNull(uri.getQueryParameter("variant"))
        val preview = variant == "thumb" || variant == "large"
        val url = requireNotNull(when (variant) {
            "thumb" -> item.thumbnailUrl
            "large" -> item.largeThumbnailUrl
            else -> item.urlFor(DownloadFileType.valueOf(variant))
        })
        require(Uri.parse(url).host == engine.camera.value?.host)
        val pipe = ParcelFileDescriptor.createReliablePipe()
        (if (preview) previews else originals).execute {
            val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
            try {
                if (preview) preview(url,out) else openLumixOriginal(url).use { transfer ->
                    val count = transfer.stream.copyTo(out,65536)
                    check(camferry.matchesTransferSize(null, transfer.total, count)) { "原片长度不符" }
                }
            } catch (error: Exception) {
                runCatching { pipe[1].closeWithError(error.message ?: "读取失败") }
            } finally { runCatching { out.close() } }
        }
        return pipe[0]
    }

    private fun preview(url: String, out: OutputStream) {
        Http.thumbnailClient.newCall(Request.Builder().url(url).build()).execute().use {
            check(it.isSuccessful)
            val input = requireNotNull(it.body).byteStream()
            val degrees = when (it.header("X-ROTATE_INFO")) { "6" -> 90f; "8" -> 270f; "3" -> 180f; else -> 0f }
            if (degrees == 0f) input.copyTo(out) else {
                val image = requireNotNull(BitmapFactory.decodeStream(input))
                val rotated = Bitmap.createBitmap(image,0,0,image.width,image.height,Matrix().apply { postRotate(degrees) },true)
                check(rotated.compress(Bitmap.CompressFormat.JPEG,95,out))
            }
        }
    }

    override fun getType(uri: Uri) = if (uri.getQueryParameter("variant") == "RW2") "image/x-panasonic-rw2" else "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
