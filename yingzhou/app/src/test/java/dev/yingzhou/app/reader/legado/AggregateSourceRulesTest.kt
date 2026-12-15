package dev.yingzhou.app.reader.legado

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 聚合源口径：同源内按条目/章节动态判定，混合列表分组，不整源定死。 */
class AggregateSourceRulesTest {

    @Test fun aggregateDetection() {
        assertTrue(AggregateSourceRules.looksAggregate("🔅光遇聚合", ""))
        assertTrue(AggregateSourceRules.looksAggregate("七猫四合一", ""))
        assertTrue(AggregateSourceRules.looksAggregate("某源", "book.type=4;漫画;短剧"))
        assertFalse(AggregateSourceRules.looksAggregate("普通小说源", "小说"))
    }

    @Test fun itemKindIsPerItemNotPerSource() {
        // 同一聚合源（标签为小说 0）内四类条目各判各的。
        assertEquals(MediaKind.VIDEO, AggregateSourceRules.itemKind("https://x/v/1.m3u8", sourceType = "0"))
        assertEquals(MediaKind.IMAGES, AggregateSourceRules.itemKind("https://x/c/1", kindText = "漫画", sourceType = "0"))
        assertEquals(MediaKind.AUDIO, AggregateSourceRules.itemKind("https://x/a/1", kindText = "有声听书", sourceType = "0"))
        assertEquals(MediaKind.TEXT, AggregateSourceRules.itemKind("https://x/b/1", kindText = "小说", sourceType = "4"))
        // 条目显式类型优先于 URL 形态（互审修正序）。
        assertEquals(MediaKind.TEXT, AggregateSourceRules.itemKind("https://x/v/1.m3u8", declaredType = "novel", sourceType = "4"))
        // 无任何形态信号时才用源标签兜底。
        assertEquals(MediaKind.VIDEO, AggregateSourceRules.itemKind("https://x/1", sourceType = "4"))
        assertEquals(MediaKind.UNKNOWN, AggregateSourceRules.itemKind("https://x/1"))
    }

    @Test fun mixedListGroupsPreserveOrder() {
        val rows = listOf("小说甲" to MediaKind.TEXT, "剧乙" to MediaKind.VIDEO,
            "小说丙" to MediaKind.TEXT, "漫丁" to MediaKind.IMAGES)
        val groups = AggregateSourceRules.groupMixed(rows) { it.second }
        assertEquals(listOf("小说", "视频", "漫画"), groups.map { it.label })
        assertEquals(listOf("小说甲", "小说丙"), groups[0].items.map { it.first })
        // 单一类型不画分组头。
        val single = AggregateSourceRules.groupMixed(listOf(1, 2)) { MediaKind.TEXT }
        assertEquals(1, single.size)
        assertEquals("", single[0].label)
    }

    @Test fun chapterKindIndependentOfItemLabel() {
        assertEquals(MediaTarget.VIDEO_PLAYER, AggregateSourceRules.chapterTarget("https://x/1.mp4"))
        assertEquals(MediaTarget.COMIC, AggregateSourceRules.chapterTarget("pics://[\"https://x/1.jpg\"]"))
        assertEquals(MediaTarget.READER, AggregateSourceRules.chapterTarget("novel://正文"))
        assertEquals(MediaTarget.AUDIO_PLAYER, AggregateSourceRules.chapterTarget("https://x/1.mp3"))
    }

    @Test fun diagnosticsLabels() {
        val aggregate = SourceMatrixDiagnostics.diagnose(
            """{"bookSourceName":"光遇聚合","bookSourceType":0,"exploreUrl":"https://x","searchUrl":"https://x?q={{key}}","ruleSearch":{"bookList":"$.data"},"loginUrl":"@js:login()","header":"@js:JSON.stringify({})"}""")
        assertTrue(aggregate.any { it.contains("聚合源") })
        assertTrue(aggregate.any { it.contains("发现页借用搜索规则") })
        assertTrue(aggregate.any { it.contains("配置了登录") })
        assertTrue(aggregate.any { it.contains("请求头由 JS") })

        val audio = SourceMatrixDiagnostics.diagnose(
            """{"bookSourceName":"轻音","bookSourceType":1,"searchUrl":"https://x","ruleToc":{"chapterList":"$.list","chapterUrl":"url"}}""")
        assertTrue(audio.any { it.contains("音频目录直链") })
        assertTrue(audio.any { it.contains("无发现页") })

        val probe = SourceMatrixDiagnostics.diagnose(
            """{"bookSourceName":"书山聚合","bookSourceType":0,"jsLib":"java.qread()","searchUrl":"https://x"}""")
        assertTrue(probe.any { it.contains("环境探针") })
    }
}
