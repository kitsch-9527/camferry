package com.kitsch.gx85sync.platform

import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.FileProvider
import androidx.core.content.pm.PackageInfoCompat
import camferry.*
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class Release(val component: Component, val url: String, val sha256: String)
data class Staged(val component: Component, val file: File)

@Suppress("DEPRECATION")
class ComponentManager(private val context: Context) {
    private val pm = context.packageManager
    private val settings = context.getSharedPreferences("components", Context.MODE_PRIVATE)
    private val flags = PackageManager.GET_META_DATA or PackageManager.GET_SIGNATURES or PackageManager.GET_PROVIDERS
    private val hostInfo = pm.getPackageInfo(context.packageName, flags)
    private val client = OkHttpClient.Builder().readTimeout(30, TimeUnit.SECONDS).callTimeout(120, TimeUnit.SECONDS).build()
    private val directory = File(context.cacheDir, "updates")
    val repository get() = settings.getString("repo", "kitsch-9527/camferry").orEmpty()
    val automatic get() = settings.getBoolean("automatic", true)
    // The installer can stop this process immediately after the user confirms an upgrade.
    @Suppress("ApplySharedPref")
    fun automatic(value: Boolean) {
        check(settings.edit().putBoolean("automatic", value).commit()) { "检查设置保存失败" }
    }

    private fun trusted(info: PackageInfo): Boolean {
        val signature = requireNotNull(hostInfo.signatures).single()
        return info.signatures?.singleOrNull() == signature
    }

    private fun describe(info: PackageInfo): Component {
        val app = requireNotNull(info.applicationInfo)
        val meta = requireNotNull(app.metaData) { "缺少 CamFerry 接口声明" }
        val isHost = info.packageName == context.packageName
        if (!isHost) {
            require(info.packageName.startsWith(PREFIX))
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

    fun profile(id: String): ConnectionProfile {
        val info = pm.getPackageInfo(id, flags)
        require(trusted(info) && !describe(info).isHost)
        val meta = requireNotNull(info.applicationInfo?.metaData)
        val fallback = ConnectionProfile.legacy(id)
        return runCatching {
            val profile = ConnectionProfile(id, meta.getString("camferry.model") ?: fallback.model,
                meta.getString("camferry.label") ?: fallback.label,
                meta.getString("camferry.defaultAddress") ?: fallback.defaultAddress,
                meta.getString("camferry.addressKind")?.let(AddressKind::valueOf) ?: fallback.kind)
            profile.normalize("")
            profile
        }.getOrDefault(fallback)
    }

    @Suppress("ApplySharedPref")
    fun enable(id: String, enabled: Boolean) {
        val inventory = inventory()
        require(id != HOST && id in inventory.installed)
        val disabled = if (enabled) inventory.disabled - id else inventory.disabled + id
        check(settings.edit().putStringSet("disabled", disabled).commit()) { "协议状态保存失败" }
    }

    @Synchronized
    fun catalog(repo: String, force: Boolean): List<Release> {
        if (repo.isBlank()) return emptyList()
        require(repo.matches(Regex("[A-Za-z0-9-]+/[A-Za-z0-9_.-]+")) && !repo.contains("..")) {
            "请填写 GitHub 用户名/仓库名"
        }
        val channel = context.getString(com.kitsch.gx85sync.R.string.catalog_channel)
        val cacheKey = "catalog-$repo-$channel-${hostInfo.versionCode}"
        val cached = settings.getString(cacheKey, null)
        val elapsed = System.currentTimeMillis() - settings.getLong("checked", 0)
        if (!force && repo == repository && cached != null && (!automatic || elapsed in 0 until 86_400_000)) {
            return parse(repo, cached)
        }
        val url = if (channel == "stable") {
            "https://raw.githubusercontent.com/$repo/main/catalog/index.json"
        } else {
            "https://github.com/$repo/releases/download/$channel/catalog-${hostInfo.versionCode}.json"
        }
        val request = Request.Builder().url(url).build()
        val json = retryTransfer {
            client.newCall(request).execute().use {
                check(it.isSuccessful) { "目录请求失败 HTTP ${it.code}" }
                it.peekBody(512 * 1024).string()
            }
        }
        val releases = parse(repo, json)
        settings.edit().putString("repo", repo).putString(cacheKey, json)
            .putLong("checked", System.currentTimeMillis()).apply()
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
            Release(component, "https://github.com/$repo/releases/download/$path", checksum)
        }.also { require(it.distinctBy { entry -> entry.component.packageId }.size == it.size) }
    }

    fun download(release: Release): Staged = retryTransfer {
        client.newCall(Request.Builder().url(release.url).build()).execute().use {
            check(it.isSuccessful && it.request.isHttps) { "下载失败 HTTP ${it.code}" }
            stage(requireNotNull(it.body).byteStream(), release)
        }
    }

    fun stage(input: InputStream, release: Release? = null): Staged {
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
                    require(total <= 256L * 1024 * 1024) { "安装包超过 256 MB" }
                    digest.update(buffer, 0, count)
                    out.write(buffer, 0, count)
                }
            }
            val info = requireNotNull(pm.getPackageArchiveInfo(file.path, flags)) { "安装包无效" }
            val actual = describe(info)
            val hash = digest.digest().joinToString("") { "%02x".format(it) }
            verifyArtifact(release?.component ?: actual, actual, trusted(info), release == null || release.sha256 == hash)
            return Staged(actual, file)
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
