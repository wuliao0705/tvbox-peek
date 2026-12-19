package dev.yingzhou.app.subscription

import dev.yingzhou.app.subscription.rule.RuleDialect
import dev.yingzhou.app.subscription.rule.RuleException
import dev.yingzhou.app.subscription.rule.RuleOutcome
import dev.yingzhou.app.subscription.rule.RulePage
import dev.yingzhou.app.subscription.rule.RuleSite
import dev.yingzhou.app.subscription.rule.XbpqCut
import dev.yingzhou.app.subscription.rule.XbpqEngine
import dev.yingzhou.app.subscription.rule.XyqEngine
import dev.yingzhou.app.subscription.rule.decideRuleOutcome
import dev.yingzhou.app.subscription.rule.parseRuleJson
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/**
 * 21 条补充 XBPQ/XYQ 规则引擎单测。
 * 样本规则取自真实生态：XYQ「看影网」（xyqonlinerule 仓库，JSONC/JSoup 链）、
 * XBPQ freeok（写源教程内联 ext，只写分类url+副标题+线路/详情，列表靠启发式）、
 * 儿童线路样本的 csp_XYQHiker_兔小贝站形态。
 * 仓库交付环境无 JDK，这些用例未实际执行；逻辑另有 Python 镜像样本验证。
 */
class XbpqXyqRuleTest {

    // ---------- 方言判定 ----------
    @Test fun dialectDetection() {
        assertEquals(RuleDialect.XBPQ, RuleSite.dialectOf("csp_XBPQ"))
        assertEquals(RuleDialect.XYQ, RuleSite.dialectOf("csp_XYQHiker"))
        assertEquals(RuleDialect.XYQ, RuleSite.dialectOf("csp_XYQHiker_兔小贝"))
        assertEquals(RuleDialect.XYQ, RuleSite.dialectOf("csp_XYQ"))
        // 网盘版与 Guard 类不命中规则引擎，仍走 jar。
        assertEquals(null, RuleSite.dialectOf("csp_XYQHikerAL"))
        assertEquals(null, RuleSite.dialectOf("csp_AiQwMkvGuard"))
        assertEquals(null, RuleSite.dialectOf("csp_Douban"))
    }

    @Test fun missingSpiderExemptsRuleSite() {
        val config = SubscriptionParser.parse(
            "https://example.com/tv.json",
            """{"sites":[
                {"key":"a","name":"兔小贝","type":3,"api":"csp_XYQHiker",
                 "ext":"https://example.com/兔小贝.json"},
                {"key":"b","name":"普通jar站","type":3,"api":"csp_Douban"}
            ]}""",
        )
        val rule = config.sites.first { it.key == "a" }
        val jar = config.sites.first { it.key == "b" }
        assertTrue(rule.isRuleSite)
        assertTrue(!rule.missingSpider)
        assertTrue(jar.missingSpider)
    }

    // ---------- 回退判定 ----------
    @Test fun fallbackDecision() {
        assertEquals(RuleOutcome.USE_RULE, decideRuleOutcome(false, false, true, false))
        assertEquals(RuleOutcome.FALLBACK_JAR, decideRuleOutcome(true, false, true, false))
        assertEquals(RuleOutcome.FALLBACK_JAR, decideRuleOutcome(false, true, true, true))
        assertEquals(RuleOutcome.RULE_ERROR, decideRuleOutcome(true, false, false, false))
        assertEquals(RuleOutcome.EMPTY_OK, decideRuleOutcome(false, true, false, true))
        assertEquals(RuleOutcome.RULE_ERROR, decideRuleOutcome(false, true, false, false))
    }

