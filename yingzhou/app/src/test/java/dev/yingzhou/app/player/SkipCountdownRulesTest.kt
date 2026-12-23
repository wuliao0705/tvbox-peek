package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 优化55：Koreplay 式跳过机制——按剧共用 / 5 秒可取消倒计时 /
 * 85% 标记看过 / 手动与智能来源区分。与 SkipSegmentRules 立即跳互补。
 */
class SkipCountdownRulesTest {

    private val epDuration = 45 * 60_000L // 45 分钟一集

    private fun manualProfile() = ShowSkipProfile("show1")
        .withIntro(SkipCountdownRules.manualIntroAt(90_000)!!)
        .withOutro(SkipCountdownRules.manualOutroAt(epDuration - 120_000, epDuration)!!)

    // ---- 按剧保存共用 ----

    @Test fun introSharedAcrossEpisodesOutroAdjustsByTail() {
        val profile = manualProfile()
        val ep1 = profile.resolve(epDuration)
        // 下一集时长差 30 秒：片头位置不变，片尾按尾长自动对齐新结尾
        val ep2 = profile.resolve(epDuration + 30_000)
        assertEquals(90_000L, ep1.first { it.kind == SkipKind.INTRO }.segment.endMs)
        assertEquals(90_000L, ep2.first { it.kind == SkipKind.INTRO }.segment.endMs)
        assertEquals(epDuration - 120_000, ep1.first { it.kind == SkipKind.OUTRO }.segment.startMs)
        assertEquals(epDuration + 30_000 - 120_000,
            ep2.first { it.kind == SkipKind.OUTRO }.segment.startMs)
        assertEquals(epDuration + 30_000, ep2.first { it.kind == SkipKind.OUTRO }.segment.endMs)
    }

    @Test fun profileStoreKeyedByShow() {
        var store = SkipCountdownRules.upsert(emptyMap(), manualProfile())
        store = SkipCountdownRules.upsert(store, ShowSkipProfile("  "))
        assertEquals(1, store.size) // 空 key 不入库
        assertEquals("show1", SkipCountdownRules.forShow(store, " show1 ")?.seriesKey)
        assertNull(SkipCountdownRules.forShow(store, "other-show"))
    }

    @Test fun resolveGuardsUnknownDurationAndOverlap() {
        val profile = manualProfile()
        // 时长未知：片尾换算不出，只给片头
        val unknown = profile.resolve(0)
        assertEquals(listOf(SkipKind.INTRO), unknown.map { it.kind })
        // 尾长过半程（标错）：片尾丢弃不吞正片
        val badTail = ShowSkipProfile("s")
            .withOutro(OutroMark(epDuration * 3 / 4, SkipSource.MANUAL))
        assertTrue(badTail.resolve(epDuration).isEmpty())
        // 片头片尾重叠：同来源保留片头
        val overlap = ShowSkipProfile("s")
            .withIntro(IntroMark(0, 90_000, SkipSource.MANUAL))
            .withOutro(OutroMark(epDuration - 60_000, SkipSource.MANUAL))
        // 尾长过半程先被丢弃，这里换一个短集验证重叠分支：
        // 片尾起点 110 秒过半程（100 秒）不被丢，与智能片头 0..120 秒重叠
        val short = 200_000L
        val overlapped = ShowSkipProfile("s")
            .withIntro(IntroMark(0, 120_000, SkipSource.SMART))
            .withOutro(OutroMark(90_000, SkipSource.MANUAL))
        val resolved = overlapped.resolve(short)
        assertEquals(1, resolved.size)
        assertEquals(SkipKind.OUTRO, resolved[0].kind) // 手动段优先于智能段
        assertEquals(1, overlap.resolve(epDuration).size)
    }

    // ---- 手动 / 智能来源区分 ----

