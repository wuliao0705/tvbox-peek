package dev.yingzhou.app.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 优化55 路A 设计系统地基纯规则：8pt 网格/字阶/对比/按压分级/层级/
 * 动效语义档/骨架规格。数值与收敛前裸值逐一对账，改令牌必须同步改这里，
 * 不允许组件里另写一套。本机无 JDK 未运行，构建机验证。
 */
class YzFoundation55Test {

    @Test fun gridLadderIsOrderedAndSnaps() {
        assertEquals(YzGrid.stepsDp.sorted(), YzGrid.stepsDp)
        assertEquals(4f, YzGrid.snapDp(0f), .01f)
        assertEquals(4f, YzGrid.snapDp(-10f), .01f)
        assertEquals(8f, YzGrid.snapDp(7f), .01f)
        assertEquals(16f, YzGrid.snapDp(15f), .01f)
        assertEquals(48f, YzGrid.snapDp(100f), .01f)
        // 等距取大档（宁松勿挤）：10 在 8/12 正中 -> 12。
        assertEquals(12f, YzGrid.snapDp(10f), .01f)
        assertTrue(YzGrid.isOnGrid(24f))
        assertFalse(YzGrid.isOnGrid(18f))
        // 触控下限 48 与图标触控/芯片触控同值，防回退。
        assertEquals(48f, YzGrid.touchMinDp, .01f)
        assertEquals(YzGrid.touchMinDp, YzIcon.touch.value, .01f)
        assertEquals(YzGrid.touchMinDp, YzInnerSpec.chipTouch.value, .01f)
    }

    @Test fun typeScaleIsMonotonicWithSaneLineHeights() {
        for (group in listOf(YzTypeScale.titleSteps, YzTypeScale.bodySteps,
            YzTypeScale.labelSteps)) {
            val sizes = group.map { it.sizeSp }
            assertEquals(sizes.sortedDescending(), sizes)
            assertEquals(sizes.toSet().size, sizes.size)
            // 行高恒大于字号，比值在 1.1..1.55（标题紧、正文松）。
            assertTrue(group.all { it.lineHeightRatio in 1.1f..1.55f })
        }
        // 标题档负字距、正文档非负、标签档正字距（夜航排版方向不回退）。
        assertTrue(YzTypeScale.titleSteps.all { it.letterSpacingSp < 0f })
        assertTrue(YzTypeScale.bodySteps.all { it.letterSpacingSp >= 0f })
        assertTrue(YzTypeScale.labelSteps.all { it.letterSpacingSp > 0f })
        // 与收敛前 Theme 手写值逐档对账（抽查首尾与半号档）。
        assertEquals(36f, YzTypeScale.displayLarge.sizeSp, .01f)
        assertEquals(41f, YzTypeScale.displayLarge.lineHeightSp, .01f)
        assertEquals(14.5f, YzTypeScale.titleSmall.sizeSp, .01f)
        assertEquals(13.5f, YzTypeScale.bodyMedium.sizeSp, .01f)
        assertEquals(11f, YzTypeScale.labelSmall.sizeSp, .01f)
        // 正文字距为收敛前 M3 基线值原样登记。
        assertEquals(.5f, YzTypeScale.bodyLarge.letterSpacingSp, .01f)
        assertEquals(.25f, YzTypeScale.bodyMedium.letterSpacingSp, .01f)
        assertEquals(.4f, YzTypeScale.bodySmall.letterSpacingSp, .01f)
    }

    @Test fun contrastThresholdsAreOrderedAndJudge() {
        // 正文最严、次级夜间严于日间、强调超 AA、大字守 WCAG 下限。
        assertTrue(YzContrastRules.bodyMinimum > YzContrastRules.secondaryMinimumDark)
        assertTrue(YzContrastRules.secondaryMinimumDark >
            YzContrastRules.secondaryMinimumLight)
        assertTrue(YzContrastRules.secondaryMinimumLight >
            YzContrastRules.accentMinimum)
        assertTrue(YzContrastRules.accentMinimum > 4.5)
        assertEquals(3.0, YzContrastRules.largeMinimum, .001)
        assertEquals(YzContrastRules.secondaryMinimumDark,
            YzContrastRules.minimumFor(YzTextRole.Secondary, dark = true), .001)
        assertEquals(YzContrastRules.secondaryMinimumLight,
            YzContrastRules.minimumFor(YzTextRole.Secondary, dark = false), .001)
        // 黑白对比 21:1 全过；同色 1:1 全不过；中灰对白过不了正文档。
        assertTrue(YzContrastRules.meets(0xFF000000, 0xFFFFFFFF,
            YzContrastRules.bodyMinimum))
        assertFalse(YzContrastRules.meets(0xFF808080, 0xFF808080,
            YzContrastRules.largeMinimum))
        assertFalse(YzContrastRules.meetsRole(0xFF999999, 0xFFFFFFFF,
            YzTextRole.Body, dark = false))
        // WCAG 大字判定。
        assertTrue(YzContrastRules.isLargeText(18f, bold = false))
        assertTrue(YzContrastRules.isLargeText(14f, bold = true))
        assertFalse(YzContrastRules.isLargeText(14f, bold = false))
        assertFalse(YzContrastRules.isLargeText(12.5f, bold = true))
    }

