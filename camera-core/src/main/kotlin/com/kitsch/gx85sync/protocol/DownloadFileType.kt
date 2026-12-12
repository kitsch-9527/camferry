package com.kitsch.gx85sync.protocol

/** Format policy shared by providers, the import journal, storage and offline readers. */
enum class PreviewLayout { JPEG, IFD_JPEG, IFD_BLOB }

enum class DownloadFileType(
    val mimeType: String,
    val layout: PreviewLayout,
    private val signature: ByteArray,
) {
    JPG("image/jpeg", PreviewLayout.JPEG, byteArrayOf(-1, -40, -1)),
    RW2("image/x-panasonic-rw2", PreviewLayout.IFD_BLOB, byteArrayOf(73, 73, 85, 0)),
    ARW("image/x-sony-arw", PreviewLayout.IFD_JPEG, byteArrayOf(73, 73, 42, 0));

    val extension get() = name
    val label get() = name
    val isRaw get() = layout != PreviewLayout.JPEG

    fun matches(header: ByteArray, read: Int = header.size): Boolean =
        read >= signature.size && header.size >= signature.size && signature.indices.all { header[it] == signature[it] }

    fun valid(header: ByteArray, read: Int, bytes: Long) =
        matches(header, read) && bytes >= (if (isRaw) 10_000L else 1_000L)

    companion object {
        fun fromExtension(extension: String): DownloadFileType? =
            if (extension.equals("jpeg", true)) JPG else entries.find { it.extension.equals(extension, true) }

        fun fromName(fileName: String) = fromExtension(fileName.substringAfterLast('.', ""))
        fun fromMime(mime: String) = entries.find { it.mimeType.equals(mime, true) }
    }
}
