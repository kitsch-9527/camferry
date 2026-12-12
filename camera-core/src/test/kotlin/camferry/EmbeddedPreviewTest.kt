package camferry

import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.*
import org.junit.Test

class EmbeddedPreviewTest {
    private fun sample(): ByteArray {
        val buf = ByteBuffer.allocate(200).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x4949).putShort(42).putInt(8)
        fun directory(offset: Int, image: Int, size: Int, next: Int) {
            buf.position(offset)
            buf.putShort(3)
            buf.putShort(0x112).putShort(3).putInt(1).putInt(8)
            buf.putShort(0x201).putShort(4).putInt(1).putInt(image)
            buf.putShort(0x202).putShort(4).putInt(1).putInt(size)
            buf.putInt(next)
        }
        directory(8, 140, 60, 60)
        directory(60, 120, 20, 0)
        return buf.array()
    }

    @Test fun smallAndLargeUseDifferentDirectories() {
        val data = sample()
        val main = requireNotNull(EmbeddedPreview.first(data))
        assertEquals(140, main.offset)
        assertEquals(8, main.orientation)
        val small = requireNotNull(EmbeddedPreview.next(main, data.copyOfRange(main.next, data.size)))
        assertEquals(120, small.offset)
        assertEquals(20, small.length)
        assertEquals(8, small.orientation)
    }

    @Test fun rejectMalformedOffsets() {
        assertNull(EmbeddedPreview.first(sample().copyOf(30)))
        val invalid = sample()
        ByteBuffer.wrap(invalid).order(ByteOrder.LITTLE_ENDIAN).putInt(30, Int.MAX_VALUE)
        assertNull(EmbeddedPreview.first(invalid))
    }
}
