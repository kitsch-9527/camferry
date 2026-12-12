package com.kitsch.gx85sync.protocol

enum class DownloadFormat(val label: String) {
    JPG("JPG"),
    RAW("RAW"),
    JPG_AND_RAW("JPG+RAW"),
    ;

    fun requestedTypes(): List<DownloadFileType> = when (this) {
        JPG -> listOf(DownloadFileType.JPG)
        RAW -> DownloadFileType.entries.filter { it.isRaw }
        JPG_AND_RAW -> DownloadFileType.entries
    }

    companion object {
        fun fromStored(value: String?): DownloadFormat =
            entries.firstOrNull { it.name.equals(value, ignoreCase = true) } ?: JPG
    }
}

class CameraHttpException(
    val statusCode: Int,
    message: String,
) : Exception(message)
