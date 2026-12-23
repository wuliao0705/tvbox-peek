package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Test

/** 优化46：视频卡简介清洗/回落/行数纯规则。 */
class CardSynopsisRulesTest {
    @Test fun cleanStripsMarkupAndEntities() {
        assertEquals("少年仗剑 走江湖 & 义气",
            CardSynopsisRules.clean("<p>少年仗剑&nbsp;走江湖 &amp; 义气</p>"))
        assertEquals("第一行 第二行",
            CardSynopsisRules.clean("第一行<br/>第二行<script>alert(1)</script>"))
        assertEquals("引号\"x\"", CardSynopsisRules.clean("引号&quot;x&quot;"))
    }

    @Test fun placeholdersAreNotSynopsis() {
        for (raw in listOf("暂无简介", "无简介", "null", "--", "<p>暂无介绍</p>", "", "  ")) {
            assertEquals(raw, "", CardSynopsisRules.clean(raw))
        }
    }

    @Test fun synopsisPrefersRealContent() {
        val vod = Vod(vodName = "剑来", vodContent = "<p>少年陈平安的江湖路。</p>",
            vodActor = "某演员")
        assertEquals("少年陈平安的江湖路。", CardSynopsisRules.synopsis(vod))
    }

    @Test fun synopsisFallsBackToCastOnly() {
        val vod = Vod(vodName = "剑来", vodContent = "暂无简介",
            vodActor = "张三", vodDirector = "李四")
        assertEquals("主演：张三 · 导演：李四", CardSynopsisRules.synopsis(vod))
    }

    @Test fun synopsisEmptyWhenNoRealData() {
        // 无简介无演职：空串隐藏，不编造。
        assertEquals("", CardSynopsisRules.synopsis(Vod(vodName = "剑来")))
        // 与标题相同的灌水简介丢弃。
        assertEquals("", CardSynopsisRules.synopsis(
            Vod(vodName = "剑来", vodContent = "剑来")))
    }

    @Test fun overviewSynopsisCleansAndDropsTitleEcho() {
        assertEquals("真实简介", CardSynopsisRules.overviewSynopsis("<b>真实简介</b>", "片名"))
        assertEquals("", CardSynopsisRules.overviewSynopsis("片名", "片名"))
        assertEquals("", CardSynopsisRules.overviewSynopsis("暂无简介", "片名"))
    }

    @Test fun synopsisLinesChoice() {
        assertEquals(2, CardSynopsisRules.synopsisLines("auto"))
        assertEquals(2, CardSynopsisRules.synopsisLines("two"))
        assertEquals(1, CardSynopsisRules.synopsisLines("one"))
        assertEquals(0, CardSynopsisRules.synopsisLines("none"))
        assertEquals(2, CardSynopsisRules.synopsisLines("unknown"))
    }
}
