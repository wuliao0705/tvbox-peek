package dev.yingzhou.app.ui.upgrade20261224

/**
 * 首页/搜索/插件中心/设置/主题/底栏统一规格与返回主页规则
 * （总案第一节第 4、5 条，第四节 report-C/D，第五节 P0/P1）。
 * 保留优化 41–57 定稿：四宫格功能面板不回退、首页无继续观看、
 * 简介两行、阅读底栏四键。
 */

/** 页面/模块大类（与 plugin 层 ModuleKind 区分命名）。 */
enum class ModulePageKind {
    HOME, SEARCH, PLUGIN_CENTER, SETTINGS, THEME,
    READER, LIVE, MUSIC, DRAMA, PLAYER,
}

/** 返回主页行为：回到既有首页实例，不重建、不重新拉全部推荐（report-D）。 */
enum class ReturnHomeBehavior { POP_TO_EXISTING_HOME }

/**
 * 底栏布局规格（与 appearance 层 BottomBarSpec 区分命名）。
 * 各模块统一 64dp；子模块最右槽为明文「返回主页」。
 */
data class BottomBarLayoutSpec(
    val heightDp: Int,
    val slots: List<String>,
    val hasReturnHome: Boolean,
    val returnHomeLabel: String = RETURN_HOME_LABEL,
) {
    companion object {
        const val RETURN_HOME_LABEL = "返回主页"
    }
}

object PageSpecs {

    /**
     * 各模块底栏规格。
     * - 首页本身即主页：无「返回主页」槽（当前位置即主页）。
     * - 阅读：书架/发现/书源管理/返回主页 四键定稿，只保留这一套，不叠全局底栏。
     * - 其余子模块：本模块槽位 + 最右明文「返回主页」。
     */
    fun bottomBarSpec(module: ModulePageKind): BottomBarLayoutSpec {
        val h = UiTokens20261224.BOTTOM_BAR_DP
        return when (module) {
            ModulePageKind.HOME -> BottomBarLayoutSpec(
                heightDp = h,
                slots = listOf("主页", "搜索", "插件", "我的"),
                hasReturnHome = false,
            )
            ModulePageKind.READER -> BottomBarLayoutSpec(
                heightDp = h,
                slots = listOf("书架", "发现", "书源管理", BottomBarLayoutSpec.RETURN_HOME_LABEL),
                hasReturnHome = true,
            )
            ModulePageKind.SEARCH -> submoduleBar(h, listOf("搜索", "历史", "站点"))
            ModulePageKind.PLUGIN_CENTER -> submoduleBar(h, listOf("已安装", "发现插件", "管理"))
            ModulePageKind.SETTINGS -> submoduleBar(h, listOf("设置", "外观", "关于"))
            ModulePageKind.THEME -> submoduleBar(h, listOf("主题", "预览", "已保存"))
            ModulePageKind.LIVE -> submoduleBar(h, listOf("频道", "节目单", "收藏"))
            ModulePageKind.MUSIC -> submoduleBar(h, listOf("音乐", "队列", "歌单"))
            ModulePageKind.DRAMA -> submoduleBar(h, listOf("短剧", "选集", "收藏"))
            ModulePageKind.PLAYER -> submoduleBar(h, listOf("播放", "选集", "源"))
        }
    }

    private fun submoduleBar(heightDp: Int, ownSlots: List<String>): BottomBarLayoutSpec =
        BottomBarLayoutSpec(
            heightDp = heightDp,
            slots = ownSlots + BottomBarLayoutSpec.RETURN_HOME_LABEL,
            hasReturnHome = true,
        )

    /** 返回主页统一行为。 */
    fun returnHomeBehavior(): ReturnHomeBehavior = ReturnHomeBehavior.POP_TO_EXISTING_HOME

    /**
     * 底栏占位高度（dp）：沉浸态藏导航壳时为 0；控件调出后底栏恢复 64dp，
     * 返回主页路径明确可达（总案第一节第 5 条）。
     */
    fun bottomBarClearanceDp(immersive: Boolean, controlsVisible: Boolean): Int =
        if (immersive && !controlsVisible) 0 else UiTokens20261224.BOTTOM_BAR_DP

    /** 沉浸态下返回主页是否可达：非沉浸恒可达；沉浸时控件可见即可达。 */
    fun returnHomeReachable(immersive: Boolean, controlsVisible: Boolean): Boolean =
        !immersive || controlsVisible

    // ---- 首页 ----

    enum class FunctionPanelKind { FOUR_GRID }

    /**
     * 首页规格。showContinueWatching 恒为 false（优化定稿：不重新加入
     * 已删除的首页「继续观看」卡，report-C）；功能面板四宫格不回退。
     */
    data class HomeLayoutSpec(
        val functionPanel: FunctionPanelKind = FunctionPanelKind.FOUR_GRID,
        val showContinueWatching: Boolean = false,
        val synopsisMaxLines: Int = UiTokens20261224.SYNOPSIS_MAX_LINES,
        val categoryRowDp: Int = UiTokens20261224.CATEGORY_ROW_DP,
        val sectionHeaderDp: Int = UiTokens20261224.SECTION_HEADER_DP,
    )

    fun homeSpec(): HomeLayoutSpec = HomeLayoutSpec()

    // ---- 搜索 ----

    /**
     * 搜索独立页规格（P1）：多源分组展示，输入框 52dp、搜索区 64dp；
     * 键盘弹出时底栏随 IME inset 上移，不覆盖输入与导航（report-C）。
     */
    data class SearchLayoutSpec(
        val independentPage: Boolean = true,
        val groupBySource: Boolean = true,
        val searchZoneDp: Int = UiTokens20261224.SEARCH_ZONE_DP,
        val inputDp: Int = UiTokens20261224.SEARCH_INPUT_DP,
        val bottomBarFollowsIme: Boolean = true,
    )

    fun searchSpec(): SearchLayoutSpec = SearchLayoutSpec()

    // ---- 插件中心 ----

    /**
     * 插件中心规格：插件是内容区块、插件中心是管理区块，两者分开；
     * 插件不自造导航，宿主负责骨架、返回、错误态与权限（总案第一节第 4 条）。
     */
    data class PluginCenterLayoutSpec(
        val separatesContentAndManagement: Boolean = true,
        val pluginOwnsNavigation: Boolean = false,
        val hostOwnsBack: Boolean = true,
        val hostOwnsErrorState: Boolean = true,
        val hostOwnsPermissions: Boolean = true,
        val tabs: List<String> = listOf("已安装", "发现插件", "管理"),
    )

    fun pluginCenterSpec(): PluginCenterLayoutSpec = PluginCenterLayoutSpec()

    // ---- 设置 / 主题 ----

    /**
     * 设置规格（P1）：分组列表 + 外观枢纽入口，不把所有开关堆首屏。
     */
    data class SettingsLayoutSpec(
        val grouped: Boolean = true,
        val appearanceHubEntry: Boolean = true,
        val rowMinDp: Int = 60,
        val rowMaxTextLines: Int = 2,
    )

    fun settingsSpec(): SettingsLayoutSpec = SettingsLayoutSpec()

    /**
     * 主题规格（P1）：先预览后应用，可回滚到应用前主题；
     * 已有底栏顺序等用户配置迁移时提供预览，不无提示覆盖（report-D）。
     */
    data class ThemeLayoutSpec(
        val previewBeforeApply: Boolean = true,
        val rollbackAvailable: Boolean = true,
        val migrateUserConfigWithPreview: Boolean = true,
    )

    fun themeSpec(): ThemeLayoutSpec = ThemeLayoutSpec()
}
