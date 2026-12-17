package dev.yingzhou.app.ui

import org.junit.Assert.*
import org.junit.Test

/** 设计令牌阶梯：圆角/间距/透明度单调有序，M3 shapes 与令牌逐档对齐。 */
class YzDesignTokensTest {
    @Test fun radiusLadderIsStrictlyOrdered() {
        val ladder = listOf(
            YzRadius.badge, YzRadius.xs, YzRadius.small, YzRadius.control,
            YzRadius.card, YzRadius.hero, YzRadius.sheet,
        ).map { it.value }
        assertEquals(ladder.sorted(), ladder)
        assertEquals(ladder.toSet().size, ladder.size)
        assertEquals(YzRadius.poster, YzRadius.control)
        assertEquals(YzRadius.dock, YzRadius.sheet)
        assertTrue(YzRadius.chip.value > YzRadius.sheet.value)
    }

    @Test fun spacingLadderIsOrdered() {
        assertTrue(YzSpace.tight < YzSpace.chipGap)
        assertTrue(YzSpace.chipGap < YzSpace.itemGap)
        assertTrue(YzSpace.itemGap < YzSpace.rowGap)
        assertTrue(YzSpace.rowGap < YzSpace.cardGap)
        assertTrue(YzSpace.cardGap < YzSpace.cardPadding)
        assertTrue(YzSpace.cardPadding < YzSpace.page)
        assertTrue(YzSpace.page < YzSpace.heroGap)
        assertTrue(YzSpace.heroGap < YzSpace.statePadding)
        assertTrue(YzSpace.statePadding < YzSpace.sectionGap)
    }

    @Test fun alphaTokensInRangeAndNightMoreOpaque() {
        val all = listOf(
            YzAlpha.glassLight, YzAlpha.glassDark, YzAlpha.frostedLight,
            YzAlpha.frostedDark, YzAlpha.border, YzAlpha.hairline,
            YzAlpha.disabled, YzAlpha.scrim,
        )
        assertTrue(all.all { it in 0f..1f })
        // 夜间玻璃更实才可读；frosted 比 liquid 更实。
        assertTrue(YzAlpha.glassDark > YzAlpha.glassLight)
        assertTrue(YzAlpha.frostedDark > YzAlpha.glassDark)
        assertTrue(YzAlpha.frostedLight > YzAlpha.glassLight)
    }

    @Test fun defaultShapesMatchTokenLadder() {
        // 无主题 radius=14：M3 五档恰等于令牌 xs/small/control/card/hero。
        assertEquals(
            listOf(
                YzRadius.xs.value.toInt(), YzRadius.small.value.toInt(),
                YzRadius.control.value.toInt(), YzRadius.card.value.toInt(),
                YzRadius.hero.value.toInt(),
            ),
            yzShapeRadiiDp(14),
        )
    }

    @Test fun themeRadiusShiftsWholeLadder() {
        for (radius in 8..20) {
            val radii = yzShapeRadiiDp(radius)
            assertEquals(radii.sorted(), radii)
            assertTrue(radii.all { it >= 4 })
        }
        // 主题圆角变大，卡片档同步变大（不出现两套圆角）。
        assertTrue(yzShapeRadiiDp(20)[3] > yzShapeRadiiDp(14)[3])
        assertTrue(yzShapeRadiiDp(8)[3] < yzShapeRadiiDp(14)[3])
    }

    @Test fun iconTouchTargetNeverShrinks() {
        assertTrue(YzIcon.inline < YzIcon.standard)
        assertTrue(YzIcon.standard < YzIcon.header)
        assertEquals(48f, YzIcon.touch.value, .01f)
    }
}
