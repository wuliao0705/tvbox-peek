package dev.yingzhou.app.ui.player

import org.junit.Assert.assertEquals
import org.junit.Test

/** 播放界面重设计纯规则：dock 文案显真实状态、双击分区、下半/功能区顺序。 */
class PlayerLayoutRulesTest {

    @Test fun `speed dock label shows current speed`() {
        assertEquals("1x", PlayerLayoutRules.speedDockLabel(1f))
        assertEquals("1.25x", PlayerLayoutRules.speedDockLabel(1.25f))
        assertEquals("1.5x", PlayerLayoutRules.speedDockLabel(1.5f))
        assertEquals("0.75x", PlayerLayoutRules.speedDockLabel(0.75f))
        assertEquals("2x", PlayerLayoutRules.speedDockLabel(2f))
        assertEquals("1x", PlayerLayoutRules.speedDockLabel(Float.NaN))
        assertEquals("1x", PlayerLayoutRules.speedDockLabel(0f))
    }

    @Test fun `episode dock label shows current episode`() {
        assertEquals("选集 · 第12集", PlayerLayoutRules.episodeDockLabel("第12集", 40))
        assertEquals("正片", PlayerLayoutRules.episodeDockLabel("正片", 1))
        assertEquals("选集 · 共 40 集", PlayerLayoutRules.episodeDockLabel("", 40))
        assertEquals("选集", PlayerLayoutRules.episodeDockLabel(" ", 0))
    }

    @Test fun `double tap zones split thirds`() {
        assertEquals(-1, PlayerLayoutRules.doubleTapZone(0f))
        assertEquals(-1, PlayerLayoutRules.doubleTapZone(0.3f))
        assertEquals(0, PlayerLayoutRules.doubleTapZone(0.5f))
        assertEquals(1, PlayerLayoutRules.doubleTapZone(0.9f))
        assertEquals(1, PlayerLayoutRules.doubleTapZone(2f))
        assertEquals(-1, PlayerLayoutRules.doubleTapZone(-1f))
    }

    @Test fun `kernel top label shows current kernel`() {
        assertEquals("Exo", PlayerLayoutRules.kernelTopLabel("exo"))
        assertEquals("IJK", PlayerLayoutRules.kernelTopLabel("ijk"))
        assertEquals("MPV", PlayerLayoutRules.kernelTopLabel("mpv"))
        assertEquals("Exo", PlayerLayoutRules.kernelTopLabel(""))
    }

    @Test fun `lower pane is single flow ending with recommendations`() {
        assertEquals("title", PlayerLayoutRules.lowerPaneSections.first())
        assertEquals("recommendations", PlayerLayoutRules.lowerPaneSections.last())
        // 选集在详情区块之前、推荐在最后：与详情骨架同序，无页签。
        val sections = PlayerLayoutRules.lowerPaneSections
        assertEquals(true, sections.indexOf("episodes") < sections.indexOf("detail-sections"))
    }

    @Test fun `function panel quick grid first danmaku last`() {
        assertEquals("quick", PlayerLayoutRules.functionPanelSections.first())
        assertEquals("danmaku", PlayerLayoutRules.functionPanelSections.last())
    }
}
