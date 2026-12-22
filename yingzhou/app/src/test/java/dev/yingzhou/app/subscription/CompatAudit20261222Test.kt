package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.jar.SpiderBridge
import dev.yingzhou.app.reader.legado.parseReadingJson
import dev.yingzhou.app.subscription.rule.parseRuleJson
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 优化23 兼容性线审计补漏单测（2026-12-22）：JSON5 单引号清洗、运行时响应
 * 容错、字段类型混写、相对地址、header 混写、urls/lives 字符串条目、
 * 直播 TXT 频道名逗号、书源注释尾逗号。本地无 Java 工具链，未实际执行。
 */
class CompatAudit20261222Test {

    @Test fun cleanKeepsSingleQuotedUrlAndStripsComments() {
        val cleaned = SubscriptionDocument.clean(
            "{'sites':[{'key':'a','api':'https://example.com/api',},],} // 尾注")
        val root = JSONObject(cleaned)
        assertEquals("https://example.com/api",
            root.getJSONArray("sites").getJSONObject(0).getString("api"))
    }

    @Test fun ruleJsonKeepsCommaBraceInsideString() {
        val rule = parseRuleJson("""{"分类url":"https://example.com/list,}",}""")
        assertEquals("https://example.com/list,}", rule.getString("分类url"))
        val single = parseRuleJson("{'分类url':'https://example.com/a'}")
        assertEquals("https://example.com/a", single.getString("分类url"))
    }

    @Test fun wireJsonSalvagesJsonpArrayAndStringified() {
        assertEquals(1, TvBoxJson.parseWireJson(
            """callback({"list":[{"vod_id":1,"vod_name":"甲"}]});""")
            .getJSONArray("list").length())
        assertEquals(1, TvBoxJson.parseWireJson(
            """[{"vod_id":1,"vod_name":"甲"}]""").getJSONArray("list").length())
        assertEquals(1, TvBoxJson.parseWireJson(
            "\"{\\\"list\\\":[{\\\"vod_id\\\":1,\\\"vod_name\\\":\\\"甲\\\"}]}\"")
            .getJSONArray("list").length())
        assertEquals(0, TvBoxJson.parseWireJson("null", emptyAsObject = true).length())
    }

    @Test fun wireJsonEmptyAndHtmlGiveHumanError() {
        for (bad in listOf("", "null", "<!DOCTYPE html><html><body>验证</body></html>")) {
            try {
                TvBoxJson.parseWireJson(bad)
                fail("应抛人话错误: $bad")
            } catch (error: YingzhouException) {
                assertTrue(error.message.orEmpty().isNotBlank())
            }
        }
    }

    @Test fun listFieldTypeMixingSalvaged() {
        val data = JSONObject("""{"list":[{
            "vod_id":123,"vod_name":"甲","vod_pic":["https://example.com/p.jpg"],
            "vod_year":"null","vod_area":null,
            "vod_play_from":["线路A","线路B"],
            "vod_play_url":["第1集${'$'}https://example.com/1.m3u8#第2集${'$'}https://example.com/2.m3u8",
                            "第1集${'$'}https://example.com/b1.m3u8"],
            "vod_pic_headers":{"Referer":"https://example.com/"}}]}""")
        val vod = TvBoxJson.list(data).single()
        assertEquals("123", vod.vodId)
        assertEquals("https://example.com/p.jpg", vod.vodPic)
        assertEquals("", vod.vodYear)
        assertEquals("", vod.vodArea)
        assertEquals("线路A\$\$\$线路B", vod.vodPlayFrom)
        assertTrue(vod.vodPlayUrl.contains("\$\$\$"))
        assertTrue(vod.vodPicHeaders.contains("Referer"))
    }

    @Test fun listStringifiedAndPlayUrlEpisodeArray() {
        val data = JSONObject().put("list",
            """[{"vod_id":"1","vod_name":"甲","vod_play_url":["第1集${'$'}https://example.com/1.m3u8","第2集${'$'}https://example.com/2.m3u8"]}]""")
        val vod = TvBoxJson.list(data).single()
        assertEquals("第1集\$https://example.com/1.m3u8#第2集\$https://example.com/2.m3u8",
            vod.vodPlayUrl)
    }

