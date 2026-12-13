package com.kitsch.gx85sync.platform

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import camferry.*
import com.kitsch.gx85sync.core.AppLog
import org.json.JSONObject
import kotlinx.coroutines.flow.first

class ProviderAdapter(
    override val id: String,
    private val resolver: ContentResolver,
    private val components: ComponentManager,
    private val context: android.content.Context? = null,
    private val photoCache: PhotoDiskCache? = null,
    private val network: android.net.Network? = null,
    private val settings: com.kitsch.gx85sync.data.SettingsStore? = null,
) : Adapter {
    private val base = Uri.Builder().scheme("content").authority(id).build()

    override suspend fun connect(address: String): Session {
        val profile = components.profile(id)
        val args = Bundle().apply {
            putString("address", profile.normalize(address))
            putInt("api", API)
        }
        for (control in profile.switches) {
            val value = settings?.option(profile, control.key)?.first() ?: control.default
            args.putBoolean("switch.${control.key}", value)
        }
        val response = request("connect", args)
        val token = response.getString("session").also { require(it.isNotBlank()) }
        try {
            val scope = IdentityScope.valueOf(response.getString("identityScope"))
            val source = Source(id, response.getString("device"), response.getString("storage"))
            val declared = response.optJSONArray("capabilities")
            val capabilities = Capability.entries.filterTo(mutableSetOf()) { capability ->
                declared != null && (0 until declared.length()).any { declared.optString(it) == capability.name }
            }
            return RemoteSession(source.scoped(scope, token), token, scope, profile.origin,
                capabilities, profile.networkHost(address),
                response.optString("cameraLabel").takeIf { !response.isNull("cameraLabel") &&
                    it.isNotBlank() && it.length <= 64 && it.none(Char::isISOControl) } ?: profile.origin.display)
        } catch (error: Exception) {
            runCatching { request("close", Bundle().apply { putString("session", token) }) }
            throw error
        }
    }

    private fun request(method: String, args: Bundle): JSONObject {
        check(components.inventory().enabled(id)) { "协议已停用或版本不兼容" }
        val response = resolver.call(base, method, null, args)
        response?.getString("error")?.let { message ->
            val code = response.getString("errorCode")
            val kind = FailureKind.entries.find { it.name == code } ?: FailureKind.UNKNOWN
            throw ProviderFailure(kind, message)
        }
        return JSONObject(requireNotNull(response?.getString("result")) { "协议未响应" })
    }

    private inner class RemoteSession(
        override val source: Source,
        override val sessionId: String,
        override val identityScope: IdentityScope,
        override val origin: PhotoOrigin,
        override val capabilities: Set<Capability>,
        private val host: String?,
        override val cameraLabel: String,
    ) : Session {
        @Volatile private var closed = false
        private val cache = OriginalPreviewCache(photoCache)
        private val plans = java.util.concurrent.ConcurrentHashMap<ResourceKey, JSONObject>()

        override fun notifyImport(event: ImportEvent, total: Int, saved: Int) {
            if (closed || Capability.IMPORT_EVENTS !in capabilities) return
            request("importEvent", Bundle().apply {
                putString("session", sessionId)
                putString("event", event.name)
                putInt("total", total)
                putInt("saved", saved)
            })
        }

        override suspend fun collectionState(folder: String): CollectionState? {
            check(!closed)
            if (Capability.DIRECTORY_STATE !in capabilities) return null
            val state = request("probe", Bundle().apply {
                putString("session", sessionId)
                putString("folder", folder)
            })
            if (state.optBoolean("probeFailed")) {
                AppLog.w("Album", "目录探测失败，保留连接")
                return CollectionState(null, null)
            }
            return CollectionState(state.optInt("total", -1).takeIf { it >= 0 },
                state.optString("revision").takeIf { !state.isNull("revision") && it.isNotBlank() })
        }

        override suspend fun prepare(keys: List<ResourceKey>) {
            super.prepare(keys)
            check(!closed)
            if (network == null || host == null || Capability.DIRECT_HTTP !in capabilities) return
            for (key in keys.distinct()) {
                if (plans.containsKey(key)) continue
                // Only queued originals are eligible. Previews always use the provider.
                try {
                    val spec = request("original", Bundle().apply {
                        putString("session", sessionId)
                        putString("folder", key.folder)
                        putString("id", key.objectId)
                        putString("generation", key.generation)
                        putString("variant", key.variant)
                    })
                    if (spec.has("url")) plans[key] = spec
                } catch (error: ProviderFailure) {
                    if (!error.kind.retryable) throw error
                } catch (_: IllegalStateException) {
                    // Optional plan unavailable. The read-only asset is still usable.
                }
            }
        }

        override suspend fun list(folder: String, cursor: Cursor?, limit: Int): Page {
            check(!closed)
            require(limit in 1..camferry.MAX_PAGE_SIZE)
            require(cursor == null || cursor.session == sessionId && cursor.folder == folder)
            val page = request("list", Bundle().apply {
                putString("session", sessionId)
                putString("folder", folder)
                putString("cursor", cursor?.token)
                putInt("limit", limit)
            })
            val folders = page.getJSONArray("folders")
            val items = page.getJSONArray("items")
            require(items.length() + folders.length() <= limit)
            if (page.has("previewCount")) {
                val count = page.optInt("previewCount")
                val previews = page.optInt("previewMismatch")
                val originals = page.optInt("originalMismatch")
                if (listOf(count, previews, originals).all { it in 0..items.length() }) {
                    AppLog.d("Album", "资源 条目=${items.length()} 有预览=$count 预览地址异常=$previews 原片地址异常=$originals")
                }
            }
            return Page(
                List(folders.length()) { index ->
                    val entry = folders.getJSONObject(index)
                    Folder(entry.getString("id"), entry.getString("title"),
                        entry.optLong("modifiedAt").takeIf { it > 0 },
                        entry.optLong("firstPhotoAt").takeIf { it > 0 })
                },
                List(items.length()) { index ->
                    val entry = items.getJSONObject(index)
                    val assets = entry.getJSONArray("assets")
                    val kind = Kind.entries.find { it.name == entry.optString("kind") } ?: Kind.UNKNOWN
                    val fingerprint = entry.optString("deviceFingerprint").takeIf { it.matches(Regex("[0-9a-f]{64}")) }
                    val media = Media(entry.getString("title"), kind, List(assets.length()) { i ->
                        val asset = assets.getJSONObject(i)
                        val key = ResourceKey(source, folder, asset.getString("id"),
                            asset.getString("generation"), asset.getString("variant"))
                        Asset(key, Role.valueOf(asset.getString("role")), asset.getString("format"),
                            asset.optString("sourceFormat").ifBlank { null },
                            if (asset.isNull("size")) null else asset.getLong("size"), fingerprint,
                            asset.optInt("previewRank"))
                    }, if (entry.isNull("capturedAt")) null else entry.getLong("capturedAt"))
                    cache.register(media, entry.optString("fullPreview"))
                    media
                },
                page.optString("next").takeIf { !page.isNull("next") && it.isNotBlank() }
                    ?.let { Cursor(sessionId, folder, it) },
                page.optInt("total", -1).takeIf { it >= 0 },
            )
        }

        override suspend fun open(key: ResourceKey, offset: Long): Transfer {
            require(key.source == source && offset == 0L)
            check(!closed && components.inventory().enabled(id))
            return cache.open(key) { openRemote(it) }
        }

        private fun openRemote(key: ResourceKey): Transfer {
            val plan = plans[key]
            if (plan != null && network != null && host != null) {
                return NetworkOriginal.open(network.socketFactory, host, plan.getString("url"),
                    plan.optString("agent", "CamFerry"), plan.optString("lengthHeader", "Content-Length"),
                    plan.optString("dateHeader", "Date"),
                    plan.optString("cameraSession").takeIf { !plan.isNull("cameraSession") })
            }
            val uri = base.buildUpon().appendPath("asset").appendQueryParameter("session", sessionId)
                .appendQueryParameter("folder", key.folder).appendQueryParameter("id", key.objectId)
                .appendQueryParameter("generation", key.generation).appendQueryParameter("variant", key.variant).build()
            if (Capability.BOUND_TRANSFER in capabilities && context != null) {
                val stream = BoundTransfer(context.applicationContext, id).open {
                    requireNotNull(resolver.openFileDescriptor(uri, "r"))
                }
                return Transfer(stream, 0, null)
            }
            val descriptor = requireNotNull(resolver.openAssetFileDescriptor(uri, "r"))
            return Transfer(descriptor.createInputStream(), 0, descriptor.length.takeIf { it >= 0 })
        }

        @Synchronized override fun close() {
            if (!closed) {
                closed = true
                plans.clear()
                cache.clear()
                request("close", Bundle().apply { putString("session", sessionId) })
            }
        }
    }
}
