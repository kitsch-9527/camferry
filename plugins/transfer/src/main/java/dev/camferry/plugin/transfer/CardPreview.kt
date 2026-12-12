package dev.camferry.plugin.transfer

import android.media.ExifInterface
import camferry.EmbeddedPreview
import okhttp3.HttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Read only the directories and selected JPEG. Never pass a RAW stream to a preview URI. */
internal class CardPreview(private val client: OkHttpClient, private val url: HttpUrl) {
    private var total = 0L

    private fun range(start: Int, length: Int): ByteArray {
        val end = start + length - 1
        require(start >= 0 && length in 1..EmbeddedPreview.MAX_OFFSET && (total == 0L || end < total))
        val request = Request.Builder().url(url).header("Accept-Encoding", "identity")
            .header("Range", "bytes=$start-$end").header("User-Agent", "Android Browser").build()
        return client.newCall(request).execute().use { response ->
            check(response.code == 206)
            val range = response.header("Content-Range").orEmpty()
            val size = range.substringAfterLast('/').toLong()
            check(range == "bytes $start-$end/$size" && end < size && (total == 0L || size == total))
            total = size
            val body = requireNotNull(response.body)
            check(body.contentLength() == length.toLong())
            body.source().readByteArray(length.toLong())
        }
    }

    fun jpegThumbnail(): ByteArray {
        // The card's thumbnail URL strips orientation. The EXIF segment carries both.
        val header = range(0, 66 * 1024)
        val exif = ExifInterface(header.inputStream())
        val jpeg = requireNotNull(exif.thumbnail)
        val orientation = exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, 1)
        val output = java.io.ByteArrayOutputStream(jpeg.size + 36)
        writeOriented(jpeg, orientation, output)
        return output.toByteArray()
    }

    fun write(small: Boolean, out: OutputStream, headers: android.util.LruCache<HttpUrl, EmbeddedPreview>) {
        if (!small) headers.get(url)?.let { main ->
            writeOriented(range(main.offset, main.length), main.orientation, out)
            return
        }
        val prefix = range(0, if (small) 56 * 1024 else 8192)
        val main = requireNotNull(EmbeddedPreview.first(prefix))
        headers.put(url, main)
        var selected = main
        var window: ByteArray? = null
        if (small && main.next in 8..EmbeddedPreview.MAX_OFFSET && main.next + 8192 < total) {
            val bytes = if (main.next + 8192 <= prefix.size)
                prefix.copyOfRange(main.next, main.next + 8192)
            else range(main.next, 8192)
            EmbeddedPreview.next(main, bytes)?.let {
                selected = it
                window = bytes
            }
        }
        val pos = selected.offset - main.next
        val jpeg = window?.takeIf { pos >= 0 && pos + selected.length <= it.size }
            ?.copyOfRange(pos, pos + selected.length) ?: range(selected.offset, selected.length)
        writeOriented(jpeg, selected.orientation, out)
    }

    private fun writeOriented(jpeg: ByteArray, orientation: Int, out: OutputStream) {
        require(jpeg.size >= 4 && jpeg[0] == (-1).toByte() && jpeg[1] == (-40).toByte())
        // Embedded JPEGs omit the parent TIFF orientation. Supply it to standard decoders.
        out.write(jpeg, 0, 2)
        if (orientation in 2..8) {
            out.write(byteArrayOf(-1, -31, 0, 34, 69, 120, 105, 102, 0, 0))
            val exif = ByteBuffer.allocate(26).order(ByteOrder.LITTLE_ENDIAN)
            exif.putShort(0x4949).putShort(42).putInt(8).putShort(1)
            exif.putShort(0x112).putShort(3).putInt(1).putInt(orientation).putInt(0)
            out.write(exif.array())
        }
        out.write(jpeg, 2, jpeg.size - 2)
    }
}
