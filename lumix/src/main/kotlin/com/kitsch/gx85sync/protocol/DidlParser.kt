package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import javax.xml.parsers.DocumentBuilderFactory

class DidlParser {
    fun parseBrowseResponse(xml: String, httpStatus: Int = 200): BrowsePage {
        val document = parseDocument(xml)
        val errorCode = findTextByLocalName(document, "errorCode")?.toIntOrNull()
        if (errorCode != null) {
            val description = findTextByLocalName(document, "errorDescription").orEmpty()
            if (errorCode == 701) {
                throw PlaybackRequiredException()
            }
            throw CameraHttpException(httpStatus, "SOAP $errorCode: $description")
        }
        val resultText = findElementByLocalName(document, "Result")?.textContent
            ?: throw CameraHttpException(httpStatus, "SOAP 响应缺少 Result")
        val numberReturned = findTextByLocalName(document, "NumberReturned")?.toIntOrNull()
        val totalMatches = findTextByLocalName(document, "TotalMatches")?.toIntOrNull()
        val updateId = findTextByLocalName(document, "UpdateID")?.toIntOrNull()
        if (resultText.isBlank()) {
            return BrowsePage(emptyList(), numberReturned ?: 0, totalMatches ?: 0, updateId)
        }
        val didl = parseDocument(resultText)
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
                    val url = res.textContent?.trim().orEmpty()
                    if (!url.startsWith("http", ignoreCase = true)) continue
                    val protocol = res.getAttribute("protocolInfo")?.takeIf { it.isNotBlank() }
                    val pn = protocol?.let {
                        PROTOCOL_PN_REGEX.find(it)?.groupValues?.getOrNull(1)?.uppercase()
                    }
                    val candidate = ResourceCandidate(url, protocol, pn, res.getAttribute("size").toLongOrNull()?.takeIf { it > 0 })
                    if (fallback == null) fallback = candidate
                    when {
                        pn == "CAM_TN" -> if (thumbnail == null) thumbnail = candidate
                        pn == "CAM_LRGTN" -> if (largeThumbnail == null) largeThumbnail = candidate
                        else -> {
                            val isRw2 = url.substringBefore('?').substringBefore('#')
                                .lowercase()
                                .endsWith(".rw2")
                            if ((pn == "CAM_RAW" || isRw2) && pn != "UNKNOWN_DATA") {
                                if (raw == null || rank(pn) > rank(raw.pn)) {
                                    raw = candidate
                                }
                            }
                            if (original == null || rank(pn) > rank(original.pn)) {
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
                        capturedAtMillis = childText(item, "date")?.let { date ->
                            runCatching { java.time.OffsetDateTime.parse(date).toInstant().toEpochMilli() }
                                .getOrNull() ?: parseCameraDateTime(date)
                        },
                        protocolInfo = chosen.pn?.takeIf { it != "UNKNOWN_DATA" &&
                            chosen.url.substringBefore('?').lowercase().let { path -> path.endsWith(".jpg") || path.endsWith(".jpeg") }
                            && it !in setOf("CAM_TN","CAM_LRGTN") },
                        fileSizes = buildMap {
                            chosen.size?.let { put(DownloadFileType.JPG, it) }
                            raw?.size?.let { put(DownloadFileType.RW2, it) }
                        },
                        url = chosen.url,
                        upnpClass = upnpClass,
                        thumbnailUrl = thumbnail?.url ?: largeThumbnail?.url,
                        largeThumbnailUrl = largeThumbnail?.url,
                        rawUrl = raw?.url,
                        rawProtocolInfo = raw?.pn?.takeIf { raw.url.substringBefore('?').endsWith(".rw2", true) },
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
        val protocolInfo: String?,
        val pn: String?,
        val size: Long?,
    )

    companion object {
        private val PROTOCOL_PN_REGEX =
            Regex("PANASONIC\\.COM_PN=([^;]+)", RegexOption.IGNORE_CASE)
    }
}
