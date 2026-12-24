package dev.yingzhou.app.data.identity

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.LibraryStore
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.player.LineFailureDiagnosis
import org.junit.Assert.*
import org.junit.Test

/** 线路D：统一身份/跨源续播/自愈择优接线层。 */
class IdentityWiringTest {

    private fun history(
        sourceId: String = "siteA", vodId: String = "a1", name: String = "庆余年",
        typeName: String = "国产剧", remarks: String = "更新至10集",
        episodeName: String = "第3集", positionMs: Long = 600_000L,
        durationMs: Long = 2_700_000L, updatedAt: Long = 100L,
        episodeUrl: String = "tok3",
    ) = LibraryStore.HistoryEntry(
        sourceId = sourceId, vodId = vodId, vodName = name, vodRemarks = remarks,
        typeName = typeName, episodeIndex = 2, episodeName = episodeName,
        episodeUrl = episodeUrl, positionMs = positionMs,
        durationMs = durationMs, updatedAt = updatedAt,
    )

    private val vod = Vod(vodId = "b9", vodName = "庆余年", vodYear = "2024", typeName = "电视剧")

    private fun groups() = listOf(
        PlayGroup("夸克4K", (1..5).map { Episode("第${it}集", "https://pan.example/$it") }),
        PlayGroup("直链", (1..5).map { Episode("第${it}集", "https://cdn.example/$it.m3u8") }),
    )

    // ---------- 身份 ----------

    @Test fun kindOfTypeNameMapping() {
        assertEquals(WorkKind.VIDEO, IdentityWiring.kindOfTypeName(""))
        assertEquals(WorkKind.VIDEO, IdentityWiring.kindOfTypeName("电视剧"))
        assertEquals(WorkKind.SHORT_DRAMA, IdentityWiring.kindOfTypeName("短剧"))
        assertEquals(WorkKind.NOVEL, IdentityWiring.kindOfTypeName("小说"))
        assertEquals(WorkKind.COMIC, IdentityWiring.kindOfTypeName("漫画"))
        assertEquals(WorkKind.LIVE, IdentityWiring.kindOfTypeName("直播"))
    }

    @Test fun entityIdDeterministicAndBlankTitleEmpty() {
        val a = IdentityWiring.entityIdFor("庆余年", "电视剧", "2024")
        assertEquals(a, IdentityWiring.entityIdFor("庆余年", "电视剧", "2024"))
        assertTrue(a.contains("2024"))
        assertEquals("", IdentityWiring.entityIdFor("  ", "电视剧", ""))
        // 年份字段有无会让 entityId 不同——所以跨源匹配走打分不走等值。
        assertNotEquals(a, IdentityWiring.entityIdFor("庆余年", "电视剧", "更新至10集"))
    }

    @Test fun bestCrossSourceHistoryMatchesOtherSource() {
        val found = IdentityWiring.bestCrossSourceHistory(listOf(history()), vod, "siteB")
        assertEquals("siteA", found?.sourceId)
    }

    @Test fun bestCrossSourceHistoryExcludesSameEntryAndMetadataOnly() {
        assertNull(IdentityWiring.bestCrossSourceHistory(
            listOf(history(sourceId = "siteB", vodId = "b9")), vod, "siteB"))
        assertNull(IdentityWiring.bestCrossSourceHistory(
            listOf(history(episodeName = "", episodeUrl = "", positionMs = 0, durationMs = 0)),
            vod, "siteB"))
    }

    @Test fun bestCrossSourceHistoryRejectsMovieVsSeriesAndFarYear() {
        assertNull(IdentityWiring.bestCrossSourceHistory(
            listOf(history(typeName = "电影")), vod, "siteB"))
        assertNull(IdentityWiring.bestCrossSourceHistory(
            listOf(history(remarks = "2019")), vod, "siteB"))
    }

    @Test fun bestCrossSourceHistoryPrefersRecentOnTie() {
        val older = history(sourceId = "siteA", updatedAt = 100L)
        val newer = history(sourceId = "siteC", vodId = "c1", updatedAt = 200L)
        assertEquals("siteC",
            IdentityWiring.bestCrossSourceHistory(listOf(older, newer), vod, "siteB")?.sourceId)
    }

    // ---------- 跨源续播 ----------

    @Test fun crossResumeSameEpisodeCarriesPosition() {
        val target = IdentityWiring.crossResumeTarget(
            listOf(history()), vod, "siteB", groups(), listOf(1, 0))
        assertEquals(1, target?.groupIndex)
        assertEquals(2, target?.episodeIndex)
        assertEquals(600_000L, target?.positionMs)
        assertEquals(ResumeAction.SAME_EPISODE, target?.action)
        assertEquals("siteA", target?.fromSourceId)
    }

    @Test fun crossResumeFinishedGoesNextEpisodeFromStart() {
        val target = IdentityWiring.crossResumeTarget(
            listOf(history(positionMs = 2_690_000L)), vod, "siteB", groups(), listOf(1, 0))
        assertEquals(ResumeAction.NEXT_EPISODE, target?.action)
        assertEquals(3, target?.episodeIndex)
        assertEquals(0L, target?.positionMs)
    }

