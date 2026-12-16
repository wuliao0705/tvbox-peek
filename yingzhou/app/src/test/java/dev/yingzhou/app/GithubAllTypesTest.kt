package dev.yingzhou.app

import dev.yingzhou.app.music.PluginRoutePolicy
import dev.yingzhou.app.player.DanmakuMerger
import dev.yingzhou.app.player.LiveFailoverPolicy
import dev.yingzhou.app.reader.local.TxtChapterRules
import dev.yingzhou.app.update.UpdateArtifactPolicy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubAllTypesTest {
    @Test fun liveFailoverSkipsCoolingAndAuth() {
        val lines = listOf(
            LiveFailoverPolicy.Line("a"),
            LiveFailoverPolicy.Line("b", failures = 3, lastFailMs = 0L),
            LiveFailoverPolicy.Line("c", failures = 0, lastOkMs = 10L)
        )
        assertEquals("c", LiveFailoverPolicy.next("a", lines, 1_000L, LiveFailoverPolicy.ErrorKind.NETWORK)?.id)
        assertNull(LiveFailoverPolicy.next("a", lines, 1_000L, LiveFailoverPolicy.ErrorKind.AUTH))
        assertEquals(120_000L, LiveFailoverPolicy.cooldownMs(9))
    }
    @Test fun danmakuMergeDedupesAndCaps() {
        val merged = DanmakuMerger.merge(listOf(
            listOf(DanmakuMerger.Item(1000, "前方高能！"), DanmakuMerger.Item(1100, "前方高能")),
            listOf(DanmakuMerger.Item(5000, "前方高能"))
        ))
        assertEquals(2, merged.size)
        val capped = DanmakuMerger.merge(listOf((0..20).map { DanmakuMerger.Item(1000L + it, "弹幕$it") }), maxPerSecond = 5)
        assertEquals(5, capped.size)
    }
    @Test fun txtChaptersIndexed() {
        val text = "简介\n第一章 开始\n正文一\n第二章 继续\n正文二\n"
        val chapters = TxtChapterRules.index(text)
        assertEquals(listOf("前言", "第一章 开始", "第二章 继续"), chapters.map { it.title })
        assertEquals(1, TxtChapterRules.chapterAt(chapters, text.indexOf("正文一")))
        assertEquals(1, TxtChapterRules.index("没有标题的正文").size)
    }
    @Test fun pluginRouteOrdersHealthyFirst() {
        val now = 1_000_000L
        val health = mapOf(
            "bad" to PluginRoutePolicy.Health("bad", failures = 2, lastFailMs = now),
            "good" to PluginRoutePolicy.Health("good", successes = 5, avgLatencyMs = 200)
        )
        assertEquals(listOf("good", "bad"), PluginRoutePolicy.order(listOf("bad", "good"), health, now))
        assertTrue(PluginRoutePolicy.isCooling(health.getValue("bad"), now))
    }
    @Test fun updateArtifactAdmission() {
        val sha = "a".repeat(64)
        assertTrue(UpdateArtifactPolicy.admit(50, 51, "https://github.com/x/y.apk", sha))
        assertFalse(UpdateArtifactPolicy.admit(51, 51, "https://github.com/x/y.apk", sha))
        assertFalse(UpdateArtifactPolicy.admit(50, 51, "https://evil.example/y.apk", sha))
        assertFalse(UpdateArtifactPolicy.admit(50, 51, "https://github.com/x/y.apk", "xyz"))
    }
}
