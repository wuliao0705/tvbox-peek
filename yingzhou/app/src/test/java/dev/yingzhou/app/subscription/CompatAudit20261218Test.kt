package dev.yingzhou.app.subscription

import dev.yingzhou.app.convenience.SmartImport
import dev.yingzhou.app.convenience.SmartKind
import dev.yingzhou.app.data.PlayUrlParser
import dev.yingzhou.app.music.LxProtocol
import dev.yingzhou.app.music.MusicImportCheck
import dev.yingzhou.app.music.MusicPluginKind
import dev.yingzhou.app.music.MusicPluginParser
import dev.yingzhou.app.push.PushMode
import dev.yingzhou.app.push.PushPayloadCodec
import dev.yingzhou.app.push.PushRecognizer
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import java.util.Base64

/** 2026-12-18 兼容性审计回归：识别漏判/解析丢弃/空结果冒充。无 JDK 环境未实际执行。 */
class CompatAudit20261218Test {

    @Test fun smartImportCatDrpyLiveNotMusic() {
        assertEquals(SmartKind.INTERFACE,
            SmartImport.recognize("https://example.com/cat/index.js").first().kind)
        assertEquals(SmartKind.INTERFACE,
            SmartImport.recognize("https://example.com/cat/index.js.md5").first().kind)
        assertEquals(SmartKind.INTERFACE,
            SmartImport.recognize("https://example.com/lib/drpy2.min.js").first().kind)
        assertEquals(SmartKind.INTERFACE,
            SmartImport.recognize("https://example.com/spider/a.py").first().kind)
        assertEquals(SmartKind.LIVE_SOURCE,
            SmartImport.recognize("https://example.com/live.txt").first().kind)
        assertEquals(SmartKind.LIVE_SOURCE,
            SmartImport.recognize("https://example.com/epg.xml.gz").first().kind)
        // 真音源链接仍是音源。
        assertEquals(SmartKind.MUSIC_LINK,
            SmartImport.recognize("https://example.com/lx-source.js").first().kind)
        assertEquals(SmartKind.MUSIC_SCRIPT, SmartImport.recognize(
            "/**\n * @name: 混淆音源\n */\nconst {on} = globalThis.lx; on('request', () => {})")
            .first().kind)
    }

    @Test fun recognizeTrustsExplicitCmsTypeAndBareClass() {
        assertEquals(AdapterKind.CMS_JSON,
            SubscriptionParser.recognize(1, "https://drpy.example.com/api.php/provide/vod"))
        assertEquals(AdapterKind.CMS_XML,
            SubscriptionParser.recognize(0, "https://example.com/drpy/xml.php"))
        assertEquals(AdapterKind.CATVOD, SubscriptionParser.recognize(3, "mySpider"))
        val config = SubscriptionParser.parse("https://example.com/cfg.json", """
            {"spider":"https://example.com/s.jar","sites":[
              {"key":"a","name":"小写类名","type":3,"api":"mySpider"},
              {"key":"b","name":"裸相对ext","type":3,"api":"csp_X","ext":"lib/x.json"}
            ]}
        """.trimIndent())
        assertEquals("mySpider", config.sites[0].api)
        assertEquals(AdapterKind.CATVOD, config.sites[0].kind)
        assertEquals("https://example.com/lib/x.json", config.sites[1].extend)
    }

    @Test fun headerRawStringAndArrayParse() {
        val raw = SubscriptionParser.headers("User-Agent: UA-X\r\nReferer: https://host/")
        assertEquals("UA-X", raw["User-Agent"])
        assertEquals("https://host/", raw["Referer"])
        val array = SubscriptionParser.headers(
            org.json.JSONArray().put("User-Agent: UA-Y"))
        assertEquals("UA-Y", array["User-Agent"])
        val player = TvBoxJson.player(JSONObject(
            """{"url":{"url":"https://example.com/v.m3u8"},"header":"User-Agent: UA-Z"}"""))
        assertEquals("https://example.com/v.m3u8", player.url)
        assertEquals("UA-Z", player.header["User-Agent"])
        assertEquals("https://example.com/a.m3u8",
            PlayerResultRules.playUrl(JSONObject("""{"urls":[{"url":"https://example.com/a.m3u8"}]}""")))
    }

    @Test fun configWrappersSalvaged() {
        val jsonp = SubscriptionParser.parse("https://example.com/cfg.json",
            """callback({"sites":[{"key":"a","name":"CMS","type":1,"api":"https://example.com/api.php"}]});""")
        assertEquals(1, jsonp.sites.size)
        val keyed = SubscriptionParser.parse("https://example.com/cfg.json",
            """{"sites":{"a":{"name":"CMS","type":1,"api":"https://example.com/api.php"}}}""")
        assertEquals("a", keyed.sites.single().key)
        val inner = Base64.getEncoder().encodeToString(
            """{"sites":[{"key":"a","name":"CMS","type":1,"api":"https://example.com/api.php"}]}"""
                .toByteArray())
        val enveloped = SubscriptionParser.parse("https://example.com/cfg.json",
            """{"code":0,"data":"$inner"}""")
        assertEquals(1, enveloped.sites.size)
        try {
            SubscriptionParser.parse("https://example.com/cfg.json", """{"sites":[]}""")
            fail("空 sites 应明确报错")
        } catch (e: Exception) {
            assertTrue(e.message.orEmpty().contains("没有站点"))
        }
    }