    @Test fun manualWinsOverSmartAndClearingFallsBack() {
        var profile = ShowSkipProfile("s")
            .withIntro(IntroMark(0, 80_000, SkipSource.SMART))
        assertEquals(SkipSource.SMART, profile.effectiveIntro()?.source)

        // 智能更新不覆盖手动；手动写入后生效手动
        profile = profile.withIntro(IntroMark(0, 90_000, SkipSource.MANUAL))
        profile = SkipCountdownRules.mergeSmart(
            profile, listOf(SkipSegment(SkipKind.INTRO, 0, 70_000)), epDuration)
        assertEquals(90_000L, profile.effectiveIntro()?.endMs)
        assertEquals(SkipSource.MANUAL, profile.effectiveIntro()?.source)
        assertEquals(70_000L, profile.smartIntro?.endMs) // 智能槽位已更新但未生效

        // 清掉手动回落智能，不丢识别结果
        profile = profile.without(SkipKind.INTRO, SkipSource.MANUAL)
        assertEquals(70_000L, profile.effectiveIntro()?.endMs)
        assertEquals(SkipSource.SMART, profile.effectiveIntro()?.source)
        assertEquals("手动标记", SkipCountdownRules.sourceLabel(SkipSource.MANUAL))
        assertEquals("智能识别", SkipCountdownRules.sourceLabel(SkipSource.SMART))
    }

    @Test fun smartOutroNeedsDurationAndBackHalf() {
        val profile = SkipCountdownRules.mergeSmart(
            ShowSkipProfile("s"),
            listOf(
                SkipSegment(SkipKind.OUTRO, epDuration - 90_000, epDuration),
                SkipSegment(SkipKind.INTRO, 0, 2_000), // 太短，拒绝
            ),
            epDuration,
        )
        assertEquals(90_000L, profile.smartOutro?.tailMs)
        assertNull(profile.smartIntro)
        // 时长未知时智能片尾换不出尾长，不入槽
        val noDuration = SkipCountdownRules.mergeSmart(
            ShowSkipProfile("s"),
            listOf(SkipSegment(SkipKind.OUTRO, 100_000, Long.MAX_VALUE)), 0)
        assertNull(noDuration.smartOutro)
    }

    @Test fun encodeDecodePreservesSources() {
        val profile = manualProfile()
            .withIntro(IntroMark(0, 80_000, SkipSource.SMART))
            .copy(autoSkip = false)
        val round = SkipCountdownRules.decode("show1", SkipCountdownRules.encode(profile))
        assertEquals(profile, round)
        // 垃圾串/旧格式不误读，得到空配置且默认开自动跳
        val garbage = SkipCountdownRules.decode("show1", "0-90000||1")
        assertNull(garbage.effectiveIntro())
        assertTrue(garbage.autoSkip)
    }

    @Test fun manualMarkValidationReusesSegmentRules() {
        assertNull(SkipCountdownRules.manualIntroAt(1_000)) // 短于 3 秒
        assertNull(SkipCountdownRules.manualIntroAt(20 * 60_000L)) // 超 10 分钟上限
        assertNull(SkipCountdownRules.manualOutroAt(epDuration - 1_000, epDuration))
        assertEquals(120_000L,
            SkipCountdownRules.manualOutroAt(epDuration - 120_000, epDuration)?.tailMs)
    }

    // ---- 5 秒倒计时可取消 ----

    @Test fun countdownFiresAfterFiveSecondsOnlyOnce() {
        val countdown = SkipCountdownRules.startCountdown(
            manualProfile(), "ep1", positionMs = 5_000, durationMs = epDuration, nowMs = 10_000)!!
        assertEquals(SkipKind.INTRO, countdown.kind)
        assertEquals(SkipSource.MANUAL, countdown.source)
        assertEquals(90_000L, countdown.targetMs)
        assertEquals(5_000L, countdown.remainingMs(10_000))

        val (still, waiting) = countdown.tick(14_001)
        assertEquals(SkipCountdown.Tick.Waiting(999L, 1), waiting)
        assertEquals(SkipCountdown.State.RUNNING, still.state)

        val (fired, fire) = countdown.tick(15_000)
        assertEquals(SkipCountdown.Tick.Fire(90_000L, SkipKind.INTRO, SkipSource.MANUAL), fire)
        // 只触发一次，之后不再重复跳；触发后取消无效
        assertEquals(SkipCountdown.Tick.Done, fired.tick(20_000).second)
        assertEquals(SkipCountdown.State.FIRED, fired.cancel().state)
    }

