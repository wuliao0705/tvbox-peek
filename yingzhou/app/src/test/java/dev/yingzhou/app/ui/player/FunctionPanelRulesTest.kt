package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FunctionPanelRulesTest {

    @Test fun ratioLabelClampsOutOfRange() {
        assertEquals("适应", FunctionPanelRules.ratioLabel(0))
        assertEquals("裁切填满", FunctionPanelRules.ratioLabel(1))
        assertEquals("拉伸", FunctionPanelRules.ratioLabel(2))
        assertEquals("适应", FunctionPanelRules.ratioLabel(-3))
        assertEquals("拉伸", FunctionPanelRules.ratioLabel(9))
    }

    @Test fun speedSelectedUsesToleranceAndCustomDetection() {
        assertTrue(FunctionPanelRules.isSpeedSelected(1.25f, 1.25f))
        assertTrue(FunctionPanelRules.isSpeedSelected(1.2500001f, 1.25f))
        assertFalse(FunctionPanelRules.isSpeedSelected(1.3f, 1.25f))
        assertFalse(FunctionPanelRules.isSpeedSelected(Float.NaN, 1f))
        assertFalse(FunctionPanelRules.isCustomSpeed(1.5f))
        assertTrue(FunctionPanelRules.isCustomSpeed(1.3f))
        assertTrue(FunctionPanelRules.isCustomSpeed(3f))
        assertFalse(FunctionPanelRules.isCustomSpeed(Float.NaN))
    }

    @Test fun timerStateOnlyTrustsKnownLabels() {
        assertEquals(FunctionPanelRules.TimerState.OFF,
            FunctionPanelRules.timerState("未设置"))
        assertEquals(FunctionPanelRules.TimerState.OFF,
            FunctionPanelRules.timerState(""))
        assertEquals(FunctionPanelRules.TimerState.OFF,
            FunctionPanelRules.timerState("随便什么"))
        assertEquals(FunctionPanelRules.TimerState.END_OF_EPISODE,
            FunctionPanelRules.timerState("播完本集"))
        assertEquals(FunctionPanelRules.TimerState.COUNTDOWN,
            FunctionPanelRules.timerState("29:59"))
        assertEquals(FunctionPanelRules.TimerState.COUNTDOWN,
            FunctionPanelRules.timerState(" 5:03 "))
        assertEquals("未设置", FunctionPanelRules.timerValueLabel("未知"))
        assertEquals("29:59", FunctionPanelRules.timerValueLabel("29:59"))
        assertEquals("播完本集", FunctionPanelRules.timerValueLabel("播完本集"))
    }


    @Test fun kernelAliasAndDetail() {
        assertTrue(FunctionPanelRules.isCurrentKernel("exo", "exo-media3"))
        assertTrue(FunctionPanelRules.isCurrentKernel("exo-media3", "exo"))
        assertTrue(FunctionPanelRules.isCurrentKernel("ijk", "ijk"))
        assertFalse(FunctionPanelRules.isCurrentKernel("ijk", "exo"))
        assertEquals("内核插件已停用，在插件中心启用后可选",
            FunctionPanelRules.kernelDetail(enabled = false, available = true, detail = "x"))
        assertEquals("运行依赖暂未就绪",
            FunctionPanelRules.kernelDetail(enabled = true, available = false, detail = "x"))
        assertEquals("硬解优先",
            FunctionPanelRules.kernelDetail(enabled = true, available = true, detail = "硬解优先"))
    }

    @Test fun speedInputTextTrimsZeros() {
        assertEquals("1", FunctionPanelRules.speedInputText(1f))
        assertEquals("1.25", FunctionPanelRules.speedInputText(1.25f))
        assertEquals("1.5", FunctionPanelRules.speedInputText(1.5f))
        assertEquals("0.25", FunctionPanelRules.speedInputText(.25f))
        assertEquals("1", FunctionPanelRules.speedInputText(Float.NaN))
    }

    @Test fun danmakuAggregateLabelStates() {
        assertEquals("已关闭 · 开启后按片名集号自动匹配",
            FunctionPanelRules.danmakuAggregateLabel(false, "example.com", "danmu-api", "127.0.0.1:9321"))
        assertEquals("已启用 · 未保存地址，暂用本机 127.0.0.1:9321",
            FunctionPanelRules.danmakuAggregateLabel(true, "", "danmu-api", "127.0.0.1:9321"))
        assertEquals("已启用 · example.com · danmu-api",
            FunctionPanelRules.danmakuAggregateLabel(true, "example.com", "danmu-api", "127.0.0.1:9321"))
    }

    @Test fun timerQuickSelectedUsesSavedMinutes() {
        // 快捷档靠服务保存的所选分钟判定，倒计时文案本身反推不出档位。
        assertEquals(0, FunctionPanelRules.timerQuickSelectedIndex("14:59", 15))
        assertEquals(1, FunctionPanelRules.timerQuickSelectedIndex("29:59", 30))
        assertEquals(2, FunctionPanelRules.timerQuickSelectedIndex("59:59", 60))
        // 自定义 45 分不在快捷档：不亮任何一档，状态舱倒计时明说。
        assertEquals(-1, FunctionPanelRules.timerQuickSelectedIndex("44:59", 45))
        assertEquals(3, FunctionPanelRules.timerQuickSelectedIndex("播完本集", 0))
        assertEquals(-1, FunctionPanelRules.timerQuickSelectedIndex("未设置", 30))
    }

    @Test fun kernelSkipAndTrackLabelsStateRealStatus() {
        assertEquals("Media3", FunctionPanelRules.kernelDisplayLabel("exo"))
        assertEquals("Media3", FunctionPanelRules.kernelDisplayLabel("exo-media3"))
        assertEquals("MPV", FunctionPanelRules.kernelDisplayLabel("mpv"))
        assertEquals("IJK", FunctionPanelRules.kernelDisplayLabel("ijk"))
        assertEquals("自动", FunctionPanelRules.kernelDisplayLabel("auto"))
        assertEquals("未设置", FunctionPanelRules.skipValueLabel(0, 0))
        assertEquals("片头 90 秒 / 片尾 60 秒", FunctionPanelRules.skipValueLabel(90, 60))
        // IJK/MPV 不提供轨道表明说，不冒充无轨道。
        assertEquals("该内核不提供轨道列表", FunctionPanelRules.trackStateLabel(
            "mpv", 0, "", pinned = false, disabled = false))
        assertEquals("无可用轨道", FunctionPanelRules.trackStateLabel(
            "exo", 0, "", pinned = false, disabled = false))
        assertEquals("已关闭", FunctionPanelRules.trackStateLabel(
            "exo", 2, "中文", pinned = false, disabled = true))
        assertEquals("已固定 · 中文", FunctionPanelRules.trackStateLabel(
            "exo", 2, "中文", pinned = true, disabled = false))
        assertEquals("自适应 · 1080P · 1920×1080", FunctionPanelRules.trackStateLabel(
            "exo", 4, "1080P · 1920×1080", pinned = false, disabled = false,
            automaticLabel = "自适应"))
        assertEquals("自动", FunctionPanelRules.trackStateLabel(
            "exo", 2, "", pinned = false, disabled = false))
    }

    @Test fun groupOrderFixedAndQuickPanelToggles() {
        assertEquals(listOf("播放", "画面", "声音字幕", "屏显", "弹幕"),
            FunctionPanelRules.groupLabels)
        assertEquals(FunctionPanelRules.QuickPanel.SPEED,
            FunctionPanelRules.toggleQuickPanel(null,
                FunctionPanelRules.QuickPanel.SPEED))
        assertEquals(null, FunctionPanelRules.toggleQuickPanel(
            FunctionPanelRules.QuickPanel.SPEED,
            FunctionPanelRules.QuickPanel.SPEED))
        assertEquals(FunctionPanelRules.QuickPanel.TIMER,
            FunctionPanelRules.toggleQuickPanel(
                FunctionPanelRules.QuickPanel.SPEED,
                FunctionPanelRules.QuickPanel.TIMER))
    }
}
