package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingDetailRulesTest {

    @Test fun trialPresenceRequiresLoadedShelf() {
        assertEquals(ShelfPresence.UNKNOWN, TrialReadRules.presence(false, false))
        assertEquals(ShelfPresence.UNKNOWN, TrialReadRules.presence(false, true))
        assertEquals(ShelfPresence.NOT_SHELF, TrialReadRules.presence(true, false))
        assertEquals(ShelfPresence.ON_SHELF, TrialReadRules.presence(true, true))
        assertTrue(TrialReadRules.isTrial(ShelfPresence.NOT_SHELF))
        assertFalse(TrialReadRules.isTrial(ShelfPresence.UNKNOWN))
    }

    @Test fun trialReadingDoesNotRecordOrPromoteImplicitly() {
        for (kind in listOf(ContentKind.TEXT, ContentKind.IMAGES, ContentKind.VIDEO)) {
            assertFalse(TrialReadRules.shouldRecordShelfProgress(kind, ShelfPresence.NOT_SHELF))
            assertFalse(TrialReadRules.shouldRecordShelfProgress(kind, ShelfPresence.UNKNOWN))
        }
        assertTrue(TrialReadRules.shouldRecordShelfProgress(ContentKind.TEXT, ShelfPresence.ON_SHELF))
        assertFalse(TrialReadRules.shouldRecordShelfProgress(ContentKind.VIDEO, ShelfPresence.ON_SHELF))
        // 转正只走明确加入，且书架未加载/已在架/忙碌时不许写。
        assertTrue(TrialReadRules.canPromote(shelfLoaded = true, alreadyOnShelf = false, busy = false))
        assertFalse(TrialReadRules.canPromote(shelfLoaded = false, alreadyOnShelf = false, busy = false))
        assertFalse(TrialReadRules.canPromote(shelfLoaded = true, alreadyOnShelf = true, busy = false))
        assertFalse(TrialReadRules.canPromote(shelfLoaded = true, alreadyOnShelf = false, busy = true))
    }

    @Test fun exitPromptGatedByShelfCheckAtExit() {
        // 退出当刻查书架：已加入（哪怕进入时是试读）不再提示。
        assertFalse(TrialReadRules.shouldPromptOnExit(ShelfPresence.ON_SHELF, true, false))
        assertTrue(TrialReadRules.shouldPromptOnExit(ShelfPresence.NOT_SHELF, true, false))
        assertFalse(TrialReadRules.shouldPromptOnExit(ShelfPresence.UNKNOWN, true, false))
        assertFalse(TrialReadRules.shouldPromptOnExit(ShelfPresence.NOT_SHELF, false, false))
        assertFalse(TrialReadRules.shouldPromptOnExit(ShelfPresence.NOT_SHELF, true, true))
    }

    @Test fun copyableUrlOnlyPublicHttpWithoutSourceOptions() {
        assertEquals("https://example.com/book/1",
            DetailMoreMenuRules.copyableUrl(" https://example.com/book/1 "))
        // Legado 请求选项（含请求头）绝不带进剪贴板。
        assertEquals("https://example.com/book/1",
            DetailMoreMenuRules.copyableUrl("https://example.com/book/1,{\"headers\":{\"Cookie\":\"x\"}}"))
        assertNull(DetailMoreMenuRules.copyableUrl("12345"))
        assertNull(DetailMoreMenuRules.copyableUrl("javascript:alert(1)"))
        assertNull(DetailMoreMenuRules.copyableUrl("https://user:pass@example.com/book"))
        assertNull(DetailMoreMenuRules.copyableUrl("https://example.com/a b"))
        assertNull(DetailMoreMenuRules.copyableUrl(""))
    }

    @Test fun moreMenuStateGatesLowFrequencyItems() {
        val trial = DetailMoreMenuRules.menu(
            bookId = "https://example.com/book/1", tocIsDetailPage = true, tocDeclared = false,
            onShelf = false, chapterCount = 10)
        assertEquals("https://example.com/book/1", trial.bookUrl)
        assertEquals(trial.bookUrl, trial.tocUrl)
        assertEquals(DetailMoreMenuRules.TocUrl.SAME_AS_BOOK, trial.tocUrlKind)
        assertFalse(trial.canEditInfo)
        assertFalse(trial.canChangeGroup)
        assertTrue(trial.canClearCache)

        val declared = DetailMoreMenuRules.menu(
            bookId = "opaque-id", tocIsDetailPage = false, tocDeclared = true,
            onShelf = true, chapterCount = 0)
        assertNull(declared.bookUrl)
        assertNull(declared.tocUrl)
        assertEquals(DetailMoreMenuRules.TocUrl.DECLARED_UNAVAILABLE, declared.tocUrlKind)
        assertTrue(declared.canEditInfo)
        assertTrue(declared.canChangeGroup)
        assertFalse(declared.canClearCache)

        val cms = DetailMoreMenuRules.menu("42", tocIsDetailPage = false, tocDeclared = false,
            onShelf = true, chapterCount = 3)
        assertEquals(DetailMoreMenuRules.TocUrl.NOT_APPLICABLE, cms.tocUrlKind)
        assertNull(cms.tocUrl)
    }

    @Test fun editedInfoValidation() {
        assertNull(DetailMoreMenuRules.editedInfo("  ", "作者", "简介"))
        val edited = DetailMoreMenuRules.editedInfo(" 新书名 ", " 作者 ", " 简介\n第二行 ")
        assertEquals(Triple("新书名", "作者", "简介\n第二行"), edited)
        assertEquals(120, DetailMoreMenuRules.editedInfo("书".repeat(200), "", "")!!.first.length)
    }
}

