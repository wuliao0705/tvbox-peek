package dev.yingzhou.app.ui.settings

import dev.yingzhou.app.ui.home.HomeLayoutSpec
import dev.yingzhou.app.ui.home.detailFields
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** JVM-only state and routing regression tests; no Compose, device, or store side effects. */
class LayoutEditorTest {
    @Test fun unfinishedMoveIsDraftOnlyAndCanBeDiscardedByUndo() {
        val original = HomeLayoutSpec(heroHeightDp = 210)
        val saved = HomeLayoutSpec(heroHeightDp = 230)
        val base = LayoutEditor(original = original, saved = saved, target = "top")
        val moved = base.move(saved.copy(heroHeightDp = 280), "cards")

        assertEquals(original, moved.original)
        assertEquals(saved, moved.saved)
        assertEquals(280, moved.current.heroHeightDp)
        assertEquals(280, moved.shown.heroHeightDp)
        assertEquals("cards", moved.target)
        assertFalse(moved.comparing)
        assertTrue(moved.history.isEmpty())

        val undone = moved.undo()
        assertEquals(saved, undone.saved)
        assertEquals(saved, undone.current)
        assertNull(undone.draft)
        assertTrue(undone.history.isEmpty())
        assertEquals(original, undone.original)
    }

    @Test fun commitCreatesOneUndoSnapshotAndUndoRestoresIt() {
        val start = HomeLayoutSpec(heroHeightDp = 220)
        val first = LayoutEditor(start).move(start.copy(heroHeightDp = 250), "top").commit()
        assertEquals(250, first.saved.heroHeightDp)
        assertNull(first.draft)
        assertEquals(listOf(start), first.history)

        val second = first.move(first.saved.copy(heroHeightDp = 300), "cards").commit()
        assertEquals(300, second.saved.heroHeightDp)
        assertEquals(listOf(start, first.saved), second.history)
        val undone = second.undo()
        assertEquals(first.saved, undone.saved)
        assertEquals(listOf(start), undone.history)
        assertNull(undone.draft)
        assertFalse(undone.comparing)
    }

    @Test fun noOpCommitAndUndoWithNoHistoryDoNotInventChanges() {
        val start = HomeLayoutSpec()
        val noOp = LayoutEditor(start).move(start, "top").commit()
        assertEquals(start, noOp.saved)
        assertTrue(noOp.history.isEmpty())
        assertNull(noOp.draft)
        val undo = noOp.undo()
        assertEquals(start, undo.saved)
        assertTrue(undo.history.isEmpty())
    }

    @Test fun comparingAlwaysShowsEntryLayoutWithoutChangingDraftOrSaved() {
        val entry = HomeLayoutSpec(heroHeightDp = 200)
        val saved = HomeLayoutSpec(heroHeightDp = 230)
        val moved = LayoutEditor(entry, saved).move(saved.copy(heroHeightDp = 270), "cards")
        val compared = moved.copy(comparing = true)
        assertEquals(entry, compared.shown)
        assertEquals(270, compared.current.heroHeightDp)
        assertEquals(saved, compared.saved)
        assertEquals(entry, compared.original)
        assertNotEquals(compared.saved, compared.shown)
    }

    @Test fun historyIsBoundedAndUndoRemovesExactlyOneCommittedState() {
        var state = LayoutEditor(HomeLayoutSpec(heroHeightDp = 140))
        repeat(40) { index ->
            val next = state.saved.copy(heroHeightDp = 141 + index % 220)
            state = state.move(next, "top").commit()
        }
        assertEquals(32, state.history.size)
        val previous = state.history.last()
        val undone = state.undo()
        assertEquals(previous, undone.saved)
        assertEquals(31, undone.history.size)
    }

