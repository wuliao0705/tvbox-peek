package dev.yingzhou.app.plugin.haikuo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

// 海阔区块全面审查补漏（2026-12-26 夜）：相对链/分类全链/函数型规则/
// 口令合集/播放协议/宿主函数/扫描误杀。
class HaikuoAudit20261226Test {

    @Test fun relativeItemUrlResolvesAgainstPageNotHost() {
        val rule = HaikuoRule(title = "t", host = "https://example.com",
            url = "https://example.com/list/1",
            findRule = "js:setResult([{title:'片',url:'detail/9.html'}])")
        val items = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
            .runPage(HaikuoPage(HaikuoPageKind.HOME, "t"))
        assertEquals("https://example.com/list/1", items[0].baseUrl)
        val click = HaikuoClickRules.classify(items[0], rule)
        assertEquals("https://example.com/list/detail/9.html",
            (click as HaikuoClick.OpenPage).page.url)
    }

    @Test fun classParseHrefExtractsFyclassValueForPaging() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"t","url":"https://example.com/list/fyclass/fypage",
               "class_parse":".nav a;a&&Text;a&&href","find_rule":"js:setResult([])"}""")!!
        val html = """<div class="nav"><a href="/list/1">电影</a><a href="/list/2">电视剧</a></div>"""
        val classes = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> html })
            .parseClasses()
        assertEquals(listOf("电影" to "1", "电视剧" to "2"), classes)
        assertEquals("https://example.com/list/2/3",
            HaikuoClickRules.expandUrl(rule.url, rule.host,
                classId = classes[1].second, page = 3))
        // 分类值本身是全链时不拼双链
        assertEquals("https://example.com/tv/2",
            HaikuoClickRules.expandUrl("https://example.com/list/fyclass/fypage",
                rule.host, classId = "https://example.com/tv/fypage", page = 2))
    }

    @Test fun functionValuedRuleFieldsParseAndRun() {
        val rule = HaikuoRuleParser.parse(
            "var rule = {title:'函数规则', url:'https://a.com/', " +
                "一级: function() { setResult([{title:'x',url:'https://cdn.example.com/a.mp4'}]) }, " +
                "二级: () => { setResult([]) }};")
        assertNotNull(rule)
        val items = HaikuoEngine(rule!!, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
            .runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals("x", items[0].title)
    }

    @Test fun headersStringAndUaConstants() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"t","url":"https://a.com/","ua":"MOBILE_UA",
               "headers":"{\"Referer\":\"https://a.com/\",\"User-Agent\":\"PC_UA\"}",
               "find_rule":"js:setResult([])"}""")!!
        assertEquals("https://a.com/", rule.headers["Referer"])
        assertTrue(rule.headers["User-Agent"]!!.contains("Windows"))
    }

    @Test fun splitRulesKeepsRuleWithDataFieldAndNested() {
        val ruleWithData = """{"title":"真规则","find_rule":"js:setResult([])","data":"{\"x\":1}"}"""
        assertEquals(listOf(ruleWithData), HaikuoPassword.splitRules(ruleWithData))
        val nested = """[[{"title":"A","find_rule":"js:setResult([])"}],
            {"title":"B","find_rule":"js:setResult([])"}]"""
        assertEquals(2, HaikuoPassword.splitRules(nested).size)
        // 字符串包装合集直接拆到单规则，不把数组文本塞给导入
        val wrapped = """{"data":"[{\"title\":\"A\",\"find_rule\":\"js:setResult([])\"}]"}"""
        val pieces = HaikuoPassword.splitRules(wrapped)
        assertEquals(1, pieces.size)
        assertEquals("A", HaikuoRuleParser.parse(pieces[0])?.title)
    }

    @Test fun mixedProseTwoBareJsonRules() {
        val text = "甲：{\"title\":\"甲\",\"find_rule\":\"js:setResult([])\"}\n" +
            "乙：{\"title\":\"乙\",\"find_rule\":\"js:setResult([])\"}\n" +
            "丙：￥home_rule_url￥https://example.com/c.json"
        val inlines = HaikuoPassword.extract(text)
            .filterIsInstance<HaikuoPasswordCandidate.Inline>()
        assertEquals(setOf("甲", "乙"),
            inlines.mapNotNull { HaikuoRuleParser.parse(it.text)?.title }.toSet())
    }

    @Test fun playProtocolsThunderTorrentAndUnsupportedScheme() {
        val rule = HaikuoRule(title = "t", host = "https://example.com")
        val thunder = "thunder://" + Base64.getEncoder().encodeToString(
            "AAhttps://cdn.example.com/a.mp4ZZ".toByteArray(Charsets.UTF_8))
        val play = HaikuoClickRules.classify(HaikuoItem(title = "x", url = thunder), rule)
        assertEquals("https://cdn.example.com/a.mp4", (play as HaikuoClick.Play).url)
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "x", url = "https://example.com/a.torrent"), rule)
            is HaikuoClick.Play)
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "x", url = "x5WebView://https://example.com/"), rule)
            is HaikuoClick.Notice)
        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "x", url = "toast://你好"), rule)
            is HaikuoClick.Notice)
    }

    @Test fun ruleCodeWithoutJsPrefixAndFypageBase() {
        val rule = HaikuoRule(title = "t", host = "https://example.com",
            url = "https://example.com/list/fyclass/fypage",
            className = "电影", classUrl = "1")
        val click = HaikuoClickRules.classify(
            HaikuoItem(title = "页",
                url = "hiker://empty##fypage@rule=setResult([])"), rule)
        val page = (click as HaikuoClick.OpenPage).page
        assertEquals("js:setResult([])", page.jsCode)
        assertEquals("https://example.com/list/1/1", page.url)
    }

    @Test fun hostFunctionsAesBuildUrlGetQueryParseDomHtml() {
        val rule = HaikuoRule(title = "宿主", host = "https://example.com",
            url = "https://example.com/",
            findRule = "js:let enc=aesEncode('hello','0123456789abcdef');" +
                "let dec=aesDecode(enc,'0123456789abcdef');" +
                "let u=buildUrl('https://example.com/s',{q:'九 门',p:1});" +
                "let html=parseDomForHtml('<div class=\"w\"><a href=\"/d\">片</a></div>','.w');" +
                "setResult([{title:dec,desc:getQuery(u,'p')+html," +
                "url:'https://cdn.example.com/a.mp4'}])")
        val items = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
            .runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals("hello", items[0].title)
        assertTrue(items[0].desc.startsWith("1"))
        assertTrue(items[0].desc.contains("/d"))
    }

    @Test fun searchRuleOnlyUsesHostAsMyUrl() {
        val seen = mutableListOf<String>()
        val rule = HaikuoRule(title = "搜", host = "https://example.com",
            searchRule = "js:let h=fetch('/api?q='+KEY);setResult([{title:h,url:'https://cdn.example.com/a.mp4'}])")
        val items = HaikuoEngine(rule, fetcher = HaikuoFetcher { url, _, _, _ ->
            seen += url; "结果"
        }).runPage(HaikuoPage(HaikuoPageKind.SEARCH, "搜索", keyword = "九门"))
        assertEquals(listOf("https://example.com/api?q=九门"), seen)
        assertEquals("结果", items[0].title)
    }

    @Test fun scanDoesNotKillJavaWordInTitle() {
        assertTrue(HaikuoSandboxGate.scanRuleText(
            """{"title":"java:入门教程","find_rule":"js:setResult([])"}""").isEmpty())
        assertTrue(HaikuoSandboxGate.scanRuleText(
            "js:java:com.example.Foo.bar()").isNotEmpty())
    }

    @Test fun canonicalIdIgnoresKeyOrderAndSpacing() {
        val a = """{"title":"t","find_rule":"js:setResult([])","url":"https://a.com/"}"""
        val b = """{ "url" : "https://a.com/" , "find_rule" : "js:setResult([])" , "title" : "t" }"""
        assertEquals(HaikuoRuleParser.idOf(a), HaikuoRuleParser.idOf(b))
    }

    @Test fun singleObjectSetResultAndItemKinds() {
        val rule = HaikuoRule(title = "t", host = "https://example.com",
            url = "https://example.com/",
            findRule = "js:setResult({title:'单条',url:'https://cdn.example.com/a.mp4'})")
        val items = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
            .runPage(HaikuoPage(HaikuoPageKind.HOME, "t"))
        assertEquals(1, items.size)
        assertTrue(HaikuoItem(colType = "input").isInput)
        assertTrue(HaikuoItem(colType = "flex_button").isButton)
        assertTrue(HaikuoItem(colType = "line_blank").isBlank)
    }
}
