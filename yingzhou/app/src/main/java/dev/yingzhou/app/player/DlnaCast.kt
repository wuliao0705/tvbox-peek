package dev.yingzhou.app.player

/**
 * DLNA 投屏纯逻辑：SSDP 发现报文、设备描述解析、AVTransport SOAP 报文构造。
 * 只实现 UPnP/DLNA 公开协议，不抄任何项目代码；网络收发由上层注入。
 */
object DlnaCast {
    const val AV_TRANSPORT = "urn:schemas-upnp-org:service:AVTransport:1"
    const val MEDIA_RENDERER = "urn:schemas-upnp-org:device:MediaRenderer:1"

    data class Device(val name: String, val controlUrl: String, val location: String)

    fun ssdpSearch(): String = buildString {
        append("M-SEARCH * HTTP/1.1\r\n")
        append("HOST: 239.255.255.250:1900\r\n")
        append("MAN: \"ssdp:discover\"\r\n")
        append("MX: 3\r\n")
        append("ST: $MEDIA_RENDERER\r\n\r\n")
    }

    /** 从 SSDP 响应头取 LOCATION。 */
    fun parseSsdpLocation(response: String): String? =
        response.lineSequence()
            .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
            ?.substringAfter(':')?.trim()?.takeIf { it.startsWith("http", ignoreCase = true) }

    /** 解析设备描述 XML：friendlyName + AVTransport controlURL（相对地址按 location 补全）。 */
    fun parseDeviceDescription(location: String, xml: String): Device? {
        val name = Regex("""<friendlyName>([^<]*)</friendlyName>""").find(xml)
            ?.groupValues?.get(1)?.trim().orEmpty()
        val serviceBlocks = Regex("""<service>(.*?)</service>""", RegexOption.DOT_MATCHES_ALL)
            .findAll(xml).map { it.groupValues[1] }
        val control = serviceBlocks.firstOrNull { it.contains(AV_TRANSPORT) }
            ?.let { Regex("""<controlURL>([^<]*)</controlURL>""").find(it)?.groupValues?.get(1)?.trim() }
            ?: return null
        val absolute = when {
            control.startsWith("http", ignoreCase = true) -> control
            control.startsWith('/') -> {
                val base = location.substringBefore("://") + "://" +
                    location.substringAfter("://").substringBefore('/')
                base + control
            }
            else -> location.substringBeforeLast('/') + "/" + control
        }
        return Device(name.ifBlank { "投屏设备" }, absolute, location)
    }

    fun soapAction(action: String): String = "\"$AV_TRANSPORT#$action\""

    fun setAvTransportUri(mediaUrl: String, title: String, mimeType: String = "video/*"): String =
        envelope(
            "SetAVTransportURI",
            "<InstanceID>0</InstanceID><CurrentURI>${escapeXml(mediaUrl)}</CurrentURI>" +
                "<CurrentURIMetaData>${escapeXml(didl(title, mediaUrl, mimeType))}</CurrentURIMetaData>",
        )

    fun play(): String = envelope("Play", "<InstanceID>0</InstanceID><Speed>1</Speed>")
    fun pause(): String = envelope("Pause", "<InstanceID>0</InstanceID>")
    fun stop(): String = envelope("Stop", "<InstanceID>0</InstanceID>")
    fun seek(seconds: Long): String =
        envelope("Seek", "<InstanceID>0</InstanceID><Unit>REL_TIME</Unit><Target>${formatTime(seconds)}</Target>")

    private fun envelope(action: String, body: String): String =
        """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:$action xmlns:u="$AV_TRANSPORT">$body</u:$action></s:Body></s:Envelope>"""

    private fun didl(title: String, url: String, mimeType: String): String =
        """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """ +
            """xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""" +
            """<item id="0" parentID="-1" restricted="1"><dc:title>${escapeXml(title)}</dc:title>""" +
            """<upnp:class>object.item.videoItem</upnp:class>""" +
            """<res protocolInfo="http-get:*:$mimeType:*">${escapeXml(url)}</res></item></DIDL-Lite>"""

    fun formatTime(seconds: Long): String {
        val safe = seconds.coerceAtLeast(0)
        return String.format(java.util.Locale.US, "%02d:%02d:%02d", safe / 3600, safe % 3600 / 60, safe % 60)
    }

    fun escapeXml(value: String): String = value
        .replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")
}
