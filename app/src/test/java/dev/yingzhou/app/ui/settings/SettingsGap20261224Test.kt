package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.data.BadgeSettings
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.diagnostics.LogRedaction
import dev.yingzhou.app.player.DanmakuTemplateRules
import dev.yingzhou.app.player.kernel.KernelSelectionRules
import dev.yingzhou.app.plugin.KernelPlugins
import dev.yingzhou.app.recommendation.RatingSource
import dev.yingzhou.app.recommendation.TmdbEnhanceRules
import dev.yingzhou.app.recommendation.TmdbLanguage
import dev.yingzhou.app.subscription.InterfaceHealthRules
import dev.yingzhou.app.update.UpdateInstallRules
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 2026-12-24 设置各页预览核对补齐：播放内核/配置/主题(TMDB弹幕徽章)/更新/日志纯逻辑。 */
class SettingsGap20261224Test {

    @Test fun `内核四档归一与自动选核`() {
        assertEquals("auto", KernelSelectionRules.normalizeSelection(null))
        assertEquals("auto", KernelSelectionRules.normalizeSelection("bogus"))
        assertEquals("mpv", KernelSelectionRules.normalizeSelection(" MPV "))
        val usable = setOf("exo", "ijk", "mpv")
        assertEquals("ijk", KernelSelectionRules.autoPick(
            "https://x/live.flv", live = false, usable = usable))
        assertEquals("ijk", KernelSelectionRules.autoPick(
            "https://x/a.m3u8", live = true, usable = usable))
        assertEquals("mpv", KernelSelectionRules.autoPick(
            "https://x/a.mkv", usable = usable))
        assertEquals("exo", KernelSelectionRules.autoPick(
            "https://x/a.m3u8", usable = usable))
        // 目标核不可用回 Media3，不选不可用核。
        assertEquals("exo", KernelSelectionRules.autoPick(
            "https://x/a.mkv", usable = setOf("exo")))
        // 自动档解析起播 Media3；停用不打回自动档。
        assertEquals("exo", KernelPlugins.resolvePreferred(
            "auto", setOf("ijk"), usable))
        assertTrue(KernelPlugins.isEnabled("auto", setOf("ijk", "mpv")))
        assertNull(KernelPlugins.selectionError("auto", setOf("ijk"), usable))
    }

    @Test fun `内核专属区随选择动态变化`() {
        val auto = KernelSelectionRules.exclusiveItems("auto").map { it.key }
        val mpv = KernelSelectionRules.exclusiveItems("mpv").map { it.key }
        val ijk = KernelSelectionRules.exclusiveItems("ijk").map { it.key }
        val exo = KernelSelectionRules.exclusiveItems("exo").map { it.key }
        assertTrue("mpv-upscale" in mpv && "mpv-upscale" !in exo)
        assertTrue("ijk-threads" in ijk && "ijk-threads" !in mpv)
        assertTrue("exo-buffer" in exo && "exo-buffer" !in ijk)
        assertTrue(auto.isNotEmpty() && auto.none { it in mpv })
    }

    @Test fun `配置菜单五项与本地文件裁剪`() {
        assertEquals(
            listOf("更新", "编辑", "复制链接", "复制分享口令", "删除"),
            InterfaceHealthRules.menuActions(false).map { it.title })
        assertEquals(listOf("更新", "编辑", "删除"),
            InterfaceHealthRules.menuActions(true).map { it.title })
        assertEquals(2, InterfaceHealthRules.AddKind.entries.size)
    }

    @Test fun `连通性文案与回退决策`() {
        val ok = InterfaceHealthRules.Probe("a", 86, 200)
        val bad = InterfaceHealthRules.Probe("cur", -1, 0)
        assertEquals("● 86ms 可用", InterfaceHealthRules.probeLabel(ok))
        assertEquals("连不上", InterfaceHealthRules.probeLabel(bad))
        assertEquals("未测连通性", InterfaceHealthRules.probeLabel(null))
        val probes = mapOf("cur" to bad, "a" to ok,
            "b" to InterfaceHealthRules.Probe("b", -1, 0))
        // 当前连不上、候选可达 → 回退到可达候选。
        assertEquals("a", InterfaceHealthRules.fallbackTarget(
            "cur", true, probes, listOf("b", "a")))
        // 候选都连不上 → 不切换，留在当前。
        assertNull(InterfaceHealthRules.fallbackTarget(
            "cur", true, probes, listOf("b")))
        // 回退关 / 当前可达 / 未测 → 不切换。
        assertNull(InterfaceHealthRules.fallbackTarget(
            "cur", false, probes, listOf("a")))
        assertNull(InterfaceHealthRules.fallbackTarget(
            "a", true, probes, listOf("cur")))
        assertNull(InterfaceHealthRules.fallbackTarget(
            "unmeasured", true, probes, listOf("a")))
    }

