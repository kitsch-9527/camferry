package camferry

import java.net.URI

enum class AddressKind { IPV4, HTTP, DESCRIPTION, NONE }

/** A stable settings namespace, independent of APK version, label and negotiated session ID. */
data class ConnectionProfile(
    val plugin: String, val model: String, val label: String,
    val defaultAddress: String, val kind: AddressKind,
) {
    init {
        require(plugin.startsWith(PREFIX) && plugin.removePrefix(PREFIX).matches(Regex("[a-z][a-z0-9_]*")))
        require(model.matches(Regex("[A-Za-z0-9_-]{1,64}")))
    }

    val namespace = "camera/$plugin/$model/"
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

    companion object {
        val gx85 = ConnectionProfile(PREFIX+"gx85","DMC-GX85","Panasonic GX85","192.168.54.1",AddressKind.IPV4)
        fun legacy(id: String) = when (id) {
            gx85.plugin -> gx85
            PREFIX+"sony" -> ConnectionProfile(id,"ILCE-7S","Sony α7S","192.168.122.1",AddressKind.DESCRIPTION)
            PREFIX+"ezshare" -> ConnectionProfile(id,"ezShare","ezShare","192.168.4.1",AddressKind.HTTP)
            PREFIX+"demo" -> ConnectionProfile(id,"demo","演示协议","",AddressKind.NONE)
            else -> ConnectionProfile(id,"default",id.removePrefix(PREFIX),"",AddressKind.HTTP)
        }
    }
}

/** Stored in the published basename, survives plugin removal. Never embeds IP, serial or session ID. */
data class PhotoOrigin(val plugin: String, val model: String) {
    val display get() = if (plugin.isEmpty()) "来源未知" else "${plugin.removePrefix(PREFIX)} · $model"
    fun fileName(id: String, extension: String): String {
        val suffix = plugin.removePrefix(PREFIX)
        require(plugin.startsWith(PREFIX) && suffix.matches(Regex("[a-z][a-z0-9_]{0,63}")))
        require(model.matches(Regex("[A-Za-z0-9_-]{1,64}")))
        require(id.matches(Regex("[0-9a-f]{64}")) && extension in setOf("JPG","RW2"))
        return "CF1~$suffix~$model~$id.$extension"
    }
    companion object {
        private val pattern = Regex("CF1~([a-z][a-z0-9_]{0,63})~([A-Za-z0-9_-]{1,64})~[0-9a-f]{64}[.](JPG|RW2)")
        val unknown = PhotoOrigin("","")
        fun parse(name: String): PhotoOrigin {
            val match = pattern.matchEntire(name) ?: return unknown
            return PhotoOrigin(PREFIX + match.groupValues[1],match.groupValues[2])
        }
    }
}
val ConnectionProfile.origin get() = PhotoOrigin(plugin,model)
