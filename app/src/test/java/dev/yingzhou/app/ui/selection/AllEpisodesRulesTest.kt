package dev.yingzhou.app.ui.selection

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 施工59 路B：全部选集分组/排序/跳转/简介展开/宫格纯规则。 */
class AllEpisodesRulesTest {

    @Test fun `groups of twenty with clamped tail`() {
        assertEquals(0, AllEpisodesRules.groupCount(0))
        assertEquals(1, AllEpisodesRules.groupCount(1))
        assertEquals(1, AllEpisodesRules.groupCount(20))
        assertEquals(2, AllEpisodesRules.groupCount(21))
        assertEquals(2, AllEpisodesRules.groupCount(40))
        assertEquals(3, AllEpisodesRules.groupCount(41))
        assertEquals(0..19, AllEpisodesRules.groupRange(40, 0))
        assertEquals(20..39, AllEpisodesRules.groupRange(40, 1))
        assertEquals(40..40, AllEpisodesRules.groupRange(41, 2))
        // 越界组钳到最后一组，不给空区间冒充。
        assertEquals(20..39, AllEpisodesRules.groupRange(40, 9))
        assertTrue(AllEpisodesRules.groupRange(0, 0).isEmpty())
        assertEquals(0, AllEpisodesRules.groupOf(0))
        assertEquals(0, AllEpisodesRules.groupOf(19))
        assertEquals(1, AllEpisodesRules.groupOf(20))
        assertEquals(0, AllEpisodesRules.groupOf(-3))
    }

    @Test fun `group labels`() {
        assertEquals("1–20集", AllEpisodesRules.groupLabel(40, 0))
        assertEquals("21–40集", AllEpisodesRules.groupLabel(40, 1))
        assertEquals("41集", AllEpisodesRules.groupLabel(41, 2))
        assertEquals("", AllEpisodesRules.groupLabel(0, 0))
    }

    @Test fun `descending only flips display order`() {
        assertEquals(
            (0..19).toList(),
            AllEpisodesRules.orderedIndices(40, 0, descending = false))
        assertEquals(
            (39 downTo 20).toList(),
            AllEpisodesRules.orderedIndices(40, 1, descending = true))
        assertEquals(
            emptyList<Int>(),
            AllEpisodesRules.orderedIndices(0, 0, descending = true))
        // 位置换算与顺序一致：倒序时本组末集在首位。
        assertEquals(0, AllEpisodesRules.positionOf(40, 1, true, 39))
        assertEquals(19, AllEpisodesRules.positionOf(40, 1, true, 20))
        assertEquals(5, AllEpisodesRules.positionOf(40, 0, false, 5))
        assertEquals(-1, AllEpisodesRules.positionOf(40, 0, false, 25))
    }

    @Test fun `initial group follows current episode only on playing line`() {
        assertEquals(1, AllEpisodesRules.initialGroup(true, 25, 40))
        assertEquals(0, AllEpisodesRules.initialGroup(false, 25, 40))
        assertEquals(0, AllEpisodesRules.initialGroup(true, -1, 40))
        assertEquals(0, AllEpisodesRules.initialGroup(true, 40, 40))
        assertEquals(0, AllEpisodesRules.initialGroup(true, 0, 0))
    }

    @Test fun `jump parses plain labelled and fullwidth numbers`() {
        assertEquals(0, AllEpisodesRules.parseJump("1", 40))
        assertEquals(11, AllEpisodesRules.parseJump("12", 40))
        assertEquals(11, AllEpisodesRules.parseJump("第12集", 40))
        assertEquals(11, AllEpisodesRules.parseJump("E12", 40))
        assertEquals(11, AllEpisodesRules.parseJump("１２", 40))
        assertEquals(39, AllEpisodesRules.parseJump(" 40 ", 40))
    }

    @Test fun `jump rejects empty out of range and junk`() {
        assertNull(AllEpisodesRules.parseJump("", 40))
        assertNull(AllEpisodesRules.parseJump("abc", 40))
        assertNull(AllEpisodesRules.parseJump("0", 40))
        assertNull(AllEpisodesRules.parseJump("41", 40))
        assertNull(AllEpisodesRules.parseJump("9999999", 40))
        assertNull(AllEpisodesRules.parseJump("3", 0))
        assertEquals("请输入 1–40 的集数", AllEpisodesRules.jumpError(40))
        assertEquals("当前线路暂无选集", AllEpisodesRules.jumpError(0))
    }

    @Test fun `synopsis expand all with per episode overrides`() {
        // 全局收起：overrides 是单独展开集。
        assertFalse(AllEpisodesRules.isSynopsisExpanded(3, false, emptySet()))
        assertTrue(AllEpisodesRules.isSynopsisExpanded(3, false, setOf(3)))
        // 全局展开：overrides 是单独收起集。
        assertTrue(AllEpisodesRules.isSynopsisExpanded(3, true, emptySet()))
        assertFalse(AllEpisodesRules.isSynopsisExpanded(3, true, setOf(3)))
        assertEquals(setOf(3), AllEpisodesRules.toggleSynopsis(emptySet(), 3))
        assertEquals(
            emptySet<Int>(), AllEpisodesRules.toggleSynopsis(setOf(3), 3))
        assertEquals(
            setOf(1, 3), AllEpisodesRules.toggleSynopsis(setOf(1), 3))
    }

    @Test fun `grid columns bounded`() {
        assertEquals(4, AllEpisodesRules.gridColumns(0f))
        assertEquals(4, AllEpisodesRules.gridColumns(-10f))
        assertEquals(3, AllEpisodesRules.gridColumns(200f))
        assertEquals(4, AllEpisodesRules.gridColumns(354f))
        assertEquals(6, AllEpisodesRules.gridColumns(1200f))
    }

    @Test fun `header subtitle joins only real parts`() {
        assertEquals(
            "长安的荔枝 · 共 40 集 · 更新至12集 · 线路一",
            AllEpisodesRules.headerSubtitle(
                "长安的荔枝", 40, "更新至12集", "线路一"))
        assertEquals(
            "共 12 集 · 线路二",
            AllEpisodesRules.headerSubtitle("", 12, " ", "线路二"))
        assertEquals(
            "某片", AllEpisodesRules.headerSubtitle("某片", 0, "", ""))
        assertEquals("", AllEpisodesRules.headerSubtitle("", 0, "", ""))
    }

    @Test fun `row title prefers info and drops numeric duplicate`() {
        assertEquals(
            "岭南之行",
            AllEpisodesRules.rowTitle("岭南之行", "第3集", 2))
        assertEquals(
            "转运之法",
            AllEpisodesRules.rowTitle("", "转运之法", 2))
        // 纯集号名与「第N集」重复：不摆第二遍。
        assertEquals("", AllEpisodesRules.rowTitle("", "第3集", 2))
        assertEquals("", AllEpisodesRules.rowTitle("", "3", 2))
        assertEquals("", AllEpisodesRules.rowTitle("", "", 2))
    }
}
