package dev.yingzhou.app.reader

import dev.yingzhou.app.data.*
import dev.yingzhou.app.player.PlaybackItem
import org.junit.Assert.*
import org.junit.Test

class ReadingResumeRulesTest {
    private val token = "opaque\$chapter+%20"
    private fun groups(vararg ids: String) = listOf(PlayGroup("line", ids.map { Episode("同名", it) }))
    private val old = PlaybackItem("book", "同名", PlayerData(), "source", "book", 0, 0, token, 0L,
        Vod(), groups(token), "old-extend", pythonPath = "old-path", sourceKind = "PYTHON")
    private val moved = old.copy(episodeIndex = 1, groups = groups("inserted", token),
        sourceExtend = "new-extend", pythonPath = "new-path")

    @Test fun remoteHistoryWithoutTrustedTokenRequiresDirectory() {
        assertTrue(ReadingResumeRules.hasHistory(12L, "第十章", ""))
        assertTrue(ReadingResumeRules.hasHistory(0L, "仅有章名", ""))
        assertTrue(ReadingResumeRules.hasHistory(12L, "", ""))
        assertTrue(ReadingResumeRules.hasHistory(0L, "", "obsolete"))
        assertFalse(ReadingResumeRules.hasHistory(0L, "", ""))
        assertNull(ReadingResumeRules.locate("PYTHON", "book", "", 0, listOf(Triple(0, 0, token))))
    }

    @Test fun uniqueOpaqueTokenCanMoveAcrossGroupsAndIndices() {
        val chapters = listOf(Triple(0, 0, "new"), Triple(1, 2, token))
        assertEquals(1 to 2, ReadingResumeRules.locate("PYTHON", "book", token, 0, chapters))
        assertNull(ReadingResumeRules.locate("PYTHON", "book", token, 0, chapters + Triple(0, 1, token)))
        val keys = ReadingResumeRules.migration(old, moved)!!
        assertEquals(ReadingChapterIdentity.storageHash(old), keys.from)
        assertEquals(ReadingChapterIdentity.storageHash(moved), keys.to)
        assertNotEquals(keys.from, keys.to)
        val differentGroup = old.copy(groupIndex = 1, groups = groups("other") + groups(token))
        assertNotNull(ReadingResumeRules.migration(old, differentGroup))
    }

    @Test fun noGuessingByNameIndexSourceOrOpaquePrefix() {
        for (invalid in listOf(moved.copy(sourceId = "another"), moved.copy(vodId = "other"),
            moved.copy(sourceKind = "LEGADO"), moved.copy(episodeToken = "opaque\$chapter+ "),
            moved.copy(groups = groups(token, token)), moved.copy(groups = groups(token, "other")),
            moved.copy(groups = emptyList()), moved.copy(episodeToken = ""), old)) {
            assertNull(ReadingResumeRules.migration(old, invalid))
        }
        assertNull(ReadingResumeRules.migration(old.copy(sourceKind = "CMS"), moved))
        assertNull(ReadingResumeRules.migration(old.copy(groups = groups(token, token)), moved))
    }

    @Test fun missingOrDuplicatePreviousCatalogCannotMigrateOffsets() {
        assertNull(ReadingResumeRules.migration(old.copy(groups = emptyList()), moved))
        assertNull(ReadingResumeRules.migration(old.copy(groups = groups(token, token)), moved))
        assertNull(ReadingResumeRules.migration(old.copy(groups = groups("another")), moved))
        assertNull(ReadingResumeRules.migration(old, moved.copy(episodeIndex = 0)))
    }

    @Test fun sameTitleDoesNotMakeDifferentOpaqueChaptersEquivalent() {
        val changed = moved.copy(episodeToken = token + "x", groups = groups("inserted", token + "x"))
        assertNull(ReadingResumeRules.migration(old, changed))
        assertNotNull(ReadingResumeRules.migration(old, moved))
    }

    @Test fun pageAndPixelPairTextAndRichMigrateOnlyToAbsentKeys() {
        val plan = ReadingResumeRules.migration(old, moved)!!
        val prefixes = listOf("p_", "text_", "rich_")
        val offsets = mutableMapOf<String, Any>("p_" + plan.from to "7,183", "text_" + plan.from to 829,
            "rich_" + plan.from to 51, "text_" + plan.to to 0)
        val changes = ReadingResumeRules.missingKeys(plan, prefixes, offsets::containsKey)
        changes.forEach { offsets[it.to] = offsets.getValue(it.from) }
        assertEquals(2, changes.size)
        assertEquals("7,183", offsets["p_" + plan.to])
        assertEquals(0, offsets["text_" + plan.to])
        assertEquals(51, offsets["rich_" + plan.to])
        assertEquals("7,183", offsets["p_" + plan.from])
        assertTrue(ReadingResumeRules.missingKeys(plan, prefixes, offsets::containsKey).isEmpty())
        assertTrue(ReadingResumeRules.missingKeys(plan, prefixes) { false }.isEmpty())
    }

    @Test fun trialReadingNeverAutoAddsOnlyShelfBooksRecordProgress() {
        // 试读不入架：未在架的文字/图片书读过也不自动转正，明确加入才写回进度。
        assertFalse(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.TEXT, false))
        assertTrue(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.TEXT, true))
        assertTrue(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.IMAGES, true))
        assertFalse(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.IMAGES, false))
        assertFalse(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.VIDEO, true))
        assertFalse(ReadingResumeRules.shouldRecordShelfProgress(ContentKind.VIDEO, false))
    }

    @Test fun loadingAndPriorDirectoryRequestsCannotSelectOldChapters() {
        assertTrue(ReadingResumeRules.canSelect(true, 1, 1)) // 刷新中点已显示章节不被吞
        assertFalse(ReadingResumeRules.canSelect(false, 1, 2))
        assertTrue(ReadingResumeRules.canSelect(false, 2, 2))
    }
}
