package com.kitsch.gx85sync.platform

import androidx.core.content.edit
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import camferry.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class Release(val component: Component, val url: String, val sha256: String,val notes:String="")
data class Staged(val component: Component, val file: File, val versionName: String?)

@Suppress("DEPRECATION")
class ComponentManager(private val context: Context) {
    private val pm = context.packageManager
    private val settings = context.getSharedPreferences("components", Context.MODE_PRIVATE)
    private val flags = PackageManager.GET_META_DATA or PackageManager.GET_SIGNATURES or PackageManager.GET_PROVIDERS
    private val hostInfo = pm.getPackageInfo(context.packageName, flags)
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()
    private val catalogClient = client.newBuilder().dispatcher(okhttp3.Dispatcher()).callTimeout(10, TimeUnit.SECONDS).build()
    private val directory = File(context.cacheDir, "updates")
    val repository get() = context.getString(com.kitsch.gx85sync.R.string.update_repository)
    private val published = MutableStateFlow<List<Release>>(emptyList())
    val releases = published.asStateFlow()
    private val autoEnabled = MutableStateFlow(settings.getBoolean("automatic", true))
    val autoChecks = autoEnabled.asStateFlow()
    val automatic get() = settings.getBoolean("automatic", true)
    // The installer can stop this process immediately after the user confirms an upgrade.
    @Suppress("ApplySharedPref")
    fun automatic(value: Boolean) {
        // KTX edit returns Unit, but this operation must report a failed commit.
        @Suppress("UseKtx")
        check(settings.edit().putBoolean("automatic", value).commit()) { "检查设置保存失败" }
        autoEnabled.value = value
    }

    private fun trusted(info: PackageInfo): Boolean {
        val signature = requireNotNull(hostInfo.signatures).single()
        return info.signatures?.singleOrNull() == signature
    }

    private fun describe(info: PackageInfo): Component {
        val app = requireNotNull(info.applicationInfo)
        val meta = requireNotNull(app.metaData) { "缺少 影渡 接口声明" }
        val isHost = info.packageName == context.packageName
        if (!isHost) {
            require(info.packageName.startsWith(PREFIX))
            readProfile(info)
            val permission = "${context.packageName}.permission.CAMERA_PLUGIN"
            require(info.providers.orEmpty().any {
                it.authority == info.packageName && it.exported && it.enabled &&
                    it.readPermission == permission && it.writePermission == permission
            }) { "未找到受保护的协议服务" }
        }
        return Component(if (isHost) HOST else info.packageName, PackageInfoCompat.getLongVersionCode(info), app.minSdkVersion,
            meta.getInt("camferry.minApi")..meta.getInt("camferry.maxApi"),
            meta.getInt("camferry.minHost", 1).toLong())
    }

    fun inventory(): Inventory {
        val plugins = pm.queryIntentContentProviders(Intent(ACTION), 0)
            .map { it.providerInfo.packageName }.distinct()
            .filter { it.startsWith(PREFIX) }
            .mapNotNull { id ->
                runCatching {
                    val info = pm.getPackageInfo(id, flags)
                    require(trusted(info))
                    describe(info)
                }.getOrNull()
            }
        return Inventory(Build.VERSION.SDK_INT, describe(hostInfo), plugins,
            settings.getStringSet("disabled", emptySet()).orEmpty().toSet())
    }

    val bundled by lazy { bundledDetails.map { it.first to it.second } }
    val bundledDetails by lazy {
        context.assets.list("plugins").orEmpty().filter { it.endsWith(".apk") }.mapNotNull { file ->
            val apk = File.createTempFile("profile-", ".apk", context.cacheDir)
            try {
                context.assets.open("plugins/$file").use { input -> apk.outputStream().use { input.copyTo(it) } }
                val info = requireNotNull(pm.getPackageArchiveInfo(apk.path, flags))
                val profile = readProfile(info)
                val name = file.removeSuffix(".apk")
                require(profile.plugin == PREFIX + name)
                require(trusted(info))
                Triple(name, profile.label + if (profile.experimental) "（实验）" else "", describe(info))
            } catch (_: Exception) {
                null
            } finally {
                apk.delete()
            }
        }
    }

    fun profile(id: String): ConnectionProfile {
        val info = pm.getPackageInfo(id, flags)
        require(trusted(info) && !describe(info).isHost)
        return readProfile(info)
    }

    private fun readProfile(info: PackageInfo): ConnectionProfile {
        val meta = requireNotNull(info.applicationInfo?.metaData)
        return ConnectionProfile(
            info.packageName,
            requireNotNull(meta.getString("camferry.model")),
            requireNotNull(meta.getString("camferry.label")).also { require(it.isNotBlank()) },
            meta.getString("camferry.defaultAddress").orEmpty(),
            AddressKind.valueOf(requireNotNull(meta.getString("camferry.addressKind"))),
            meta.getBoolean("camferry.autoConnect"),
            meta.getBoolean("camferry.experimental"),
            meta.keySet().filter { it.startsWith("camferry.switch.") }.sorted().map { name ->
                val key = name.removePrefix("camferry.switch.")
                camferry.PluginSwitch(key, requireNotNull(meta.getString(name)),
                    meta.getBoolean("camferry.default.$key", true))
            },
        ).also { it.normalize("") }
    }

