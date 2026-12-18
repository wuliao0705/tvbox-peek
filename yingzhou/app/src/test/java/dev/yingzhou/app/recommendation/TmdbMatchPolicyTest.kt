package dev.yingzhou.app.recommendation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TmdbMatchPolicyTest {
    @Test fun skipsCategoriesWithoutTmdb() {
        assertTrue(TitleDetailRules.shouldSkipTmdbMatch("真人短剧", "", "", "全191集"))
        assertTrue(TitleDetailRules.shouldSkipTmdbMatch("漫剧", "", "", ""))
        assertTrue(TitleDetailRules.shouldSkipTmdbMatch("伦理", "", "", ""))
        assertTrue(TitleDetailRules.shouldSkipTmdbMatch("", "成人", "", ""))
    }
    @Test fun normalTitlesStillMatch() {
        assertFalse(TitleDetailRules.shouldSkipTmdbMatch("国产剧", "剧情", "", "更新至10集"))
        assertFalse(TitleDetailRules.shouldSkipTmdbMatch("电影", "", "", ""))
        assertFalse(TitleDetailRules.shouldSkipTmdbMatch("", "", "", ""))
    }
    @Test fun entryLabelNeutralOnFailure() {
        assertEquals("TMDB 详情", TitleDetailRules.tmdbEntryLabel(
            TitleDetailRules.TmdbEntryState.NOT_MATCHED, null))
        assertEquals("TMDB 详情", TitleDetailRules.tmdbEntryLabel(
            TitleDetailRules.TmdbEntryState.LOADING, null))
    }
}
