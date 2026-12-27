package dev.yingzhou.app.ui.upgrade20261224

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 五形态骨架接线判定：点卡直达起播、形态、选集/源/上下集、页面规格落点。 */
class SkeletonWiringTest {

    // ---- 点卡分发 ----

    @Test fun cardTapGoesToSelectionPageWithoutAutoplay() {
        // 哥哥定：点视频先进入选择界面，点播放/选集才播。
        val d = SkeletonWiring.decideTap(SkeletonWiring.TapIntent.CARD, isFolder = false)
        assertEquals(SkeletonWiring.TapDestination.DETAIL, d.destination)
        assertFalse(d.autoplay)
        assertTrue(d.detailPreviewRetained)
    }

    @Test fun folderTapGoesToFolderWithoutAutoplay() {
        val d = SkeletonWiring.decideTap(SkeletonWiring.TapIntent.CARD, isFolder = true)
        assertEquals(SkeletonWiring.TapDestination.FOLDER, d.destination)
        assertFalse(d.autoplay)
    }

    @Test fun detailEntryGoesToPreviewWithoutAutoplay() {
        val d = SkeletonWiring.decideTap(
            SkeletonWiring.TapIntent.DETAIL_ENTRY, isFolder = false)
        assertEquals(SkeletonWiring.TapDestination.DETAIL, d.destination)
        assertFalse(d.autoplay)
        assertTrue(d.detailPreviewRetained)
    }

    @Test fun continueAndEpisodeTapAutoplay() {
        assertTrue(SkeletonWiring.decideTap(
            SkeletonWiring.TapIntent.CONTINUE, isFolder = false).autoplay)
        val ep = SkeletonWiring.decideTap(
            SkeletonWiring.TapIntent.EPISODE, isFolder = false)
        assertEquals(SkeletonWiring.TapDestination.PLAYER, ep.destination)
        assertTrue(ep.autoplay)
    }

    @Test fun folderWinsOverEveryIntent() {
        SkeletonWiring.TapIntent.entries.forEach { intent ->
            assertEquals(SkeletonWiring.TapDestination.FOLDER,
                SkeletonWiring.decideTap(intent, isFolder = true).destination)
        }
    }

    // ---- 内容大类与形态 ----

    @Test fun liveSourceKindWins() {
        assertEquals(PlaybackContentKind.LIVE, SkeletonWiring.contentKind(
            "电影", "", "", "", sourceKind = "LIVE"))
        assertEquals(PlaybackContentKind.LIVE, SkeletonWiring.contentKind(
            "体育直播", "", "", ""))
    }

    @Test fun shortDramaAndMusicKinds() {
        assertEquals(PlaybackContentKind.SHORT_DRAMA, SkeletonWiring.contentKind(
            "短剧", "", "", "更新至80集"))
        assertEquals(PlaybackContentKind.SHORT_DRAMA, SkeletonWiring.contentKind(
            "", "竖屏剧", "", ""))
        assertEquals(PlaybackContentKind.MUSIC, SkeletonWiring.contentKind(
            "音乐", "", "", ""))
        assertEquals(PlaybackContentKind.LONG_VIDEO, SkeletonWiring.contentKind(
            "电视剧", "国产剧", "", "更新至12集"))
        assertEquals(PlaybackContentKind.LONG_VIDEO, SkeletonWiring.contentKind(
            "", "", "", ""))
    }

    @Test fun richOnlyWhenMetadataTrustedLongVideo() {
        assertEquals(PlaybackForm.LONG_VIDEO_RICH, SkeletonWiring.formFor(
            "电视剧", "", "", "", metadataTrusted = true))
        assertEquals(PlaybackForm.LONG_VIDEO_NATIVE, SkeletonWiring.formFor(
            "电视剧", "", "", "", metadataTrusted = false))
    }

    @Test fun shortDramaNeverRichEvenIfTrusted() {
        val form = SkeletonWiring.formFor("短剧", "", "", "", metadataTrusted = true)
        assertEquals(PlaybackForm.SHORT_DRAMA, form)
        assertFalse(SkeletonWiring.showsExternalMetadata(form))
    }

