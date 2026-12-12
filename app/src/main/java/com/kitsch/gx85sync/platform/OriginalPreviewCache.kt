package com.kitsch.gx85sync.platform

import camferry.*
import java.util.concurrent.ConcurrentHashMap

/** Only a provider-declared full preview with matching metadata may reuse original bytes. */
internal class OriginalPreviewCache(private val disk: PhotoDiskCache?) {
    private val resources = ConcurrentHashMap<ResourceKey, Asset>()

    fun register(media: Media, fullPreview: String) {
        for (asset in media.assets) {
            if (asset.role == Role.PREVIEW && asset.deliveredFormat == "JPG") resources[asset.key] = asset
        }
        val preview = media.assets.singleOrNull {
            it.role == Role.PREVIEW && it.key.variant == fullPreview && it.deliveredFormat == "JPG"
        } ?: return
        val original = media.importable().singleOrNull {
            it.role == Role.ORIGINAL && it.deliveredFormat == preview.deliveredFormat &&
                it.size == preview.size && it.key.mediaId() == preview.key.mediaId()
        } ?: return
        if ((original.size ?: 0) > 0) {
            resources[preview.key] = original
            resources[original.key] = original
        }
    }

    suspend fun open(key: ResourceKey, remote: (ResourceKey) -> Transfer): Transfer {
        val asset = resources[key] ?: return remote(key)
        val store = disk ?: return remote(key)
        val original = asset.role == Role.ORIGINAL
        val identity = asset.deviceFingerprint?.let {
            asset.key.copy(source = asset.key.source.copy(storage = it))
        } ?: asset.key
        return store.open(identity.digest(), asset.size, !original || key != asset.key, original) {
            remote(asset.key)
        }
    }

    fun clear() = resources.clear()
}
