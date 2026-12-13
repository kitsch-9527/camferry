package camferry

const val HOST = "com.kitsch.gx85sync"
const val PREFIX = "dev.camferry.plugin."
const val API = 1

data class Component(
    val packageId: String,
    val version: Long,
    val minSdk: Int,
    val api: IntRange,
    val minHost: Long = 1,
) {
    init {
        require(packageId == HOST || packageId.startsWith(PREFIX) &&
            packageId.removePrefix(PREFIX).matches(Regex("[a-z][a-z0-9_]*")))
        require(version > 0 && minSdk > 0 && minHost > 0 && !api.isEmpty() && api.first > 0)
    }
    val isHost get() = packageId == HOST
    fun accepts(host: Component) = host.isHost && host.version >= minHost &&
        api.first <= host.api.last && host.api.first <= api.last
}

enum class Decision(val title: String) {
    INSTALL("安装协议"), UPDATE("更新协议"), UPGRADE("更新应用"),
    CURRENT("已是当前版本"), OLDER("已安装更高版本"), SYSTEM("系统版本过低"),
    NEED_HOST("请先升级应用"), INCOMPATIBLE("接口版本不兼容"), BUSY("传输结束后再试"),
    CONFLICT("请先处理不兼容的协议"), DISABLED("协议已停用")
}

class Inventory(val sdk: Int, val host: Component, plugins: List<Component>, val disabled: Set<String> = emptySet()) {
    val installed = plugins.associateBy { it.packageId } + (HOST to host)
    init { require(host.isHost && installed.size == plugins.size + 1) }

    fun plan(candidate: Component, busy: Boolean = false): Decision {
        val current = installed[candidate.packageId]
        return when {
            candidate.minSdk > sdk -> Decision.SYSTEM
            current != null && candidate.version < current.version -> Decision.OLDER
            candidate.version == current?.version -> Decision.CURRENT
            busy -> Decision.BUSY
            candidate.isHost && installed.values.any {
                !it.isHost && it.packageId !in disabled && !it.accepts(candidate)
            } -> Decision.CONFLICT
            candidate.isHost -> Decision.UPGRADE
            candidate.minHost > host.version -> Decision.NEED_HOST
            !candidate.accepts(host) -> Decision.INCOMPATIBLE
            current == null -> Decision.INSTALL
            else -> Decision.UPDATE
        }
    }

    fun enabled(id: String): Boolean {
        val plugin = installed[id] ?: return false
        return !plugin.isHost && id !in disabled && plugin.minSdk <= sdk && plugin.accepts(host)
    }
}

fun verifyArtifact(expected: Component, actual: Component, trustedSigner: Boolean, digestMatches: Boolean) {
    require(trustedSigner) { "安装包签名不匹配" }
    require(digestMatches) { "下载文件校验失败" }
    require(actual == expected) { "安装包与目录信息不一致" }
}

// An uninstalled plugin is a catalog choice, never an update notification.
fun Inventory.pendingUpdates(candidates: List<Component>): List<Component> =
    candidates.filter { plan(it) in setOf(Decision.UPDATE, Decision.UPGRADE) }
        .groupBy { it.packageId }.values.map { group -> group.maxBy { it.version } }
        .sortedWith(compareByDescending<Component> { it.isHost }.thenBy { it.packageId })

fun shouldCheckUpdates(automatic: Boolean, cameraWifi: Boolean, busy: Boolean, foreground: Boolean) =
    automatic && !cameraWifi && !busy && foreground
