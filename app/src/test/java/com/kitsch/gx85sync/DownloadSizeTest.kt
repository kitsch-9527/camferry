package com.kitsch.gx85sync

import camferry.Capability
import camferry.matchesTransferSize
import com.kitsch.gx85sync.data.verifiedSize
import com.kitsch.gx85sync.core.diagnostic
import java.io.IOException
import org.junit.Assert.*
import org.junit.Test

class DownloadSizeTest {
    @Test fun estimatedDirectorySizeAllowsBothOriginalsButRejectsTruncation() {
        for (reported in listOf(3734528L, 19601920L)) {
            val expected = verifiedSize(setOf(Capability.ESTIMATED_SIZE), reported + 1, reported)
            assertEquals(reported, expected)
            assertTrue(matchesTransferSize(expected, reported, reported))
            assertFalse(matchesTransferSize(expected, reported, reported - 1))
        }
    }

    @Test fun missingResponseSizeRetainsDirectoryCheck() {
        val expected = verifiedSize(setOf(Capability.ESTIMATED_SIZE), 100, null)
        assertFalse(matchesTransferSize(expected, null, 99))
    }

    @Test fun diagnosticsOnlyAllowStructuredSizes() {
        val line = "12:00:00.000 D/Download 字节 目录=101 响应=100 实写=100"
        assertEquals(line, diagnostic(line))
        assertFalse(diagnostic("$line private.jpg").contains("private"))
    }

    @Test fun strictProviderRejectsChangedSize() {
        assertThrows(IOException::class.java) { verifiedSize(emptySet(), 100, 99) }
        assertEquals(100L, verifiedSize(emptySet(), 100, null))
        assertEquals(99L, verifiedSize(emptySet(), null, 99))
    }
}
