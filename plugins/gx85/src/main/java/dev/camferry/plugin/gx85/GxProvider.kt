package dev.camferry.plugin.gx85

import dev.camferry.network.cameraWifi
import camferry.FailureKind
import camferry.ProviderFailure
import dev.camferry.provider.failureReply
import dev.camferry.provider.reply
import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.ConnectivityManager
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
    @Volatile private var token = ""
    private var device = ""

    private fun wifi(ip: String): android.net.Network? {
        require(ip.split('.').let { it.size == 4 && it.all { part -> part.toIntOrNull() in 0..255 } })
        val address = InetAddress.getByName(ip)
        return cm.cameraWifi(address)
    }

    override fun onCreate() = true

    @Synchronized override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        requireNotNull(context).enforceCallingPermission(requireNotNull(readPermission), "CamFerry only")
        val args = requireNotNull(extras)
        return try {
            val result = runBlocking {
                if (method == "connect") return@runBlocking connect(args)
                if (token.isEmpty() || token != args.getString("session"))
                    throw ProviderFailure(FailureKind.SESSION_EXPIRED, "相机会话已失效，请重新连接")
                when (method) {
                    "list" -> list(args)
                    "original" -> {
                        check(!engine.requiresFileGrant)
                        val id = requireNotNull(args.getString("id"))
                        if (id !in items) engine.browseAll().items.forEach { items[it.id] = it }
                        val item = items[id]
                        if (item == null || item.generation != args.getString("generation"))
                            throw ProviderFailure(FailureKind.MISSING, "相机文件已移除或已变化")
                        val type = DownloadFileType.valueOf(requireNotNull(args.getString("variant")))
                        val url = requireNotNull(item.urlFor(type))
                        require(Uri.parse(url).host == engine.camera.value?.host)
                        JSONObject().put("url",url).put("agent",Http.UA_DOWNLOAD)
                            .put("cameraSession", engine.access?.id)
                            .put("lengthHeader","X-FILE_SIZE").put("dateHeader","X-REC_DATE_TIME")
                    }
                    "probe" -> try {
                        JSONObject().put("total", engine.probeTotalMatches())
                    } catch (error: Exception) {
                        // A failed idle read must not cause the host to close and reopen the camera.
                        // The provider token is checked before dispatch, so expired sessions still propagate.
                        if (error is kotlinx.coroutines.CancellationException) throw error
                        JSONObject().put("probeFailed", true)
                    }
                    "close" -> {
                        closeCamera()
                        JSONObject()
                    }
                    else -> error("不支持的操作")
                }
            }
            result.reply()
        } catch (e: Exception) {
            val kind = when (e) {
                is NoCameraNetworkException, is CameraNotFoundException -> FailureKind.OFFLINE
                is NotLumixException -> FailureKind.INVALID_RESPONSE
                else -> FailureKind.classify(e)
            }
            e.failureReply(e.message ?: "相机请求失败", kind)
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
            if (args.getBoolean("switch.officialSession", true)) {
                val prefs = requireNotNull(context).getSharedPreferences("session", 0)
                val uuid = prefs.getString("clientId", null) ?: run {
                    val suffix = UUID.randomUUID().toString().substringAfterLast('-').uppercase()
                    "4D454930-0100-1000-8001-$suffix".also {
                        prefs.edit().putString("clientId", it).apply()
                    }
                }
                val ready = engine.startOfficialSession(camera,uuid,Build.MODEL)
                check(ready || engine.session.value.phase == SessionPhase.SKIPPED) { engine.session.value.message }
            }
            val capabilities = mutableListOf("BOUND_TRANSFER", "DIRECTORY_STATE", "ESTIMATED_SIZE")
            if (!engine.requiresFileGrant) capabilities.add("DIRECT_HTTP")
            device = camera.udn ?: camera.friendlyName ?: camera.displayName
            token = UUID.randomUUID().toString()
            return JSONObject().put("session",token).put("device",device).put("storage","card")
                .put("name",camera.friendlyName).put("model",camera.displayName)
                .put("cameraLabel", "LUMIX · ${camera.modelNumber ?: camera.modelName ?: "Panasonic"}")
                .put("firmware",camera.firmware).put("category",camera.camCategory)
                .put("identityScope","DEVICE_ONLY")
                .put("capabilities", JSONArray(capabilities))
        } catch (e: Exception) {
            closeCamera()
            throw e
        }
    }

    private suspend fun list(args: Bundle): JSONObject {
        val limit = args.getInt("limit")
        require(limit in 1..camferry.MAX_PAGE_SIZE && args.getString("folder").isNullOrEmpty())
        val page = args.getString("cursor")?.toInt() ?: 1
        val result = engine.browseLatestPage(page, limit.coerceAtMost(100), args.getInt("total",-1).takeIf { it >= 0 })
        val media = JSONArray()
        val host = requireNotNull(engine.camera.value).host
        var previewCount = 0
        var previewMismatch = 0
        var originalMismatch = 0
        for (item in result.items) {
            val previews = listOfNotNull(item.thumbnailUrl, item.largeThumbnailUrl).distinct()
            if (previews.isNotEmpty()) previewCount++
            if (previews.any { Uri.parse(it).host != host }) previewMismatch++
            if (item.availableTypes(DownloadFormat.JPG_AND_RAW).any {
                    item.urlFor(it)?.let { url -> Uri.parse(url).host != host } == true
                }) originalMismatch++
            items[item.id] = item
            val assets = JSONArray()
            fun asset(variant: String, role: String, format: String, size: Long? = null) {
                assets.put(JSONObject().put("id",item.id).put("generation",item.generation)
                    .put("previewRank", if (variant == "large") 1 else 0)
                    .put("variant",variant).put("role",role).put("format",format).put("size",size))
            }
            item.availableTypes(DownloadFormat.JPG_AND_RAW).forEach { asset(it.extension,"ORIGINAL",it.extension,if (engine.requiresFileGrant) null else item.fileSizes[it]) }
            if (item.thumbnailUrl != null) asset("thumb","PREVIEW","JPG")
            if (item.largeThumbnailUrl != null) asset("large","PREVIEW","JPG")
            media.put(JSONObject().put("title",item.title).put("capturedAt",item.capturedAtMillis).put("id",item.id)
                .put("generation",item.generation).put("kind","PHOTO").put("assets",assets))
        }
        return JSONObject().put("folders",JSONArray()).put("items",media).put("total",result.totalMatches)
            .put("previewCount", previewCount).put("previewMismatch", previewMismatch)
            .put("originalMismatch", originalMismatch)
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
        val access = engine.access
        val session = token
        val sync = engine.requiresFileGrant
        val pipe = ParcelFileDescriptor.createReliablePipe()
        (if (preview) previews else originals).execute {
            val out = ParcelFileDescriptor.AutoCloseOutputStream(pipe[1])
            try {
                check(session == token)
                if (sync) {
                    // The provider's call/list/close methods use the same monitor.
                    // No preview or idle check can consume the grant between Browse and EOF.
                    synchronized(this@GxProvider) {
                        check(session == token)
                        if (preview) {
                            try {
                                syncPreview(url, out)
                            } catch (e: CameraHttpException) {
                                if (e.statusCode != 403) throw e
                                runBlocking { engine.prepareFile() }
                                syncPreview(url, out)
                            }
                        } else {
                            val type = DownloadFileType.valueOf(variant)
                            runBlocking { engine.prepareFile() }
                            val host = requireNotNull(engine.camera.value).host
                            openSyncPhoto(url, host, engine.access).use {
                                copyOriginal(it, item.fileSizes[type], out)
                            }
                        }
                    }
                } else if (preview) {
                    preview(url, out, access)
                } else {
                    openLumixOriginal(url, access).use { copyOriginal(it, null, out) }
                }
            } catch (error: Exception) {
                runCatching { pipe[1].closeWithError(error.message ?: "读取失败") }
            } finally { runCatching { out.close() } }
        }
        return pipe[0]
    }

    private fun copyOriginal(file: camferry.Transfer, listed: Long?, out: OutputStream) {
        val count = file.stream.copyTo(out, 65536)
        check(count > 0 && camferry.matchesTransferSize(null, file.total ?: listed, count)) { "原片长度不符" }
    }

    private fun syncPreview(url: String, out: OutputStream) {
        val host = requireNotNull(engine.camera.value).host
        var rotation: String? = null
        openSyncPhoto(url, host, engine.access) { rotation = it }.use {
            writePreview(it.stream, out, rotation)
        }
    }

    private fun preview(url: String, out: OutputStream, access: CameraAccess?) {
        Http.thumbnailClient.cameraCall(Request.Builder().url(url).build(), access).execute().use {
            if (it.code != 200) throw CameraHttpException(it.code, "预览 HTTP ${it.code}")
            writePreview(it.body.byteStream(), out, it.header("X-ROTATE_INFO"))
        }
    }

    private fun writePreview(input: java.io.InputStream, out: OutputStream, rotation: String?) {
        val degrees = when (rotation) { "6" -> 90f; "8" -> 270f; "3" -> 180f; else -> 0f }
        if (degrees == 0f) input.copyTo(out) else {
            val image = requireNotNull(BitmapFactory.decodeStream(input))
            val rotated = Bitmap.createBitmap(image,0,0,image.width,image.height,Matrix().apply { postRotate(degrees) },true)
            check(rotated.compress(Bitmap.CompressFormat.JPEG,95,out))
        }
    }

    override fun getType(uri: Uri) = DownloadFileType.fromExtension(uri.getQueryParameter("variant").orEmpty())?.mimeType ?: DownloadFileType.JPG.mimeType
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?, selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
