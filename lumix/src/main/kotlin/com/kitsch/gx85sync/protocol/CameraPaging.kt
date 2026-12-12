package com.kitsch.gx85sync.protocol

data class ReversePageRange(
    val clampedPage: Int,
    val totalPages: Int,
    val startIndex: Int,
    val requestCount: Int,
)

data class CameraPageResult(
    val page: Int,
    val pageSize: Int,
    val totalMatches: Int,
    val totalPages: Int,
    val items: List<MediaItem>,
)

object CameraPaging {
    const val DEFAULT_PAGE_SIZE = 10

    fun reverseRange(totalMatches: Int, page: Int, pageSize: Int = DEFAULT_PAGE_SIZE): ReversePageRange {
        val safePageSize = pageSize.coerceAtLeast(1)
        if (totalMatches <= 0) {
            return ReversePageRange(
                clampedPage = 1,
                totalPages = 1,
                startIndex = 0,
                requestCount = 0,
            )
        }
        val totalPages = ((totalMatches + safePageSize - 1) / safePageSize).coerceAtLeast(1)
        val clampedPage = page.coerceIn(1, totalPages)
        val endExclusive = (totalMatches - (clampedPage - 1) * safePageSize).coerceAtLeast(0)
        val startIndex = (endExclusive - safePageSize).coerceAtLeast(0)
        val requestCount = (endExclusive - startIndex).coerceAtLeast(0)
        return ReversePageRange(
            clampedPage = clampedPage,
            totalPages = totalPages,
            startIndex = startIndex,
            requestCount = requestCount,
        )
    }
}
