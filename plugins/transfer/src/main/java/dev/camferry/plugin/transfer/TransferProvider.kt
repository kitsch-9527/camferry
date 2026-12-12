package dev.camferry.plugin.transfer

import android.content.ContentProvider
import android.content.ContentValues
import android.content.res.AssetFileDescriptor
import android.database.Cursor
import android.net.*
import android.os.Bundle
import android.os.ParcelFileDescriptor
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import org.json.JSONObject
import java.net.*
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

class TransferProvider : ContentProvider() {
    private val workers = Executors.newFixedThreadPool(2)
    private var active: Catalog? = null
    override fun onCreate() = true

    private fun enforce() {
        val app = requireNotNull(context)
        val provider = requireNotNull(app.packageManager.resolveContentProvider(app.packageName, 0))
        app.enforceCallingPermission(requireNotNull(provider.readPermission), "CamFerry only")
    }

    private fun discover(network: Network, host: String): HttpUrl {
        val packet = "M-SEARCH * HTTP/1.1\r\nHOST: 239.255.255.250:1900\r\nMAN: \"ssdp:discover\"\r\nMX: 1\r\nST: ssdp:all\r\n\r\n".toByteArray()
        DatagramSocket().use { socket ->
            network.bindSocket(socket)
            socket.soTimeout = 2500
            for (address in listOf(host, "239.255.255.250")) {
                socket.send(DatagramPacket(packet,packet.size,InetAddress.getByName(address),1900))
            }
            repeat(12) {
                val msg = DatagramPacket(ByteArray(8192),8192)
                socket.receive(msg)
                if (msg.address.hostAddress == host) {
                    val line = String(msg.data,0,msg.length).lineSequence().firstOrNull { it.startsWith("location:",true) }
                    if (line != null) return line.substringAfter(':').trim().toHttpUrl().also {
                        require(it.host == host && it.scheme == "http" && it.username.isEmpty() && it.password.isEmpty())
                    }
                }
            }
        }
        error("未发现相机，请输入设备描述地址")
    }

    @Suppress("DEPRECATION")
    private fun connect(address: String): JSONObject {
        val sony = BuildConfig.FLAVOR == "sony"
        val input = address.trim().ifBlank { if (sony) "192.168.122.1" else "192.168.4.1" }
        var url = (if (input.startsWith("http://")) input else "http://$input").toHttpUrl()
        require(url.username.isEmpty() && url.password.isEmpty() && url.host.matches(Regex("[0-9]+(\\.[0-9]+){3}")))
        val ip = InetAddress.getByName(url.host)
        val builder = OkHttpClient.Builder().proxy(java.net.Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .connectTimeout(5,TimeUnit.SECONDS).readTimeout(20,TimeUnit.SECONDS)
        if (!(BuildConfig.DEBUG && ip.isLoopbackAddress)) {
            require(ip.isSiteLocalAddress || ip.isLinkLocalAddress)
            val cm = requireNotNull(context).getSystemService(ConnectivityManager::class.java)
            val wifi = requireNotNull(cm.allNetworks.firstOrNull { n ->
                cm.getNetworkCapabilities(n)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true &&
                    cm.getLinkProperties(n)?.routes?.any { it.destination.prefixLength > 0 && it.matches(ip) } == true
            }) { "请连接设备 Wi-Fi，并确认地址" }
            builder.socketFactory(wifi.socketFactory)
            if (sony && url.encodedPath == "/") url = discover(wifi,url.host)
        }
        val client = builder.build()
        val catalog = if (sony) Sony(client,url) else EzShare(client,url)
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
                val session = requireNotNull(active)
                check(session.token == args.getString("session")) { "会话已失效" }
                when (method) {
                    "list" -> {
                        val start = args.getString("cursor")?.toInt() ?: 0
                        val limit = args.getInt("limit")
                        require(start in 0..Int.MAX_VALUE-200 && limit in 1..200)
                        session.list(requireNotNull(args.getString("folder")),start,limit)
                    }
                    "close" -> { closeActive(); JSONObject() }
                    else -> error("未知操作")
                }
            }
            Bundle().apply { putString("result",result.toString()) }
        } catch (e: Exception) {
            Bundle().apply { putString("error",when(e) {
                is SocketTimeoutException -> "设备响应超时"
                is java.io.IOException -> "设备连接失败"
                else -> "设备或目录响应无效，请检查传输模式"
            }) }
        }
    }

    @Synchronized override fun openAssetFile(uri: Uri, mode: String): AssetFileDescriptor {
        enforce()
        require(mode == "r" && uri.path == "/asset")
        fun param(name: String) = requireNotNull(uri.getQueryParameter(name))
        val session = requireNotNull(active)
        require(session.token == param("session"))
        val url = session.resolve(Ref(param("folder"),param("id"),param("generation"),param("variant")))
        val (reader,writer) = ParcelFileDescriptor.createReliablePipe()
        workers.execute {
            try {
                val stream = ParcelFileDescriptor.AutoCloseOutputStream(writer)
                session.stream(url,stream)
                stream.close()
            } catch (e: Exception) {
                runCatching { writer.closeWithError("照片读取失败") }
            }
        }
        return AssetFileDescriptor(reader,0,AssetFileDescriptor.UNKNOWN_LENGTH)
    }

    override fun getType(uri: Uri) = "image/jpeg"
    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
        selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
}