    @Test fun crossResumeFinishedAtLastEpisodeRestartsIt() {
        val target = IdentityWiring.crossResumeTarget(
            listOf(history(episodeName = "第5集", positionMs = 2_690_000L)),
            vod, "siteB", groups(), listOf(1, 0))
        assertEquals(4, target?.episodeIndex)
        assertEquals(0L, target?.positionMs)
    }

    @Test fun crossResumeMissingEpisodeDoesNotSilentlyDowngrade() {
        assertNull(IdentityWiring.crossResumeTarget(
            listOf(history(episodeName = "第9集")), vod, "siteB", groups(), listOf(1, 0)))
    }

    @Test fun crossResumeUnparseableEpisodeNameRefused() {
        assertNull(IdentityWiring.crossResumeTarget(
            listOf(history(episodeName = "正片")), vod, "siteB", groups(), listOf(1, 0)))
    }

    @Test fun crossResumePositionOnlyForSameSelectedEpisode() {
        val h = listOf(history())
        assertEquals(600_000L,
            IdentityWiring.crossResumePositionMs(h, vod, "siteB", groups(), 1, 2))
        assertEquals(0L,
            IdentityWiring.crossResumePositionMs(h, vod, "siteB", groups(), 1, 3))
    }

    // ---------- 自愈 / 择优 ----------

    @Test fun failureKindMapping() {
        assertEquals(PlaybackFailureKind.NETWORK_TIMEOUT,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.TIMEOUT))
        assertEquals(PlaybackFailureKind.NETWORK_TIMEOUT,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.DNS))
        assertEquals(PlaybackFailureKind.DECODE_UNSUPPORTED,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.DECODER))
        assertEquals(PlaybackFailureKind.RESOLVE_FAILED,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.EMPTY_URL))
        assertEquals(PlaybackFailureKind.RESOLVE_FAILED,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.PAN_LOGIN))
        assertEquals(PlaybackFailureKind.UNKNOWN,
            IdentityWiring.failureKindOf(LineFailureDiagnosis.Kind.UNKNOWN))
    }

    @Test fun heightPxFromLineNameOnlyWhenDeclared() {
        assertEquals(2160, IdentityWiring.heightPxOf("蓝光4K"))
        assertEquals(1080, IdentityWiring.heightPxOf("1080P线路"))
        assertEquals(720, IdentityWiring.heightPxOf("720"))
        assertEquals(0, IdentityWiring.heightPxOf("高清线路"))
    }

    @Test fun startupPickKeepsDirectBeforePan4kAndParse() {
        val gs = listOf(
            PlayGroup("夸克4K", listOf(Episode("第1集", "https://pan.example/1"))),
            PlayGroup("直链", listOf(Episode("第1集", "https://cdn.example/1.m3u8"))),
            PlayGroup("解析1080", listOf(Episode("第1集", "https://parse.example/page"))),
        )
        assertEquals(listOf(1, 2, 0), IdentityWiring.rankedGroupOrder(gs))
        assertEquals(1, IdentityWiring.pickStartupGroup(gs))
    }

    @Test fun startupPickCooldownDirectLosesToHealthyHttp() {
        val now = 1_000_000L
        val gs = listOf(
            PlayGroup("直链", listOf(Episode("第1集", "https://cdn.example/1.m3u8"))),
            PlayGroup("线路2", listOf(Episode("第1集", "https://cdn.example/play/1"))),
        )
        val health = mapOf(0 to IdentityWiring.LineHealth(
            successRate = 0.0, lastFailedAtMs = now - 1_000L))
        assertEquals(1, IdentityWiring.pickStartupGroup(gs, healthByGroup = health, nowMs = now))
    }

    @Test fun startupPickHealthy1080DirectBeatsUnknownDirect() {
        val gs = listOf(
            PlayGroup("直链", listOf(Episode("第1集", "https://a.example/1.m3u8"))),
            PlayGroup("直链1080", listOf(Episode("第1集", "https://b.example/1.m3u8"))),
        )
        val health = mapOf(1 to IdentityWiring.LineHealth(successRate = 1.0))
        assertEquals(1, IdentityWiring.pickStartupGroup(gs, healthByGroup = health))
    }

    @Test fun startupPickNoPlayableReturnsMinusOne() {
        val gs = listOf(PlayGroup("空线", listOf(Episode("第1集", ""))))
        assertEquals(-1, IdentityWiring.pickStartupGroup(gs))
        assertTrue(IdentityWiring.rankedGroupOrder(gs).isEmpty())
    }

    @Test fun candidatesOfFiltersBlankEpisodeAndMarksCurrent() {
        val gs = listOf(
            PlayGroup("直链1080", listOf(Episode("第1集", "https://a.example/1.m3u8"))),
            PlayGroup("空线", listOf(Episode("第1集", ""))),
        )
        val candidates = IdentityWiring.candidatesOf(gs, 0, "siteB", currentGroup = 0)
        assertEquals(1, candidates.size)
        assertEquals("0", candidates[0].lineId)
        assertEquals(1080, candidates[0].heightPx)
        assertTrue(candidates[0].isCurrent)
    }
}
