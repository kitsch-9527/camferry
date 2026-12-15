package dev.camferry.sonycam

import dev.camferry.plugin.transfer.*

import com.kitsch.gx85sync.protocol.DownloadFileType

import camferry.FailureKind
import camferry.ProviderFailure
import dev.camferry.provider.failureReply
import dev.camferry.provider.reply
import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.*
import android.os.Bundle
import android.os.ParcelFileDescriptor
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.*
import java.util.concurrent.Executors

class TransferProvider : ContentProvider() {
    private val workers = Executors.newFixedThreadPool(2)
    private var active: Catalog? = null
    override fun onCreate() = true

    private fun enforce() {
        val app = requireNotNull(context)
        val provider = requireNotNull(app.packageManager.resolveContentProvider(app.packageName, 0))
        app.enforceCallingPermission(requireNotNull(provider.readPermission), "CamFerry only")
    }

    private fun connect(address: String): JSONObject {
        val url = address.trim().let { if (it.startsWith("http://")) it else "http://$it" }.toHttpUrl()
        val loopback = BuildConfig.DEBUG && url.host == "127.0.0.1"
        require((loopback || (url.host == "192.168.122.1" && url.port == 8080)) &&
            url.username.isEmpty() && url.password.isEmpty() && url.query == null && url.fragment == null)
        val pairing = CameraPairing(requireNotNull(context))
        val client = if (loopback) OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY)
            .followRedirects(false).followSslRedirects(false).build() else pairing.client()
        val body = if (loopback) null else pairing.hello(client)
        val base = if (body==null) url else url.newBuilder().encodedPath(pairing.path(body)).build()
        val catalog = SonyCameraApp(client,base,body)
        return catalog.connect().also { closeActive(); active = catalog }
    }

    private fun closeActive() {
        active?.client?.run { dispatcher.cancelAll(); connectionPool.evictAll() }
        active = null
    }

    @Synchronized override fun call(method: String, arg: String?, extras: Bundle?): Bundle {
        enforce()
        val args = requireNotNull(extras)
        return try {
            val result = if (method == "connect") {
                require(args.getInt("api") == 1)
                connect(args.getString("address").orEmpty())
            } else {
                val session = active
                if (session == null || session.token != args.getString("session"))
                    throw ProviderFailure(FailureKind.SESSION_EXPIRED, "会话已失效")
                when (method) {
                    "list" -> {
                        val start = args.getString("cursor")?.toInt() ?: 0
                        val limit = args.getInt("limit")
                        require(start in 0..Int.MAX_VALUE - camferry.MAX_PAGE_SIZE && limit in 1..camferry.MAX_PAGE_SIZE)
                        session.list(requireNotNull(args.getString("folder")),start,limit)
                    }
                    "close" -> { closeActive(); JSONObject() }
                    else -> error("未知操作")
                }
            }
            result.reply()
        } catch (e: Exception) {
            val kind = when (e) {
                is ProviderFailure -> e.kind
                is IllegalArgumentException, is IllegalStateException -> FailureKind.INVALID_RESPONSE
                else -> FailureKind.classify(e)
            }
            e.failureReply(when(e) {
                is ProviderFailure -> e.message ?: "会话已失效"
                is SocketTimeoutException -> "设备响应超时"
                is java.io.IOException -> "设备连接失败"
                else -> "设备或目录响应无效，请检查传输模式"
            }, kind)
        }
    }

    @Synchronized override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        enforce()
        require(mode == "r" && uri.path == "/asset")
        fun param(name: String) = requireNotNull(uri.getQueryParameter(name))
        val session = requireNotNull(active)
        require(session.token == param("session"))
        val ref = Ref(param("folder"),param("id"),param("generation"),param("variant"))
        val url = session.resolve(ref)
        val original = if (ref.variant == "jpeg-small") session.resolve(ref.copy(variant = "jpg")) else null
        val (reader,writer) = ParcelFileDescriptor.createReliablePipe()
        workers.execute {
            try {
                val stream = ParcelFileDescriptor.AutoCloseOutputStream(writer)
                when (ref.variant) {
                    "jpeg-small" -> {
                        val thumbnail = runCatching { CardPreview(session.client, requireNotNull(original)).jpegThumbnail() }.getOrNull()
                        if (thumbnail != null) stream.write(thumbnail) else session.stream(url, stream)
                    }
                    "embedded-small", "embedded-large" ->
                        CardPreview(session.client, url).write(ref.variant == "embedded-small", stream, session.rawHeaders)
                    else -> session.streamAsset(ref,url,stream)
                }
                stream.close()
            } catch (e: Exception) {
                runCatching { writer.closeWithError("照片读取失败") }
            }
        }
        return AssetFileDescriptor(reader,0,AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri) =
        DownloadFileType.fromExtension(uri.getQueryParameter("variant").orEmpty().substringBefore('-'))?.mimeType
            ?: DownloadFileType.JPG.mimeType
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
