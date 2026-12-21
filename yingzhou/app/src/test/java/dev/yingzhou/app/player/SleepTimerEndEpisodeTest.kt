package dev.yingzhou.app.player

import dev.yingzhou.app.player.advanced.EpisodeEndAction
import dev.yingzhou.app.player.advanced.PlaybackBehaviorRules
import dev.yingzhou.app.player.advanced.PlaybackOrder
import dev.yingzhou.app.player.advanced.SleepTimerMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * 视频定时关闭「播完本集后暂停」纯规则单测（施工C 2026-12-21；
 * 2026-12-21 13:04 用户决定只留播完暂停，不要遮罩与渐淡效果）。
 * 服务层拦截靠 episodeEndAction：advanceAtEnd 三路汇入后查此判定。
 */
class SleepTimerEndEpisodeTest {

    @Test fun endOfEpisodeInterceptsSequentialAndRepeat() {
        // 设了播完本集且正是绑定集：顺序下一集、单集循环都不放行。
        for (order in PlaybackOrder.entries) {
            assertEquals(EpisodeEndAction.SLEEP_PAUSE,
                PlaybackBehaviorRules.episodeEndAction(
                    order, SleepTimerMode.END_OF_EPISODE, boundEpisodeMatches = true))
        }
    }

    @Test fun endOfEpisodeBoundMismatchFallsBackToOrder() {
        // 手动切走后旧集迟到结束事件：不误停新集，按原播放顺序走。
        assertEquals(EpisodeEndAction.NEXT_EPISODE,
            PlaybackBehaviorRules.episodeEndAction(
                PlaybackOrder.SEQUENTIAL, SleepTimerMode.END_OF_EPISODE, false))
        assertEquals(EpisodeEndAction.REPEAT_ONE,
            PlaybackBehaviorRules.episodeEndAction(
                PlaybackOrder.REPEAT_ONE, SleepTimerMode.END_OF_EPISODE, false))
        assertEquals(EpisodeEndAction.PAUSE,
            PlaybackBehaviorRules.episodeEndAction(
                PlaybackOrder.PAUSE_AT_END, SleepTimerMode.END_OF_EPISODE, false))
    }

    @Test fun minutesAndOffKeepOriginalOrder() {
        // 分钟定时只管墙钟到期，不改变本集结束动作。
        for (mode in listOf(SleepTimerMode.OFF, SleepTimerMode.MINUTES)) {
            assertEquals(EpisodeEndAction.NEXT_EPISODE,
                PlaybackBehaviorRules.episodeEndAction(PlaybackOrder.SEQUENTIAL, mode, true))
            assertEquals(EpisodeEndAction.REPEAT_ONE,
                PlaybackBehaviorRules.episodeEndAction(PlaybackOrder.REPEAT_ONE, mode, true))
            assertEquals(EpisodeEndAction.PAUSE,
                PlaybackBehaviorRules.episodeEndAction(PlaybackOrder.PAUSE_AT_END, mode, true))
        }
    }

    @Test fun endOfEpisodeRemain() {
        assertEquals(30_000L, PlaybackBehaviorRules.endOfEpisodeRemainMs(150_000L, 180_000L))
        assertEquals(0L, PlaybackBehaviorRules.endOfEpisodeRemainMs(180_000L, 180_000L))
        assertEquals(0L, PlaybackBehaviorRules.endOfEpisodeRemainMs(200_000L, 180_000L))
        assertEquals(180_000L, PlaybackBehaviorRules.endOfEpisodeRemainMs(-5_000L, 180_000L))
        // 时长未知（直播/未就绪）剩余未知，只在真播完时停。
        assertNull(PlaybackBehaviorRules.endOfEpisodeRemainMs(10_000L, 0L))
        assertNull(PlaybackBehaviorRules.endOfEpisodeRemainMs(10_000L, -1L))
    }

    @Test fun sleepTimerLabel() {
        assertEquals("未设置",
            PlaybackBehaviorRules.sleepTimerLabel(SleepTimerMode.OFF, 0L, 1_000L))
        assertEquals("播完本集",
            PlaybackBehaviorRules.sleepTimerLabel(SleepTimerMode.END_OF_EPISODE, 0L, 1_000L))
        assertEquals("29:30",
            PlaybackBehaviorRules.sleepTimerLabel(
                SleepTimerMode.MINUTES, 1_000L + 29 * 60_000L + 30_000L, 1_000L))
        // 分钟已到期未触发前不显示负数/0:00 误导。
        assertEquals("未设置",
            PlaybackBehaviorRules.sleepTimerLabel(SleepTimerMode.MINUTES, 1_000L, 2_000L))
    }
}
