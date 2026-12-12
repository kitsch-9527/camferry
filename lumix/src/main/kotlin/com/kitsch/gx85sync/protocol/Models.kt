package com.kitsch.gx85sync.protocol

data class CameraInfo(
    val descriptionUrl: String,
    val cdsControlUrl: String,
    val host: String,
    val friendlyName: String?,
    val modelName: String?,
    val modelNumber: String?,
    val manufacturer: String?,
    val firmware: String?,
    val camCategory: String?,
    val udn: String?,
) {
    val displayName: String
        get() = listOfNotNull(modelNumber, modelName, friendlyName)
            .firstOrNull { it.isNotBlank() }
            ?: "LUMIX"
}

data class MediaItem(
    val id: String,
    val title: String,
    val protocolInfo: String?,
    val url: String,
    val upnpClass: String?,
    val thumbnailUrl: String? = null,
    val largeThumbnailUrl: String? = null,
    val rawUrl: String? = null,
    val rawProtocolInfo: String? = null,
    val generation: String = title,
    val remoteId: String = id,
    val capturedAtMillis: Long? = null,
    val fileSizes: Map<DownloadFileType, Long> = emptyMap(),
) {
    val hasJpg get() = url.isNotBlank() && protocolInfo != null
    val hasRaw get() = rawUrl != null && rawProtocolInfo != null

    val isDownloadable: Boolean
        get() = hasJpg || hasRaw

    val isUnsupported: Boolean
        get() = !isDownloadable

    val formatLabel: String
        get() = when {
            hasJpg && hasRaw -> "JPG + RW2"
            hasJpg -> "JPG"
            hasRaw -> "RW2"
            else -> "未知格式"
        }

    val displayName: String
        get() = displayNameFor(DownloadFileType.JPG)

    val rawDisplayName: String
        get() = displayNameFor(DownloadFileType.RW2)

    fun displayNameFor(type: DownloadFileType): String = displayNameForId(id, type)

    fun urlFor(type: DownloadFileType): String? = when (type) {
        DownloadFileType.JPG -> if (hasJpg) url else null
        DownloadFileType.RW2 -> if (hasRaw) rawUrl else null
        else -> null
    }

    fun availableTypes(format: DownloadFormat): List<DownloadFileType> =
        format.requestedTypes().filter { urlFor(it) != null }

    fun isDownloadableFor(format: DownloadFormat): Boolean =
        availableTypes(format).isNotEmpty()

    val sortKey: Long
        get() = remoteId.toLongOrNull() ?: 0L

    companion object {
        fun displayNameForId(id: String, type: DownloadFileType = DownloadFileType.JPG): String =
            "GX85_${id.filter { it.isLetterOrDigit() }.ifEmpty { "photo" }}.${type.extension}"
    }
}

data class BrowsePage(
    val items: List<MediaItem>,
    val numberReturned: Int,
    val totalMatches: Int,
    val updateId: Int?,
)

data class BrowseResult(
    val items: List<MediaItem>,
    val totalMatches: Int,
)

class PlaybackRequiredException :
    Exception("相机不在回放模式，请在相机上按播放键（▶）进入回放后重试")

class NoCameraNetworkException(message: String) : Exception(message)

class CameraNotFoundException(message: String) : Exception(message)

class NotLumixException(message: String) : Exception(message)