    @Test fun all68DetailFieldsBelongToExactlyOneExpectedSection() {
        // 分类显示批新增 14 字段：PLAN 沉浸背景 2、TAGS 分类小显示 3、
        // FILTERS 二级位置/布局/列数/间距 4、INK 二级配色 5。
        val expectedCounts = mapOf(
            LayoutSection.PLAN to 2,
            LayoutSection.HERO to 10,
            LayoutSection.CARDS to 10,
            LayoutSection.BADGE to 5,
            LayoutSection.TAGS to 11,
            LayoutSection.FILTERS to 10,
            LayoutSection.SPACE to 4,
            LayoutSection.INK to 16,
        )
        val routed = LayoutSection.entries.flatMap { section ->
            assertEquals("${section.name} count", expectedCounts[section] ?: 0, section.keys.size)
            section.keys
        }
        assertEquals(68, detailFields.size)
        assertEquals(68, routed.size)
        assertEquals("duplicate routed keys", 68, routed.toSet().size)
        assertEquals("missing or unknown keys", detailFields.keys, routed.toSet())
    }

    @Test fun anchorsRouteHeroTagsFiltersSourcesAndCards() {
        assertEquals("top", layoutAnchor("heroWidth"))
        assertEquals("top", layoutAnchor("indicator"))
        assertEquals("tags", layoutAnchor("tagStyle"))
        assertEquals("tags", layoutAnchor("activeInk"))
        assertEquals("filters", layoutAnchor("filterSp"))
        assertEquals("source", layoutAnchor("sourceSp"))
        assertEquals("cards", layoutAnchor("cardRadius"))
        assertEquals("cards", layoutAnchor("pageInsetDp"))
    }

    @Test fun snapClampsEndpointsAndNonFiniteValues() {
        assertEquals(0.45, snapLayoutValue(0.1f, 0.45, 1.0, 0.01), 0.0)
        assertEquals(1.0, snapLayoutValue(0.999f, 0.45, 1.0, 0.01), 0.0)
        assertEquals(-36.0, snapLayoutValue(-100f, -36.0, 24.0, 0.5), 0.0)
        assertEquals(24.0, snapLayoutValue(100f, -36.0, 24.0, 0.5), 0.0)
        assertEquals(0.45, snapLayoutValue(Float.NaN, 0.45, 1.0, 0.01), 0.0)
        assertEquals(0.45, snapLayoutValue(Float.POSITIVE_INFINITY, 0.45, 1.0, 0.01), 0.0)
        assertEquals(0.45, snapLayoutValue(Float.NEGATIVE_INFINITY, 0.45, 1.0, 0.01), 0.0)
    }

    @Test fun snapUsesDeclaredDecimalPrecisionForPositiveAndNegativeSteps() {
        assertEquals(0.46, snapLayoutValue(0.4567f, 0.45, 1.0, 0.01), 0.0000001)
        assertEquals(0.7, snapLayoutValue(0.68f, 0.0, 1.0, 0.1), 0.0000001)
        assertEquals(-12.5, snapLayoutValue(-12.26f, -36.0, 24.0, 0.5), 0.0000001)
    }

    @Test fun snapTieUsesKotlinRoundToEvenAndNonAlignedEndpointIsPreserved() {
        assertEquals(1.0, snapLayoutValue(1.25f, 0.0, 2.0, 0.5), 0.0)
        assertEquals(2.0, snapLayoutValue(1.75f, 0.0, 2.0, 0.5), 0.0)
        assertEquals(0.55, snapLayoutValue(0.55f, 0.55, 1.03, 0.1), 0.0)
        assertEquals(1.03, snapLayoutValue(1.03f, 0.55, 1.03, 0.1), 0.0)
    }

    @Test fun snapRejectsReversedBoundsAndNonPositiveStep() {
        assertTrue(runCatching { snapLayoutValue(1f, 2.0, 1.0, 0.1) }.isFailure)
        assertTrue(runCatching { snapLayoutValue(1f, 0.0, 1.0, 0.0) }.isFailure)
        assertTrue(runCatching { snapLayoutValue(1f, 0.0, 1.0, -0.1) }.isFailure)
        // Regression guard: the current implementation accepts +Infinity and returns NaN.
        assertTrue(runCatching { snapLayoutValue(1f, 0.0, 1.0, Double.POSITIVE_INFINITY) }.isFailure)
        assertTrue(runCatching { snapLayoutValue(1f, Double.NaN, 1.0, 0.1) }.isFailure)
    }
}
