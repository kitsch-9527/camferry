package camferry

import com.kitsch.gx85sync.protocol.DownloadFileType
import com.kitsch.gx85sync.protocol.PreviewLayout
import java.nio.ByteBuffer
import java.nio.ByteOrder

/** Offsets are absolute within a little-endian TIFF container, never within the HTTP response. */
data class EmbeddedPreview(val offset: Int, val length: Int, val orientation: Int, val next: Int) {
    companion object {
        const val MAX_OFFSET = 8 * 1024 * 1024
        fun first(bytes: ByteArray): EmbeddedPreview? {
            val layout = DownloadFileType.entries.firstOrNull { it.isRaw && it.matches(bytes) }?.layout ?: return null
            if (bytes.size < 8) return null
            val start = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN).getInt(4)
            if (start !in 8..minOf(bytes.size, MAX_OFFSET)) return null
            return directory(bytes, start, 0, layout, 0)
        }

        fun next(main: EmbeddedPreview, bytes: ByteArray): EmbeddedPreview? {
            if (main.next !in 8..MAX_OFFSET) return null
            return directory(bytes, 0, main.next, PreviewLayout.IFD_JPEG, main.orientation)
        }

        private fun directory(bytes: ByteArray, start: Int, base: Int, layout: PreviewLayout, fallback: Int): EmbeddedPreview? {
            if (bytes.size - start < 2) return null
            val b = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN)
            b.position(start)
            val entries = b.short.toInt() and 65535
            if (entries !in 1..512 || b.remaining() < entries * 12 + 4) return null
            var offset = 0
            var length = 0
            var orientation = fallback
            repeat(entries) {
                val tag = b.short.toInt() and 65535
                val type = b.short.toInt()
                val count = b.int
                val value = b.int
                when (tag) {
                    0x112 -> if (type == 3 && count == 1 && (value and 65535) in 1..8)
                        orientation = value and 65535
                    0x2e -> if (layout == PreviewLayout.IFD_BLOB && type == 7) {
                        offset = value
                        length = count
                    }
                    0x201, 0x202 -> if (layout == PreviewLayout.IFD_JPEG && type == 4 && count == 1) {
                        if (tag == 0x201) offset = value else length = value
                    }
                }
            }
            val next = b.int
            if (offset !in (base + b.position())..MAX_OFFSET || length !in 4..MAX_OFFSET) return null
            return EmbeddedPreview(offset, length, orientation, next)
        }
    }
}
