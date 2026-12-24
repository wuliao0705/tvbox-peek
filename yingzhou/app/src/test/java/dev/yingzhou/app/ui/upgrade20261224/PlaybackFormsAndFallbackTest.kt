package dev.yingzhou.app.ui.upgrade20261224

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackFormsAndFallbackTest {

    // ---- 五形态解析 ----

    @Test fun longVideoTrustedGoesRich() {
        assertEquals(
            PlaybackForm.LONG_VIDEO_RICH,
            PlaybackForms.resolve(PlaybackContentKind.LONG_VIDEO, metadataTrusted = true),
        )
    }

    @Test fun longVideoUntrustedFallsBackNative() {
        assertEquals(
            PlaybackForm.LONG_VIDEO_NATIVE,
            PlaybackForms.resolve(PlaybackContentKind.LONG_VIDEO, metadataTrusted = false),
        )
    }

    @Test fun shortDramaNeverChangesWithMetadata() {
        assertEquals(
            PlaybackForm.SHORT_DRAMA,
            PlaybackForms.resolve(PlaybackContentKind.SHORT_DRAMA, metadataTrusted = true),
        )
        assertEquals(
            PlaybackForm.SHORT_DRAMA,
            PlaybackForms.resolve(PlaybackContentKind.SHORT_DRAMA, metadataTrusted = false),
        )
    }

    @Test fun liveAndMusicResolveDirectly() {
        assertEquals(PlaybackForm.LIVE, PlaybackForms.resolve(PlaybackContentKind.LIVE, true))
        assertEquals(PlaybackForm.MUSIC, PlaybackForms.resolve(PlaybackContentKind.MUSIC, true))
    }

    @Test fun onlyLongVideoQueriesMetadata() {
        assertTrue(PlaybackForms.shouldQueryMetadata(PlaybackContentKind.LONG_VIDEO))
        assertFalse(PlaybackForms.shouldQueryMetadata(PlaybackContentKind.SHORT_DRAMA))
        assertFalse(PlaybackForms.shouldQueryMetadata(PlaybackContentKind.LIVE))
        assertFalse(PlaybackForms.shouldQueryMetadata(PlaybackContentKind.MUSIC))
    }

    @Test fun fiveFormsCanvasAndGesture() {
        assertEquals(CanvasRatio.LANDSCAPE_16_9, PlaybackForms.spec(PlaybackForm.LONG_VIDEO_RICH).canvas)
        assertEquals(CanvasRatio.LANDSCAPE_16_9, PlaybackForms.spec(PlaybackForm.LONG_VIDEO_NATIVE).canvas)
        assertEquals(CanvasRatio.PORTRAIT_9_16, PlaybackForms.spec(PlaybackForm.SHORT_DRAMA).canvas)
        assertEquals(CanvasRatio.LIVE_PREVIEW_SCROLLABLE, PlaybackForms.spec(PlaybackForm.LIVE).canvas)
        assertEquals(CanvasRatio.SQUARE_1_1, PlaybackForms.spec(PlaybackForm.MUSIC).canvas)
        assertEquals(
            CoreGesture.VERTICAL_SWIPE_EPISODE,
            PlaybackForms.spec(PlaybackForm.SHORT_DRAMA).coreGesture,
        )
        assertEquals(
            CoreGesture.CHANNEL_LIST_SCROLL,
            PlaybackForms.spec(PlaybackForm.LIVE).coreGesture,
        )
    }

    @Test fun noFormShowsSocialColumn() {
        PlaybackForms.allForms.forEach { form ->
            assertFalse("social column must stay off: $form", PlaybackForms.spec(form).showsSocialColumn)
        }
        assertEquals(5, PlaybackForms.allForms.size)
    }

    @Test fun liveCanvasScrollsAwayOthersDoNot() {
        assertTrue(PlaybackForms.spec(PlaybackForm.LIVE).canvasScrollsAway)
        assertFalse(PlaybackForms.spec(PlaybackForm.LONG_VIDEO_RICH).canvasScrollsAway)
        assertFalse(PlaybackForms.spec(PlaybackForm.SHORT_DRAMA).canvasScrollsAway)
        assertFalse(PlaybackForms.spec(PlaybackForm.MUSIC).canvasScrollsAway)
    }

    @Test fun dramaDenseAndImmersive() {
        val drama = PlaybackForms.spec(PlaybackForm.SHORT_DRAMA)
        assertTrue(drama.episodeListDense)
        assertTrue(drama.immersiveOnPlay)
        assertFalse(drama.usesMetadataEnhancement)
    }

    // ---- 无元数据兜底：缺项收起 ----

    @Test fun missingItemsCollapseWithoutPlaceholder() {
        val presence = MetadataPresence(synopsis = true, cover = true)
        assertEquals(listOf(MetaItem.SYNOPSIS, MetaItem.COVER), MetadataFallback.visibleItems(presence))
        assertTrue(MetadataFallback.collapsedItems(presence).contains(MetaItem.RATING_TMDB))
        MetaItem.entries.forEach { item ->
            assertFalse(MetadataFallback.reservesSpaceForMissing(item))
        }
    }

    @Test fun emptyPresenceShowsNothingAndNoRatingBar() {
        val presence = MetadataPresence()
        assertTrue(MetadataFallback.visibleItems(presence).isEmpty())
        assertFalse(MetadataFallback.showsRatingBar(presence))
    }

    @Test fun ratingBarShowsWhenEitherSourcePresent() {
        assertTrue(MetadataFallback.showsRatingBar(MetadataPresence(tmdbRating = true)))
        assertTrue(MetadataFallback.showsRatingBar(MetadataPresence(doubanRating = true)))
    }

    @Test fun visibleItemsKeepFixedOrder() {
        val presence = MetadataPresence(genre = true, doubanRating = true, cast = true, tmdbRating = true)
        assertEquals(
            listOf(MetaItem.RATING_TMDB, MetaItem.RATING_DOUBAN, MetaItem.CAST, MetaItem.GENRE),
            MetadataFallback.visibleItems(presence),
        )
    }

    // ---- 评分带来源量纲、不融合 ----

    @Test fun dualRatingsStaySeparateWithSourceAndScale() {
        val badges = MetadataFallback.ratingBadges(tmdb = 8.4, douban = 8.7)
        assertEquals(2, badges.size)
        assertEquals("TMDB 8.4/10", badges[0].displayText)
        assertEquals("豆瓣 8.7/10", badges[1].displayText)
        // 不融合：不存在平均分 8.55 的徽标
        assertTrue(badges.none { it.value == (8.4 + 8.7) / 2 })
    }

    @Test fun invalidRatingsDropped() {
        assertTrue(MetadataFallback.ratingBadges(null, null).isEmpty())
        assertTrue(MetadataFallback.ratingBadges(0.0, -1.0).isEmpty())
        assertTrue(MetadataFallback.ratingBadges(Double.NaN, 10.5).isEmpty())
        assertEquals(1, MetadataFallback.ratingBadges(9.0, null).size)
    }

    // ---- 封面兜底 ----

    @Test fun coverSelectionFallbackChain() {
        assertEquals(
            MetadataFallback.CoverKind.SOURCE_COVER,
            MetadataFallback.coverKind(hasSourceCover = true, sourceCoverQualityOk = true, hasTrustedPoster = true),
        )
        assertEquals(
            MetadataFallback.CoverKind.METADATA_POSTER,
            MetadataFallback.coverKind(hasSourceCover = true, sourceCoverQualityOk = false, hasTrustedPoster = true),
        )
        assertEquals(
            MetadataFallback.CoverKind.TITLE_CARD,
            MetadataFallback.coverKind(hasSourceCover = false, sourceCoverQualityOk = false, hasTrustedPoster = false),
        )
        assertEquals(
            MetadataFallback.CoverKind.TITLE_CARD,
            MetadataFallback.coverKind(hasSourceCover = true, sourceCoverQualityOk = false, hasTrustedPoster = false),
        )
    }

    @Test fun titleCardFallsBackWithoutFabricating() {
        assertEquals("某剧", MetadataFallback.titleCard(" 某剧 ", "源A").title)
        assertEquals("源A", MetadataFallback.titleCard("  ", "源A").title)
        assertEquals("—", MetadataFallback.titleCard("", "").title)
        assertTrue(MetadataFallback.titleCard("某剧", "源A").showSourceBadge)
    }

    // ---- 匹配可信度 ----

    @Test fun metadataTrustRequiresTitlePlusYearOrType() {
        assertTrue(
            MetadataFallback.metadataTrusted(
                MetadataFallback.MatchEvidence(titleMatch = true, yearMatch = true),
            ),
        )
        assertTrue(
            MetadataFallback.metadataTrusted(
                MetadataFallback.MatchEvidence(titleMatch = true, typeMatch = true, seasonMatch = true),
            ),
        )
        // 只有标题像：不可信
        assertFalse(
            MetadataFallback.metadataTrusted(MetadataFallback.MatchEvidence(titleMatch = true)),
        )
    }

    @Test fun metadataTrustRejectsAnyExplicitMismatch() {
        assertFalse(
            MetadataFallback.metadataTrusted(
                MetadataFallback.MatchEvidence(titleMatch = false, yearMatch = true),
            ),
        )
        assertFalse(
            MetadataFallback.metadataTrusted(
                MetadataFallback.MatchEvidence(titleMatch = true, yearMatch = false, typeMatch = true),
            ),
        )
        assertFalse(
            MetadataFallback.metadataTrusted(
                MetadataFallback.MatchEvidence(titleMatch = true, yearMatch = true, seasonMatch = false),
            ),
        )
    }

    @Test fun socialStatsOnlyWithRealData() {
        assertTrue(MetadataFallback.visibleSocialStats(hasRealSourceData = false).isEmpty())
        assertTrue(MetadataFallback.visibleSocialStats(hasRealSourceData = true).isNotEmpty())
    }
}
