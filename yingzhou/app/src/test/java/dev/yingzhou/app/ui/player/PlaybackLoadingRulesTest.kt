package dev.yingzhou.app.ui.player

import dev.yingzhou.app.data.Episode
import dev.yingzhou.app.data.PlayGroup
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaybackLoadingRulesTest {
    private fun stage(
        resolving: Boolean = false, vm: PlaybackLoadStage? = null, buffering: Boolean = false,
        rendered: Boolean = false, ended: Boolean = false, audioOnly: Boolean = false,
        playing: Boolean = true,
    ) = PlaybackLoadingRules.stage(resolving, vm, buffering, rendered, ended, audioOnly, playing)

    @Test fun resolvingStageWinsOverBuffering() {
        assertEquals(PlaybackLoadStage.DETAIL,
            stage(resolving = true, vm = PlaybackLoadStage.DETAIL, buffering = true))
        assertEquals(PlaybackLoadStage.RESOLVE, stage(resolving = true, buffering = true))
        assertEquals(PlaybackLoadStage.SWITCH_LINE,
            stage(resolving = true, vm = PlaybackLoadStage.SWITCH_LINE, rendered = true))
    }

    @Test fun bufferingAndWaitingFrameBeforeFirstFrame() {
        assertEquals(PlaybackLoadStage.BUFFERING, stage(buffering = true))
        assertEquals(PlaybackLoadStage.WAITING_FRAME, stage())
    }

    @Test fun noOverlayAfterFrameEndedAudioOnlyOrPaused() {
        // 中途缓冲不盖海报；暂停未出画要露出播放键；听视频/音频不盖。
        assertNull(stage(buffering = true, rendered = true))
        assertNull(stage(rendered = true))
        assertNull(stage(ended = true))
        assertNull(stage(audioOnly = true))
        assertNull(stage(buffering = true, playing = false))
    }

    @Test fun alternativeLinesSkipCurrentBlankAndSortDirectFirst() {
        val groups = listOf(
            PlayGroup("当前线", listOf(Episode("第1集", "https://a.example/1.m3u8"))),
            PlayGroup("网盘线", listOf(Episode("第1集", "https://pan.example/share"))),
            PlayGroup("直链线", listOf(Episode("第1集", "https://b.example/1.m3u8"))),
            PlayGroup("空线", listOf(Episode("第1集", ""))),
            PlayGroup("缺集线", emptyList()),
        )
        assertEquals(listOf(2, 1), PlaybackLoadingRules.alternativeLines(groups, 0, 0))
        assertTrue(PlaybackLoadingRules.alternativeLines(groups, 0, 5).isEmpty())
        assertTrue(PlaybackLoadingRules.alternativeLines(emptyList(), 0, 0).isEmpty())
    }

    @Test fun loadingLabelIsConciseForEveryStage() {
        // 起播不展示取址/解析/缓冲/出画流程：所有阶段同一句简洁加载。
        PlaybackLoadStage.entries.forEach { stage ->
            assertEquals("正在加载…", PlaybackLoadingRules.loadingLabel(stage, null))
            assertEquals("正在加载…", PlaybackLoadingRules.loadingLabel(stage, "  "))
        }
        assertEquals("正在加载…", PlaybackLoadingRules.loadingLabel(null, null))
        // 带真实进度的覆盖文案（磁力进度）原样显示。
        assertEquals("磁力下载 42%", PlaybackLoadingRules.loadingLabel(
            PlaybackLoadStage.BUFFERING, "磁力下载 42%"))
    }

    @Test fun loadingIsAlwaysSmallIndicatorNeverFullPage() {
        // 直达播放：任何加载阶段都只视频区小指示，失败才问题面板。
        assertEquals(PlaybackLoadingPresentation.SMALL_INDICATOR,
            PlaybackLoadingRules.presentation(null))
        assertEquals(PlaybackLoadingPresentation.SMALL_INDICATOR,
            PlaybackLoadingRules.presentation("  "))
        assertEquals(PlaybackLoadingPresentation.PROBLEM_PANEL,
            PlaybackLoadingRules.presentation("线路连不上"))
    }

    @Test fun gestureFractionClampsAndRejectsBadInput() {
        assertEquals(.6f, PlaybackLoadingRules.adjustFraction(.5f, -100f, 1000f), .0001f)
        assertEquals(.4f, PlaybackLoadingRules.adjustFraction(.5f, 100f, 1000f), .0001f)
        assertEquals(1f, PlaybackLoadingRules.adjustFraction(.9f, -500f, 1000f), .0001f)
        assertEquals(0f, PlaybackLoadingRules.adjustFraction(.1f, 500f, 1000f), .0001f)
        assertEquals(.5f, PlaybackLoadingRules.adjustFraction(.5f, -100f, 0f), .0001f)
        assertEquals(.5f, PlaybackLoadingRules.adjustFraction(.5f, Float.NaN, 1000f), .0001f)
    }

    @Test fun volumeIndexAndPercent() {
        assertEquals(0, PlaybackLoadingRules.volumeIndex(0f, 15))
        assertEquals(15, PlaybackLoadingRules.volumeIndex(1f, 15))
        assertEquals(8, PlaybackLoadingRules.volumeIndex(.5f, 15))
        assertEquals(0, PlaybackLoadingRules.volumeIndex(.5f, 0))
        assertEquals(0, PlaybackLoadingRules.volumeIndex(Float.NaN, 15))
        assertEquals("50%", PlaybackLoadingRules.percentLabel(.5f))
        assertEquals("100%", PlaybackLoadingRules.percentLabel(2f))
        assertEquals("0%", PlaybackLoadingRules.percentLabel(Float.NaN))
    }
}
