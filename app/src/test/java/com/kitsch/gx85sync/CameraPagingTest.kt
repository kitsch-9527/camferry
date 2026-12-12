package com.kitsch.gx85sync

import com.kitsch.gx85sync.protocol.CameraPaging
import org.junit.Assert.assertEquals
import org.junit.Test

class CameraPagingTest {

    @Test
    fun reverseRange_for25ItemsPageSize10_returnsNewestFirstSlices() {
        // Page 1: items 15..24 (count 10)
        val p1 = CameraPaging.reverseRange(totalMatches = 25, page = 1, pageSize = 10)
        assertEquals(15, p1.startIndex)
        assertEquals(10, p1.requestCount)
        assertEquals(3, p1.totalPages)

        // Page 2: items 5..14 (count 10)
        val p2 = CameraPaging.reverseRange(totalMatches = 25, page = 2, pageSize = 10)
        assertEquals(5, p2.startIndex)
        assertEquals(10, p2.requestCount)

        // Page 3: items 0..4 (count 5)
        val p3 = CameraPaging.reverseRange(totalMatches = 25, page = 3, pageSize = 10)
        assertEquals(0, p3.startIndex)
        assertEquals(5, p3.requestCount)
    }

    @Test
    fun reverseRange_handlesEmptyAndOutOfBoundsPage() {
        val empty = CameraPaging.reverseRange(totalMatches = 0, page = 1, pageSize = 10)
        assertEquals(0, empty.startIndex)
        assertEquals(0, empty.requestCount)
        assertEquals(1, empty.totalPages)

        // Clamps page > totalPages to last page
        val clamped = CameraPaging.reverseRange(totalMatches = 8, page = 5, pageSize = 10)
        assertEquals(0, clamped.startIndex)
        assertEquals(8, clamped.requestCount)
        assertEquals(1, clamped.clampedPage)
    }
}
