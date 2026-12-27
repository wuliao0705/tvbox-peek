package dev.yingzhou.app.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DanmakuControlRulesTest {

    private val base = PlaybackDisplayOptions()

    @Test fun unchangedOptionsIgnored() {
        assertEquals(DanmakuControlRules.ConfigureAction.IGNORE,
            DanmakuControlRules.configureAction(base, base.copy()))
    }

    @Test fun controlStyleChangesApplyInPlaceWithoutRebuild() {
        // 调弹幕速度/透明度/区域/密度/颜色/类型/过滤：原地生效，
        // 不清在飞弹幕、不重拉数据。
        val changes = listOf(
            base.copy(danmakuSpeed = 2f),
            base.copy(danmakuOpacity = .5f),
            base.copy(danmakuArea = 1f),
            base.copy(danmakuDensity = 60),
            base.copy(danmakuColor = 0xFFFF0000.toInt(), useOriginalColors = false),
            base.copy(showTop = false),
            base.copy(showScrolling = false, showBottom = false),
            base.copy(filterDuplicates = false),
            base.copy(danmakuBehindControls = true),
            base.copy(resizeMode = 1),
            // 描边粗细原地生效，不清在飞弹幕、不重拉。
            base.copy(danmakuStroke = 0f),
            base.copy(danmakuStroke = 2f),
        )
        changes.forEach {
            assertEquals(DanmakuControlRules.ConfigureAction.APPLY_IN_PLACE,
                DanmakuControlRules.configureAction(base, it))
        }
    }

    @Test fun onlyToggleAndTextSizeRestart() {
        assertEquals(DanmakuControlRules.ConfigureAction.RESTART,
            DanmakuControlRules.configureAction(base, base.copy(showDanmaku = false)))
        assertEquals(DanmakuControlRules.ConfigureAction.RESTART,
            DanmakuControlRules.configureAction(base, base.copy(danmakuTextSp = 22f)))
    }

    @Test fun smallSeekAndSpeedDriftDoNotRelocate() {
        // 拖进度小幅/倍速漂移：不重定位，在飞弹幕自然推进。
        assertFalse(DanmakuControlRules.shouldRelocate(10_000, 10_500))
        assertFalse(DanmakuControlRules.shouldRelocate(10_000, 12_000))
        assertFalse(DanmakuControlRules.shouldRelocate(10_000, 9_800))
        // 大幅跳变才内存重定位（不重拉网络）。
        assertTrue(DanmakuControlRules.shouldRelocate(10_000, 40_000))
        assertTrue(DanmakuControlRules.shouldRelocate(40_000, 10_000))
        assertTrue(DanmakuControlRules.shouldRelocate(-1, 0))
    }

    @Test fun flightVisibilityFollowsTypeSwitches() {
        val noTop = base.copy(showTop = false)
        assertFalse(DanmakuControlRules.flightVisible(5, noTop))
        assertTrue(DanmakuControlRules.flightVisible(4, noTop))
        assertTrue(DanmakuControlRules.flightVisible(1, noTop))
        assertFalse(DanmakuControlRules.flightVisible(4, base.copy(showBottom = false)))
        assertFalse(DanmakuControlRules.flightVisible(1, base.copy(showScrolling = false)))
    }
}
