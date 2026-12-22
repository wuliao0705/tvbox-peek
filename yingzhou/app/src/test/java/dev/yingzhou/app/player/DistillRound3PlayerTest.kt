package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** 蒸馏第三轮：弹幕轨道防追尾 / 弹幕过滤 / 预载策略。 */
class DistillRound3PlayerTest {

    @Test fun trackAllocatorPreventsCatchUp() {
        // 短弹幕先入场，长弹幕（更快）不能立刻跟上，否则中途追尾重叠。
        val prev = DanmakuTrackAllocator.Flight(startMs = 0, widthPx = 100f)
        val earliest = DanmakuTrackAllocator.earliestStart(
            prev, nowMs = 0, widthPx = 900f, screenWidthPx = 1000f, lifespanMs = 8000,
        )
        // 仅「尾巴进屏」条件约 8000*148/1100≈1076ms；防追尾条件应更晚。
        assertTrue("earliest=$earliest", earliest > 1076)
        // 同宽跟随只需等尾巴进屏+gap。
        val sameWidth = DanmakuTrackAllocator.earliestStart(
            prev, nowMs = 0, widthPx = 100f, screenWidthPx = 1000f, lifespanMs = 8000,
        )
        assertTrue(sameWidth in 1000..1200)
        // 空轨立即可入；全忙返回 -1（丢弃优于重叠）。
        assertEquals(500L, DanmakuTrackAllocator.earliestStart(null, 500, 100f, 1000f, 8000))
        val lanes = listOf(prev, prev)
        assertEquals(-1, DanmakuTrackAllocator.chooseLane(lanes, 100, 900f, 1000f, 8000))
        assertEquals(1, DanmakuTrackAllocator.chooseLane(listOf(prev, null), 100, 900f, 1000f, 8000))
        // 固定弹幕按固定时长占轨。
        val fixed = DanmakuTrackAllocator.Flight(1000, 200f, fixed = true)
        assertEquals(4000L, DanmakuTrackAllocator.earliestStart(fixed, 1000, 100f, 1000f, 8000))
    }

    @Test fun danmakuFilterRules() {
        val comments = listOf(
            DanmakuComment(0, "前方高能"),
            DanmakuComment(1000, "加微信看全集"),
            DanmakuComment(2000, "前方高能"),
            DanmakuComment(9000, "前方高能"),
            DanmakuComment(9500, "顶部提示", mode = 5),
            DanmakuComment(9600, "这是一条非常非常非常长的弹幕用来测试超长屏蔽"),
            DanmakuComment(9700, "微信公众号更新了"),
        )
        val rules = DanmakuFilterRules.Rules(
            blockedKeywords = listOf("微信"),
            allowedKeywords = listOf("公众号"),
            blockedModes = setOf(5),
            maxLength = 20,
            dedupeWindowMs = 5000,
        )
        val kept = DanmakuFilterRules.apply(comments, rules).map { it.text }
        // 优化22：窗口内重复合并计数 ×N，不再静默丢弃。
        assertEquals(listOf("前方高能 ×2", "前方高能", "微信公众号更新了"), kept)
        // 无效正则不崩且可查出；合并时白名单只认本地。
        val merged = DanmakuFilterRules.merge(
            DanmakuFilterRules.Rules(allowedKeywords = listOf("本地放行")),
            DanmakuFilterRules.Rules(blockedKeywords = listOf("广告"), allowedKeywords = listOf("云端放行")),
        )
        assertEquals(listOf("本地放行"), merged.allowedKeywords)
        assertEquals(listOf("广告"), merged.blockedKeywords)
        assertEquals(
            listOf("[未闭合"),
            DanmakuFilterRules.invalidPatterns(DanmakuFilterRules.Rules(blockedPatterns = listOf("[未闭合", "正常.*"))),
        )
    }

    @Test fun preloadPolicy() {
        val wifi = PreloadPolicy.decide(
            PreloadPolicy.Input(PreloadPolicy.Network.WIFI, remainingMs = 60_000, upcomingCount = 5, cacheFreeBytes = 512L*1024*1024, shortDrama = true),
        )
        assertTrue(wifi.enabled)
        assertEquals(2, wifi.count)
        assertEquals(8L*1024*1024, wifi.maxBytesEach)
        // 计量网络默认不偷流量；允许后也只 1 集。
        assertFalse(
            PreloadPolicy.decide(
                PreloadPolicy.Input(PreloadPolicy.Network.METERED, remainingMs = 60_000, upcomingCount = 5, cacheFreeBytes = 512L*1024*1024),
            ).enabled,
        )
        assertEquals(
            1,
            PreloadPolicy.decide(
                PreloadPolicy.Input(
                    PreloadPolicy.Network.METERED, allowMetered = true, remainingMs = 60_000, upcomingCount = 5, cacheFreeBytes = 512L*1024*1024,
                ),
            ).count,
        )
        // 省流 / 低电量 / 还剩很久 / 没下一集都不预载。
        assertFalse(
            PreloadPolicy.decide(
                PreloadPolicy.Input(PreloadPolicy.Network.WIFI, dataSaver = true, remainingMs = 1, upcomingCount = 1),
            ).enabled,
        )
        assertFalse(
            PreloadPolicy.decide(
                PreloadPolicy.Input(PreloadPolicy.Network.WIFI, batteryPercent = 10, remainingMs = 1, upcomingCount = 1),
            ).enabled,
        )
        assertFalse(
            PreloadPolicy.decide(
                PreloadPolicy.Input(PreloadPolicy.Network.WIFI, remainingMs = 3_600_000, upcomingCount = 1),
            ).enabled,
        )
        assertFalse(
            PreloadPolicy.decide(
                PreloadPolicy.Input(PreloadPolicy.Network.WIFI, remainingMs = 1, upcomingCount = 0),
            ).enabled,
        )
    }
}
