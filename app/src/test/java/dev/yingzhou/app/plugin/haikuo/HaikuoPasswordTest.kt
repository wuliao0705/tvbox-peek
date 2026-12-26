package dev.yingzhou.app.plugin.haikuo

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.Base64

// 海阔复杂口令导入 + 分类机制（哥哥 2026-12-26）。
class HaikuoPasswordTest {

    private val ruleJson =
        """{"title":"道长仓库Pro","url":"https://example.com/list/fyclass/fypage","class_name":"电影&电视剧","class_url":"1&2","find_rule":"js:setResult([])"}"""

    @Test fun homeRuleUrlWithTitle() {
        val c = HaikuoPassword.extract(
            "海阔视界首页频道规则【道长仓库Pro】￥home_rule_url￥http://hiker.nokia.press/hikerule/rulelist.json?id=1094")
        assertEquals(1, c.size)
        val r = c[0] as HaikuoPasswordCandidate.Remote
        assertEquals("http://hiker.nokia.press/hikerule/rulelist.json?id=1094", r.url)
        assertEquals("道长仓库Pro", r.hintTitle)
    }

    @Test fun homeRuleInlineAndBatchProse() {
        val text = """
            青豆：￥home_rule_url￥https://example.com/a.json
            某小程序￥home_rule￥$ruleJson
            云6oooole/xxxxxx/seagongttkiuoh11
            阿里云盘搜索：https://pasteme.tyrantg.com/xxxxxx/5wpde4qpashqjej9
        """.trimIndent()
        val c = HaikuoPassword.extract(text)
        assertEquals(4, c.size)
        assertTrue(c[1] is HaikuoPasswordCandidate.Inline)
        assertEquals("https://pasteme.tyrantg.com/xxxxxx/seagongttkiuoh11",
            (c[2] as HaikuoPasswordCandidate.Remote).url)
    }

    @Test fun cloudComplexDollarImport() {
        val c = HaikuoPassword.extract(
            "海阔视界云简搜索引擎，共「34」条，复制整条口令打开软件就会自动导入" +
                "\$云6oooole/xxxxxx/bwvb21pvpslo2nbf\$b@import=js:\$.require('import?rule='+'云盘君.简')(input)")
        assertEquals(1, c.size)
        assertEquals("https://pasteme.tyrantg.com/xxxxxx/bwvb21pvpslo2nbf",
            (c[0] as HaikuoPasswordCandidate.Remote).url)
    }

    @Test fun urlImportSuffixStripped() {
        val c = HaikuoPassword.extract(
            "云口令，12月测试合集，复制整条口令打开软件即可导入\n" +
                "https://www.123pan.com/s/fajA-FdyQh.html@import=js:eval(base64Decode('e30='))")
        assertEquals(1, c.size)
        assertEquals("https://www.123pan.com/s/fajA-FdyQh.html",
            (c[0] as HaikuoPasswordCandidate.Remote).url)
    }

    @Test fun cloudPasswordAesUnsupported明说() {
        val c = HaikuoPassword.extract(
            "云口令：聚阅接口￥aBcDeFgHiJkLmNoPqRsTuVwXyZ0123456789￥某源(云6)@import=js:$.require('x')(input)")
        assertEquals(1, c.size)
        assertTrue(c[0] is HaikuoPasswordCandidate.Unsupported)
    }

    @Test fun collectionSplit() {
        val arr = """[$ruleJson,{"title":"B","find_rule":"js:setResult([])"}]"""
        assertEquals(2, HaikuoPassword.splitRules(arr).size)
        val wrapped = """{"data":[$ruleJson]}"""
        assertEquals(1, HaikuoPassword.splitRules(wrapped).size)
        assertEquals("B", HaikuoRuleParser.parse(
            HaikuoPassword.splitRules(arr)[1])?.title)
    }

    @Test fun base64AndJsObjectRule() {
        val b64 = Base64.getEncoder().encodeToString(ruleJson.toByteArray(Charsets.UTF_8))
        val c = HaikuoPassword.extract(b64)
        assertEquals(1, c.size)
        assertTrue(c[0] is HaikuoPasswordCandidate.Inline)
        // JS 对象字面量：无引号键/单引号/反引号/尾逗号
        val jsRule = HaikuoRuleParser.parse(
            "var rule = {title:'JS小程序', url:'https://a.com/list/fyclass/fypage'," +
                " class_name:'电影&电视剧', class_url:'1&2'," +
                " find_rule:`js:setResult([])`,};")
        assertEquals("JS小程序", jsRule?.title)
        assertEquals(listOf("电影" to "1", "电视剧" to "2"), jsRule?.classes)
    }

    @Test fun categoryExpandFullUrlAndPageMath() {
        // 分类值是完整链接、模板无 fyclass
        assertEquals("https://example.com/tv/2",
            HaikuoClickRules.expandUrl("https://example.com/", "https://example.com",
                classId = "https://example.com/tv/fypage", page = 2))
        // 分页算术 (fypage-1)*20
        assertEquals("https://example.com/list/1/20",
            HaikuoClickRules.expandUrl(
                "https://example.com/list/fyclass/(fypage-1)*20",
                "https://example.com", classId = "1", page = 2))
        assertEquals("https://example.com/s/%E4%B9%9D%E9%97%A8/1",
            HaikuoClickRules.expandUrl("https://example.com/s/**/fypage",
                "https://example.com", page = 1, keyword = "九门"))
    }

    @Test fun categoryEngineRunsPerClass() {
        val rule = HaikuoRuleParser.parse(ruleJson)!!
        val seen = mutableListOf<String>()
        val engine = HaikuoEngine(rule, fetcher = HaikuoFetcher { url, _, _, _ ->
            seen += url
            """<div class="item"><a title="片$url" href="/d/1.html"><img src="/p.jpg"></a></div>"""
        })
        // 选择器规则走 find_rule js 时不拉取；换选择器版验分类地址真展开
        val selRule = rule.copy(findRule = ".item;a&&title;img&&src;;a&&href")
        val items = HaikuoEngine(selRule, fetcher = HaikuoFetcher { url, _, _, _ ->
            seen += url
            """<div class="item"><a title="九门" href="/d/1.html"><img src="/p.jpg"></a></div>"""
        }).runPage(HaikuoPage(HaikuoPageKind.CATEGORY, rule.title,
            classId = "2", className = "电视剧", page = 3))
        assertEquals(listOf("https://example.com/list/2/3"), seen)
        assertEquals("九门", items[0].title)
    }
}
