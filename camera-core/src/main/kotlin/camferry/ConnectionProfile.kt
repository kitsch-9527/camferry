package camferry

import com.kitsch.gx85sync.protocol.DownloadFileType

import java.net.URI

enum class AddressKind { IPV4, HTTP, DESCRIPTION, NONE }

data class PluginSwitch(val key: String, val label: String, val default: Boolean = true) {
    init {
        require(key.matches(Regex("[a-z][a-zA-Z0-9_]{0,47}")))
        require(label.isNotBlank())
    }
}

/** A stable settings namespace, independent of APK version, label and negotiated session ID. */
data class ConnectionProfile(
    val plugin: String, val model: String, val label: String,
    val defaultAddress: String, val kind: AddressKind,
    val autoConnect: Boolean = false,
    val experimental: Boolean = false,
    val switches: List<PluginSwitch> = emptyList(),
) {
    init {
        require(switches.distinctBy { it.key }.size == switches.size)
        require(plugin.startsWith(PREFIX) && plugin.removePrefix(PREFIX).matches(Regex("[a-z][a-z0-9_]*")))
        require(model.matches(Regex("[A-Za-z0-9_-]{1,64}")))
    }

    val namespace = "camera/$plugin/$model/"
    fun networkHost(input: String): String? {
        val address = normalize(input)
        if (address.isEmpty()) return null
        return URI(if (address.startsWith("http://")) address else "http://$address").host
    }

    fun normalize(input: String): String {
        val value = input.trim().ifEmpty { defaultAddress }
        if (kind == AddressKind.NONE) return ""
        if (value.isEmpty()) return value
        val uri = runCatching { URI(if (value.startsWith("http://")) value else "http://$value") }.getOrNull()
        require(uri != null && uri.scheme == "http" && uri.rawUserInfo == null && uri.rawQuery == null &&
            uri.rawFragment == null && (uri.port == -1 || uri.port in 1..65535) &&
            uri.host?.split('.')?.let { parts -> parts.size == 4 && parts.all {
                it.toIntOrNull() in 0..255 && it.toInt().toString() == it
            } } == true && !uri.rawAuthority.endsWith(":")) { "请输入有效 IPv4 地址，不要包含账号或查询参数" }
        require(kind == AddressKind.DESCRIPTION || uri.path.isEmpty() || uri.path == "/") { "此协议只接受设备地址" }
        require(kind != AddressKind.IPV4 || value == uri.host) { "请输入纯 IPv4 地址" }
        return value
    }

}

/** Stored in the published basename, survives plugin removal. Never embeds IP, serial or session ID. */
data class PhotoOrigin(val plugin: String, val model: String) {
    val display get() = if (plugin.isEmpty()) "来源未知" else "${plugin.removePrefix(PREFIX)} · $model"
    fun fileName(id: String, extension: String): String {
        val suffix = plugin.removePrefix(PREFIX)
        require(plugin.startsWith(PREFIX) && suffix.matches(Regex("[a-z][a-z0-9_]{0,63}")))
        require(model.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(id.matches(Regex("[0-9a-f]{64}")) && DownloadFileType.entries.any { it.extension == extension })
        return "CF1~$suffix~$model~$id.$extension"
    }
    companion object {
        private val pattern = Regex("CF1~([a-z][a-z0-9_]{0,63})~([A-Za-z0-9_-]{1,64})~[0-9a-f]{64}(?: [(][1-9][0-9]*[)])?[.][A-Za-z0-9]+")
        val unknown = PhotoOrigin("","")
        fun parse(name: String): PhotoOrigin {
            if (DownloadFileType.fromName(name) == null) return unknown
            val match = pattern.matchEntire(name) ?: return unknown
            return PhotoOrigin(PREFIX + match.groupValues[1],match.groupValues[2])
        }
    }
}
val ConnectionProfile.origin get() = PhotoOrigin(plugin,model)