    @Test fun scriptAndPlaylistContentRecognizedWithoutExtension() {
        val py = SubscriptionParser.parse("https://example.com/spider",
            "from base.spider import Spider\nclass My(Spider):\n    def homeContent(self, filter): pass")
        assertEquals(AdapterKind.REMOTE_PYTHON, py.sites.single().kind)
        val js = SubscriptionParser.parse("https://example.com/rule",
            "var rule = {title:'x', host:'https://example.com'}")
        assertEquals(AdapterKind.JAVASCRIPT, js.sites.single().kind)
        val live = SubscriptionParser.parse("https://example.com/channels",
            "https://example.com/a.m3u8\nhttps://example.com/b.m3u8")
        assertEquals(AdapterKind.LIVE_TXT, live.sites.single().kind)
        val single = SubscriptionParser.parse("https://example.com/cfg.json",
            """{"name":"直播","type":99,"url":"https://example.com/live.m3u"}""")
        assertEquals(AdapterKind.LIVE_M3U, single.sites.single().kind)
        // base64 封装的 py 脚本正文能解开，不再判加密配置。
        val encoded = Base64.getEncoder().encodeToString(
            ("from base.spider import Spider\nclass My(Spider):\n" +
                "    def homeContent(self, filter): return {}  # padding padding").toByteArray())
        assertTrue(SubscriptionCodec.unwrap(encoded).contains("class My"))
    }

    @Test fun liveTxtMultiUrlUdpAndExtgrp() = runBlocking {
        val txt = """
            央视,#genre#
            CCTV1,https://example.com/a.m3u8#https://example.com/b.m3u8
            组播,udp://@239.0.0.1:1234
        """.trimIndent()
        val playlist = LivePlaylist.parse("https://example.com/live.txt", txt)
        assertEquals(3, playlist.channelCount)
        assertTrue(playlist.player("udp://@239.0.0.1:1234", emptyMap()) != null)
        val m3u = """
            #EXTM3U
            #EXTGRP:央视
            #EXTINF:-1,CCTV1
            https://example.com/a.m3u8
        """.trimIndent()
        val grouped = LivePlaylist.parse("https://example.com/live.m3u", m3u)
        assertEquals(setOf("央视"), grouped.groupCounts().keys)
    }

    @Test fun epgAttrOrderQuotesCdataAndShortTime() {
        val xml = """
            <tv>
              <channel id='c1'><display-name><![CDATA[CCTV1]]></display-name></channel>
              <programme channel="c1" stop="202612181300 +0800" start="202612181200 +0800">
                <title><![CDATA[新闻联播]]></title><desc>晚间 &#65;</desc>
              </programme>
            </tv>
        """.trimIndent()
        val guide = EpgGuide.parse(xml)
        assertEquals(1, guide.programmeCount)
        val programme = guide.programmesFor("c1", "CCTV1").single()
        assertEquals("新闻联播", programme.title)
        assertEquals("晚间 A", programme.description)
    }

    @Test fun catMd5SumBodyAndQueryKept() {
        val bundle = CatNodeSource.bundleOf(
            "https://example.com/cat/index.js.md5?token=1",
            "d41d8cd98f00b204e9800998ecf8427e  index.js")
        assertEquals("d41d8cd98f00b204e9800998ecf8427e", bundle?.expectedMd5)
        assertEquals("https://example.com/cat/index.js?token=1", bundle?.jsUrl)
    }

    @Test fun cmsXmlCommentHeadAndWrapper() {
        val xml = """<!-- c --><rss><data><list page="1" pagecount="1">
            <video><id>1</id><name>片</name></video></list></data></rss>"""
        assertTrue(CmsXml.looksLikeXml(xml.toByteArray()))
        assertEquals(1, CmsXml.toJson(xml.toByteArray()).getJSONArray("list").length())
        val keyed = TvBoxJson.list(JSONObject(
            """{"list":{"1":{"vod_id":"1","vod_name":"片"}}}"""))
        assertEquals(1, keyed.size)
    }

    @Test fun playUrlNameWithDollar() {
        val groups = PlayUrlParser.parse("线路", "第1集\$上\$https://example.com/v.m3u8")
        val episode = groups.single().episodes.single()
        assertEquals("第1集\$上", episode.name)
        assertEquals("https://example.com/v.m3u8", episode.url)
    }

    @Test fun pushRecognizeInterfaceAndHeaderRaw() {
        assertEquals(PushMode.INTERFACE,
            PushRecognizer.recognize("https://example.com/cat/index.js.md5")?.mode)
        assertEquals(PushMode.INTERFACE,
            PushRecognizer.recognize("https://example.com/a.py")?.mode)
        assertEquals(PushMode.INTERFACE,
            PushRecognizer.recognize("https://example.com/live.txt")?.mode)
        val payload = PushPayloadCodec.decode(
            """{"url":[{"url":"https://example.com/v.m3u8"}],"header":"User-Agent: UA-P"}""")
        assertEquals("https://example.com/v.m3u8", payload.url)
        assertEquals("UA-P", payload.headers["User-Agent"])
    }

    @Test fun lxObjectQualitysAndColonName() {
        val caps = LxProtocol.parseInitedSources(
            """{"sources":{"kw":{"actions":{"musicUrl":true},"qualitys":{"128k":{},"320k":{}}}}}""")
        assertEquals(listOf("128k", "320k"), caps.getValue("kw").qualitys)
        assertTrue(caps.getValue("kw").supports("musicUrl"))
        val meta = MusicPluginParser.parse(
            "/**\n * @name: 测试音源\n * @author: 无聊\n */\nlx.on('request', () => {})")
        assertEquals(MusicPluginKind.LX_SCRIPT, meta.kind)
        assertEquals("测试音源", meta.name)
        val free = MusicPluginParser.parse(
            "module.exports = { platform: `测试平台`, search() {} }")
        assertEquals("测试平台", free.name)
        assertEquals("lx.on('request', () => {})",
            MusicImportCheck.normalize("~~~js\nlx.on('request', () => {})\n~~~"))
    }
}
