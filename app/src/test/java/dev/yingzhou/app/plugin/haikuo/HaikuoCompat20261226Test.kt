package dev.yingzhou.app.plugin.haikuo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

// 海阔兼容审查施工（2026-12-26）：口令混排批量 / 分类 / 点击播放 / 宿主函数。
class HaikuoCompat20261226Test {

    @Test fun getVarRuleNotRejectedAtImport() {
        // 引擎已实现 getVar/putVar（每小程序独立存储），导入扫描不得误杀
        assertTrue(HaikuoSandboxGate.scanRuleText(
            "js:putVar('k',getVar('k','d'));setResult([])").isEmpty())
        assertTrue(HaikuoSandboxGate.scanRuleText("js:java:com.x.Y()").isNotEmpty())
    }

    @Test fun mixedProseBatchPasswordPlusBareLinkAndJson() {
        val text = """
            青豆：￥home_rule_url￥https://example.com/a.json
            备选规则：https://example.com/b.json
            {"title":"裸JSON","find_rule":"js:setResult([])","url":"https://site.example.com/"}
        """.trimIndent()
        val c = HaikuoPassword.extract(text)
        val remotes = c.filterIsInstance<HaikuoPasswordCandidate.Remote>().map { it.url }
        val inlines = c.filterIsInstance<HaikuoPasswordCandidate.Inline>()
        assertEquals(listOf("https://example.com/a.json", "https://example.com/b.json"), remotes)
        assertEquals(1, inlines.size)
        assertEquals("裸JSON", HaikuoRuleParser.parse(inlines[0].text)?.title)
    }

    @Test fun splitRulesStringWrapper() {
        val wrapped = """{"data":"[{\"title\":\"A\",\"find_rule\":\"js:setResult([])\"}]"}"""
        val pieces = HaikuoPassword.splitRules(wrapped)
        assertEquals(1, pieces.size)
        assertEquals(1, HaikuoPassword.splitRules(pieces[0]).size)
        val objWrapped = """{"data":{"title":"B","find_rule":"js:setResult([])"}}"""
        assertEquals("B", HaikuoRuleParser.parse(
            HaikuoPassword.splitRules(objWrapped)[0])?.title)
    }

