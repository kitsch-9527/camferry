package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import com.kitsch.gx85sync.net.Http
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.RequestBody.Companion.toRequestBody

class DlnaClient(
    private val http: OkHttpClient,
    private val didlParser: DidlParser = DidlParser(),
) {
    internal var access: CameraAccess? = null

    private var preferred: Pair<String, String>? = null
    private var cameraHost: String? = null
    internal fun reset(host: String) {
        preferred = null
        cameraHost = host
    }

    // Optional on older cameras. Issue once after approval, never during an idle probe.
    internal fun announce(controlUrl: String) {
        val url = controlUrl.toHttpUrl()
        require(url.host == cameraHost && url.scheme == "http")
        val service = "urn:schemas-upnp-org:service:ConnectionManager:1"
        val body = """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/">
            <s:Body><u:GetProtocolInfo xmlns:u="$service"/></s:Body></s:Envelope>"""
        val request = Request.Builder().url(checkNotNull(url.resolve("CM_control")))
            .header("User-Agent", Http.UA_BROWSE)
            .header("X-AV-Client-Info", "DLNADOC/1.50")
            .header("SOAPAction", "\"$service#GetProtocolInfo\"")
            .post(body.toRequestBody("text/xml; charset=utf-8".toMediaType())).build()
        try {
            http.cameraCall(request, access).execute().use { it.body.close() }
        } catch (_: java.io.IOException) {
            // Unsupported ConnectionManager services do not rule out ContentDirectory.
        }
    }

    suspend fun browse(
        controlUrl: String,
        startIndex: Int,
        count: Int,
    ): BrowsePage {
        val primary = preferred?.takeIf { it.first == controlUrl }?.second ?: controlUrl
        try {
            return requestPage(primary, startIndex, count)
        } catch (error: CameraHttpException) {
            if (error.statusCode != 404) throw error
            val url = primary.toHttpUrl()
            val alternate = when (url.encodedPath) {
                "/Server0/CDS_control" -> "/Lumix/Server0/CDS_control"
                "/Lumix/Server0/CDS_control" -> "/Server0/CDS_control"
                else -> throw error
            }
            val fallback = url.newBuilder().encodedPath(alternate).build().toString()
            return requestPage(fallback, startIndex, count).also { preferred = controlUrl to fallback }
        }
    }

    // Retry only the rejected window. Replaying a long scan from zero can
    // repeatedly consume the camera's three-page grant at the same offset.
    private suspend fun window(
        url: String, start: Int, count: Int, renew: (suspend () -> Unit)?,
    ): BrowsePage = try {
        browse(url, start, count)
    } catch (error: CameraHttpException) {
        if (error.statusCode != 403 || renew == null) throw error
        renew()
        browse(url, start, count)
    }

    private suspend fun requestPage(
        controlUrl: String,
        startIndex: Int,
        count: Int,
    ): BrowsePage = withContext(Dispatchers.IO) {
        val body = buildBrowseBody(startIndex, count)
        val request = Request.Builder()
            .url(controlUrl)
            .header("Accept", "*/*")
            .header("X-AV-Client-Info", "DLNADOC/1.50")
            .header("X-FromCP", Gx85Defaults.FROM_CP)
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
            if (response.code in setOf(403, 404)) throw CameraHttpException(response.code, "Browse HTTP ${response.code}")
            val hasFault = text.contains("Fault", ignoreCase = true) ||
                text.contains("UPnPError", ignoreCase = true)
            if (response.code != 200 && !hasFault) {
                throw CameraHttpException(response.code, "Browse HTTP ${response.code}")
            }
            didlParser.parseBrowseResponse(text, response.code, cameraHost)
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
        minimumTotal: Int = 0,
        renew: (suspend () -> Unit)? = null,
    ): CameraPageResult = withContext(Dispatchers.IO) {
        val reported = knownTotal ?: window(controlUrl, 0, 1, renew).let { maxOf(it.totalMatches, it.numberReturned) }
        val total = maxOf(reported, minimumTotal)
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
        val items = linkedMapOf<String, MediaItem>()
        var effectiveTotal = total
        var consumed = 0
        while (consumed < range.requestCount) {
            val remaining = range.requestCount - consumed
            val requested = minOf(remaining, Gx85Defaults.PAGE_SIZE)
            val start = range.startIndex + consumed
            val chunk = window(controlUrl, start, requested, renew)
            effectiveTotal = maxOf(effectiveTotal, chunk.totalMatches)
            val before = items.size
            val oversized = maxOf(chunk.numberReturned, chunk.items.size) > requested
            if (oversized && start + requested == total && total > requested) {
                // Oversized Sync tail responses can repeat older items. Re-read
                // the final full window and retain only the requested newest rows.
                val width = minOf(total, Gx85Defaults.PAGE_SIZE)
                val tail = window(controlUrl, total - width, width, renew)
                (tail.items + chunk.items).distinctBy { it.id }.sortedByDescending { it.sortKey }
                    .take(requested).forEach { items[it.id] = it }
            } else {
                chunk.items.take(requested).forEach { items[it.id] = it }
            }
            if (chunk.numberReturned <= 0 || (chunk.items.isNotEmpty() && items.size == before)) break
            consumed += chunk.numberReturned.coerceAtMost(remaining)
        }
        val effectivePages = CameraPaging.reverseRange(effectiveTotal, range.clampedPage, pageSize).totalPages
        val sortedItems = items.values.sortedByDescending { it.sortKey }
        CameraPageResult(
            page = range.clampedPage,
            pageSize = pageSize,
            totalMatches = effectiveTotal,
            totalPages = effectivePages,
            items = sortedItems,
        )
    }

    suspend fun browseAll(controlUrl: String, renew: (suspend () -> Unit)? = null): BrowseResult = withContext(Dispatchers.IO) {
        val byId = LinkedHashMap<String, MediaItem>()
        var startIndex = 0
        var totalMatches = 0
        var pageCount = 0
        while (pageCount < MAX_PAGES) {
            val page = window(controlUrl, startIndex, Gx85Defaults.PAGE_SIZE, renew)
            totalMatches = page.totalMatches.coerceAtLeast(totalMatches)
            val before = byId.size
            for (item in page.items) {
                byId[item.id] = item
            }
            if (page.numberReturned <= 0 || byId.size == before) break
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