class ChangeSourceRulesTest {

    private fun old(
        name: String = "斗破苍穹", author: String = "天蚕土豆", group: String = "玄幻",
        chapterIndex: Int = 2, chapterName: String = "第三章 客人", lastReadAt: Long = 100L,
    ) = ChangeSourceRules.OldBook(name, author, group, pinned = true,
        chapterIndex = chapterIndex, chapterName = chapterName, lastReadAt = lastReadAt)

    @Test fun sameNameSameAuthorInheritsEverything() {
        val candidate = ChangeSourceRules.Candidate("《斗破苍穹》", "作者：天蚕土豆",
            listOf("第一章 陨落", "第二章 斗气", "第三章 客人", "第四章 云岚"))
        val plan = ChangeSourceRules.plan(old(), candidate, listOf("默认", "玄幻"))!!
        assertEquals(ChangeSourceRules.BookMatch.SAME_NAME_AUTHOR, plan.match)
        assertEquals("玄幻", plan.group)
        assertFalse(plan.createGroup)
        assertTrue(plan.pinned)
        assertEquals(2, plan.progressIndex)
        assertEquals(ChangeSourceRules.ProgressReason.CHAPTER_NUMBER, plan.progressReason)
    }

    @Test fun sameNameDifferentAuthorRejected() {
        val candidate = ChangeSourceRules.Candidate("斗破苍穹", "别人", listOf("第一章"))
        assertNull(ChangeSourceRules.plan(old(), candidate, listOf("默认")))
        assertEquals(ChangeSourceRules.BookMatch.REJECT,
            ChangeSourceRules.matchBook("斗破苍穹", "天蚕土豆", "斗破苍穹续", "天蚕土豆"))
    }

    @Test fun missingAuthorMatchesByNameOnlyAndGroupCreatedWhenAbsent() {
        val candidate = ChangeSourceRules.Candidate("斗破苍穹", "", listOf("第一章", "第二章"))
        val plan = ChangeSourceRules.plan(old(), candidate, listOf("默认"))!!
        assertEquals(ChangeSourceRules.BookMatch.NAME_ONLY_AUTHOR_MISSING, plan.match)
        assertEquals("玄幻", plan.group)
        assertTrue(plan.createGroup)
        // 章号对不上（新目录只有两章）时按旧章序钳制。
        assertEquals(1, plan.progressIndex)
        assertEquals(ChangeSourceRules.ProgressReason.INDEX_CLAMPED, plan.progressReason)
    }

    @Test fun progressByTitleWhenNumberMissingAndNoHistoryStaysUnread() {
        val candidate = ChangeSourceRules.Candidate("斗破苍穹", "天蚕土豆",
            listOf("序章", "客人来访", "云岚宗"))
        val byTitle = ChangeSourceRules.plan(
            old(chapterName = "客人来访", chapterIndex = 0), candidate, listOf("默认"))!!
        assertEquals(1, byTitle.progressIndex)
        assertEquals(ChangeSourceRules.ProgressReason.CHAPTER_TITLE, byTitle.progressReason)

        val unread = ChangeSourceRules.plan(
            old(chapterIndex = 0, chapterName = "", lastReadAt = 0L), candidate, listOf("默认"))!!
        assertEquals(-1, unread.progressIndex)
        assertEquals(ChangeSourceRules.ProgressReason.NO_HISTORY, unread.progressReason)

        val empty = ChangeSourceRules.plan(old(),
            candidate.copy(chapterNames = emptyList()), listOf("默认"))!!
        assertEquals(-1, empty.progressIndex)
        assertEquals(ChangeSourceRules.ProgressReason.NO_CHAPTERS, empty.progressReason)
    }

    @Test fun cacheRemapOnlyUniqueSameChapterPairs() {
        val candidate = ChangeSourceRules.Candidate("斗破苍穹", "天蚕土豆",
            chapterNames = listOf("第一章 陨落", "第二章 斗气", "第二章 番外", "第四章 云岚"),
            chapterTokens = listOf("new1", "new2", "new2b", "new4"))
        val plan = ChangeSourceRules.plan(old(), candidate, listOf("默认"),
            oldChapterNames = listOf("第一章 陨落", "第二章 斗气大陆", "第三章 客人", "第四章 云岚"),
            oldChapterTokens = listOf("old1", "old2", "old3", "old4"))!!
        // 第一、四章唯一对应；第二章新目录章号重复不猜；第三章新目录没有，不映射。
        assertEquals(
            listOf(
                ChangeSourceRules.CacheRemap("old1", "new1", 0),
                ChangeSourceRules.CacheRemap("old4", "new4", 3),
            ), plan.cacheRemaps)
    }

    @Test fun cacheRemapRejectsMisalignedTokens() {
        val candidate = ChangeSourceRules.Candidate("斗破苍穹", "天蚕土豆",
            listOf("第一章"), listOf("new1", "extra"))
        assertTrue(ChangeSourceRules.cacheRemapPlan(
            listOf("第一章"), listOf("old1"), candidate).isEmpty())
        assertTrue(ChangeSourceRules.cacheRemapPlan(
            listOf("第一章"), emptyList(), candidate.copy(chapterTokens = listOf("new1"))).isEmpty())
    }
}