    @Test fun `配置紧凑行元信息与回退说明`() {
        assertEquals("可运行 101 · 共 101 个站点 · 直播源 2 · ● 284ms 可用",
            InterfaceHealthRules.rowMeta(101, 101, 2,
                InterfaceHealthRules.Probe("a", 284, 200)))
        assertEquals("可运行 3 · 共 5 个站点",
            InterfaceHealthRules.rowMeta(3, 5, 0, null))
        assertEquals("当前连不上时切到可达接口",
            InterfaceHealthRules.fallbackHint(true))
        assertEquals("已关闭，留在当前接口",
            InterfaceHealthRules.fallbackHint(false))
    }

    @Test fun `TMDB评分来源只显真实评分不冒充`() {
        assertEquals(listOf("豆瓣", "TMDB"),
            TmdbEnhanceRules.ratingBadges(RatingSource.BOTH, 8.7, 8.4, 9.0)
                .map { it.source })
        assertEquals(listOf("TMDB"),
            TmdbEnhanceRules.ratingBadges(RatingSource.DOUBAN_FIRST, null, 8.4, 9.0)
                .map { it.source })
        assertEquals(listOf("站点"),
            TmdbEnhanceRules.ratingBadges(RatingSource.SITE_ONLY, 8.7, 8.4, 9.0)
                .map { it.source })
        // 无真值不编评分；越界值丢弃。
        assertTrue(TmdbEnhanceRules.ratingBadges(
            RatingSource.BOTH, null, null, 9.0).isEmpty())
        assertTrue(TmdbEnhanceRules.ratingBadges(
            RatingSource.BOTH, 0.0, 11.0, null).isEmpty())
        assertEquals("zh-TW", TmdbLanguage.of("ZH_TW").apiValue)
        assertEquals(TmdbLanguage.ZH_CN, TmdbLanguage.of("bogus"))
        assertFalse(TmdbEnhanceRules.sectionVisible(true, false))
        assertFalse(TmdbEnhanceRules.sectionVisible(false, true))
        assertTrue(TmdbEnhanceRules.sectionVisible(true, true))
    }

    @Test fun `TMDB Key脱敏只露末四位`() {
        assertEquals("····3f9a", TmdbEnhanceRules.maskedKey("eyJhbGciOiJIUzI1NiJ9.3f9a"))
        assertEquals("····", TmdbEnhanceRules.maskedKey("short"))
        assertEquals("未填写", TmdbEnhanceRules.maskedKey("  "))
    }

    @Test fun `弹幕模板展开与屏蔽词解析`() {
        val template = "https://dm.example/api?title={title}&ep={episode}"
        assertTrue(DanmakuTemplateRules.isValidTemplate(template))
        assertFalse(DanmakuTemplateRules.isValidTemplate("https://dm.example/api"))
        assertFalse(DanmakuTemplateRules.isValidTemplate("ftp://x/{title}"))
        assertEquals("https://dm.example/api?title=%E5%BA%86%E4%BD%99%E5%B9%B4&ep=3",
            DanmakuTemplateRules.expand(template, "庆余年", "3"))
        assertEquals(listOf("剧透", "广告", "刷屏"),
            DanmakuTemplateRules.parseBlockedWords("剧透，广告, 剧透\n刷屏；"))
        assertEquals(setOf(4, 5),
            DanmakuTemplateRules.blockedModes(true, false, false))
        assertEquals(emptySet<Int>(),
            DanmakuTemplateRules.blockedModes(true, true, true))
    }

