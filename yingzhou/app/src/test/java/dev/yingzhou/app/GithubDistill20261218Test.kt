package dev.yingzhou.app

import dev.yingzhou.app.music.ListeningStatsEngine
import dev.yingzhou.app.player.DanmakuSubtitleMatchEngine
import dev.yingzhou.app.reader.PronunciationLexiconResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261218Test {
    @Test fun matchExactBeatsFuzzyAndConflictsReject() {
        val media = DanmakuSubtitleMatchEngine.Media("葬送的芙莉莲", workId = "w1", season = 1, episode = 3)
        val exact = DanmakuSubtitleMatchEngine.Candidate("a", "葬送的芙莉莲 S01E03", workId = "w1")
        val fuzzy = DanmakuSubtitleMatchEngine.Candidate("b", "葬送的芙莉莲 第3话")
        val wrongSeason = DanmakuSubtitleMatchEngine.Candidate("c", "葬送的芙莉莲 S02E03", workId = "w1")
        val ova = DanmakuSubtitleMatchEngine.Candidate("d", "葬送的芙莉莲 OVA", workId = "w1",
            kind = DanmakuSubtitleMatchEngine.Kind.OVA)
        val d = DanmakuSubtitleMatchEngine.decide(media, listOf(fuzzy, wrongSeason, ova, exact))
        assertEquals(DanmakuSubtitleMatchEngine.Verdict.MATCHED, d.verdict)
        assertEquals("a", d.best!!.candidate.id)
        assertEquals(2, d.ranked.size) // 季度冲突与 OVA 已剔除
        assertEquals(1 to 3, DanmakuSubtitleMatchEngine.parseEpisodeToken("S01E03"))
        assertEquals(0 to 12, DanmakuSubtitleMatchEngine.parseEpisodeToken("第12集"))
        // 并列最高分不自动选
        val tie = DanmakuSubtitleMatchEngine.decide(media, listOf(exact, exact.copy(id = "a2")))
        assertEquals(DanmakuSubtitleMatchEngine.Verdict.AMBIGUOUS, tie.verdict)
        // 无关标题低于阈值拒绝
        val none = DanmakuSubtitleMatchEngine.decide(media,
            listOf(DanmakuSubtitleMatchEngine.Candidate("x", "完全无关的片子")))
        assertEquals(DanmakuSubtitleMatchEngine.Verdict.REJECTED, none.verdict)
    }

    @Test fun pronunciationUserAndPhrasePriority() {
        val entries = listOf(
            PronunciationLexiconResolver.Entry("行", "hang"),
            PronunciationLexiconResolver.Entry("行长", "hangzhang"),
            PronunciationLexiconResolver.Entry("行长", "hang-zhang", userDefined = true),
            PronunciationLexiconResolver.Entry("嗯", ""),
        )
        assertEquals("hang-zhang来了", PronunciationLexiconResolver.apply("行长来了嗯", entries))
        assertEquals("原文保留", PronunciationLexiconResolver.apply("原文保留", entries))
        val segs = PronunciationLexiconResolver.segments("第一句。第二句！尾巴")
        assertEquals(3, segs.size)
        assertTrue(segs.zipWithNext().all { (a, b) -> a.end <= b.start })
        assertEquals("v-book", PronunciationLexiconResolver.voiceFor("路人",
            mapOf("主角" to "v-hero"), "v-book", "v-global"))
        assertEquals("v-hero", PronunciationLexiconResolver.voiceFor("主角",
            mapOf("主角" to "v-hero"), "v-book", "v-global"))
    }

    @Test fun listeningStatsDedupeAndNoSkipInflation() {
        val iv = listOf(
            ListeningStatsEngine.Interval("e1", "t1", 0, 60_000, 1_000),
            ListeningStatsEngine.Interval("e1", "t1", 0, 60_000, 1_000), // 重复回调
            ListeningStatsEngine.Interval("e2", "t1", 30_000, 90_000, 61_000), // 重叠回放
            ListeningStatsEngine.Interval("e3", "t1", 170_000, 180_000, 200_000), // 跳播尾巴
        )
        val s = ListeningStatsEngine.summarize(iv, mapOf("t1" to 180_000L))
        assertEquals(100_000L, s.totalListenedMs) // 并集 0-90s + 170-180s，不虚增
        val t = s.tracks.single()
        assertEquals(1, t.effectivePlays)
        assertEquals(0, t.completedPlays) // 覆盖 100/180 < 90%
        // 备份恢复幂等
        assertEquals(3, ListeningStatsEngine.mergeRestore(iv, iv).size)
    }
}