    @Test fun cancelledCountdownNeverFiresAndSuppressesThisEpisodeOnly() {
        val profile = manualProfile()
        val countdown = SkipCountdownRules.startCountdown(
            profile, "ep1", positionMs = 5_000, durationMs = epDuration, nowMs = 0)!!
        val cancelled = countdown.cancel()
        assertEquals(SkipCountdown.Tick.Cancelled(SkipCancelReason.USER),
            cancelled.tick(60_000).second)
        assertEquals(0L, cancelled.remainingMs(60_000))

        // 本集取消后不再反复弹；下一集同一 profile 照常触发
        val suppressed = setOf(cancelled.sessionKey)
        assertNull(SkipCountdownRules.startCountdown(
            profile, "ep1", 6_000, epDuration, 1_000, suppressed))
        assertTrue(SkipCountdownRules.startCountdown(
            profile, "ep2", 6_000, epDuration, 1_000, suppressed) != null)
    }

    @Test fun countdownStartGuards() {
        val profile = manualProfile()
        // 不在段内 / autoSkip 关 / 段内剩余不足 1 秒：都不起倒计时
        assertNull(SkipCountdownRules.startCountdown(profile, "ep1", 200_000, epDuration, 0))
        assertNull(SkipCountdownRules.startCountdown(
            profile.copy(autoSkip = false), "ep1", 5_000, epDuration, 0))
        assertNull(SkipCountdownRules.startCountdown(profile, "ep1", 89_500, epDuration, 0))
        // 段内剩余 2 秒：倒计时钳到 2 秒，到点不晚于段尾
        val capped = SkipCountdownRules.startCountdown(profile, "ep1", 88_000, epDuration, 0)!!
        assertEquals(2_000L, capped.deadlineMs - capped.startedAtMs)
        // 片尾命中：目标为结尾，上层据此切下一集
        val outro = SkipCountdownRules.startCountdown(
            profile, "ep1", epDuration - 60_000, epDuration, 0)!!
        assertEquals(SkipKind.OUTRO, outro.kind)
        assertEquals(epDuration, outro.targetMs)
    }

    @Test fun seekOutOfSegmentCancelsCountdown() {
        val profile = manualProfile()
        val countdown = SkipCountdownRules.startCountdown(
            profile, "ep1", 5_000, epDuration, 0)!!
        assertFalse(SkipCountdownRules.shouldCancelForPosition(
            countdown, profile, 30_000, epDuration))
        assertTrue(SkipCountdownRules.shouldCancelForPosition(
            countdown, profile, 200_000, epDuration))
        // 已取消的不再重复判
        assertFalse(SkipCountdownRules.shouldCancelForPosition(
            countdown.cancel(), profile, 200_000, epDuration))
    }

    // ---- 85% 标记看过 ----

    @Test fun watchedAt85PercentOnlyForLongEnoughMedia() {
        assertEquals(51_000L, SkipCountdownRules.watchedThresholdMs(60_000))
        assertTrue(SkipCountdownRules.isWatched(51_000, 60_000)) // 恰好 85%
        assertFalse(SkipCountdownRules.isWatched(50_999, 60_000))
        // 时长 < 60 秒永不标记，哪怕播完
        assertNull(SkipCountdownRules.watchedThresholdMs(59_999))
        assertFalse(SkipCountdownRules.isWatched(59_999, 59_999))
        // 时长未知/直播不标记；播完上报（位置 >= 时长）算看过
        assertFalse(SkipCountdownRules.isWatched(999_999, 0))
        assertTrue(SkipCountdownRules.isWatched(epDuration, epDuration))
        // 奇数时长向上取整：100_001 * 85% = 85_000.85 -> 85_001
        assertEquals(85_001L, SkipCountdownRules.watchedThresholdMs(100_001))
        assertFalse(SkipCountdownRules.isWatched(85_000, 100_001))
        assertTrue(SkipCountdownRules.isWatched(85_001, 100_001))
    }
}
