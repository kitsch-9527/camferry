package camferry

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoOriginTest {
    @Test fun mediaStoreCopyKeepsItsOrigin() {
        val source = PhotoOrigin(PREFIX + "demo", "GX85")
        val name = source.fileName("a".repeat(64), "JPG")
        assertEquals(source, PhotoOrigin.parse(name))
        assertEquals(source, PhotoOrigin.parse(name.replace(".JPG", " (12).jpg")))
        assertEquals(PhotoOrigin.unknown, PhotoOrigin.parse(name.replace(".JPG", " edit.jpg")))
    }
}
