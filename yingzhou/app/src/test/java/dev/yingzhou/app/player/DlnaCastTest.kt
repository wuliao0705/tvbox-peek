package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class DlnaCastTest {
    @Test fun ssdp() {
        assertTrue(DlnaCast.ssdpSearch().contains("M-SEARCH"))
        val response = "HTTP/1.1 200 OK\r\nLOCATION: http://192.168.1.5:8080/desc.xml\r\nST: x\r\n"
        assertEquals("http://192.168.1.5:8080/desc.xml", DlnaCast.parseSsdpLocation(response))
        assertNull(DlnaCast.parseSsdpLocation("HTTP/1.1 200 OK\r\n"))
    }

    @Test fun deviceDescription() {
        val xml = """
            <root><device><friendlyName>客厅电视</friendlyName><serviceList>
            <service><serviceType>urn:schemas-upnp-org:service:AVTransport:1</serviceType>
            <controlURL>/upnp/control/avtransport</controlURL></service>
            </serviceList></device></root>
        """.trimIndent()
        val device = DlnaCast.parseDeviceDescription("http://192.168.1.5:8080/desc.xml", xml)
        assertEquals("客厅电视", device?.name)
        assertEquals("http://192.168.1.5:8080/upnp/control/avtransport", device?.controlUrl)
        assertNull(DlnaCast.parseDeviceDescription("http://x/d.xml", "<root/>"))
    }

    @Test fun soapEscapes() {
        val body = DlnaCast.setAvTransportUri("http://a/b.m3u8?x=1&y=2", "片<名>")
        assertTrue(body.contains("SetAVTransportURI"))
        assertTrue(body.contains("x=1&amp;y=2"))
        assertTrue(DlnaCast.seek(3661).contains("01:01:01"))
        assertEquals("\"urn:schemas-upnp-org:service:AVTransport:1#Play\"", DlnaCast.soapAction("Play"))
    }

    @Test fun cachePolicy() {
        val entries = listOf(
            DownloadCachePolicy.Entry("old", 600, 1),
            DownloadCachePolicy.Entry("pin", 600, 0, pinned = true),
            DownloadCachePolicy.Entry("new", 600, 9),
        )
        assertEquals(listOf("old"), DownloadCachePolicy.evictions(entries, quotaBytes = 1500))
        assertEquals(emptyList<String>(), DownloadCachePolicy.evictions(entries, quotaBytes = 5000))
        assertEquals(
            DownloadCachePolicy.Decision.WAIT_WIFI,
            DownloadCachePolicy.shouldDownload(onWifi = false, wifiOnly = true, bytes = 1),
        )
        assertEquals(239 to 100, DownloadCachePolicy.pipAspect(4000, 1000))
        assertEquals(16 to 9, DownloadCachePolicy.pipAspect(0, 0))
    }
}
