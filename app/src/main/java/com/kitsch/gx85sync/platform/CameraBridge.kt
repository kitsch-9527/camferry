package com.kitsch.gx85sync.platform

import android.content.Context
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import camferry.*
import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.core.HostDefaults.CAMERA_PLUGIN
import com.kitsch.gx85sync.data.*
import com.kitsch.gx85sync.protocol.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject

/** Paged camera capability layered on the same connect/list/asset contract as ProviderAdapter. */
class CameraBridge(private val context: Context, private val components: ComponentManager, private val settings: SettingsStore,
                   private val network: com.kitsch.gx85sync.net.CameraNetworkMonitor) {
    private val resolver = context.contentResolver
    private val base = Uri.Builder().scheme("content").authority(CAMERA_PLUGIN).build()
    private val lock = Mutex()
    // Scoped to the authenticated session. Never persist camera URLs or credentials.
    private val plans = mutableMapOf<ResourceKey, JSONObject>()
    @Volatile var active: Session? = null
        private set
    private val adapter = ProviderAdapter(CAMERA_PLUGIN, resolver, components)
    private var direct = false
    private var token = ""
    @Volatile var source: Source? = null
        private set
    val camera = MutableStateFlow<CameraInfo?>(null)
    val session = MutableStateFlow(SessionStatus())

    private fun request(method: String, args: Bundle = Bundle()): JSONObject {
        check(components.inventory().enabled(CAMERA_PLUGIN)) { "请在应用与协议中安装并启用 GX85 协议" }
        if (method != "connect") {
            check(token.isNotBlank()) { "相机会话已断开" }
            args.putString("session",token)
        }
        val reply = try { resolver.call(base,method,null,args) } catch (e: IllegalArgumentException) {
            throw IllegalStateException("请点检测相机，允许启动协议应用", e)
        }
        checkNotNull(reply) { "协议未响应" }
        reply.getString("error")?.let { error(it) }
        return JSONObject(requireNotNull(reply.getString("result")))
    }

    suspend fun connect(ip: String, official: Boolean): CameraInfo = withContext(Dispatchers.IO) {
        lock.withLock {
            if (token.isNotEmpty()) runCatching { request("close") }
            clear()
            session.value = SessionStatus(SessionPhase.REQUESTING,"正在连接相机，请留意机身授权提示")
            try {
                val uuid = settings.getOrCreateAccCtrlUuid()
                val response = request("connect",Bundle().apply {
                    putInt("api", API)
                    putString("address",ip)
                    putBoolean("official",official)
                    putString("uuid",uuid)
                })
                direct = response.optBoolean("networkTransfer")
                token = response.getString("session")
                val remote = adapter.adopt(response.put("identityScope", "DEVICE_ONLY"))
                val identity = remote.source
                active = object : Session by remote {
                    override suspend fun prepare(keys: List<ResourceKey>) =
                        this@CameraBridge.prepare(keys, remote.sessionId)
                    override suspend fun open(key: ResourceKey, offset: Long): Transfer {
                        require(offset == 0L)
                        return this@CameraBridge.open(key, remote.sessionId)
                    }
                    override fun close() = runBlocking { disconnect(remote.sessionId) }
                }
                val info = CameraInfo("","",ip,response.optString("name"),response.optString("model"),
                    null,null,response.optString("firmware"),response.optString("category"),identity.device)
                source = identity
                camera.value = info
                session.value = if (response.optBoolean("official")) SessionStatus(SessionPhase.READY,"相机已连接")
                    else SessionStatus(SessionPhase.SKIPPED,"已连接，可浏览相册")
                AppLog.d("Session","连接成功：${info.displayName}")
                info
            } catch (e: Exception) {
                session.value = SessionStatus(SessionPhase.FAILED,e.message.orEmpty())
                throw e
            }
        }
    }

    suspend fun probeTotalMatches(): Int = withContext(Dispatchers.IO) {
        lock.withLock { request("probe").getInt("total") }
    }

    private fun uri(id: String, generation: String, variant: String): Uri =
        base.buildUpon().appendPath("asset").appendQueryParameter("session",token)
            .appendQueryParameter("folder","").appendQueryParameter("id",id)
            .appendQueryParameter("generation",generation).appendQueryParameter("variant",variant).build()

    suspend fun browseLatestPage(page: Int, pageSize: Int, knownTotal: Int?): CameraPageResult =
        withContext(Dispatchers.IO) {
            lock.withLock {
                val data = request("list",Bundle().apply {
                    putString("cursor",page.toString())
                    putInt("limit",pageSize)
                    putInt("total",knownTotal ?: -1)
                })
                val rows = data.getJSONArray("items")
                require(rows.length() <= pageSize)
                val items = List(rows.length()) { index ->
                    val row = rows.getJSONObject(index)
                    val id = row.getString("id")
                    val generation = row.getString("generation")
                    val assets = row.getJSONArray("assets")
                    val variants = List(assets.length()) { assets.getJSONObject(it).getString("variant") }
                    fun path(v: String) = if (v in variants) uri(id,generation,v).toString() else null
                    val jpg = path("JPG")
                    val raw = path("RW2")
                    MediaItem(ResourceKey(requireNotNull(source), "", id, generation, "media").mediaId(),row.getString("title"),jpg?.let { "JPG" },jpg.orEmpty(),null,
                        path("thumb"),path("large"),raw,raw?.let { "RW2" },generation,id)
                }
                CameraPageResult(data.getInt("page"),pageSize,data.getInt("total"),data.getInt("pages"),items)
            }
        }

    private fun resolve(key: ResourceKey) = request("original", Bundle().apply {
        putString("id",key.objectId)
        putString("generation",key.generation)
        putString("variant",key.variant)
    })

    // ColorOS may refuse provider activation once the gallery is in front. Resolve
    // every selected original before the service opens its first network stream.
    private suspend fun prepare(keys: List<ResourceKey>, expected: String) = withContext(Dispatchers.IO) {
        lock.withLock {
            check(expected == token)
            if (!direct) return@withLock
            for (key in keys.distinct()) {
                if (key.source != source || key in plans) continue
                try {
                    plans[key] = resolve(key)
                } catch (e: IllegalStateException) {
                    AppLog.w("Session", "文件准备失败，下载时重试")
                }
            }
            AppLog.d("Session","已准备 ${keys.count { it in plans }}/${keys.size} 个原件")
        }
    }

    private suspend fun open(key: ResourceKey, expected: String): Transfer = withContext(Dispatchers.IO) {
        lock.withLock {
            check(token == expected && source == key.source && components.inventory().enabled(CAMERA_PLUGIN))
            if (direct) {
                val link = network.state.value
                val spec = plans[key] ?: resolve(key)
                val wifi = requireNotNull(link.network)
                check(link.cameraIp == camera.value?.host && network.state.value.network == wifi)
                return@withLock NetworkOriginal.open(wifi.socketFactory, link.cameraIp,
                    spec.getString("url"), spec.getString("agent"), spec.getString("lengthHeader"),
                    spec.getString("dateHeader"))
            }
            val stream = BoundTransfer(context, CAMERA_PLUGIN).open {
                requireNotNull(resolver.openFileDescriptor(uri(key.objectId,key.generation,key.variant),"r"))
            }
            Transfer(stream,0,null)
        }
    }

    private fun clear() {
        active = null
        plans.clear()
        token = ""
        camera.value = null
        source = null
        session.value = SessionStatus()
    }

    suspend fun disconnect(expected: String? = null) = withContext(Dispatchers.IO) {
        lock.withLock {
            if (expected != null && expected != token) return@withLock
            if (token.isNotEmpty()) runCatching { request("close") }
                .onFailure { AppLog.w("Session","相机会话已不可用") }
            clear()
        }
    }
    suspend fun releaseSession() = disconnect()
}
