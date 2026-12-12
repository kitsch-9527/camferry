package com.kitsch.gx85sync.ui

import com.kitsch.gx85sync.data.*
import com.kitsch.gx85sync.protocol.*
import java.time.*
import java.time.format.DateTimeFormatter

data class Photo<T>(
    val source: T,
    val id: String,
    val title: String,
    val thumbnail: Any?,
    val preview: Any?,
    val capturedAt: Long?,
    val formats: Set<DownloadFileType>,
    val saved: Set<DownloadFileType> = emptySet(),
    val sizes: Map<DownloadFileType, Long> = emptyMap(),
    val unverified: Boolean = false,
) {
    val label
        get() =
            formats
                .joinToString(" + ") { if (it == DownloadFileType.JPG) "JPG" else "RAW" }
                .ifBlank { "无可用原件" }

    val day
        get() =
            capturedAt?.let {
                Instant.ofEpochMilli(it).atZone(ZoneId.systemDefault()).format(dayFormat)
            } ?: "日期未知"

    private companion object {
        val dayFormat = DateTimeFormatter.ofPattern("yyyy 年 M 月 d 日")
    }
}

fun LocalPhotoGroup.photo() =
    Photo(
        this,
        key,
        origin.display + " · " + key.takeLast(8),
        thumbnailFile?.uri,
        thumbnailFile?.uri,
        primaryDateMillis.takeIf { it > 0 },
        listOfNotNull(jpg?.type, raw?.type).toSet(),
    )

class PhotoLibrary<T>(photos: List<Photo<T>>) {
    val sections = photos.groupBy { it.day }
    val ordered = sections.values.flatten()
}

fun DownloadFormat.forSelection(types: Set<DownloadFileType>): DownloadFormat = when {
    types.isEmpty() -> this
    types.all { it.isRaw } -> DownloadFormat.RAW
    types.none { it.isRaw } -> DownloadFormat.JPG
    else -> this
}

data class PhotoChoices(
    val selected: Set<String> = emptySet(),
    val modes: Map<String, DownloadFormat> = emptyMap(),
) : java.io.Serializable {
    fun mode(photo: Photo<*>, default: DownloadFormat) =
        (modes[photo.id] ?: default).forSelection(photo.formats)

    fun choose(photo: Photo<*>, format: DownloadFormat): PhotoChoices {
        if (photo.formats.isEmpty()) return this
        return copy(modes = modes + (photo.id to format.forSelection(photo.formats)))
    }

    fun toggle(photo: Photo<*>, default: DownloadFormat): PhotoChoices = when {
        photo.id in selected -> copy(selected = selected - photo.id)
        photo.formats.isEmpty() -> this
        else -> choose(photo, mode(photo, default)).copy(selected = selected + photo.id)
    }

    fun selectAll(photos: List<Photo<*>>, default: DownloadFormat): PhotoChoices {
        val available = photos.filter { it.formats.isNotEmpty() }
        return copy(selected = available.map { it.id }.toSet(),
            modes = modes + available.associate { it.id to mode(it, default) })
    }
}

val Photo<*>.saveLabel: String
    get() {
        val stored = saved.intersect(formats)
        return when {
            stored.isEmpty() -> ""
            stored == formats -> "已导入"
            DownloadFileType.JPG in stored -> "JPG 已存"
            else -> "RAW 已存"
        }
    }

class ImportPlan<T>(photos: List<Photo<T>>, mode: (Photo<T>) -> DownloadFormat) {
    constructor(photos: List<Photo<T>>, format: DownloadFormat) : this(photos, { format })

    private val unique = photos.distinctBy { it.id }
    private val requests = unique.associate { it.id to mode(it).requestedTypes() }
    val files = unique.flatMap { photo ->
        requests.getValue(photo.id).filter { it in photo.formats }.map { photo to it }
    }
    val knownBytes = files.sumOf { (photo, type) -> photo.sizes[type] ?: 0L }
    val skipped = unique.sumOf { photo ->
        requests.getValue(photo.id).map { it.isRaw }.distinct().count { raw ->
            photo.formats.none { it.isRaw == raw }
        }
    }
    val pendingFiles = files.filterNot { (photo, type) -> type in photo.saved }
    val pendingBytes = pendingFiles.sumOf { (photo, type) -> photo.sizes[type] ?: 0L }
    val existing = files.size - pendingFiles.size
}