    // ---------- XBPQ 截取原语（&& 是前后界） ----------
    @Test fun xbpqCutBasics() {
        val html = """<a title="功夫" href="/vod/1.html"><span class="pic-text">HD</span></a>"""
        assertEquals("功夫", XbpqCut.cut(html, """title="&&""""))
        assertEquals("HD", XbpqCut.cut(html, """pic-text">&&</span>"""))
        assertEquals("正片", XbpqCut.cut(html, "正片"))
        // 通配符前缀
        assertEquals("功夫", XbpqCut.cut(html, """<a*title="&&""""))
        // + 拼接
        assertEquals("/play/1-1-1.html", XbpqCut.cut(
            """<a href="/vod/1.html">""", """/play/+/vod/&&.html+-1-1.html"""))
        // 替换与空删除
        assertEquals("腾腾", XbpqCut.cut("线路1播放", "线路1播放[替换:线路1>>腾腾#播放>>空]"))
        // 转义 \#
        assertEquals("央视", XbpqCut.cut("##央视##卫视", """\#\#&&\#\#"""))
    }

    @Test fun xbpqCutsArrayAndFilters() {
        val html = """
            <div class="hl-list-item"><a title="甲" href="/1"></div>
            <div class="hl-list-item"><a title="乙" href="/2"></div>
            <div class="hl-list-item"><a title="丙" href="/3"></div>
        """.trimIndent()
        val blocks = XbpqCut.cuts(html, """class="hl-list-item&&</div>""")
        assertEquals(3, blocks.size)
        assertEquals("乙", XbpqCut.cut(blocks[1], """title="&&""""))
        // 按序号不包含
        val filtered = XbpqCut.cuts(html, """class="hl-list-item&&</div>[不包含:1#3]""")
        assertEquals(1, filtered.size)
        // 按关键词包含
        val included = XbpqCut.cuts(html, """class="hl-list-item&&</div>[包含:乙]""")
        assertEquals(1, included.size)
    }

    @Test fun xbpqDesignatedCut() {
        val expr = """默认--a&&b||连续剧--c&&d||搜索--e&&f"""
        assertEquals("X", XbpqCut.cut("aXb cYd eZf", expr))
        assertEquals("Y", XbpqCut.cut("aXb cYd eZf", expr, context = "连续剧"))
        assertEquals("Z", XbpqCut.cut("aXb cYd eZf", expr, context = "搜索"))
        assertEquals("X", XbpqCut.cut("aXb cYd eZf", expr, context = "电影"))
    }

    @Test fun xbpqJsonMode() {
        val json = """{"data":{"list":[{"name":"甲","id":1},{"name":"乙","id":2},{"name":"丙","id":3}]}}"""
        assertEquals("乙", XbpqCut.cut(json, "data.list[2].name"))
        assertEquals(2, XbpqCut.cuts(json, "data.list[2,]").size)
        assertEquals("/play/2-1-1.html", XbpqCut.cut(
            """{"id":2}""", "'/play/'+id+'-1-1.html'"))
    }

    // ---------- XYQ 选择器链（&& 是步进，与 XBPQ 语义不同） ----------
    private val kanyingRule = """
        {
          "规则名": "看影网",
          "请求头参数": "手机",
          "是否开启获取首页数据": "1",
          "首页推荐链接": "https://www.kanyingv.com",
          "首页列表数组规则": "body&&.myui-vodlist",
          "首页片单列表数组规则": "li",
          "分类起始页码": "1",
          "分类链接": "https://www.kanyingv.com/so/{cateId}/-{by}------{catePg}---/",
          "分类名称": "电影&电视剧&综艺&动漫",
          "分类名称替换词": "movie&tv&variety&anime",
          // 注释行：JSONC 容错
          "筛选排序名称": "时间&人气&评分",
          "筛选排序替换词": "time&hits&score",
          "分类截取模式": "1",
          "分类列表数组规则": ".myui-vodlist&&li",
          "分类片单标题": "h4&&a&&Text",
          "分类片单链接": "h4&&a&&href",
          "分类片单图片": ".lazyload||.myui-vodlist__thumb&&style||data-original",
          "分类片单副标题": ".pic-text&&Text",
          "搜索链接": "https://www.kanyingv.com/search/{wd}----------{SearchPg}---/",
          "搜索截取模式": "1",
          "搜索列表数组规则": ".myui-vodlist__media&&li",
          "搜索片单图片": ".lazyload&&data-original",
          "搜索片单标题": "h4&&a&&Text",
          "搜索片单链接": "h4&&a&&href",
          "搜索片单副标题": ".pic-text&&Text",
          "链接是否直接播放": "0",
          "简介详情": ".content&&Text",
          "线路列表数组规则": "body&&a[href^=#playlist]",
          "线路标题": "Text",
          "播放列表数组规则": "body&&.myui-content__list",
          "选集列表数组规则": "li",
          "选集标题": "a&&Text",
          "选集链接": "a&&href",
          "选集链接加前缀": "https://www.kanyingv.com",
          "分析MacPlayer": "0",
          "手动嗅探视频链接关键词": ".mp4#.m3u8#.flv#video/tos",
          "手动嗅探视频链接过滤词": ".html#=http"
        }
    """.trimIndent()

    private val kanyingListHtml = """
        <html><body><ul class="myui-vodlist">
          <li><a class="myui-vodlist__thumb lazyload" data-original="https://img.example.com/1.jpg"
                 href="/vod/1/" title="功夫"><span class="pic-text">HD</span></a>
              <h4><a href="/vod/1/">功夫</a></h4></li>
          <li><a class="myui-vodlist__thumb" style="background:url(https://img.example.com/2.jpg)"
                 href="/vod/2/" title="唐朝诡事录"><span class="pic-text">更新第40集</span></a>
              <h4><a href="/vod/2/">唐朝诡事录</a></h4></li>
        </ul></body></html>
    """.trimIndent()

    private val kanyingDetailHtml = """
        <html><head><title>功夫-看影网</title></head><body>
          <div class="content">一部电影的简介</div>
          <a href="#playlist1">线路一</a><a href="#playlist2">线路二</a>
          <ul class="myui-content__list">
            <li><a href="/play/1-1.html">第1集</a></li>
            <li><a href="/play/1-2.html">第2集</a></li>
          </ul>
          <ul class="myui-content__list">
            <li><a href="/play/2-1.html">HD</a></li>
          </ul>
        </body></html>
    """.trimIndent()

    private fun fakeFetch(pages: Map<String, String>): suspend (String, Map<String, String>, String?) -> RulePage =
        { url, _, _ ->
            val text = pages.entries.firstOrNull { url.startsWith(it.key) }?.value
                ?: throw RuleException("假抓页没有此地址")
            RulePage(text, url)
        }

    @Test fun xyqKanyingCategoryDetailSearchPlayer() = runBlocking {
        val engine = XyqEngine(
            parseRuleJson(kanyingRule), "https://example.com/tv.json",
            fakeFetch(mapOf(
                "https://www.kanyingv.com/so/movie" to kanyingListHtml,
                "https://www.kanyingv.com/vod/1/" to kanyingDetailHtml,
                "https://www.kanyingv.com/search/" to
                    kanyingListHtml.replace("myui-vodlist\"", "myui-vodlist__media\""),
                "https://www.kanyingv.com/play/1-1.html" to
                    """<html><script>var player_aaaa={"url":"https:\/\/cdn.example.com\/a.m3u8"}</script></html>""",
            )),
        )
        assertEquals(listOf("movie", "tv", "variety", "anime"), engine.classes().map { it.typeId })
        val category = engine.category("movie", 1, emptyMap())
        assertEquals(2, category.list.size)
        assertEquals("功夫", category.list[0].vodName)
        assertEquals("https://www.kanyingv.com/vod/1/", category.list[0].vodId)
        assertEquals("https://img.example.com/1.jpg", category.list[0].vodPic)
        assertEquals("HD", category.list[0].vodRemarks)
        // style 里抠 url 的备选链
        assertEquals("https://img.example.com/2.jpg", category.list[1].vodPic)

        val detail = engine.detail("https://www.kanyingv.com/vod/1/")!!
        assertEquals("线路一\$\$\$线路二", detail.vodPlayFrom)
        assertTrue(detail.vodPlayUrl.contains("第1集\$https://www.kanyingv.com/play/1-1.html"))
        assertEquals("一部电影的简介", detail.vodContent)

        val search = engine.search("功夫", 1)
        assertEquals(2, search.list.size)

        val player = engine.player("线路一", "https://www.kanyingv.com/play/1-1.html")
        assertEquals(0, player.parse)
        assertEquals("https://cdn.example.com/a.m3u8", player.url)
    }

    // ---------- XBPQ freeok（字段省略靠启发式） ----------
    @Test fun xbpqFreeokHeuristicListAndDetail() = runBlocking {
        val rule = JSONObject("""
            {
              "分类url": "https://www.freeok.vip/vod-show/{cateId}-{area}-------{catePg}---{year}.html;;ar1",
              "分类": "电影&剧集&动漫&综艺&短剧&少儿",
              "分类值": "1&2&3&4&12&5",
              "副标题": "<div class=\"module-item-note\">&&</div>",
              "嗅探词": "m3u8#.m3u8#.mp4#/obj/",
              "线路数组": "data-dropdown-value=&&</div>[不包含:夸克#UC网盘]",
              "线路标题": "<span>&&</small>",
              "导演": "导演：&&</div>",
              "主演": "主演：&&</div>",
              "简介": "<p>&&</p>"
            }
        """.trimIndent())
        val listHtml = """
            <html><body>
              <a class="module-poster-item" href="/vod-detail/1.html" title="功夫">
                <img data-original="https://img.example.com/1.jpg" alt="功夫">
                <div class="module-item-note">HD</div></a>
              <a class="module-poster-item" href="/vod-detail/2.html" title="唐朝诡事录">
                <img data-original="https://img.example.com/2.jpg" alt="唐朝诡事录">
                <div class="module-item-note">更新第40集</div></a>
            </body></html>
        """.trimIndent()
        val detailHtml = """
            <html><head><title>功夫</title></head><body>
              <div>导演：周星驰</div><div>主演：周星驰</div><p>简介正文</p>
              <div data-dropdown-value="1"><span>蓝光</small></div>
              <div data-dropdown-value="2"><span>夸克网盘</small></div>
              <ul class="module-play-list">
                <li><a href="/vod-play/1-1.html">第1集</a></li>
                <li><a href="/vod-play/1-2.html">第2集</a></li>
              </ul>
            </body></html>
        """.trimIndent()
        val engine = XbpqEngine(
            rule, "https://example.com/tv.json",
            fakeFetch(mapOf(
                "https://www.freeok.vip/vod-show/1-" to listHtml,
                "https://www.freeok.vip/vod-detail/1.html" to detailHtml,
                "https://www.freeok.vip/vod-play/1-1.html" to
                    """<html><video src="https://cdn.example.com/obj/a.m3u8"></video></html>""",
            )),
        )
        assertEquals(listOf("1", "2", "3", "4", "12", "5"), engine.classes().map { it.typeId })
        val category = engine.category("1", 1, emptyMap())
        assertEquals(2, category.list.size)
        assertEquals("功夫", category.list[0].vodName)
        assertEquals("HD", category.list[0].vodRemarks)

        val detail = engine.detail("https://www.freeok.vip/vod-detail/1.html")!!
        // 线路数组不包含夸克，只剩蓝光一条线与启发式选集组对齐。
        assertEquals("蓝光", detail.vodPlayFrom)
        assertTrue(detail.vodPlayUrl.contains("第1集\$https://www.freeok.vip/vod-play/1-1.html"))
        assertEquals("周星驰", detail.vodDirector)

        val player = engine.player("蓝光", "https://www.freeok.vip/vod-play/1-1.html")
        assertEquals("https://cdn.example.com/obj/a.m3u8", player.url)
        assertEquals(0, player.parse)
    }

    @Test fun ruleErrorIsHumanWithoutClassName() {
        try {
            parseRuleJson("这不是JSON")
            fail("应抛人话错误")
        } catch (error: RuleException) {
            assertTrue(error.message!!.contains("规则"))
            assertTrue(!error.message!!.contains("Exception"))
        }
    }
}
