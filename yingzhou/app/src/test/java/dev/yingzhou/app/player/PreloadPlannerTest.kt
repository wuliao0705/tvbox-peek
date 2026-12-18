package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 预载三层决策 + HLS 头部解析 + 起播计时（纯逻辑）。 */
class PreloadPlannerTest {

    private val MB = 1024L * 1024L
    private val wifi = NetworkEnv.Snapshot(PreloadPolicy.Network.WIFI, batteryPercent = 80)
    private val metered = NetworkEnv.Snapshot(PreloadPolicy.Network.METERED, batteryPercent = 80)
    private val free = 256 * MB

    @Test
    fun detailLayerWifiPreloadsHeadMeteredDoesNotByDefault() {
        val settings = PreloadSettings()
        val onWifi = PreloadPlanner.detail(settings, wifi, free)
        assertTrue(onWifi.enabled)
        assertEquals(8 * MB, onWifi.headBytes)
        // 默认 WIFI_ONLY：移动流量不偷跑。
        assertFalse(PreloadPlanner.detail(settings, metered, free).enabled)
        // 小配额策略：计量网络只下 2MB 头部。
        val small = settings.copy(meteredPolicy = PreloadSettings.MeteredPolicy.METERED_SMALL)
        assertEquals(2 * MB, PreloadPlanner.detail(small, metered, free).headBytes)
    }

    @Test
    fun layerSwitchesAndMasterGateEverything() {
        val noDetail = PreloadSettings(detailLayer = false)
        assertFalse(PreloadPlanner.detail(noDetail, wifi, free).enabled)
        assertTrue(PreloadPlanner.nextEpisode(noDetail, wifi, free, 0, 3).enabled)
        val off = PreloadSettings(master = false)
        assertFalse(PreloadPlanner.detail(off, wifi, free).enabled)
        assertFalse(PreloadPlanner.nextEpisode(off, wifi, free, 0, 3).enabled)
        assertFalse(PreloadPlanner.global(off, wifi).enabled)
    }

    @Test
    fun dataSaverOfflineLowBatteryBlockAllLayers() {
        val settings = PreloadSettings(meteredPolicy = PreloadSettings.MeteredPolicy.ANY)
        val saver = wifi.copy(dataSaver = true)
        assertFalse(PreloadPlanner.detail(settings, saver, free).enabled)
        assertFalse(PreloadPlanner.global(settings, saver).enabled)
        val offline = NetworkEnv.Snapshot(PreloadPolicy.Network.OFFLINE, batteryPercent = 80)
        assertFalse(PreloadPlanner.nextEpisode(settings, offline, free, 0, 3).enabled)
        val lowBattery = wifi.copy(batteryPercent = 10, charging = false)
        assertFalse(PreloadPlanner.detail(settings, lowBattery, free).enabled)
        // 充电中低电量不拦。
        assertTrue(PreloadPlanner.detail(settings, lowBattery.copy(charging = true), free).enabled)
    }

    @Test
    fun nextEpisodeMeteredSmallCapsHeadAndLongRemainingWaits() {
        val small = PreloadSettings(meteredPolicy = PreloadSettings.MeteredPolicy.METERED_SMALL)
        val decision = PreloadPlanner.nextEpisode(small, metered, free, remainingMs = 60_000, upcomingCount = 5)
        assertTrue(decision.enabled)
        assertEquals(4 * MB, decision.headBytes)
        // 当前集还长：等接近结尾再预载，不浪费带宽。
        assertFalse(
            PreloadPlanner.nextEpisode(PreloadSettings(), wifi, free, remainingMs = 3_600_000, upcomingCount = 5).enabled,
        )
        // 缓存空间未知/不足：不预载。
        assertFalse(PreloadPlanner.nextEpisode(PreloadSettings(), wifi, 0, 0, 5).enabled)
        assertFalse(PreloadPlanner.detail(PreloadSettings(), wifi, 1 * MB).enabled)
    }

    @Test
    fun globalLayerWifiWarmsDetailsMeteredOnlyPostersWhenAny() {
        val wifiDecision = PreloadPlanner.global(PreloadSettings(), wifi)
        assertTrue(wifiDecision.enabled)
        assertEquals(8, wifiDecision.warmCount)
        assertTrue(wifiDecision.warmPosters)
        assertFalse(PreloadPlanner.global(PreloadSettings(), metered).enabled)
        val any = PreloadSettings(meteredPolicy = PreloadSettings.MeteredPolicy.ANY)
        val meteredDecision = PreloadPlanner.global(any, metered)
        assertTrue(meteredDecision.enabled)
        assertEquals(0, meteredDecision.warmCount)
        assertTrue(meteredDecision.warmPosters)
    }

