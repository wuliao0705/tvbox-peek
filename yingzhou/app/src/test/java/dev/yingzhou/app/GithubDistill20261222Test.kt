package dev.yingzhou.app

import dev.yingzhou.app.reader.LocalContainerPreflight
import dev.yingzhou.app.reader.VocabularyCardDraftBuilder
import dev.yingzhou.app.ui.InputIntentReducer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261222Test {
    @Test fun vocabDraftKeepsContextAndDedupe() {
        val ctx = "他昨天去图书馆借了一本小说，今天又去还书了。"
        val start = ctx.indexOf("图书馆")
        val d = VocabularyCardDraftBuilder.build(" 图书馆 ", ctx, start, start + 3)!!
        assertEquals("图书馆", d.term)
        assertTrue(d.contextExcerpt.contains("图书馆"))
        assertTrue(d.needsDefinition) // 无释义不臆造
        // 同词不同上下文去重键不同（多义词不误合并）；同词义 id 则相同
        val other = VocabularyCardDraftBuilder.build("图书馆", "另一段完全不同的上下文里提到图书馆。", 12, 15)!!
        assertTrue(d.dedupeKey != other.dedupeKey)
        val s1 = VocabularyCardDraftBuilder.build("行", senseId = "hang")!!
        val s2 = VocabularyCardDraftBuilder.build("行", senseId = "xing")!!
        assertTrue(s1.dedupeKey != s2.dedupeKey)
        assertNull(VocabularyCardDraftBuilder.build("   "))
        // 越界位置退化为仅词条不崩
        assertEquals("词", VocabularyCardDraftBuilder.build("词", "短", 99, 100)!!.contextExcerpt)
    }

    @Test fun containerPreflightRejectsUnsafe() {
        val ok = LocalContainerPreflight.check(
            "a.cbz", signature = "PK",
            entries = listOf(LocalContainerPreflight.Entry("001.jpg", 1000)),
            compressedBytes = 900,
        )
        assertTrue(ok is LocalContainerPreflight.Result.Accept)
        // 路径穿越拒绝
        assertEquals(
            LocalContainerPreflight.RejectReason.UNSAFE_PATH,
            (LocalContainerPreflight.check("a.cbz", signature = "PK",
                entries = listOf(LocalContainerPreflight.Entry("../evil.jpg", 1)))
                as LocalContainerPreflight.Result.Reject).reason,
        )
        // 签名与 MIME 冲突 -> 不确定，不盲信
        assertTrue(LocalContainerPreflight.check("a.pdf", mime = "video/mp4", signature = "PDF")
            is LocalContainerPreflight.Result.Uncertain)
        // 加密/扫描失败分开报
        assertEquals(LocalContainerPreflight.RejectReason.ENCRYPTED,
            (LocalContainerPreflight.check("a.cbz", encrypted = true)
                as LocalContainerPreflight.Result.Reject).reason)
        // 压缩比过高拒绝
        assertEquals(LocalContainerPreflight.RejectReason.RATIO_TOO_HIGH,
            (LocalContainerPreflight.check("a.cbz", signature = "PK",
                entries = listOf(LocalContainerPreflight.Entry("x.jpg", 10_000_000)),
                compressedBytes = 1000) as LocalContainerPreflight.Result.Reject).reason)
    }

    @Test fun inputIntentLayerAndEcho() {
        fun ev(k: InputIntentReducer.Key, layer: InputIntentReducer.Layer = InputIntentReducer.Layer.PAGE,
               phase: InputIntentReducer.Phase = InputIntentReducer.Phase.DOWN,
               dev: InputIntentReducer.Device = InputIntentReducer.Device.REMOTE, at: Long = 0) =
            InputIntentReducer.Event(dev, k, phase, layer, at)
        // 弹层优先：BACK 先关弹层
        assertEquals(InputIntentReducer.Intent.CLOSE_DIALOG,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.BACK, InputIntentReducer.Layer.DIALOG)))
        assertEquals(InputIntentReducer.Intent.BACK,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.BACK)))
        // 确认不吃重复，方向允许重复
        assertEquals(InputIntentReducer.Intent.NONE,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.CONFIRM, phase = InputIntentReducer.Phase.REPEAT)))
        assertEquals(InputIntentReducer.Intent.MOVE_DOWN,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.DOWN, phase = InputIntentReducer.Phase.REPEAT)))
        // 跨设备回声去重，同设备连按不吞
        val prev = ev(InputIntentReducer.Key.CONFIRM, at = 1000)
        assertEquals(InputIntentReducer.Intent.NONE,
            InputIntentReducer.reduce(
                ev(InputIntentReducer.Key.CONFIRM, dev = InputIntentReducer.Device.KEYBOARD, at = 1050),
                prev, InputIntentReducer.Intent.CONFIRM))
        assertEquals(InputIntentReducer.Intent.CONFIRM,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.CONFIRM, at = 1050),
                prev, InputIntentReducer.Intent.CONFIRM))
        assertEquals(InputIntentReducer.Intent.NONE,
            InputIntentReducer.reduce(ev(InputIntentReducer.Key.UNKNOWN)))
    }
}
