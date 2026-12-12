package camferry

import java.io.Closeable
import java.io.InputStream
import java.security.MessageDigest

enum class Kind { PHOTO, VIDEO, FILE, UNKNOWN }
enum class Role { ORIGINAL, PREVIEW, CONVERTED, DELIVERED }
data class Source(val adapter: String, val device: String, val storage: String) {
    init { require(listOf(adapter, device, storage).none { it.isBlank() }) }
}

data class ResourceKey(
    val source: Source,
    val folder: String,
    val objectId: String,
    val generation: String,
    val variant: String,
) {
    init { require(listOf(objectId, generation, variant).none { it.isBlank() }) }

    // Length framing preserves separators and case in opaque camera identifiers.
    fun digest(): String {
        val fields = listOf(source.adapter, source.device, source.storage, folder, objectId, generation, variant)
        val bytes = fields.joinToString("") { "${it.length}:$it" }.toByteArray()
        return MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
    }
}

data class Asset(
    val key: ResourceKey,
    val role: Role,
    val deliveredFormat: String,
    val sourceFormat: String? = null,
    val size: Long? = null,
) {
    init { require(size == null || size >= 0) }
}

data class Media(
    val title: String,
    val kind: Kind,
    val assets: List<Asset>,
    val capturedAtMillis: Long? = null,
) {
    fun originals(formats: Set<String>): List<Asset> =
        if (kind != Kind.PHOTO) emptyList()
        else assets.filter { it.role == Role.ORIGINAL && it.deliveredFormat in formats }
}

data class Folder(val id: String, val title: String)
data class Cursor(val session: String, val folder: String, val token: String)
data class Page(val folders: List<Folder>, val media: List<Media>, val next: Cursor?)

interface Adapter {
    val id: String
    suspend fun connect(address: String): Session
}

enum class IdentityScope { STABLE, DEVICE_ONLY, SESSION }

fun Source.scoped(scope: IdentityScope, token: String): Source = when (scope) {
    IdentityScope.SESSION -> copy(storage = "session:" + ResourceKey(this, "", token, "scope", "v1").digest())
    else -> this
}

// Album rows group sibling variants. The journal always uses the full resource digest.
fun ResourceKey.mediaId(): String = copy(variant = "media").digest()

fun Asset.canImport(): Boolean = when (role) {
    Role.ORIGINAL -> deliveredFormat == "JPG" || deliveredFormat == "RW2"
    Role.DELIVERED, Role.CONVERTED -> deliveredFormat == "JPG"
    Role.PREVIEW -> false
}

fun Media.importable(): List<Asset> = if (kind == Kind.PHOTO) assets.filter { it.canImport() } else emptyList()

interface Session : Closeable {
    val origin: PhotoOrigin get() = ConnectionProfile.legacy(source.adapter).origin
    val identityScope: IdentityScope get() = IdentityScope.STABLE
    suspend fun prepare(keys: List<ResourceKey>) {
        require(keys.all { it.source == source })
    }
    val source: Source
    val sessionId: String
    suspend fun list(folder: String, cursor: Cursor?, limit: Int): Page
    suspend fun open(key: ResourceKey, offset: Long): Transfer
}

data class Transfer(val stream: InputStream, val start: Long, val total: Long?, val capturedAt: Long? = null) : Closeable {
    override fun close() = stream.close()
}

interface Incremental {
    suspend fun changes(scope: String, checkpoint: String?): Changes
}
data class Changes(val assets: List<Asset>, val nextCheckpoint: String)
data class Scope(val source: Source, val query: String, val tokenVersion: Int)

interface SyncStore {
    fun checkpoint(scope: Scope): String?
    // Compare-and-set the checkpoint and persist new work in one transaction.
    fun commit(scope: Scope, previous: String?, batch: Changes): Boolean
}

suspend fun discover(scope: Scope, reader: Incremental, store: SyncStore): Boolean {
    val previous = store.checkpoint(scope)
    val batch = reader.changes(scope.query, previous)
    require(batch.assets.all { it.key.source == scope.source && it.role == Role.ORIGINAL })
    return store.commit(scope, previous, batch.copy(assets = batch.assets.distinctBy { it.key }))
}

fun resumeStart(requested: Long, status: Int, rangeStart: Long?, sameGeneration: Boolean): Long {
    require(requested >= 0)
    if (status == 200) return 0
    require(status == 206 && sameGeneration && rangeStart == requested) { "文件代际或返回范围已变化" }
    return requested
}
