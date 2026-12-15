package dev.camferry.sonycam

import android.content.Context
import android.net.ConnectivityManager
import dev.camferry.network.cameraWifi
import java.net.InetAddress
import java.net.Proxy
import java.util.concurrent.TimeUnit
import javax.crypto.Mac
import javax.crypto.spec.SecretKeySpec
import okhttp3.OkHttpClient
import okhttp3.Request

internal class CameraPairing(context: Context) {
    private val prefs = context.getSharedPreferences("camera_pairs",Context.MODE_PRIVATE)
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    data class Body(val id: String, val nonce: String, val paired: Boolean, val alias: String = "") {
        val label get() = alias.ifEmpty { "α7S" }+" · "+id.take(8).uppercase()
    }

    fun savedIds() = prefs.all.keys.filter { it.matches(Regex("[a-f0-9-]{36}")) }.sorted()
    fun alias(id: String) = prefs.getString("alias.$id", null).orEmpty()
    fun rename(id: String, value: String) {
        prefs.edit().putString("alias.$id", value.trim()).apply()
    }

    fun client(): OkHttpClient {
        val wifi = checkNotNull(manager.cameraWifi(InetAddress.getByName("192.168.122.1"))) {
            "请先连接相机屏幕显示的 DIRECT Wi-Fi，再点重试"
        }
        return OkHttpClient.Builder().proxy(Proxy.NO_PROXY).followRedirects(false).followSslRedirects(false)
            .socketFactory(wifi.socketFactory).connectTimeout(5,TimeUnit.SECONDS)
            .readTimeout(30,TimeUnit.SECONDS).build()
    }

    private fun read(client: OkHttpClient, path: String, code: String? = null): String {
        val req = Request.Builder().url("http://192.168.122.1:8080/api/$path")
        if (code != null) req.header("X-CamFerry-Code",code)
        client.newCall(req.build()).execute().use { response ->
            check(response.code != 403) { "访问码不正确。连续输错五次后请等 30 秒。" }
            check(response.code == 200) { "请确认机内 CamFerry 已更新至 0.3 或更高版本" }
            val source = requireNotNull(response.body).source()
            check(!source.request(257)) { "相机响应异常" }
            return source.readUtf8()
        }
    }

    fun hello(client: OkHttpClient): Body {
        val parts = read(client,"hello").split(' ')
        check(parts.size == 4 && parts[0] == "CF1" && parts[1].matches(Regex("[a-f0-9-]{36}")) &&
            parts[2].matches(Regex("[a-f0-9]{48}")) && parts[3] in listOf("new","paired")) { "无法识别机身" }
        val body = Body(parts[1],parts[2],true,alias(parts[1]))
        val key = prefs.getString(body.id,null)
        if (key != null) {
            val status = Request.Builder().url("http://192.168.122.1:8080"+path(body)+"api/status").build()
            client.newCall(status).execute().use { response ->
                if (response.code == 200 || response.code == 503) return body
                check(response.code == 404) { "相机未能确认配对，请重试" }
            }
        }
        check(parts[3]=="new") {
            "请在机内 CamFerry 0.4.0 或更新版本按一次 Fn 添加手机，再点重试。已有手机仍可使用。"
        }
        return body.copy(paired=false)
    }

    fun pair(client: OkHttpClient, body: Body, code: String) {
        check(hello(client).copy(alias=body.alias)==body) { "已切换相机，请重新连接" }
        val key = read(client,"pair",code)
        check(key.matches(Regex("[a-f0-9]{48}")) && prefs.edit().putString(body.id,key).commit()) {
            "配对未保存，请在机身按一次 Fn 添加手机后重试"
        }
    }

    fun path(body: Body): String {
        check(body.paired) { "请在连接页重新查找相机，输入机身显示的访问码" }
        return "/"+derive(body,body.nonce)+"/"
    }

    fun phoneLabel(body: Body) = derive(body,"phone").take(6).uppercase()

    private fun derive(body: Body, message: String): String {
        val key = checkNotNull(prefs.getString(body.id,null)) { "请先在机身添加手机" }
        val mac = Mac.getInstance("HmacSHA256")
        mac.init(SecretKeySpec(key.toByteArray(),"HmacSHA256"))
        return mac.doFinal(message.toByteArray()).joinToString("") { "%02x".format(it.toInt() and 255) }
    }
}