    @Test
    fun settingsParseFallsBackOnCorruptValues() {
        val parsed = PreloadSettings.parse(null, false, null, null, "不存在的策略")
        assertTrue(parsed.master)
        assertFalse(parsed.detailLayer)
        assertTrue(parsed.nextEpisodeLayer)
        assertEquals(PreloadSettings.MeteredPolicy.WIFI_ONLY, parsed.meteredPolicy)
        val any = PreloadSettings.parse(true, true, true, true, "ANY")
        assertEquals(PreloadSettings.MeteredPolicy.ANY, any.meteredPolicy)
    }

    @Test
    fun networkClassify() {
        assertEquals(PreloadPolicy.Network.OFFLINE, NetworkEnv.classify(false, false, false))
        assertEquals(PreloadPolicy.Network.METERED, NetworkEnv.classify(true, false, true))
        assertEquals(PreloadPolicy.Network.WIFI, NetworkEnv.classify(true, true, false))
        assertEquals(PreloadPolicy.Network.WIFI, NetworkEnv.classify(true, false, false))
        assertEquals(PreloadPolicy.Network.UNKNOWN, NetworkEnv.classify(true, true, false, known = false))
    }

    @Test
    fun hlsMasterPicksStartupVariantAndMediaHeadSegments() {
        val master = """
            #EXTM3U
            #EXT-X-STREAM-INF:BANDWIDTH=400000,RESOLUTION=640x360
            low/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=1200000,RESOLUTION=1280x720
            mid/index.m3u8
            #EXT-X-STREAM-INF:BANDWIDTH=5000000,RESOLUTION=1920x1080
            high/index.m3u8
        """.trimIndent()
        val variants = HlsHeadParser.variants(master, "https://cdn.example.com/v/master.m3u8")
        assertEquals(3, variants.size)
        // 起播档：<=1.5Mbps 中最高，不预载用不上的 1080p 首分片。
        assertEquals("https://cdn.example.com/v/mid/index.m3u8", HlsHeadParser.pickVariant(variants)?.url)

        val media = """
            #EXTM3U
            #EXT-X-MAP:URI="init.mp4"
            #EXTINF:6.0,
            seg001.ts
            #EXTINF:6.0,
            /abs/seg002.ts
            #EXTINF:6.0,
            seg003.ts
        """.trimIndent()
        val head = HlsHeadParser.headSegments(media, "https://cdn.example.com/v/mid/index.m3u8", 2)
        assertEquals(
            listOf(
                "https://cdn.example.com/v/mid/init.mp4",
                "https://cdn.example.com/v/mid/seg001.ts",
                "https://cdn.example.com/abs/seg002.ts",
            ),
            head,
        )
        // 媒体清单无变体；非法地址不抛。
        assertTrue(HlsHeadParser.variants(media, "https://cdn.example.com/v/mid/index.m3u8").isEmpty())
        assertEquals(null, HlsHeadParser.resolve("not a url", "seg.ts"))
    }

    @Test
    fun startupTimerReportsCumulativeAndOverBudget() {
        var now = 1_000L
        val timer = StartupTimer.Timer { now }
        timer.start()
        now += 800; timer.mark(StartupTimer.Stage.DETAIL)
        now += 2_500; timer.mark(StartupTimer.Stage.RESOLVE)
        now += 200; timer.mark(StartupTimer.Stage.PREPARE)
        now += 1_000; timer.mark(StartupTimer.Stage.FIRST_FRAME)
        val report = timer.report()
        assertEquals(4_500L, report.totalMs)
        assertEquals(800L, report.cumulativeMs[StartupTimer.Stage.DETAIL])
        assertEquals(3_300L, report.cumulativeMs[StartupTimer.Stage.RESOLVE])
        // 取链累计 3.3s 超 3s 预算被标出，其余不标。
        assertEquals(listOf(StartupTimer.Stage.RESOLVE), report.overBudget)
        assertTrue(report.summary().contains("超预算"))
        timer.reset()
        assertEquals(0L, timer.report(now).totalMs)
    }
}
