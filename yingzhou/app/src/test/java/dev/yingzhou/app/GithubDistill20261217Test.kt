package dev.yingzhou.app

import dev.yingzhou.app.player.SegmentPlaybackPolicy
import dev.yingzhou.app.player.SeriesSkipConfig
import dev.yingzhou.app.player.SkipKind
import dev.yingzhou.app.player.SkipSegment
import dev.yingzhou.app.player.SkipSegmentRules
import dev.yingzhou.app.plugin.PluginCatalogPolicy
import dev.yingzhou.app.plugin.YzPluginManifest
import dev.yingzhou.app.plugin.YzPluginType
import dev.yingzhou.app.subscription.EpgChannelMatcher
import dev.yingzhou.app.subscription.LiveCatchupResolver
import dev.yingzhou.app.themes.ThemePaletteResolver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GithubDistill20261217Test {
    @Test fun epgMatcherExactUniqueAmbiguous() {
        val guide = listOf(
            EpgChannelMatcher.GuideChannel("cctv1", "CCTV-1 综合"),
            EpgChannelMatcher.GuideChannel("cctv1plus", "CCTV-1+1"),
            EpgChannelMatcher.GuideChannel("hn1", "河南卫视"),
            EpgChannelMatcher.GuideChannel("hn2", "河南卫视"),
        )
        assertEquals("cctv1", EpgChannelMatcher.match("cctv1", "随便", guide).channelId)
        // 全角/分隔符归一后唯一命中；+1 不与原频道合并
        assertEquals("cctv1plus", EpgChannelMatcher.match("", "ＣＣＴＶ 1+1", guide).channelId)
        val ambiguous = EpgChannelMatcher.match("", "河南卫视", guide)
        assertEquals(EpgChannelMatcher.Kind.AMBIGUOUS, ambiguous.kind)
        assertEquals(listOf("hn1", "hn2"), ambiguous.candidates)
        assertTrue(!ambiguous.autoBindable)
        // 人工绑定优先且须仍存在于节目单
        assertEquals("hn2", EpgChannelMatcher.match("", "河南卫视", guide, savedBinding = "hn2").channelId)
        assertEquals(EpgChannelMatcher.Kind.UNMATCHED,
            EpgChannelMatcher.match("", "不存在台", guide).kind)
    }

    @Test fun catchupTemplateAndWindow() {
        val now = 1_700_000_000_000L
        val spec = LiveCatchupResolver.parseSpec(mapOf(
            "catchup" to "default", "catchup-days" to "7",
            "catchup-source" to "https://cdn.example/ts/{utc}-{duration}.m3u8"))
        val ok = LiveCatchupResolver.resolve("https://cdn.example/live.m3u8", spec,
            now - 3_600_000, now - 1_800_000, now)
        assertEquals("https://cdn.example/ts/${(now - 3_600_000) / 1000}-1800.m3u8", ok.url)
        assertEquals(LiveCatchupResolver.Reject.EXPIRED, LiveCatchupResolver.resolve(
            "https://x/live", spec, now - 8L * 86_400_000, now - 8L * 86_400_000 + 60_000, now).reject)
        assertEquals(LiveCatchupResolver.Reject.LIVE_NOW, LiveCatchupResolver.resolve(
            "https://x/live", spec, now - 60_000, now + 60_000, now).reject)
        val bad = LiveCatchupResolver.parseSpec(mapOf("catchup-days" to "3",
            "catchup-source" to "https://x/{evil}.m3u8"))
        assertEquals(LiveCatchupResolver.Reject.BAD_TEMPLATE, LiveCatchupResolver.resolve(
            "https://x/live", bad, now - 3_600_000, now - 1_800_000, now).reject)
        // 无模板走 utc/lutc 约定；无声明不可回看
        val plain = LiveCatchupResolver.parseSpec(mapOf("catchup-days" to "2"))
        assertTrue(LiveCatchupResolver.resolve("https://x/live.m3u8?a=1", plain,
            now - 3_600_000, now - 1_800_000, now).url!!.contains("&utc="))
        assertNull(LiveCatchupResolver.resolve("https://x/live",
            LiveCatchupResolver.Spec(), now - 3_600_000, now - 1_800_000, now).url)
    }

    @Test fun segmentCategoriesAndSuppression() {
        val marks = SegmentPlaybackPolicy.normalize(listOf(
            SegmentPlaybackPolicy.Mark(SegmentPlaybackPolicy.Category.INTRO, 0, 60_000),
            SegmentPlaybackPolicy.Mark(SegmentPlaybackPolicy.Category.INTRO, 50_000, 90_000),
            SegmentPlaybackPolicy.Mark(SegmentPlaybackPolicy.Category.SPONSOR, 100_000, 130_000),
            SegmentPlaybackPolicy.Mark(SegmentPlaybackPolicy.Category.RECAP, 200_000, 100_000),
        ))
        assertEquals(2, marks.size)
        assertEquals(90_000L, (SegmentPlaybackPolicy.decide(marks, 10_000)
            as SegmentPlaybackPolicy.Action.Seek).toMs)
        assertTrue(SegmentPlaybackPolicy.decide(marks, 110_000)
            is SegmentPlaybackPolicy.Action.Notice)
        // 拖回抑制：自动跳降为手动提示；段尾边界不触发
        assertTrue(SegmentPlaybackPolicy.decide(marks, 10_000, suppressedStarts = setOf(0L))
            is SegmentPlaybackPolicy.Action.Prompt)
        assertEquals(SegmentPlaybackPolicy.Action.None, SegmentPlaybackPolicy.decide(marks, 90_000))
        // 旧片头片尾配置接线不回归
        val config = SeriesSkipConfig("s", intro = SkipSegment(SkipKind.INTRO, 0, 45_000))
        assertEquals(45_000L, SkipSegmentRules.skipTarget(config, 5_000))
        assertNull(SkipSegmentRules.skipTarget(config.copy(autoSkip = false), 5_000))
    }

    @Test fun pluginCatalogAdmission() {
        val sha = "b".repeat(64)
        val entry = PluginCatalogPolicy.Entry("repo.a", "com.example.p", "1.1.0",
            sequence = 5, expiresAtMs = Long.MAX_VALUE, artifactUrl = "https://x/p.zip",
            sha256 = sha, capabilities = setOf("detail", "play"))
        assertEquals(PluginCatalogPolicy.Decision.ALLOW_DOWNLOAD, PluginCatalogPolicy.plan(
            entry, "repo.a", "1.0.0", setOf("detail", "play"), 5, "0.16.22", 1000).decision)
        assertEquals(PluginCatalogPolicy.Decision.NEED_REVIEW, PluginCatalogPolicy.plan(
            entry, "repo.a", "1.0.0", setOf("detail"), 5, "0.16.22", 1000).decision)
        assertEquals(PluginCatalogPolicy.Decision.NEED_REVIEW, PluginCatalogPolicy.plan(
            entry, "repo.other", "1.0.0", setOf("detail", "play"), 5, "0.16.22", 1000).decision)
        assertEquals(PluginCatalogPolicy.Decision.REJECT, PluginCatalogPolicy.plan(
            entry.copy(sequence = 4), "repo.a", "1.0.0", emptySet(), 5, "0.16.22", 1000).decision)
        assertEquals(PluginCatalogPolicy.Decision.REJECT, PluginCatalogPolicy.plan(
            entry.copy(revoked = true), null, null, emptySet(), 0, "0.16.22", 1000).decision)
        val manifest = YzPluginManifest(id = "com.example.p", name = "P", version = "1.1.0",
            author = "a", type = YzPluginType.VIDEO, capabilities = setOf("detail", "play"))
        assertEquals(PluginCatalogPolicy.Decision.ALLOW_DOWNLOAD,
            PluginCatalogPolicy.admit(entry, manifest, sha).decision)
        assertEquals(PluginCatalogPolicy.Decision.REJECT,
            PluginCatalogPolicy.admit(entry, manifest, "c".repeat(64)).decision)
    }

    @Test fun themePaletteFromSeed() {
        val seed = 0xff3366ccL
        val light = ThemePaletteResolver.fromSeed(seed, dark = false)
        val dark = ThemePaletteResolver.fromSeed(seed, dark = true)
        assertEquals(12, light.size)
        assertNotEquals(light["primary"], dark["primary"])
        // 正文色对达标（审计无未达标项）
        assertTrue(ThemePaletteResolver.audit(light).isEmpty())
        assertTrue(ThemePaletteResolver.audit(dark).isEmpty())
        assertTrue(ThemePaletteResolver.contrast(0xff000000L, 0xffffffffL) > 20.0)
        // 显式覆盖优先；secondary 派生不再等于 primary
        val overridden = ThemePaletteResolver.fromSeed(seed, false,
            mapOf("primary" to 0xffff0000L, "bogus" to 0xff00ff00L))
        assertEquals(0xffff0000L, overridden["primary"])
        assertNull(overridden["bogus"])
        assertNotEquals(seed, ThemePaletteResolver.derived(seed, false)["secondary"])
    }
}
