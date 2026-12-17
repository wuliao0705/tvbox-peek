package dev.yingzhou.app

import dev.yingzhou.app.player.PlaybackCapabilityResolver
import dev.yingzhou.app.reader.FollowedSeriesDeltaPolicy
import dev.yingzhou.app.subscription.RssEpisodeDiffEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261217R6Test {
    @Test fun rssGuidAndFailureKeepsOld() {
        val old = listOf(RssEpisodeDiffEngine.Episode(guid = "a", title = "旧题", publishedAtMs = 100, listened = true, progressMs = 5000))
        val fresh = listOf(
            RssEpisodeDiffEngine.Episode(guid = "a", title = "新题", publishedAtMs = 100),
            RssEpisodeDiffEngine.Episode(guid = "b", title = "新集", publishedAtMs = 200),
            RssEpisodeDiffEngine.Episode(guid = "b", title = "重复", publishedAtMs = 200),
        )
        val r = RssEpisodeDiffEngine.diff(old, fresh, snapshotOk = true)
        assertEquals(1, r.newCount); assertEquals(2, r.episodes.size)
        assertTrue(r.episodes.first { it.guid == "a" }.listened)
        assertEquals(5000L, r.episodes.first { it.guid == "a" }.progressMs)
        val failed = RssEpisodeDiffEngine.diff(old, emptyList(), snapshotOk = false)
        assertTrue(failed.keptOnFailure); assertEquals(old, failed.episodes)
        // utm 参数不制造新节目
        assertEquals(RssEpisodeDiffEngine.identity(RssEpisodeDiffEngine.Episode(enclosureUrl = "https://X.com/a.mp3?utm_source=z")),
            RssEpisodeDiffEngine.identity(RssEpisodeDiffEngine.Episode(enclosureUrl = "https://x.com/a.mp3")))
    }
    @Test fun capabilityDecisionTable() {
        val dev = PlaybackCapabilityResolver.Device(setOf("mp4", "mkv"), setOf("h264"), setOf("aac"), setOf("srt"), 8000)
        val srv = PlaybackCapabilityResolver.Server(canRemux = true, canTranscode = true, canBurnSubtitles = true)
        assertEquals(PlaybackCapabilityResolver.Mode.DIRECT_PLAY,
            PlaybackCapabilityResolver.resolve(PlaybackCapabilityResolver.Media("mp4", "h264", "aac", "srt", 4000), dev, srv).mode)
        assertEquals(PlaybackCapabilityResolver.Mode.REMUX,
            PlaybackCapabilityResolver.resolve(PlaybackCapabilityResolver.Media("avi", "h264", "aac"), dev, srv).mode)
        assertEquals(PlaybackCapabilityResolver.Mode.TRANSCODE,
            PlaybackCapabilityResolver.resolve(PlaybackCapabilityResolver.Media("mkv", "hevc", "aac"), dev, srv).mode)
        assertEquals(PlaybackCapabilityResolver.Mode.UNPLAYABLE,
            PlaybackCapabilityResolver.resolve(PlaybackCapabilityResolver.Media("mkv", "hevc", "aac"), dev,
                PlaybackCapabilityResolver.Server()).mode)
        assertEquals(PlaybackCapabilityResolver.Mode.TRANSCODE,
            PlaybackCapabilityResolver.resolve(PlaybackCapabilityResolver.Media("mp4", "h264", "aac", "", 20000), dev, srv).mode)
    }
    @Test fun followedBaselineAndRenameKeepsRead() {
        val first = FollowedSeriesDeltaPolicy.diff(emptyList(), listOf(
            FollowedSeriesDeltaPolicy.Chapter(sourceId = "1", title = "第一话", number = 1.0, read = true),
            FollowedSeriesDeltaPolicy.Chapter(sourceId = "2", title = "第二话", number = 2.0),
        ), firstImport = true)
        assertTrue(first.baseline); assertTrue(first.newChapters.isEmpty())
        val next = FollowedSeriesDeltaPolicy.diff(first.chapters, listOf(
            FollowedSeriesDeltaPolicy.Chapter(sourceId = "2", title = "第二话·改", number = 2.0),
            FollowedSeriesDeltaPolicy.Chapter(sourceId = "1", title = "第一话", number = 1.0),
            FollowedSeriesDeltaPolicy.Chapter(sourceId = "3", title = "第三话", number = 3.0),
            FollowedSeriesDeltaPolicy.Chapter(title = "番外无序号"),
        ), firstImport = false)
        assertFalse(next.baseline)
        assertEquals(listOf("3"), next.newChapters.map { it.sourceId })
        assertTrue(next.chapters.first { it.sourceId == "1" }.read)
        assertEquals(2, next.unreadCount) // 第2、3话未读；无序号番外不计
    }
}
