package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 优化53 路F 内页地基纯规则：断点/限宽/行高/右端信号/页头收缩。
 * 本机无 Java，未运行（见报告）；规则与 YzInnerSpec 令牌逐项对账，
 * 改规格必须同步改这里，不允许组件里另写一套数值。
 */
class YzInnerFoundationTest {

    @Test fun twoColumnBreakpointAt720() {
        assertEquals(1, YzInnerRules.columnsForWidth(360f))
        assertEquals(1, YzInnerRules.columnsForWidth(719f))
        assertEquals(2, YzInnerRules.columnsForWidth(720f))
        assertEquals(2, YzInnerRules.columnsForWidth(1280f))
        assertFalse(YzInnerRules.isTwoColumn(600f))
        assertTrue(YzInnerRules.isTwoColumn(800f))
        // 未测量/异常宽不误判双列。
        assertEquals(1, YzInnerRules.columnsForWidth(0f))
        assertEquals(1, YzInnerRules.columnsForWidth(-100f))
    }

    @Test fun contentSheetDialogWidthsAreCapped() {
        // 竖屏用满、横屏收束：内容 840 / 弹层 640 / 弹窗 420。
        assertEquals(360f, YzInnerRules.contentMaxWidthDp(360f), .01f)
        assertEquals(840f, YzInnerRules.contentMaxWidthDp(1280f), .01f)
        assertEquals(360f, YzInnerRules.sheetMaxWidthDp(360f), .01f)
        assertEquals(640f, YzInnerRules.sheetMaxWidthDp(1280f), .01f)
        // 弹窗两侧至少留页边距 18×2。
        assertEquals(324f, YzInnerRules.dialogMaxWidthDp(360f), .01f)
        assertEquals(420f, YzInnerRules.dialogMaxWidthDp(1280f), .01f)
        assertEquals(0f, YzInnerRules.dialogMaxWidthDp(20f), .01f)
        assertEquals(0f, YzInnerRules.contentMaxWidthDp(-10f), .01f)
    }

    @Test fun columnWidthNeverBelowUsableAtBreakpoint() {
        // 720 断点处双列单列宽 = (720-36-14)/2 = 335 ≥320，卡片不挤。
        assertEquals(335f, YzInnerRules.columnWidthDp(720f), .01f)
        assertTrue(YzInnerRules.columnWidthDp(720f) >= 320f)
        // 单列时扣页边距用满；超宽屏先收束 840 再均分。
        assertEquals(324f, YzInnerRules.columnWidthDp(360f), .01f)
        assertEquals((840f - 36f - 14f) / 2f, YzInnerRules.columnWidthDp(1920f), .01f)
    }

    @Test fun rowMinHeightNeverBelow56() {
        assertEquals(56f, YzInnerRules.rowMinHeightDp(hasSubtitle = false), .01f)
        assertEquals(64f, YzInnerRules.rowMinHeightDp(hasSubtitle = true), .01f)
        assertTrue(YzInnerRules.rowMinHeightDp(false) >= 56f)
        assertTrue(YzInnerRules.rowMinHeightDp(true) > YzInnerRules.rowMinHeightDp(false))
    }

    @Test fun touchTargetsMeet48() {
        // 芯片触控/分段段高/图标触控三者同为 48 下限，不随视觉高缩小。
        assertEquals(48f, YzInnerSpec.chipTouch.value, .01f)
        assertEquals(48f, YzInnerSpec.segmentedMinHeight.value, .01f)
        assertEquals(YzIcon.touch, YzInnerSpec.chipTouch)
        assertTrue(YzInnerSpec.chipVisualHeight < YzInnerSpec.chipTouch)
        assertTrue(YzInnerSpec.chipVisualHeight.value >= 38f)
    }

