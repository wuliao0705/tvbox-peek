package dev.yingzhou.app.ui.upgrade20261224

/**
 * 播放页统一骨架与选集/播放源/上下集规则（总案第二节、第五节 P0）。
 * 骨架：顶栏、画布、标题信息区、源轨道、选集一行、主操作区（拇指热区）、底栏。
 * 五形态共用同一槽位顺序，差异只在画布比例、信息密度与核心手势。
 */

/** 骨架槽位（自上而下）。 */
enum class SkeletonSlot {
    TOP_BAR,
    CANVAS,
    TITLE_INFO,
    SOURCE_RAIL,
    EPISODE_ROW,
    PRIMARY_ACTIONS,
    BOTTOM_BAR,
}

object PlayerSkeleton {

    /** 五形态统一槽位顺序；音乐的 SOURCE_RAIL 承载队列入口，直播的 EPISODE_ROW 承载节目单入口。 */
    fun skeletonOrder(form: PlaybackForm): List<SkeletonSlot> = listOf(
        SkeletonSlot.TOP_BAR,
        SkeletonSlot.CANVAS,
        SkeletonSlot.TITLE_INFO,
        SkeletonSlot.SOURCE_RAIL,
        SkeletonSlot.EPISODE_ROW,
        SkeletonSlot.PRIMARY_ACTIONS,
        SkeletonSlot.BOTTOM_BAR,
    )

    /** 主操作区距屏幕底部的偏移（dp）：紧贴底栏上方，落在拇指热区。 */
    fun primaryActionBottomOffsetDp(): Int = UiTokens20261224.BOTTOM_BAR_DP

    /** 主操作区是否在拇指热区：底栏上方 64–128dp 带内视为单手可达。 */
    fun inThumbZone(bottomOffsetDp: Int, heightDp: Int): Boolean {
        val top = bottomOffsetDp + heightDp
        return bottomOffsetDp >= UiTokens20261224.BOTTOM_BAR_DP && top <= 192
    }

    // ---- 选集一行 + 选集页 ----

    /** 选集一行窗口：[startIndex, endIndexExclusive) 为行内可见集，showMoreEntry 表示露出「全部选集」入口。 */
    data class EpisodeRowWindow(
        val startIndex: Int,
        val endIndexExclusive: Int,
        val showMoreEntry: Boolean,
    )

    /**
     * 选集一行窗口计算：当前集尽量居中，窗口钳制在 [0, total) 内；
     * 总集数超过一行容量时露出进选集页的入口，完整网格只进选集页。
     */
    fun episodeRowWindow(total: Int, currentIndex: Int, visibleCount: Int): EpisodeRowWindow {
        if (total <= 0 || visibleCount <= 0) return EpisodeRowWindow(0, 0, false)
        if (total <= visibleCount) return EpisodeRowWindow(0, total, false)
        val current = currentIndex.coerceIn(0, total - 1)
        val start = (current - visibleCount / 2).coerceIn(0, total - visibleCount)
        return EpisodeRowWindow(start, start + visibleCount, showMoreEntry = true)
    }

    /** 选集页网格列数：按可用宽度与单元最小宽度推导，短剧更密。 */
    fun episodePageColumns(screenWidthDp: Int, form: PlaybackForm): Int {
        val margin = UiTokens20261224.pageMarginDp(screenWidthDp) * 2
        val usable = (screenWidthDp - margin).coerceAtLeast(0)
        val cellMinWidth = if (form == PlaybackForm.SHORT_DRAMA) 52 else 64
        val gap = 8
        val cols = (usable + gap) / (cellMinWidth + gap)
        return cols.coerceIn(3, 8)
    }

    /** 选集单元高度（dp）：短剧 52，其余 56，均不低于 48 触控线。 */
    fun episodeCellHeightDp(form: PlaybackForm): Int =
        if (form == PlaybackForm.SHORT_DRAMA) {
            UiTokens20261224.DRAMA_EPISODE_CELL_MIN_DP
        } else {
            UiTokens20261224.EPISODE_CELL_MIN_DP
        }

    /** 当前集高亮判定：只认集号相等，不靠颜色单独表达（配合文字/描边，见去色验收）。 */
    fun isCurrentEpisode(index: Int, currentIndex: Int): Boolean =
        index >= 0 && index == currentIndex

    // ---- 播放源横滑 + 面板 ----

    /** 源轨道窗口：与选集一行同构，选中源尽量居中。 */
    data class SourceRailWindow(
        val startIndex: Int,
        val endIndexExclusive: Int,
        val showPanelEntry: Boolean,
    )

    fun sourceRailWindow(total: Int, selectedIndex: Int, visibleCount: Int): SourceRailWindow {
        if (total <= 0 || visibleCount <= 0) return SourceRailWindow(0, 0, false)
        if (total <= visibleCount) return SourceRailWindow(0, total, false)
        val selected = selectedIndex.coerceIn(0, total - 1)
        val start = (selected - visibleCount / 2).coerceIn(0, total - visibleCount)
        return SourceRailWindow(start, start + visibleCount, showPanelEntry = true)
    }

    /** 源数量超过横滑容量时需要源面板（完整列表+质量证据）入口。 */
    fun sourcePanelNeeded(total: Int, visibleCount: Int): Boolean =
        visibleCount > 0 && total > visibleCount

    /** 源面板高度（dp）：受面板限高约束，不顶满屏。 */
    fun sourcePanelHeightDp(requestedDp: Int, availableDp: Int): Int =
        UiTokens20261224.clampPanelHeightDp(requestedDp, availableDp)

    // ---- 上下集大按钮 ----

    /**
     * 上下集状态。边界集按钮禁用但不消失：位置恒定，肌肉记忆不被打乱；
     * 标签带集号文字，去色可认。
     */
    data class PrevNextState(
        val prevEnabled: Boolean,
        val nextEnabled: Boolean,
        val prevLabel: String,
        val nextLabel: String,
    )

    fun prevNext(currentIndex: Int, total: Int): PrevNextState {
        if (total <= 0) {
            return PrevNextState(false, false, "上一集", "下一集")
        }
        val current = currentIndex.coerceIn(0, total - 1)
        val prevEnabled = current > 0
        val nextEnabled = current < total - 1
        return PrevNextState(
            prevEnabled = prevEnabled,
            nextEnabled = nextEnabled,
            prevLabel = if (prevEnabled) "上一集 第${current}集" else "上一集",
            nextLabel = if (nextEnabled) "下一集 第${current + 2}集" else "下一集",
        )
    }

    /** 上下集按钮高度（dp）：竖屏 80，横屏全屏 92。 */
    fun prevNextHeightDp(landscape: Boolean): Int =
        if (landscape) UiTokens20261224.PREV_NEXT_LANDSCAPE_DP
        else UiTokens20261224.PREV_NEXT_PORTRAIT_DP
}
