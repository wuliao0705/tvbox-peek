package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 优化22吸收：重复弹幕合并 ×N（AkDanmaku/Kazumi 思路，只学思路自研）。 */
class DanmakuMergeCountTest {
    private val rules = DanmakuFilterRules.Rules(dedupeWindowMs = 3_000L)

    @Test fun duplicatesMergeWithCount() {
        val kept = DanmakuFilterRules.apply(listOf(
            DanmakuComment(0, "前方高能"),
            DanmakuComment(500, "前方高能！"),
            DanmakuComment(1_000, "前方高能"),
            DanmakuComment(1_200, "别的弹幕"),
            DanmakuComment(9_000, "前方高能"),
        ), rules).map { it.text }
        assertEquals(listOf("前方高能 ×3", "别的弹幕", "前方高能"), kept)
    }

    @Test fun windowOffKeepsAll() {
        val kept = DanmakuFilterRules.apply(listOf(
            DanmakuComment(0, "前方高能"), DanmakuComment(500, "前方高能"),
        ), DanmakuFilterRules.Rules()).map { it.text }
        assertEquals(listOf("前方高能", "前方高能"), kept)
    }

    @Test fun blockedTextNotCounted() {
        val kept = DanmakuFilterRules.apply(listOf(
            DanmakuComment(0, "加微信"), DanmakuComment(500, "加微信"),
            DanmakuComment(600, "正常弹幕"),
        ), rules.copy(blockedKeywords = listOf("微信"))).map { it.text }
        assertEquals(listOf("正常弹幕"), kept)
    }
}