    @Test fun pressTiersAreOrderedByVolume() {
        // 体量越大形变越克制：行 > 选项 > 主按钮 > 默认 > 分段 > 动作 > chip > 图标。
        val ladder = listOf(
            YzPressTier.row, YzPressTier.option, YzPressTier.primary,
            YzPressTier.default, YzPressTier.segment, YzPressTier.action,
            YzPressTier.chip, YzPressTier.icon,
        )
        assertEquals(ladder.sortedDescending(), ladder)
        assertEquals(ladder.toSet().size, ladder.size)
        assertTrue(ladder.all { it in .9f..1f })
        assertEquals(YzPressTier.action, YzPressTier.ghost, .0001f)
        assertTrue(YzPressTier.focus > 1f)
        // alpha 联动：静止/放大不透，缩得越多越透，单调且不越界。
        assertEquals(1f, yzPressAlpha(1f), .0001f)
        assertEquals(1f, yzPressAlpha(YzPressTier.focus), .0001f)
        assertTrue(yzPressAlpha(YzPressTier.icon) < yzPressAlpha(YzPressTier.row))
        assertTrue(yzPressAlpha(YzPressTier.icon) in 0f..1f)
        assertEquals(1f - (1f - .92f) * 1.4f, yzPressAlpha(.92f), .0001f)
    }

    @Test fun disabledAlphaTiersAreOrdered() {
        // 行最退、主按钮保留存在感；文字禁用档最透。
        assertTrue(YzAlpha.disabled < YzAlpha.disabledRow)
        assertTrue(YzAlpha.disabledRow < YzAlpha.disabledIcon)
        assertTrue(YzAlpha.disabledIcon < YzAlpha.disabledSurface)
        assertTrue(YzAlpha.disabledSurface < YzAlpha.disabledPrimary)
        assertTrue(YzAlpha.disabledPrimary < 1f)
    }

    @Test fun hierarchyMapsToTypeAndGap() {
        // 一屏一 hero：hero 字阶最大、meta 最小；间距区块最大、meta 紧贴。
        assertTrue(YzHierarchy.typeStep(YzHierarchyLevel.Hero).sizeSp >
            YzHierarchy.typeStep(YzHierarchyLevel.Section).sizeSp)
        assertTrue(YzHierarchy.typeStep(YzHierarchyLevel.Section).sizeSp >
            YzHierarchy.typeStep(YzHierarchyLevel.Content).sizeSp)
        assertTrue(YzHierarchy.typeStep(YzHierarchyLevel.Content).sizeSp >
            YzHierarchy.typeStep(YzHierarchyLevel.Meta).sizeSp)
        assertEquals(YzSpace.sectionGap.value,
            YzHierarchy.topGapDp(YzHierarchyLevel.Section), .01f)
        assertEquals(YzSpace.heroGap.value,
            YzHierarchy.topGapDp(YzHierarchyLevel.Hero), .01f)
        assertTrue(YzHierarchy.topGapDp(YzHierarchyLevel.Meta) <
            YzHierarchy.topGapDp(YzHierarchyLevel.Content))
    }

    @Test fun motionSemanticAndSpringRules() {
        // 语义别名与阶梯对账；起播熄灯长于内容交叉，骨架周期最长。
        assertEquals(YzMotion.medium1, YzMotion.contentCrossfade)
        assertEquals(YzMotion.long2, YzMotion.cinemaFade)
        assertEquals(YzMotion.long4 * 2, YzMotion.skeletonPeriod)
        assertTrue(YzMotion.cinemaFade > YzMotion.contentCrossfade)
        // Spring：空间可过冲（阻尼 <1）、效果不过冲（阻尼 =1）。
        assertTrue(YzMotion.spatialDamping < 1f)
        assertEquals(1f, YzMotion.effectsDamping, .0001f)
        assertTrue(YzMotion.spatialStiffness > 0f)
        assertTrue(YzMotion.effectsStiffness > 0f)
        // 减少动效时 spring 直接落位。
        assertTrue(YzMotion.spatialSpring<Float>(reducedMotion = true)
            is androidx.compose.animation.core.SnapSpec<*>)
        assertTrue(YzMotion.effectsSpring<Float>(reducedMotion = true)
            is androidx.compose.animation.core.SnapSpec<*>)
        assertTrue(YzMotion.spatialSpring<Float>(reducedMotion = false)
            is androidx.compose.animation.core.SpringSpec<*>)
        // stagger：递增、8 项封顶、减少动效归零、负索引钳制。
        assertEquals(0, YzMotion.staggerDelayMs(0, reducedMotion = false))
        assertEquals(90, YzMotion.staggerDelayMs(3, reducedMotion = false))
        assertEquals(YzMotion.staggerDelayMs(8, reducedMotion = false),
            YzMotion.staggerDelayMs(100, reducedMotion = false))
        assertEquals(0, YzMotion.staggerDelayMs(5, reducedMotion = true))
        assertEquals(0, YzMotion.staggerDelayMs(-3, reducedMotion = false))
    }

    @Test fun skeletonSpecMatchesRealCards() {
        // 海报比与真卡同构；标题条粗于元信息条；末行收窄不假。
        assertEquals(2f / 3f, YzSkeletonSpec.posterAspect, .0001f)
        assertTrue(YzSkeletonSpec.titleBarHeight > YzSkeletonSpec.metaBarHeight)
        assertTrue(YzSkeletonSpec.listTitleBarHeight >
            YzSkeletonSpec.listMetaBarHeight)
        assertTrue(YzSkeletonSpec.lastLineFraction in .5f..1f)
        assertTrue(YzSkeletonSpec.maxTextLines in 1..8)
        assertEquals(64f, YzSkeletonSpec.listThumbWidth.value, .01f)
    }
}
