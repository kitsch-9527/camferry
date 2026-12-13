package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody

class DlnaClient(
    private val http: OkHttpClient,
    private val didlParser: DidlParser = DidlParser(),
) {
    internal var access: CameraAccess? = null

    suspend fun browse(
        controlUrl: String,
        startIndex: Int,
        count: Int,
    ): BrowsePage = withContext(Dispatchers.IO) {
        val body = buildBrowseBody(startIndex, count)
        val request = Request.Builder()
            .url(controlUrl)
            .header("Accept-Charset", "UTF-8")
            .header("Content-Type", "text/xml; charset=\"utf-8\"")
            .header("SOAPAction", "\"${Gx85Defaults.SOAP_ACTION}\"")
            .header("User-Agent", Http.UA_BROWSE)
            .post(body.toRequestBody("text/xml; charset=utf-8".toMediaType()))
            .build()
        AppLog.d("DLNA", "Browse start=$startIndex count=$count -> $controlUrl")
        http.cameraCall(request, access).execute().use { response ->
            val text = response.body.string()
            AppLog.d("DLNA", "Browse HTTP ${response.code}, ${text.length} chars")
            val hasFault = text.contains("Fault", ignoreCase = true) ||
                text.contains("UPnPError", ignoreCase = true)
            if (response.code != 200 && !hasFault) {
                throw CameraHttpException(response.code, "Browse HTTP ${response.code}")
            }
            didlParser.parseBrowseResponse(text, response.code)
        }
    }

    suspend fun probeTotalMatches(controlUrl: String): Int = withContext(Dispatchers.IO) {
        val probe = browse(controlUrl, startIndex = 0, count = 1)
        probe.totalMatches.coerceAtLeast(probe.numberReturned)
    }

    suspend fun browseLatestPage(
        controlUrl: String,
        page: Int,
        pageSize: Int = CameraPaging.DEFAULT_PAGE_SIZE,
        knownTotal: Int? = null,
    ): CameraPageResult = withContext(Dispatchers.IO) {
        val total = knownTotal ?: probeTotalMatches(controlUrl)
        val range = CameraPaging.reverseRange(totalMatches = total, page = page, pageSize = pageSize)
        if (range.requestCount <= 0) {
            return@withContext CameraPageResult(
                page = range.clampedPage,
                pageSize = pageSize,
                totalMatches = total,
                totalPages = range.totalPages,
                items = emptyList(),
            )
        }
        val rawPage = browse(controlUrl, startIndex = range.startIndex, count = range.requestCount)
        val effectiveTotal = rawPage.totalMatches.coerceAtLeast(total)
        val effectivePages = CameraPaging.reverseRange(effectiveTotal, range.clampedPage, pageSize).totalPages
        val sortedItems = rawPage.items.sortedByDescending { it.sortKey }
        CameraPageResult(
            page = range.clampedPage,
            pageSize = pageSize,
            totalMatches = effectiveTotal,
            totalPages = effectivePages,
            items = sortedItems,
        )
    }

    suspend fun browseAll(controlUrl: String): BrowseResult = withContext(Dispatchers.IO) {
        val byId = LinkedHashMap<String, MediaItem>()
        var startIndex = 0
        var totalMatches = 0
        var pageCount = 0
        while (pageCount < MAX_PAGES) {
            val page = browse(controlUrl, startIndex, Gx85Defaults.PAGE_SIZE)
            totalMatches = page.totalMatches.coerceAtLeast(totalMatches)
            for (item in page.items) {
                byId[item.id] = item
            }
            if (page.numberReturned <= 0 || page.items.isEmpty()) break
            startIndex += page.numberReturned
            if (totalMatches > 0 && startIndex >= totalMatches) break
            pageCount++
            delay(30)
        }
        val all = byId.values.toList()
        AppLog.d("DLNA", "browseAll items=${all.size} total=$totalMatches pages=$pageCount")
        BrowseResult(
            items = all,
            totalMatches = totalMatches.coerceAtLeast(all.size),
        )
    }

    companion object {
        // Safety cap against broken servers (1000 * 50 = 50,000 items).
        private const val MAX_PAGES = 1000
    }

    private fun buildBrowseBody(startIndex: Int, count: Int): String = buildString {
        append("<?xml version=\"1.0\" encoding=\"utf-8\"?>")
        append("<s:Envelope xmlns:s=\"http://schemas.xmlsoap.org/soap/envelope/\" ")
        append("s:encodingStyle=\"http://schemas.xmlsoap.org/soap/encoding/\">")
        append("<s:Body>")
        append("<u:Browse xmlns:u=\"urn:schemas-upnp-org:service:ContentDirectory:1\" ")
        append("xmlns:pana=\"urn:schemas-panasonic-com:pana\">")
        append("<ObjectID>0</ObjectID>")
        append("<BrowseFlag>BrowseDirectChildren</BrowseFlag>")
        append("<Filter>*</Filter>")
        append("<StartingIndex>$startIndex</StartingIndex>")
        append("<RequestedCount>$count</RequestedCount>")
        append("<SortCriteria></SortCriteria>")
        append("<pana:X_FromCP>${Gx85Defaults.FROM_CP}</pana:X_FromCP>")
        append("</u:Browse>")
        append("</s:Body>")
        append("</s:Envelope>")
    }
}