    @Test fun classUrlFullLinksWithQueryRegrouped() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"t","url":"https://example.com/","class_name":"电影&电视剧",
               "class_url":"https://example.com/list?type=1&page=fypage&https://example.com/list?type=2&page=fypage",
               "find_rule":"js:setResult([])"}""")!!
        assertEquals(
            listOf("电影" to "https://example.com/list?type=1&page=fypage",
                "电视剧" to "https://example.com/list?type=2&page=fypage"),
            rule.classes)
    }

    @Test fun classParseSelectorAndJs() {
        val selRule = HaikuoRuleParser.parse(
            """{"title":"t","url":"https://example.com/list/fyclass/fypage",
               "class_parse":".nav a;a&&Text;a&&href","find_rule":"js:setResult([])"}""")!!
        val html = """<div class="nav"><a href="/list/1">电影</a><a href="/list/2">电视剧</a></div>"""
        val classes = HaikuoEngine(selRule,
            fetcher = HaikuoFetcher { _, _, _, _ -> html }).parseClasses()
        assertEquals(listOf("电影" to "https://example.com/list/1",
            "电视剧" to "https://example.com/list/2"), classes)

        val jsRule = selRule.copy(classParse =
            "js:setResult([{title:'动漫',url:'3'},{title:'综艺',url:'4'}])")
        assertEquals(listOf("动漫" to "3", "综艺" to "4"),
            HaikuoEngine(jsRule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
                .parseClasses())
    }

    @Test fun clickPlayMarkersHeadersAndMagnet() {
        val rule = HaikuoRule(title = "t", host = "https://example.com",
            headers = mapOf("User-Agent" to "UA"))
        val marked = HaikuoClickRules.classify(
            HaikuoItem(title = "第1集",
                url = "https://cdn.example.com/play?id=9#isVideo=true#"), rule)
        assertTrue(marked is HaikuoClick.Play)
        assertEquals("https://cdn.example.com/play?id=9", (marked as HaikuoClick.Play).url)

        val withHeaders = HaikuoClickRules.classify(
            HaikuoItem(title = "第2集",
                url = "video://https://cdn.example.com/a.m3u8;{Referer@https://example.com/}"),
            rule) as HaikuoClick.Play
        assertEquals("https://cdn.example.com/a.m3u8", withHeaders.url)
        assertEquals("https://example.com/", withHeaders.headers["Referer"])
        assertEquals("UA", withHeaders.headers["User-Agent"])

        assertTrue(HaikuoClickRules.classify(
            HaikuoItem(title = "磁力", url = "magnet:?xt=urn:btih:abc"), rule)
            is HaikuoClick.Play)
    }

    @Test fun lazyRuleRoundTripToPlay() {
        val rule = HaikuoRuleParser.parse(
            """{"title":"lazy小程序","url":"https://example.com/",
               "find_rule":"js:setResult([{title:'第1集',url:lazyRule(()=>{return 'https://cdn.example.com/x.m3u8'})}])"}""")!!
        val engine = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
        val items = engine.runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals(1, items.size)
        assertTrue(items[0].url.startsWith("lazy://"))
        val click = HaikuoClickRules.classify(items[0], rule)
        assertTrue(click is HaikuoClick.OpenPage)
        val page = (click as HaikuoClick.OpenPage).page
        assertTrue(page.resolvePlay)
        val resolved = engine.runPage(page)
        assertEquals(1, resolved.size)
        val play = HaikuoClickRules.classify(resolved[0], rule)
        assertTrue(play is HaikuoClick.Play)
        assertEquals("https://cdn.example.com/x.m3u8", (play as HaikuoClick.Play).url)
    }

    @Test fun hostFunctionsVarsToastRequireParseDomChain() {
        val toasts = mutableListOf<String>()
        val rule = HaikuoRule(title = "宿主函数", host = "https://example.com",
            url = "https://example.com/",
            findRule = "js:let lib=require('https://example.com/lib.js');" +
                "putMyVar('k','v');toast('你好');" +
                "let arr=parseDomForArray('<div class=\"w\"><p>一</p><p>二</p></div>','.w&&p');" +
                "let second=parseDom('<div><p>一</p><p>二</p></div>','p,1&&Text');" +
                "setResult([{title:lib.name+getMyVar('k')+getVar('none','默认')," +
                "desc:arr.length+second+sha256('a').substring(0,8)," +
                "url:'https://cdn.example.com/a.mp4'}])")
        val engine = HaikuoEngine(rule,
            fetcher = HaikuoFetcher { url, _, _, _ ->
                if (url.endsWith("lib.js")) "\$.exports={name:'库'};" else ""
            },
            onToast = { toasts += it })
        val items = engine.runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals("库v默认", items[0].title)
        assertEquals("2二ca978112", items[0].desc)
        assertEquals(listOf("你好"), toasts)
    }

    @Test fun fetchOptionsStringAndFormBody() {
        val seen = mutableListOf<String>()
        val rule = HaikuoRule(title = "fetch形态", host = "https://example.com",
            url = "https://example.com/",
            findRule = "js:let a=fetch('https://example.com/a'," +
                "'{\"headers\":{\"X-A\":\"1\"}}');" +
                "let b=fetch('https://example.com/b',{method:'POST',body:{q:'九 门'}});" +
                "setResult([{title:a+b,url:'https://cdn.example.com/a.mp4'}])")
        val engine = HaikuoEngine(rule, fetcher = HaikuoFetcher { url, headers, method, body ->
            seen += "$url|$method|$body|${headers["X-A"] ?: ""}"
            if (url.endsWith("/a")) "A" else "B"
        })
        val items = engine.runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals("AB", items[0].title)
        assertEquals("https://example.com/a|GET||1", seen[0])
        assertTrue(seen[1].startsWith("https://example.com/b|POST|q="))
    }

    @Test fun itemsCleanHtmlPicAndUrlArray() {
        val rule = HaikuoRule(title = "清洗", host = "https://example.com",
            url = "https://example.com/",
            findRule = "js:setResult([{title:'<b>九门</b>&nbsp;全集',desc:'<i>更新</i>'," +
                "pic_url:'https://img.example.com/p.jpg@Referer=https://example.com/'," +
                "url:['https://cdn.example.com/a.m3u8']}])")
        val items = HaikuoEngine(rule, fetcher = HaikuoFetcher { _, _, _, _ -> "" })
            .runPage(HaikuoPage(HaikuoPageKind.HOME, rule.title))
        assertEquals("九门 全集", items[0].title)
        assertEquals("更新", items[0].desc)
        assertEquals("https://img.example.com/p.jpg", items[0].pic)
        assertEquals("https://cdn.example.com/a.m3u8", items[0].url)
    }
}
