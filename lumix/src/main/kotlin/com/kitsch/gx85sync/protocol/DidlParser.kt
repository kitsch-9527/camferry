package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import javax.xml.parsers.DocumentBuilderFactory

class DidlParser {
    fun parseBrowseResponse(xml: String, httpStatus: Int = 200, cameraHost: String? = null): BrowsePage {
        val document = parseDocument(xml)
        val errorCode = findTextByLocalName(document, "errorCode")?.toIntOrNull()
        if (errorCode != null) {
            val description = findTextByLocalName(document, "errorDescription").orEmpty()
            if (errorCode == 701) {
                throw PlaybackRequiredException()
            }
            throw CameraHttpException(httpStatus, "SOAP $errorCode: $description")
        }
        val result = findElementByLocalName(document, "Result")
            ?: throw CameraHttpException(httpStatus, "SOAP 响应缺少 Result")
        val resultText = result.textContent.orEmpty()
        val nested = result.getElementsByTagNameNS("*", "DIDL-Lite").item(0) as? Element
        val numberReturned = findTextByLocalName(document, "NumberReturned")?.toIntOrNull()
        val totalMatches = findTextByLocalName(document, "TotalMatches")?.toIntOrNull()
        val updateId = findTextByLocalName(document, "UpdateID")?.toIntOrNull()
        if (nested == null && resultText.isBlank()) {
            return BrowsePage(emptyList(), numberReturned ?: 0, totalMatches ?: 0, updateId)
        }
        val didl = nested ?: parseDocument(resultText).documentElement
        val base = cameraHost?.let { "http://$it:50001/".toHttpUrl() }
        val itemNodes = didl.getElementsByTagNameNS("*", "item")
        val items = buildList {
            for (index in 0 until itemNodes.length) {
                val item = itemNodes.item(index) as? Element ?: continue
                val id = item.getAttribute("id")?.trim().orEmpty()
                if (id.isEmpty()) continue
                val title = childText(item, "title")?.takeIf { it.isNotBlank() } ?: id
                val upnpClass = childText(item, "class") ?: classAttribute(item)
                val resources = item.getElementsByTagNameNS("*", "res")
                var original: ResourceCandidate? = null
                var raw: ResourceCandidate? = null
                var thumbnail: ResourceCandidate? = null
                var largeThumbnail: ResourceCandidate? = null
                var fallback: ResourceCandidate? = null
                for (resIndex in 0 until resources.length) {
                    val res = resources.item(resIndex) as? Element ?: continue
                    val resource = res.textContent?.trim()?.takeIf { it.isNotEmpty() } ?: continue
                    val parsed = resource.toHttpUrlOrNull() ?: base?.resolve(resource) ?: continue
                    if (parsed.scheme != "http" || parsed.username.isNotEmpty() || parsed.password.isNotEmpty() ||
                        (base != null && parsed.host != base.host)) continue
                    val url = parsed.toString()
                    val protocol = res.getAttribute("protocolInfo")
                    val name = parsed.pathSegments.last().uppercase()
                    val profile = PROTOCOL_PN_REGEX.find(protocol)?.groupValues?.get(1)?.trim()?.uppercase()
                    val pn = when {
                        profile == "UNKNOWN_DATA" -> profile
                        profile == "CAM_TN" || profile == "CAM_LRGTN" -> profile
                        name.matches(THUMB) || protocol.contains("DLNA.ORG_PN=JPEG_TN", true) -> "CAM_TN"
                        name.matches(LARGE) -> "CAM_LRGTN"
                        profile != null -> profile
                        name.endsWith(".RW2") -> "CAM_RAW"
                        name.matches(ORIGINAL) -> "CAM_ORG"
                        else -> null
                    }
                    val candidate = ResourceCandidate(url, pn, res.getAttribute("size").toLongOrNull()?.takeIf { it > 0 })
                    if (fallback == null) fallback = candidate
                    when {
                        pn == "CAM_TN" -> if (thumbnail == null) thumbnail = candidate
                        pn == "CAM_LRGTN" -> if (largeThumbnail == null) largeThumbnail = candidate
                        else -> {
                            val isRw2 = name.endsWith(".RW2")
                            if (isRw2 && pn != "UNKNOWN_DATA") {
                                if (raw == null || rank(pn) > rank(raw.pn)) {
                                    raw = candidate
                                }
                            }
                            if ((name.endsWith(".JPG") || name.endsWith(".JPEG")) &&
                                (original == null || rank(pn) > rank(original.pn))) {
                                original = candidate
                            }
                        }
                    }
                }
                val chosen = original ?: raw ?: thumbnail ?: largeThumbnail ?: fallback ?: continue
                add(
                    MediaItem(
                        id = id,
                        title = title,
                        capturedAtMillis = (childText(item, "date") ?: childText(item, "creationDate")
                            ?: childText(item, "originalDate"))?.let { date ->
                            runCatching { java.time.OffsetDateTime.parse(date).toInstant().toEpochMilli() }
                                .getOrNull() ?: parseCameraDateTime(date)
                        },
                        protocolInfo = chosen.pn?.takeIf { it != "UNKNOWN_DATA" &&
                            chosen.url.substringBefore('?').lowercase().let { path -> path.endsWith(".jpg") || path.endsWith(".jpeg") }
                            && it !in setOf("CAM_TN","CAM_LRGTN") },
                        fileSizes = buildMap {
                            original?.size?.let { put(DownloadFileType.JPG, it) }
                            raw?.size?.let { put(DownloadFileType.RW2, it) }
                        },
                        url = chosen.url,
                        upnpClass = upnpClass,
                        thumbnailUrl = thumbnail?.url ?: largeThumbnail?.url
                            ?: chosen.url.takeIf { chosen.pn != "UNKNOWN_DATA" }?.let(::derivedThumbnail),
                        largeThumbnailUrl = largeThumbnail?.url,
                        rawUrl = raw?.url,
                        rawProtocolInfo = raw?.pn?.takeIf { raw.url.substringBefore('?').substringBefore('#').endsWith(".rw2", true) },
                    ),
                )
            }
        }
        AppLog.d(
            "DIDL",
            "page items=${items.size} numberReturned=$numberReturned total=$totalMatches update=$updateId",
        )
        return BrowsePage(
            items = items,
            numberReturned = numberReturned ?: items.size,
            totalMatches = totalMatches ?: items.size,
            updateId = updateId,
        )
    }