    @Test fun liveAndMusicFormsIgnoreMetadata() {
        assertEquals(PlaybackForm.LIVE, SkeletonWiring.formFor(
            "直播", "", "", "", metadataTrusted = true))
        assertEquals(PlaybackForm.MUSIC, SkeletonWiring.formFor(
            "音乐", "", "", "", metadataTrusted = true))
        assertTrue(SkeletonWiring.showsExternalMetadata(PlaybackForm.LONG_VIDEO_RICH))
        assertFalse(SkeletonWiring.showsExternalMetadata(PlaybackForm.LONG_VIDEO_NATIVE))
    }

    @Test fun skeletonSlotsSameOrderAllForms() {
        val expected = listOf(
            SkeletonSlot.TOP_BAR, SkeletonSlot.CANVAS, SkeletonSlot.TITLE_INFO,
            SkeletonSlot.SOURCE_RAIL, SkeletonSlot.EPISODE_ROW,
            SkeletonSlot.PRIMARY_ACTIONS, SkeletonSlot.BOTTOM_BAR)
        PlaybackForm.entries.forEach { form ->
            assertEquals(expected, SkeletonWiring.skeletonSlots(form))
        }
    }

    // ---- 选集 / 源 / 上下集 ----

    @Test fun episodeWindowCentersAndShowsMore() {
        val w = SkeletonWiring.episodeWindow(total = 100, currentIndex = 50, visibleCount = 24)
        assertEquals(38, w.startIndex)
        assertEquals(62, w.endIndexExclusive)
        assertTrue(w.showMoreEntry)
    }

    @Test fun episodeWindowAllFitNoMoreEntry() {
        val w = SkeletonWiring.episodeWindow(total = 10, currentIndex = 3, visibleCount = 24)
        assertEquals(0, w.startIndex)
        assertEquals(10, w.endIndexExclusive)
        assertFalse(w.showMoreEntry)
        val empty = SkeletonWiring.episodeWindow(total = 0, currentIndex = 0, visibleCount = 24)
        assertEquals(0, empty.endIndexExclusive)
        assertFalse(empty.showMoreEntry)
    }

    @Test fun sourcePanelEntryOnlyWhenOverCapacity() {
        assertFalse(SkeletonWiring.sourcePanelEntryVisible(total = 4))
        assertTrue(SkeletonWiring.sourcePanelEntryVisible(total = 5))
        assertFalse(SkeletonWiring.sourcePanelEntryVisible(total = 0))
    }

    @Test fun prevNextLabelsCarryEpisodeNumbers() {
        val b = SkeletonWiring.prevNextButtons(prevPlayableIndex = 2, nextPlayableIndex = 5)
        assertTrue(b.prevEnabled)
        assertTrue(b.nextEnabled)
        assertEquals("上一集 第3集", b.prevLabel)
        assertEquals("下一集 第6集", b.nextLabel)
        assertEquals(UiTokens20261224.PRIMARY_ACTION_MAX_DP, b.heightDp)
    }

    @Test fun prevNextBoundaryDisabledNotHidden() {
        val first = SkeletonWiring.prevNextButtons(null, 1)
        assertFalse(first.prevEnabled)
        assertEquals("上一集", first.prevLabel)
        assertTrue(first.nextEnabled)
        val last = SkeletonWiring.prevNextButtons(8, null)
        assertTrue(last.prevEnabled)
        assertFalse(last.nextEnabled)
        assertEquals("下一集", last.nextLabel)
    }

    // ---- 首页 / 搜索 / 设置规格落点 ----

    @Test fun homeSynopsisTwoLinesAndNoContinueWatching() {
        assertEquals(2, SkeletonWiring.homeSynopsisMaxLines())
        assertFalse(PageSpecs.homeSpec().showContinueWatching)
        assertEquals(PageSpecs.FunctionPanelKind.FOUR_GRID,
            PageSpecs.homeSpec().functionPanel)
    }

    @Test fun searchZoneMatchesSpec() {
        assertEquals(UiTokens20261224.SEARCH_ZONE_DP, SkeletonWiring.searchZoneDp())
        assertTrue(PageSpecs.searchSpec().independentPage)
        assertTrue(PageSpecs.searchSpec().groupBySource)
    }

    @Test fun settingsRowMinNeverShrinks() {
        assertEquals(70, SkeletonWiring.settingsRowMinDp(70))
        assertEquals(PageSpecs.settingsSpec().rowMinDp,
            SkeletonWiring.settingsRowMinDp(48))
        assertTrue(SkeletonWiring.settingsRowMinDp(48) >= UiTokens20261224.MIN_TOUCH_DP)
    }
}