    @Test fun `徽章设置截断去重与无识别隐藏`() {
        val settings = BadgeSettings(perRow = 2, sizePx = 99).normalized()
        assertEquals(16, settings.sizePx)
        // 全显示：apply 只去重不按每行截断，每行枚数只管双排分行。
        assertEquals(listOf("4K", "HDR", "Web"),
            settings.apply(listOf("4K", "4K", "HDR", "Web")))
        assertEquals(listOf(listOf("4K", "HDR"), listOf("Web")),
            settings.rows(listOf("4K", "HDR", "Web")))
        assertFalse(settings.rowVisible(emptyList()))
        assertTrue(settings.copy(hideWhenEmpty = false).rowVisible(emptyList()))
        // 真实识别：只出文本里写明的规格。
        assertEquals(listOf("4K"), MediaBadges.of("某片 4K", limit = 3))
        assertTrue(MediaBadges.of("某片", limit = 3).isEmpty())
    }

    @Test fun `更新校验与自动检查策略`() {
        assertNull(UpdateInstallRules.verifyDownload(100, 100, "AB", "ab"))
        assertNull(UpdateInstallRules.verifyDownload(100, 0, "ab", ""))
        assertTrue(UpdateInstallRules.verifyDownload(0, 0, "", "") != null)
        assertTrue(UpdateInstallRules.verifyDownload(90, 100, "", "") != null)
        assertTrue(UpdateInstallRules.verifyDownload(100, 100, "aa", "bb") != null)
        assertEquals("65.1 MB", UpdateInstallRules.sizeLabel(68_262_297))
        assertEquals("大小未知", UpdateInstallRules.sizeLabel(0))
        val day = UpdateInstallRules.CheckFrequency.DAILY
        assertTrue(UpdateInstallRules.shouldAutoCheck(true, day, 0, 1000))
        assertFalse(UpdateInstallRules.shouldAutoCheck(true, day, 1000, 2000))
        assertTrue(UpdateInstallRules.shouldAutoCheck(
            true, day, 0, day.intervalMs + 1))
        assertFalse(UpdateInstallRules.shouldAutoCheck(
            true, UpdateInstallRules.CheckFrequency.MANUAL, 0, Long.MAX_VALUE))
        assertFalse(UpdateInstallRules.shouldAutoCheck(false, day, 0, Long.MAX_VALUE))
        assertFalse(UpdateInstallRules.mayAutoDownload(wifiOnly = true, onWifi = false))
        assertTrue(UpdateInstallRules.mayAutoDownload(wifiOnly = true, onWifi = true))
        assertTrue(UpdateInstallRules.mayAutoDownload(wifiOnly = false, onWifi = false))
        // 准入：非可信源/旧版本拒绝。
        assertFalse(UpdateInstallRules.admitDownload(
            73, 74, "https://evil.example/yingzhou.apk", ""))
        assertFalse(UpdateInstallRules.admitDownload(
            74, 74, "https://github.com/x/yingzhou.apk", ""))
        assertTrue(UpdateInstallRules.admitDownload(
            73, 74, "https://github.com/x/yingzhou.apk", ""))
    }

    @Test fun `日志脱敏裸JWT与长令牌`() {
        val jwt = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.signaturepart"
        val safe = LogRedaction.text("token is $jwt end")
        assertFalse(safe.contains("eyJhbGci"))
        assertTrue(safe.contains("[令牌已隐藏]"))
        val hex = "a".repeat(64)
        assertFalse(LogRedaction.text("sha $hex").contains(hex))
        // 普通文本不受影响。
        assertEquals("起播成功 首帧 820ms", LogRedaction.text("起播成功 首帧 820ms"))
    }

    @Test fun `设置目录含徽章且标题按总预览`() {
        val titles = SettingsCatalog.ENTRIES.associate { it.key to it.title }
        assertEquals("播放内核", titles["player"])
        assertEquals("配置管理", titles["interfaces"])
        assertEquals("TMDB 增强", titles["tmdb"])
        assertEquals("徽章", titles["badge"])
        assertEquals("应用更新", titles["update"])
        assertEquals("调试日志", titles["logs"])
        assertEquals(listOf("badge"),
            SettingsCatalog.search("徽章").map { it.key })
    }
}
