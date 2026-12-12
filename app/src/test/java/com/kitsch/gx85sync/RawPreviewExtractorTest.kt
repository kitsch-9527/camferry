package com.kitsch.gx85sync

import com.kitsch.gx85sync.data.RawPreviewExtractor
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.ByteArrayInputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class RawPreviewExtractorTest {

    @Test fun readsTiffPreviewAndRejectsOversizedOffset() {
        val jpeg = byteArrayOf(-1,-40,-1,-39)
        val buf = ByteBuffer.allocate(42).order(ByteOrder.LITTLE_ENDIAN)
        buf.putShort(0x4949).putShort(42).putInt(8).putShort(2)
        buf.putShort(0x201).putShort(4).putInt(1).putInt(38)
        buf.putShort(0x202).putShort(4).putInt(1).putInt(jpeg.size)
        buf.putInt(0).put(jpeg)
        fun extract() = RawPreviewExtractor.extractEmbeddedJpeg(ByteArrayInputStream(buf.array()))
        assertArrayEquals(jpeg, extract())
        buf.putInt(18, Int.MAX_VALUE)
        assertNull(extract())
    }

    @Test
    fun extractEmbeddedJpeg_readsPanasonicIfd0Tag002E() {
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x01, 0x02, 0x03, 0x04,
            0xFF.toByte(), 0xD9.toByte(),
        )
        // Minimal Panasonic RW2 header: "II" + 0x0055 + IFD0 offset (8)
        // IFD0 at offset 8: 1 entry (2 bytes) + 12-byte entry + 4-byte nextIFD = 18 bytes -> JPEG at offset 26
        val jpegOffset = 26
        val buf = ByteBuffer.allocate(jpegOffset + fakeJpeg.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('I'.code.toByte())
        buf.put('I'.code.toByte())
        buf.putShort(0x0055)
        buf.putInt(8) // IFD0 offset
        buf.putShort(1) // 1 entry
        buf.putShort(0x002E) // Tag JpgFromRaw
        buf.putShort(7) // UNDEFINED
        buf.putInt(fakeJpeg.size) // count
        buf.putInt(jpegOffset) // value offset
        buf.putInt(0) // next IFD
        buf.put(fakeJpeg)

        val extracted = RawPreviewExtractor.extractEmbeddedJpeg(ByteArrayInputStream(buf.array()))
        assertNotNull(extracted)
        assertArrayEquals(fakeJpeg, extracted)
    }

    @Test
    fun extractPreviewWithOrientation_readsIfd0OrientationTag0112() {
        val fakeJpeg = byteArrayOf(
            0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(),
            0x01, 0x02, 0x03, 0x04,
            0xFF.toByte(), 0xD9.toByte(),
        )
        // IFD0 at offset 8: 2 entries (2 + 24 + 4 = 30 bytes) -> JPEG at offset 38
        val jpegOffset = 38
        val buf = ByteBuffer.allocate(jpegOffset + fakeJpeg.size).order(ByteOrder.LITTLE_ENDIAN)
        buf.put('I'.code.toByte())
        buf.put('I'.code.toByte())
        buf.putShort(0x0055)
        buf.putInt(8) // IFD0 offset
        buf.putShort(2) // 2 entries
        // Entry 1: Tag 0x002E (JpgFromRaw)
        buf.putShort(0x002E)
        buf.putShort(7) // UNDEFINED
        buf.putInt(fakeJpeg.size)
        buf.putInt(jpegOffset)
        // Entry 2: Tag 0x0112 (Orientation = 6 -> 90 degrees CW)
        buf.putShort(0x0112)
        buf.putShort(3) // SHORT
        buf.putInt(1)
        buf.putShort(6)
        buf.putShort(0)
        buf.putInt(0) // next IFD
        buf.put(fakeJpeg)

        val result = RawPreviewExtractor.extractPreview(ByteArrayInputStream(buf.array()))
        assertNotNull(result)
        assertArrayEquals(fakeJpeg, result!!.jpegBytes)
        org.junit.Assert.assertEquals(6, result.exifOrientation)
    }

    @Test
    fun extractEmbeddedJpeg_returnsNullForNonRw2NonJpegData() {
        val garbage = byteArrayOf(0x00, 0x01, 0x02, 0x03, 0x04, 0x05)
        val extracted = RawPreviewExtractor.extractEmbeddedJpeg(ByteArrayInputStream(garbage))
        assertNull(extracted)
    }
}
