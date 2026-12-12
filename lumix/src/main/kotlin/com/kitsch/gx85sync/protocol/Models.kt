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

enum class DownloadFileType(
    val extension: String,
    val label: String,
    val mimeType: String,
) {
    JPG("JPG", "JPG", "image/jpeg"),
    RW2("RW2", "RW2", "image/x-panasonic-rw2"),
}

enum class DownloadFormat(val label: String) {
    JPG("JPG"),
    RW2("RW2"),
    JPG_AND_RW2("JPG+RW2"),
    ;

    fun requestedTypes(): List<DownloadFileType> = when (this) {
        JPG -> listOf(DownloadFileType.JPG)
        RW2 -> listOf(DownloadFileType.RW2)
        JPG_AND_RW2 -> listOf(DownloadFileType.JPG, DownloadFileType.RW2)
    }

    companion object {
        fun fromStored(value: String?): DownloadFormat =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: JPG
    }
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
) {
    val panasonicPn: String?
        get() = extractPn(protocolInfo)

    val rawPanasonicPn: String?
        get() = extractPn(rawProtocolInfo)

    val isJpeg: Boolean
        get() = isJpegUrl(url)

    val hasJpg: Boolean
        get() = isValidOriginalPn(panasonicPn) && isJpeg

    val hasRaw: Boolean
        get() {
            val candidateUrl = rawUrl ?: return false
            if (!isRw2Url(candidateUrl)) return false
            val pn = rawPanasonicPn ?: return false
            if (pn == "UNKNOWN_DATA") return false
            if (pn.startsWith("CAM_TN") || pn.startsWith("CAM_LRGTN")) return false
            return true
        }

    val isDownloadable: Boolean
        get() = hasJpg || hasRaw

    val isUnsupported: Boolean
        get() = !isDownloadable

    val formatLabel: String
        get() = when {
            hasJpg && hasRaw -> "JPG + RW2"
            hasJpg -> "JPG"
            hasRaw -> "RW2"
            else -> panasonicPn ?: "未知格式"
        }

    val displayName: String
        get() = displayNameFor(DownloadFileType.JPG)

    val rawDisplayName: String
        get() = displayNameFor(DownloadFileType.RW2)

    fun displayNameFor(type: DownloadFileType): String = displayNameForId(id, type)

    fun urlFor(type: DownloadFileType): String? = when (type) {
        DownloadFileType.JPG -> if (hasJpg) url else null
        DownloadFileType.RW2 -> if (hasRaw) rawUrl else null
    }

    fun availableTypes(format: DownloadFormat): List<DownloadFileType> =
        format.requestedTypes().filter { urlFor(it) != null }

    fun isDownloadableFor(format: DownloadFormat): Boolean =
        availableTypes(format).isNotEmpty()

    val sortKey: Long
        get() = id.toLongOrNull() ?: 0L

    companion object {
        private val PN_REGEX = Regex("PANASONIC\\.COM_PN=([^;]+)", RegexOption.IGNORE_CASE)

        private fun extractPn(info: String?): String? =
            PN_REGEX.find(info.orEmpty())
                ?.groupValues
                ?.getOrNull(1)
                ?.trim()
                ?.uppercase()
                ?.takeIf { it.isNotEmpty() }

        private fun isValidOriginalPn(pn: String?): Boolean {
            if (pn == null) return false
            if (pn == "UNKNOWN_DATA") return false
            if (pn.startsWith("CAM_TN") || pn.startsWith("CAM_LRGTN")) return false
            return true
        }

        private fun isJpegUrl(targetUrl: String): Boolean {
            val path = targetUrl.substringBefore('?').substringBefore('#').lowercase()
            return path.endsWith(".jpg") || path.endsWith(".jpeg")
        }

        private fun isRw2Url(targetUrl: String): Boolean {
            val path = targetUrl.substringBefore('?').substringBefore('#').lowercase()
            return path.endsWith(".rw2")
        }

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

class CameraHttpException(
    val statusCode: Int,
    message: String,
) : Exception(message)

class NotLumixException(message: String) : Exception(message)