    @Suppress("ApplySharedPref")
    fun enable(id: String, enabled: Boolean) {
        val inventory = inventory()
        require(id != HOST && id in inventory.installed)
        val disabled = if (enabled) inventory.disabled - id else inventory.disabled + id
        // KTX edit returns Unit, but this operation must report a failed commit.
        @Suppress("UseKtx")
        check(settings.edit().putStringSet("disabled", disabled).commit()) { "协议状态保存失败" }
    }

    fun pauseCatalog() = catalogClient.dispatcher.cancelAll()

    @Synchronized
    fun catalog(force: Boolean, cameraWifi: () -> Boolean): List<Release> {
        check(!cameraWifi()) { "已连接相机 Wi-Fi，暂缓检查更新" }
        val repo = repository
        val channel = context.getString(com.kitsch.gx85sync.R.string.catalog_channel)
        val cacheKey = "catalog-$repo-$channel-${hostInfo.versionCode}"
        val cached = settings.getString(cacheKey, null)
        val elapsed = System.currentTimeMillis() - settings.getLong("checked-$cacheKey", 0)
        if (!force && cached != null && (!automatic || elapsed in 0 until 86_400_000)) {
            return parse(repo, cached).also { published.value = it }
        }
        val url = if (channel == "stable") {
            "https://raw.githubusercontent.com/$repo/main/catalog/index.json"
        } else {
            "https://github.com/$repo/releases/download/$channel/catalog-${hostInfo.versionCode}.json"
        }
        val request = Request.Builder().url(url).build()
        val json = catalogClient.newCall(request).execute().use {
            check(it.isSuccessful) { "目录请求失败 HTTP ${it.code}" }
            it.peekBody(512 * 1024).string()
        }
        val releases = parse(repo, json)
        settings.edit {
            putString(cacheKey, json)
            putLong("checked-$cacheKey", System.currentTimeMillis())
        }
        published.value = releases
        return releases
    }

    private fun parse(repo: String, json: String): List<Release> {
        val root = JSONObject(json)
        require(root.getInt("schema") == 1)
        val entries = root.getJSONArray("components")
        return List(entries.length()) { index ->
            val row = entries.getJSONObject(index)
            val component = Component(row.getString("package"), row.getLong("versionCode"),
                row.getInt("minSdk"), row.getInt("minApi")..row.getInt("maxApi"), row.optLong("minHost", 1))
            val path = row.getString("asset")
            require(path.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+[.]apk")) && !path.contains(".."))
            val checksum = row.getString("sha256")
            require(checksum.matches(Regex("[a-f0-9]{64}")))
            Release(component, "https://github.com/$repo/releases/download/$path", checksum,row.optString("notes"))
        }.also { require(it.distinctBy { entry -> entry.component.packageId }.size == it.size) }
    }

    fun download(release: Release,progress:(Long,Long)->Unit={_,_->}): Staged = retryTransfer {
        client.newCall(Request.Builder().url(release.url).build()).execute().use {
            check(it.isSuccessful && it.request.isHttps) { "下载失败 HTTP ${it.code}" }
            val body=requireNotNull(it.body)
            stage(body.byteStream(), release){read->progress(read,body.contentLength())}
        }
    }

    fun stage(input: InputStream, release: Release? = null,progress:(Long)->Unit={}): Staged {
        directory.mkdirs()
        val file = File.createTempFile("component-", ".apk", directory)
        try {
            val digest = MessageDigest.getInstance("SHA-256")
            file.outputStream().use { out ->
                val buffer = ByteArray(65536)
                var total = 0L
                while (true) {
                    val count = input.read(buffer)
                    if (count < 0) break
                    total += count
                    progress(total)
                    require(total <= 256L * 1024 * 1024) { "安装包超过 256 MB" }
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
            }
            val info = requireNotNull(pm.getPackageArchiveInfo(file.path, flags)) { "安装包无效" }
            val actual = describe(info)
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            verifyArtifact(release?.component ?: actual, actual, trusted(info), release == null || release.sha256 == hash)
            return Staged(actual, file, info.versionName?.trim()?.takeIf { it.isNotEmpty() })
        } catch (error: Exception) {
            file.delete()
            throw error
        }
    }

    fun installIntent(staged: Staged, busy: Boolean): Intent {
        val decision = inventory().plan(staged.component, busy)
        check(decision in installable) { decision.title }
        check(pm.canRequestPackageInstalls()) { "请先允许本应用安装未知来源应用" }
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.photos", staged.file)
        return Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }

    companion object {
        const val ACTION = "dev.camferry.CAMERA_PROVIDER"
        val installable = setOf(Decision.INSTALL, Decision.UPDATE, Decision.UPGRADE)
    }
}
