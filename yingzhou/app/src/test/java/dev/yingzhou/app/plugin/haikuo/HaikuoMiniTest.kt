package dev.yingzhou.app.plugin.haikuo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

// 海阔小程序单独区块：规则解析/点击分发/JS 执行/选择器规格。
class HaikuoMiniTest {

    @Test fun parseJsonRule() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"测试小程序","author":"无聊","url":"https://example.com/list/fyclass/fypage",
               "class_name":"电影&电视剧","class_url":"1&2",
               "find_rule":"js:let d=[];setResult(d)",
               "search_url":"https://example.com/s/**","searchFind":"js:setResult([])",
               "detail_find_rule":"js:setResult([])"}""")!!
        assertEquals("测试小程序", rule.title)
        assertEquals("https://example.com", rule.host)
        assertEquals(listOf("电影" to "1", "电视剧" to "2"), rule.classes)
        assertTrue(rule.searchable)
    }

    @Test fun parseVarRuleAndBareJs() {
        val r1 = HaikuoRuleParser.parse(
            """var rule = {"title":"JS规则","url":"https://a.com/","一级":"js:setResult([])"};""")
        assertEquals("JS规则", r1?.title)
        val r2 = HaikuoRuleParser.parse("js:let d=[];d.push({title:'x'});setResult(d)")
        assertNotNull(r2)
        assertTrue(r2!!.findRule.startsWith("js:"))
        assertNull(HaikuoRuleParser.parse("hello world"))
        assertNull(HaikuoRuleParser.parse("""{"foo":1}"""))
    }

    @Test fun clickClassify() {
        val rule = HaikuoRule(title = "t", host = "https://example.com")
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "片", url = "video://https://cdn.example.com/a.m3u8"), rule)
            is HaikuoClick.Play)
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "片", url = "https://cdn.example.com/a.mp4?x=1"), rule)
            is HaikuoClick.Play)
        val detail = HaikuoClickRules.classify(
            HaikuoItem(title = "片", url = "/detail/1.html"), rule)
        assertTrue(detail is HaikuoClick.OpenPage)
        assertEquals("https://example.com/detail/1.html",
            (detail as HaikuoClick.OpenPage).page.url)
        val custom = HaikuoClickRules.classify(
            HaikuoItem(title = "页", url = "hiker://empty##https://example.com/x@rule=js:setResult([])"),
            rule)
        assertTrue(custom is HaikuoClick.OpenPage)
        assertEquals(HaikuoPageKind.CUSTOM, (custom as HaikuoClick.OpenPage).page.kind)
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "搜", url = "hiker://search?key=九门"), rule)
            is HaikuoClick.Search)
    }

    @Test fun expandUrlTemplate() {
        assertEquals("https://example.com/list/1/2",
            HaikuoClickRules.expandUrl("https://example.com/list/fyclass/fypage",
                "https://example.com", classId = "1", page = 2))
        assertTrue(HaikuoClickRules.expandUrl("https://example.com/s/**",
            "https://example.com", keyword = "九 门").contains("%"))
    }

    @Test fun jsPageRunsWithFetchAndVars() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"JS小程序","url":"https://example.com/",
               "find_rule":"js:let html=fetch(MY_URL);let t=parseDom(html,'h1&&Text');putVar('seen',t);let d=[];d.push({title:t,desc:getVar('seen'),url:'video://https://cdn.example.com/a.m3u8',col_type:'movie_3'});setResult(d)"}""")!!
        val vars = mutableMapOf<String, String>()
        val engine = HaikuoEngine(rule,
            fetcher = HaikuoFetcher { _, _, _, _ -> "<html><h1>你好海阔</h1></html>" },
            vars = vars)
        val items = engine.runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals(1, items.size)
        assertEquals("你好海阔", items[0].title)
        assertEquals("你好海阔", vars["seen"])
    }

    @Test fun selectorSpecRuns() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"选择器小程序","url":"https://example.com/list/fypage",
               "find_rule":".item;a&&title;img&&src;.desc&&Text;a&&href"}""")!!
        val html = """<div class="item"><a title="九门" href="/d/1.html">
            <img src="/p/1.jpg"></a><span class="desc">更新至10集</span></div>"""
        val engine = HaikuoEngine(rule,
            fetcher = HaikuoFetcher { _, _, _, _ -> html })
        val items = engine.runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals(1, items.size)
        assertEquals("九门", items[0].title)
        assertEquals("https://example.com/d/1.html", items[0].url)
        assertEquals("https://example.com/p/1.jpg", items[0].pic)
    }

    @Test fun navTabHaikuoZone() {
        assertTrue("haikuo" in dev.yingzhou.app.ui.NavTabs.ALL)
        assertEquals(dev.yingzhou.app.ui.NavTabs.Destination.ZONE_PAGE,
            dev.yingzhou.app.ui.NavTabs.destination("haikuo"))
        assertEquals("海阔", dev.yingzhou.app.ui.NavTabs.LABELS["haikuo"])
    }
}