    private fun derivedThumbnail(resource: String): String? {
        val url = resource.toHttpUrl()
        val name = url.pathSegments.last()
        if (!name.matches(CAMERA_PHOTO)) return null
        val thumb = "DT" + name.substring(2).substringBefore('.') + ".JPG"
        return url.newBuilder().setPathSegment(url.pathSegments.lastIndex, thumb).build().toString()
    }

    private fun classAttribute(item: Element): String? {
        val nodes = item.getElementsByTagNameNS("*", "class")
        for (index in 0 until nodes.length) {
            val element = nodes.item(index) as? Element ?: continue
            val name = element.getAttribute("name")
            if (name.isNotBlank()) return name
        }
        return null
    }

    private fun parseDocument(xml: String): Document {
        require(!xml.contains("<!DOCTYPE", ignoreCase = true)) { "相册 XML 不支持 DTD" }
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
            isExpandEntityReferences = false
        }
        return factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
    }

    private fun findElementByLocalName(document: Document, localName: String): Element? {
        val nodes = document.getElementsByTagNameNS("*", localName)
        return nodes.item(0) as? Element
    }

    private fun findTextByLocalName(document: Document, localName: String): String? {
        return findElementByLocalName(document, localName)?.textContent?.trim()
            ?.takeIf { it.isNotEmpty() }
    }

    private fun childText(parent: Element, localName: String): String? {
        val children = parent.childNodes
        for (index in 0 until children.length) {
            val node: Node = children.item(index)
            if (node is Element && node.localName?.equals(localName, ignoreCase = true) == true) {
                return node.textContent?.trim()?.takeIf { it.isNotEmpty() }
            }
        }
        return null
    }

    private fun rank(pn: String?): Int = when (pn) {
        "CAM_ORG" -> 100
        "CAM_RAW_JPG" -> 90
        "CAM_HSP_RAW_JPG" -> 85
        "CAM_HSP_JPG" -> 80
        "CAM_MPO_JPG" -> 70
        "CAM_RAW" -> 60
        "UNKNOWN_DATA" -> 10
        null -> 20
        else -> 50
    }

    private data class ResourceCandidate(
        val url: String,
        val pn: String?,
        val size: Long?,
    )

    companion object {
        private val CAMERA_PHOTO = Regex("DO[0-9]+[.](?:JPE?G|RW2)", RegexOption.IGNORE_CASE)
        private val THUMB = Regex("DT[0-9]+[.]JPE?G")
        private val LARGE = Regex("DL[0-9]+[.]JPE?G")
        private val ORIGINAL = Regex("DO[0-9]+[.]JPE?G")
        private val PROTOCOL_PN_REGEX =
            Regex("PANASONIC\\.COM_PN=([^;]+)", RegexOption.IGNORE_CASE)
    }
}
