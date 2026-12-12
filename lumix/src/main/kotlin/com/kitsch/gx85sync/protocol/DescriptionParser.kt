package com.kitsch.gx85sync.protocol

import com.kitsch.gx85sync.core.AppLog
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.net.URI
import javax.xml.parsers.DocumentBuilderFactory

class DescriptionParser {
    fun parse(xml: String, descriptionUrl: String): CameraInfo {
        val document = parseDocument(xml)
        val device = document.getElementsByTagNameNS("*", "device").item(0) as? Element
            ?: throw CameraNotFoundException("描述 XML 没有 device 节点")
        val manufacturer = childText(device, "manufacturer")
        if (manufacturer != null &&
            !manufacturer.contains("panasonic", ignoreCase = true) &&
            !manufacturer.contains("leica", ignoreCase = true)
        ) {
            throw NotLumixException("不是 LUMIX/Leica 相机: manufacturer=$manufacturer")
        }
        val serviceElements = device.getElementsByTagNameNS("*", "service")
        var cdsControl: String? = null
        for (index in 0 until serviceElements.length) {
            val service = serviceElements.item(index) as? Element ?: continue
            val serviceType = childText(service, "serviceType").orEmpty()
            if (serviceType.contains("ContentDirectory", ignoreCase = true)) {
                cdsControl = childText(service, "controlURL")
                if (cdsControl != null) break
            }
        }
        val host = runCatching { URI(descriptionUrl).host }.getOrNull()
            ?: Gx85Defaults.CAMERA_IP
        val cdsControlUrl = resolveUrl(
            descriptionUrl,
            cdsControl ?: Gx85Defaults.CDS_PATH,
        ) ?: "http://$host:${Gx85Defaults.DLNA_PORT}${Gx85Defaults.CDS_PATH}"
        val info = CameraInfo(
            descriptionUrl = descriptionUrl,
            cdsControlUrl = cdsControlUrl,
            host = host,
            friendlyName = childText(device, "friendlyName"),
            modelName = childText(device, "modelName"),
            modelNumber = childText(device, "modelNumber"),
            manufacturer = manufacturer,
            firmware = childText(device, "X_FirmVersion"),
            camCategory = childText(device, "X_CamCategory"),
            udn = childText(device, "UDN"),
        )
        AppLog.d(
            "Description",
            "model=${info.modelNumber ?: info.modelName} friendly=${info.friendlyName} " +
                "fw=${info.firmware} category=${info.camCategory} cds=${info.cdsControlUrl}",
        )
        return info
    }

    private fun parseDocument(xml: String): Document {
        val factory = DocumentBuilderFactory.newInstance().apply {
            isNamespaceAware = true
        }
        return factory.newDocumentBuilder()
            .parse(ByteArrayInputStream(xml.toByteArray(Charsets.UTF_8)))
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

    private fun resolveUrl(base: String, reference: String): String? =
        runCatching { URI(base).resolve(reference).toString() }.getOrNull()
}
