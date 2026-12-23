package dev.yingzhou.app.ui

// 作者：无聊
/**
 * 区块底栏统一口径（优化36，用户定）：阅读/直播/音乐/导入源/插件区块
 * 底栏按键数量大概一致（4–5 键），统一末位「返回主页」键，按键大小与
 * UI 与主界面底栏完全一致同规格。
 *
 * 唯一规格源仍是 [YzChromeSpec]（高62/悬浮12/图标22/标签11sp/透镜52），
 * 渲染唯一组件仍是 GlassBottomBar；本文件只锁三件纯逻辑：
 * 1. 区块键数与返回主页位置（恒末位、恒箭头、恒退出动作不是页签）；
 * 2. 插件区块页签清洗——插件只能声明页签标题/图标，底栏由宿主统一
 *    渲染，插件不许自画底栏、不许冒名「返回主页」、不许挤爆键数；
 * 3. 根底栏插件附加项限额——主界面 6 入口 + 插件入口总键数封顶，
 *    格宽不被附加项压到与区块底栏明显不一致。
 *
 * Archive 阅读本体是独立 Activity 用不了本组件，其底栏按同一数值对齐
 * （dimens 高62/图标22/底距12、簇宽公式 [archiveClusterWidthDp]、
 * 标签 11sp、四键顺序固定返回主页恒末位），改这里数值须同步 archive。
 */
object ZoneDockRules {
    /** 返回主页恒定标签/图标（全区块同一逃生口，肌肉记忆）。 */
    const val RETURN_HOME_LABEL = "返回主页"
    const val RETURN_HOME_ICON = "arrow"

    /** 区块底栏总键数区间（含返回主页）：阅读/导入源 4，直播/音乐 5。 */
    const val MIN_ZONE_KEYS = 4
    const val MAX_ZONE_KEYS = 5

    /** 区块真页签上限 = 总键上限 - 返回主页 1 键。 */
    const val MAX_ZONE_TABS = MAX_ZONE_KEYS - 1

    /** 底栏标签最长字数（返回主页/源管理同为 4 字，超长截断不挤格）。 */
    const val MAX_LABEL_CHARS = 4

    /**
     * 根底栏总键封顶：内置入口默认 6 个，再加插件入口封顶 7 键。
     * 412dp 屏 7 键频率加权总宽约 403dp、可用 380dp，格宽等比收窄
     * 约 6%（54→约 51）仍与区块底栏同规格量级；放行第 2 个插件入口
     * 到 8 键则收窄约 17%（格宽约 45），与区块底栏大小明显对不上。
     * 用户隐藏任一内置区块后，第 2 个插件入口自动补位显示。
     */
    const val ROOT_MAX_KEYS = 7

    /** 根底栏实际渲染的插件附加项数（注册表限额 2 之内再套总键封顶）。 */
    fun rootExtraCap(visibleRootCount: Int, requested: Int): Int =
        minOf(requested, ROOT_MAX_KEYS - visibleRootCount).coerceAtLeast(0)

    /**
     * 清洗插件声明的区块页签（标题 to 图标）：去空白、丢冒名返回主页/
     * 首页的页签（逃生口只能宿主画）、标签截 4 字、图标缺省 plug、
     * 同名去重、封顶 [MAX_ZONE_TABS] 个。插件页签再多也挤不爆底栏，
     * 多余动作仍在页面正文里以按钮呈现，不丢功能。
     */
    fun sanitizeZoneTabs(tabs: List<Pair<String, String>>): List<Pair<String, String>> =
        tabs.map { (label, icon) -> label.trim() to icon.trim() }
            .filter { (label, _) ->
                label.isNotBlank() && label != RETURN_HOME_LABEL && label != "首页"
            }
            .distinctBy { it.first }
            .take(MAX_ZONE_TABS)
            .map { (label, icon) ->
                label.take(MAX_LABEL_CHARS) to icon.ifBlank { "plug" }
            }

    /**
     * Archive 阅读底栏簇宽（dp）：与 GlassBottomBar 阅读模式同一公式——
     * 自然格宽 54 × 阅读四键频率权重和（书架1.18+发现1.10+书源.98+
     * 返回主页1.10=4.36）+ 内边距 8。Archive 的 BottomNavigationView
     * 等宽分格，簇总宽与主界面阅读 dock 一致、居中悬浮，两侧最小留边
     * [YzChromeSpec.dockSideDp]，窄屏由约束等比收窄不溢出。
     */
    fun archiveClusterWidthDp(): Float = 54f * 4.36f + 8f

    /** 内置区块键数是否落在统一区间（核对表与单测共用）。 */
    fun zoneKeyCountInRange(tabCount: Int): Boolean =
        tabCount + 1 in MIN_ZONE_KEYS..MAX_ZONE_KEYS
}