    @Test fun specTokensMatchRules() {
        assertEquals(840f, YzInnerSpec.contentMaxWidth.value, .01f)
        assertEquals(720f, YzInnerSpec.twoColumnBreakpoint.value, .01f)
        assertEquals(640f, YzInnerSpec.sheetMaxWidth.value, .01f)
        assertEquals(420f, YzInnerSpec.dialogMaxWidth.value, .01f)
        assertEquals(20f, YzInnerSpec.sheetHandleHeight.value, .01f)
        assertEquals(40f, YzInnerSpec.sheetHandleWidth.value, .01f)
        assertEquals(YzSpace.cardPadding, YzInnerSpec.rowPaddingH)
        assertEquals("使用中", YzInnerSpec.selectedBadgeLabel)
        // 限宽阶梯有序：弹窗 < 弹层 < 内容。
        assertTrue(YzInnerSpec.dialogMaxWidth < YzInnerSpec.sheetMaxWidth)
        assertTrue(YzInnerSpec.sheetMaxWidth < YzInnerSpec.contentMaxWidth)
        assertTrue(YzInnerSpec.twoColumnBreakpoint < YzInnerSpec.contentMaxWidth)
    }

    @Test fun rowTrailingPriorityIsDeterministic() {
        // 自定义槽最高：传了控件槽不再叠徽标/右值/箭头。
        assertEquals(
            YzRowTrailing.Custom,
            yzRowTrailing(selected = true, hasValue = true,
                hasCustomTrailing = true, showChevron = true),
        )
        // 选中徽标次之（右值在徽标左侧同显，箭头不叠）。
        assertEquals(
            YzRowTrailing.Badge,
            yzRowTrailing(selected = true, hasValue = true,
                hasCustomTrailing = false, showChevron = true),
        )
        assertEquals(
            YzRowTrailing.ValueChevron,
            yzRowTrailing(selected = false, hasValue = true,
                hasCustomTrailing = false, showChevron = true),
        )
        assertEquals(
            YzRowTrailing.Value,
            yzRowTrailing(selected = false, hasValue = true,
                hasCustomTrailing = false, showChevron = false),
        )
        assertEquals(
            YzRowTrailing.Chevron,
            yzRowTrailing(selected = false, hasValue = false,
                hasCustomTrailing = false, showChevron = true),
        )
        assertEquals(
            YzRowTrailing.None,
            yzRowTrailing(selected = false, hasValue = false,
                hasCustomTrailing = false, showChevron = false),
        )
    }

    @Test fun headerTitleShrinksWithCollapse() {
        // 短标题展开 21、长标题 19，收缩统一 18；一级/内页同公式。
        assertEquals(21f, yzHeaderTitleSp(4, 0f), .01f)
        assertEquals(19f, yzHeaderTitleSp(12, 0f), .01f)
        assertEquals(18f, yzHeaderTitleSp(4, 1f), .01f)
        assertEquals(18f, yzHeaderTitleSp(12, 1f), .01f)
        // 中间态单调收小，越界 collapse 先钳制。
        assertTrue(yzHeaderTitleSp(4, .5f) in 18f..21f)
        assertEquals(21f, yzHeaderTitleSp(4, -1f), .01f)
        assertEquals(18f, yzHeaderTitleSp(4, 2f), .01f)
    }

    @Test fun headerSubtitleAndPadRules() {
        assertFalse(yzHeaderSubtitleVisible("", 0f))
        assertFalse(yzHeaderSubtitleVisible("   ", 0f))
        assertTrue(yzHeaderSubtitleVisible("3 个源 · 已启用 1 个", 0f))
        assertTrue(yzHeaderSubtitleVisible("3 个源", .5f))
        assertFalse(yzHeaderSubtitleVisible("3 个源", .98f))
        assertFalse(yzHeaderSubtitleVisible("3 个源", 1f))
        assertEquals(2f, yzHeaderPadDp(0f), .01f)
        assertEquals(2f, yzHeaderPadDp(1f), .01f)
        assertEquals(2f, yzHeaderPadDp(.5f), .01f)
    }
}
