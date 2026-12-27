package dev.yingzhou.app.subscription

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MultiFormatSourceTest {
    @Test fun embyConfigRecognized() {
        val cfg = SubscriptionParser.parse("https://example.com/emby.json",
            """{"type":"emby","name":"家里","server":"http://192.168.1.2:8096","apiKey":"k"}""")
        assertEquals(AdapterKind.EMBY, cfg.sites[0].kind)
        assertTrue(cfg.sites[0].runtimeSupported)
    }
    @Test fun embySystemInfoRecognized() {
        val cfg = SubscriptionParser.parse("http://192.168.1.2:8096/emby/System/Info",
            """{"ServerName":"NAS","Version":"4.8","Id":"abc"}""")
        assertEquals(AdapterKind.EMBY, cfg.sites[0].kind)
    }
    @Test fun idjAndRexNotMisreadAsDrpy() {
        val idj = SubscriptionParser.parse("https://example.com/a.idjplugin",
            "// idj1 manifest type shortdrama")
        assertEquals(AdapterKind.IDJ_PLUGIN, idj.sites[0].kind)
        assertFalse(idj.sites[0].runtimeSupported)
        val rex = SubscriptionParser.parse("https://example.com/a.js",
            "/* WidgetMetadata { id: 'x' } */")
        assertEquals(AdapterKind.REX_WIDGET, rex.sites[0].kind)
        assertFalse(rex.sites[0].runtimeSupported)
    }
    @Test fun embyItemsAndEpisodesParse() {
        val base = EmbyRules.baseOf("http://h:8096")
        assertEquals("http://h:8096/emby", base)
        val vods = EmbyRules.parseItems(JSONObject(
            """{"Items":[{"Id":"1","Name":"片","Type":"Movie","ProductionYear":2024,"ImageTags":{"Primary":"t"}}]}"""),
            base, "k")
        assertEquals("片", vods[0].vodName)
        assertTrue(vods[0].vodPic.contains("api_key=k"))
        val (from, urls) = EmbyRules.episodes(JSONObject(
            """{"Items":[{"Id":"9","Name":"第1集"}]}"""), base, "k")
        assertEquals("Emby", from)
        assertTrue(urls.contains("/Videos/9/stream"))
    }
}