    @Test fun homeKeyedClassAndPageStringNumbers() {
        val home = TvBoxJson.home(JSONObject(
            """{"class":{"1":"电影","2":{"type_name":"剧集"}},"list":[]}"""))
        assertEquals(listOf("1" to "电影", "2" to "剧集"),
            home.classes.map { it.typeId to it.typeName })
        val page = TvBoxJson.page(JSONObject(
            """{"list":[],"page":"2","pagecount":"10","total":"1,234","limit":"20"}"""), 1)
        assertEquals(2, page.page)
        assertEquals(10, page.pageCount)
        assertEquals(1234, page.total)
        assertEquals(20, page.limit)
    }

    @Test fun resolveRelativeOnlyTouchesRelative() {
        val base = "https://example.com/api.php/provide/vod"
        assertEquals("https://example.com/upload/p.jpg",
            TvBoxJson.resolveRelative(base, "/upload/p.jpg"))
        assertEquals("https://cdn.example.com/p.jpg",
            TvBoxJson.resolveRelative(base, "//cdn.example.com/p.jpg"))
        assertEquals("magnet:?xt=urn:btih:abc",
            TvBoxJson.resolveRelative(base, "magnet:?xt=urn:btih:abc"))
        assertEquals("https://other.example.com/a.m3u8",
            TvBoxJson.resolveRelative(base, "https://other.example.com/a.m3u8"))
        assertEquals("", TvBoxJson.resolveRelative(base, ""))
    }

    @Test fun headersValueMixingSalvaged() {
        val fromObject = SubscriptionParser.headers(JSONObject(
            """{"User-Agent":["UA/1.0","UA/2.0"],"X-Num":42,"Referer":""}"""))
        assertEquals("UA/1.0", fromObject["User-Agent"])
        assertEquals("42", fromObject["X-Num"])
        assertEquals("", fromObject["Referer"])
        val fromArray = SubscriptionParser.headers(org.json.JSONArray(
            """[{"name":"Referer","value":"https://r.example.com/"},["Cookie","a=b"],"X-Extra: 1"]"""))
        assertEquals("https://r.example.com/", fromArray["Referer"])
        assertEquals("a=b", fromArray["Cookie"])
        assertEquals("1", fromArray["X-Extra"])
    }

    @Test fun recognizeCmsApiWithoutType() {
        assertEquals(AdapterKind.CMS_JSON,
            SubscriptionParser.recognize(-1, "https://example.com/api.php/provide/vod"))
        assertEquals(AdapterKind.CMS_JSON,
            SubscriptionParser.recognize(-1, "https://example.com/api.php"))
        assertEquals(AdapterKind.UNKNOWN,
            SubscriptionParser.recognize(9, "https://example.com/whatever"))
    }

    @Test fun urlsAndLivesStringEntriesSalvaged() {
        try {
            SubscriptionParser.parse("https://example.com/cfg.json",
                """{"urls":["https://example.com/a.json",{"name":"二线","url":"https://example.com/b.json"}]}""")
            fail("多线路应抛线路选择")
        } catch (selection: SubscriptionLineSelection) {
            assertEquals(2, selection.lines.size)
            assertEquals("https://example.com/a.json", selection.lines[0].url)
        }
        val config = SubscriptionParser.parse("https://example.com/cfg.json",
            """{"lives":["https://example.com/live.m3u"]}""")
        assertEquals(1, config.liveCount)
        assertEquals("https://example.com/live.m3u", config.sites[0].api)
    }

    @Test fun txtChannelNameWithCommaKeepsChannel() = runBlocking {
        assertEquals("CCTV-1,综合" to "https://example.com/cctv1.m3u8",
            txtNameValue("CCTV-1,综合,https://example.com/cctv1.m3u8"))
        val playlist = LivePlaylist.parse("https://example.com/live.txt",
            "央视,#genre#\nCCTV-1,综合,https://example.com/cctv1.m3u8\n")
        val vod = playlist.detail("https://example.com/cctv1.m3u8")!!
        assertEquals("CCTV-1,综合", vod.vodName)
        assertEquals("央视", vod.typeName)
    }

    @Test fun spiderResultArrayAndNullSalvaged() {
        assertEquals(1, SpiderBridge.parseResult(
            """[{"vod_id":1,"vod_name":"甲"}]""").getJSONArray("list").length())
        assertEquals(0, SpiderBridge.parseResult("null").length())
        assertEquals(0, SpiderBridge.parseResult("").length())
    }

    @Test fun bookSourceCommentsAndTrailingCommaAccepted() {
        val batch = parseReadingJson("""
            [
              // 注释行
              {"bookSourceName":"源A","bookSourceUrl":"https://example.com",
               "bookSourceType":0,"searchUrl":"https://example.com/search",},
            ]
        """.trimIndent())
        assertEquals(1, batch.rows.size)
    }
}
