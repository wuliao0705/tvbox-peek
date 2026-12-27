package io.legado.app.ui.main

/**
 * 映舟阅读首页（书架/发现/底栏）结构规则，纯逻辑可单测。
 *
 * 大改造口径（2026-12-23）：
 * - 底栏固定四键 书架/发现/书源管理/返回主页，与主界面 dock 同规格；
 *   只有前两键是 Pager 页，后两键是动作（打开书源管理 / 回映舟主页），
 *   不占选中态。
 * - 书架单骨架：不再有 legado 双样式（分组 Tab 式 vs 文件夹式 TitleBar），
 *   存量 bookGroupStyle 偏好一律归一到映舟骨架，分组仍以横滑芯片切换，
 *   书与分组数据不动。
 * - 发现单骨架 + 货架：legado 经典源树列表（legacy）归一到现代发现；
 *   suite（映舟货架）保留。未知/空值按现代发现。
 * - 分节头恒在（有书就出），不随大卡出现/消失，避免层级跳变。
 */
object ReaderHomeRules {

    enum class BottomKey { BOOKSHELF, DISCOVERY, BOOK_SOURCE, RETURN_HOME }

    /** 底栏四键固定顺序，返回主页恒末位（逃生口）。 */
    val bottomKeys: List<BottomKey> = listOf(
        BottomKey.BOOKSHELF,
        BottomKey.DISCOVERY,
        BottomKey.BOOK_SOURCE,
        BottomKey.RETURN_HOME
    )

    /** Pager 只承载书架/发现两页。 */
    val pagerKeys: List<BottomKey> = listOf(BottomKey.BOOKSHELF, BottomKey.DISCOVERY)

    fun isPagerKey(key: BottomKey): Boolean = key in pagerKeys

    /** 动作键点击不进选中态，指示透镜只跟 Pager 页走。 */
    fun isActionKey(key: BottomKey): Boolean = !isPagerKey(key)

    fun pagerPosition(key: BottomKey): Int = pagerKeys.indexOf(key)

    fun keyAtPagerPosition(position: Int): BottomKey =
        pagerKeys.getOrElse(position) { BottomKey.BOOKSHELF }

    // 与主界面 GlassBottomBar 阅读模式同一公式：自然格 54dp×频率权重
    // 4.36/4 + 内边距 8dp。改主界面规格时两边一起改。
    const val DOCK_CELL_DP = 54f * 4.36f / 4f
    const val DOCK_INNER_PADDING_DP = 8f
    const val DOCK_MIN_SIDE_DP = 12f

    fun dockClusterWidthDp(itemCount: Int): Float =
        itemCount.coerceAtLeast(1) * DOCK_CELL_DP + DOCK_INNER_PADDING_DP

    /** 居中簇两侧对称内收，最小留边 [DOCK_MIN_SIDE_DP]。 */
    fun dockSidePaddingDp(screenWidthDp: Float, itemCount: Int): Float =
        ((screenWidthDp - dockClusterWidthDp(itemCount)) / 2f)
            .coerceAtLeast(DOCK_MIN_SIDE_DP)

    const val DISCOVERY_MODERN = "modern"
    const val DISCOVERY_SUITE = "suite"
    const val DISCOVERY_LEGACY = "legacy"

    /** legacy（legado 源树列表）与未知值归一 modern；suite 保留。 */
    fun normalizeDiscoveryMode(stored: String?): String = when (stored) {
        DISCOVERY_SUITE -> DISCOVERY_SUITE
        else -> DISCOVERY_MODERN
    }

    /** 书架单骨架：任何存量分组样式偏好都归一 0（映舟骨架）。 */
    fun normalizeBookshelfGroupStyle(stored: Int): Int = 0

    /** 有书或有分组就出「全部书籍」分节头，与继续阅读大卡无关。 */
    fun shelfSectionHeaderVisible(bookCount: Int, folderCount: Int): Boolean =
        bookCount > 0 || folderCount > 0

    /** 有发现结果就出「为你发现」分节头，与今日货架大卡无关。 */
    fun discoverSectionHeaderVisible(total: Int): Boolean = total > 0

    enum class EmptyAction { SEARCH_BOOK, MANAGE_BOOK_SOURCE }

    /** 空书架点卡去搜书；发现无源/出错点卡去书源管理。 */
    fun emptyAction(isBookshelf: Boolean): EmptyAction =
        if (isBookshelf) EmptyAction.SEARCH_BOOK else EmptyAction.MANAGE_BOOK_SOURCE

    /** 源不支持登录时不摆灰按钮占位，直接隐藏。 */
    fun loginButtonVisible(hasLoginUrl: Boolean): Boolean = hasLoginUrl

    // ---- 底栏设计与主界面 GlassBottomBar 同逻辑（哥哥 2026-12-26）----
    // 样式 liquid/frosted/minimal 已由投影映射 effectMode glass/frosted/solid；
    // 圆角与主界面 bottomBarSpec 同值，显示方式/图标大小同设置枚举。
    fun bottomBarRadiusDp(effectMode: String): Float = when (effectMode) {
        "frosted" -> 18f
        "solid" -> 14f
        else -> 24f
    }

    /** 图标槽 dp：主界面 small/normal/large = 24/30/34，图形恒槽-6。 */
    fun bottomBarIconSlotDp(iconSize: String): Int = when (iconSize) {
        "small" -> 24
        "large" -> 34
        else -> 30
    }

    fun bottomBarGlyphDp(iconSize: String): Int = bottomBarIconSlotDp(iconSize) - 6

    /** minimal 选中只留 22×3 航迹线，liquid/frosted 整格透镜常驻不消失。 */
    fun bottomIndicatorPersistent(effectMode: String): Boolean = true

    fun bottomIndicatorIsLine(effectMode: String): Boolean = effectMode == "solid"
}
