package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.ChangeSourceRules
import dev.yingzhou.app.reader.ShelfPresence
import dev.yingzhou.app.reader.TrialReadRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 集中攻坚 UI 纯规则：换源执行顺序/回滚、试读退出、全书搜索、大卡信息行、分页修正。 */
class ArchiveConcentrateUiRulesTest {

    private fun plan(progress: Int = 2, remaps: Int = 1) = ChangeSourceRules.MigrationPlan(
        match = ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR,
        group = "玄幻", createGroup = false, pinned = true,
        progressIndex = progress,
        progressReason = ChangeSourceRules.ProgressReason.CHAPTER_NUMBER,
        cacheRemaps = List(remaps) { ChangeSourceRules.CacheRemap("old$it", "new$it", it) },
    )

    @Test fun changeSourceStepsRemoveOldLast() {
        val steps = ChangeSourceRules.executionSteps(onShelf = true, plan())
        assertEquals(
            listOf(
                ChangeSourceRules.MigrationStep.ADD_NEW,
                ChangeSourceRules.MigrationStep.APPLY_GROUP_PIN,
                ChangeSourceRules.MigrationStep.RECORD_PROGRESS,
                ChangeSourceRules.MigrationStep.REMAP_CACHE,
                ChangeSourceRules.MigrationStep.REMOVE_OLD,
            ), steps)
        // 无进度/无缓存时跳过对应步，删旧仍在最后。
        val bare = ChangeSourceRules.executionSteps(true, plan(progress = -1, remaps = 0))
        assertEquals(ChangeSourceRules.MigrationStep.REMOVE_OLD, bare.last())
        assertFalse(ChangeSourceRules.MigrationStep.RECORD_PROGRESS in bare)
        // 试读不写书架。
        assertTrue(ChangeSourceRules.executionSteps(onShelf = false, plan()).isEmpty())
    }

    @Test fun changeSourceRollbackOnlyForNewlyCreated() {
        assertTrue(ChangeSourceRules.shouldRollbackNew(newPreexisting = false, removeOldDone = false))
        // 新书原本独立在架：失败绝不删用户原有记录。
        assertFalse(ChangeSourceRules.shouldRollbackNew(newPreexisting = true, removeOldDone = false))
        assertFalse(ChangeSourceRules.shouldRollbackNew(newPreexisting = false, removeOldDone = true))
    }

    @Test fun changeSourceCandidatesSameAuthorFirst() {
        val items = listOf("name-only" to ChangeSourceRules.BookMatch.NAME_ONLY_AUTHOR_MISSING,
            "same" to ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR,
            "same2" to ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR)
        assertEquals(listOf("same", "same2", "name-only"),
            ChangeSourceRules.sortCandidates(items) { it.second }.map { it.first })
    }

    @Test fun trialExitDecision() {
        assertEquals(TrialReadRules.ExitDecision.PROMPT_ADD_TO_SHELF,
            TrialReadRules.exitDecision(ShelfPresence.NOT_SHELF, readSomething = true, promptedAlready = false))
        // 中途已加入/没读过/已提示/书架未加载：静默退出。
        for ((presence, read, prompted) in listOf(
            Triple(ShelfPresence.ON_SHELF, true, false),
            Triple(ShelfPresence.NOT_SHELF, false, false),
            Triple(ShelfPresence.NOT_SHELF, true, true),
            Triple(ShelfPresence.UNKNOWN, true, false),
        )) assertEquals(TrialReadRules.ExitDecision.EXIT_SILENTLY,
            TrialReadRules.exitDecision(presence, read, prompted))
    }

    @Test fun wholeBookScanPlanCachedFirstThenNearest() {
        val plan = WholeBookSearchRules.scanPlan(
            totalChapters = 10, currentIndex = 5, cached = setOf(8, 2))
        assertEquals(listOf(2, 8), plan.take(2))
        assertEquals(5, plan[2]) // 未缓存按距当前章远近
        assertEquals((0..9).toSet(), plan.toSet())
        assertTrue(WholeBookSearchRules.scanPlan(0, 0, emptySet()).isEmpty())
    }

    @Test fun wholeBookScanPlanCapsAndKeepsCurrent() {
        val plan = WholeBookSearchRules.scanPlan(
            totalChapters = 5000, currentIndex = 4000, cached = (0..50).toSet(),
            maxChapters = 100)
        assertEquals(100, plan.size)
        assertTrue(4000 in plan)
        assertTrue(plan.take(51).all { it in 0..50 }) // 已缓存优先保留
    }

    @Test fun textSearchScopesSingleRangeAll() {
        // 某一章 / 第X到第Y章 / 全部：章号 1 起，越界钳制、写反交换。
        assertEquals(4..4, WholeBookSearchRules.resolveRange(5, 5, 100))
        assertEquals(9..19, WholeBookSearchRules.resolveRange(20, 10, 100))
        assertEquals(0..99, WholeBookSearchRules.resolveRange(0, 9999, 100))
        assertEquals(null, WholeBookSearchRules.resolveRange(1, 2, 0))
        val ranged = WholeBookSearchRules.scanPlan(
            totalChapters = 100, currentIndex = 50, cached = setOf(3, 15),
            range = WholeBookSearchRules.resolveRange(10, 20, 100))
        assertEquals((9..19).toSet(), ranged.toSet())
        assertEquals(15, ranged.first()) // 范围内已缓存先扫，范围外缓存不混入
        val single = WholeBookSearchRules.scanPlan(
            totalChapters = 100, currentIndex = 50, cached = emptySet(),
            range = WholeBookSearchRules.resolveRange(7, 7, 100))
        assertEquals(listOf(6), single)
    }

    @Test fun wholeBookHitsCappedSortedDeduped() {
        val text = "剑来 ".repeat(50)
        val hits = WholeBookSearchRules.hitsInChapter(0, 3, "第三章", text, "剑来")
        assertEquals(WholeBookSearchRules.MAX_HITS_PER_CHAPTER, hits.size)
        assertTrue(hits.all { it.fraction in 0f..1f })
        val merged = WholeBookSearchRules.mergeHits(
            hits + hits + WholeBookSearchRules.hitsInChapter(0, 1, "第一章", "剑来", "剑来"))
        assertEquals(1, merged.first().episodeIndex)
        assertEquals(hits.size + 1, merged.size)
        assertTrue(WholeBookSearchRules.hitsInChapter(0, 0, "", "正文", "  ").isEmpty())
    }

    @Test fun discoveryCardMetaLineAuthorWordCountStatus() {
        val book = Vod(vodName = "书", author = "作者甲", wordCount = "120万字",
            vodRemarks = "玄幻·连载中·120万字", typeName = "玄幻")
        assertEquals("作者甲 · 120万字 · 连载中", readingCardMetaLine(book))
        // 字数只在 remarks、状态完结。
        val remarksOnly = Vod(vodName = "书", author = "作者乙",
            vodRemarks = "都市·已完结·88万字")
        assertEquals("作者乙 · 88万字 · 已完结", readingCardMetaLine(remarksOnly))
        // 源没给的不编造。
        assertEquals("作者丙", readingCardMetaLine(Vod(vodName = "书", author = "作者丙")))
        assertEquals("", readingCardMetaLine(Vod(vodName = "书")))
    }

}
