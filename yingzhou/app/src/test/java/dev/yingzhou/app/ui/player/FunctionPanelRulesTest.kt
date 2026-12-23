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
