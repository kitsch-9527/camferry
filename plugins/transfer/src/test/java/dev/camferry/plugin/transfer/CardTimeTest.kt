package dev.camferry.plugin.transfer

import java.time.LocalDateTime
import java.time.ZoneId
import org.junit.Assert.*
import org.junit.Test

class CardTimeTest {
    @Test fun cardClockIsPackedLocalTime() {
        val expected = LocalDateTime.of(2026, 10, 27, 20, 19, 48)
        assertEquals(expected.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli(), "1566286456".fatTime())
        assertNull("0".fatTime())
        assertNull("4294967295".fatTime())
        assertEquals(1566286456000L, "1566286456".folderTimestamp())
    }
}
