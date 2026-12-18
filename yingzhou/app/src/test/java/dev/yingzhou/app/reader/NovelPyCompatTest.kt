package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import org.junit.Assert.assertEquals
import org.junit.Test

/** 09 兼容矩阵：小说类型 py 五段中的目录/正文判定样本（发现/详情走主界面站源体系）。 */
class NovelPyCompatTest {
    private fun kind(vod: Vod, groups: List<PlayGroup>) = ReaderEntryRules.kind(vod, groups)

    @Test fun novelDirectContent() {
        // detailContent 集地址 novel:// 直出正文
        val g = listOf(PlayGroup("正文", listOf(Episode("第1章", "novel://{\"content\":\"x\"}"))))
        assertEquals(ContentKind.TEXT, kind(Vod(vodId = "b1"), g))
    }

    @Test fun novelChapterTokens() {
        // 集地址为章节 token、线路名标小说：playerContent 取正文形态
        val g = listOf(PlayGroup("小说", listOf(Episode("第1章", "chap_1001"))))
        assertEquals(ContentKind.TEXT, kind(Vod(vodId = "b2"), g))
    }

    @Test fun novelIdPrefix() {
        val g = listOf(PlayGroup("默认", listOf(Episode("第1章", "token1"))))
        assertEquals(ContentKind.TEXT, kind(Vod(vodId = "novel_42"), g))
    }

    @Test fun mixedDirectoryStaysVideo() {
        // 聚合源混合条目不误判，逐集解析后再分发
        val g = listOf(PlayGroup("混合", listOf(
            Episode("第1章", "novel://x"), Episode("预告", "https://x.example/a.mp4"))))
        assertEquals(ContentKind.VIDEO, kind(Vod(vodId = "b3"), g))
    }

    @Test fun novelBodyParsesAndBadBodyThrowsReadable() {
        // 正文段：novel:// 直出可解析；坏正文抛人话 ReaderException 供 UI 兜底，不白屏
        val doc = ReaderProtocol.text("novel://第一章正文内容", "第1章")
        assertEquals("第一章正文内容", doc.content)
        try {
            ReaderProtocol.text("novel://", "第1章")
            throw AssertionError("empty body must throw")
        } catch (e: ReaderException) {
            assertEquals(true, e.message!!.isNotBlank())
        }
    }

    @Test fun unknownFallsBackVideoNotCrash() {
        val g = listOf(PlayGroup("线路", listOf(Episode("第1集", "opaque:1"))))
        assertEquals(ContentKind.VIDEO, kind(Vod(vodId = "b4"), g))
    }
}
