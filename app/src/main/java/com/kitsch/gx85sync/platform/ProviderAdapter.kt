package com.kitsch.gx85sync.platform

import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import camferry.*
import org.json.JSONObject

class ProviderAdapter(
    override val id: String,
    private val resolver: ContentResolver,
    private val components: ComponentManager,
    private val context: android.content.Context? = null,
) : Adapter {
    private val base = Uri.Builder().scheme("content").authority(id).build()

    override suspend fun connect(address: String): Session {
        val response = request("connect", Bundle().apply {
            putString("address", address)
            putInt("api", API)
        })
        return adopt(response)
    }

    internal fun adopt(response: JSONObject): Session {
        val token = response.getString("session").also { require(it.isNotBlank()) }
        val scope = IdentityScope.valueOf(response.optString("identityScope", "STABLE"))
        val source = Source(id, response.getString("device"), response.getString("storage"))
        return RemoteSession(source.scoped(scope, token), token, scope, components.profile(id).origin, response.optBoolean("boundTransfer"))
    }

    private fun request(method: String, args: Bundle): JSONObject {
        check(components.inventory().enabled(id)) { "协议已停用或版本不兼容" }
        val response = resolver.call(base, method, null, args)
        response?.getString("error")?.let { error(it) }
        return JSONObject(requireNotNull(response?.getString("result")) { "协议未响应" })
    }

    private inner class RemoteSession(
        override val source: Source,
        override val sessionId: String,
        override val identityScope: IdentityScope,
        override val origin: PhotoOrigin,
        private val boundTransfer: Boolean,
    ) : Session {
        @Volatile private var closed = false

        override suspend fun list(folder: String, cursor: Cursor?, limit: Int): Page {
            check(!closed)
            require(limit in 1..200)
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
            return Page(
                List(folders.length()) { index ->
                    val entry = folders.getJSONObject(index)
                    Folder(entry.getString("id"), entry.getString("title"))
                },
                List(items.length()) { index ->
                    val entry = items.getJSONObject(index)
                    val assets = entry.getJSONArray("assets")
                    val kind = Kind.entries.find { it.name == entry.optString("kind") } ?: Kind.UNKNOWN
                    Media(entry.getString("title"), kind, List(assets.length()) { i ->
                        val asset = assets.getJSONObject(i)
                        val key = ResourceKey(source, folder, asset.getString("id"),
                            asset.getString("generation"), asset.getString("variant"))
                        Asset(key, Role.valueOf(asset.getString("role")), asset.getString("format"),
                            asset.optString("sourceFormat").ifBlank { null },
                            if (asset.isNull("size")) null else asset.getLong("size"))
                    }, if (entry.isNull("capturedAt")) null else entry.getLong("capturedAt"))
                },
                page.optString("next").takeIf { !page.isNull("next") && it.isNotBlank() }
                    ?.let { Cursor(sessionId, folder, it) },
            )
        }

        override suspend fun open(key: ResourceKey, offset: Long): Transfer {
            require(key.source == source && offset == 0L)
            check(!closed && components.inventory().enabled(id))
            val uri = base.buildUpon().appendPath("asset").appendQueryParameter("session", sessionId)
                .appendQueryParameter("folder", key.folder).appendQueryParameter("id", key.objectId)
                .appendQueryParameter("generation", key.generation).appendQueryParameter("variant", key.variant).build()
            if (boundTransfer && context != null) {
                val stream = BoundTransfer(context.applicationContext, id).open {
                    requireNotNull(resolver.openFileDescriptor(uri, "r"))
                }
                return Transfer(stream, 0, null)
            }
            val descriptor = requireNotNull(resolver.openAssetFileDescriptor(uri, "r"))
            return Transfer(descriptor.createInputStream(), 0, descriptor.length.takeIf { it >= 0 })
        }

        override fun close() {
            if (!closed) {
                closed = true
                request("close", Bundle().apply { putString("session", sessionId) })
            }
        }
    }
}
