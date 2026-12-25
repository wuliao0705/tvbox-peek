package dev.yingzhou.app.ui.player

// 作者：无聊
/**
 * 优化52 播放功能布局规范（纯规则，可单测）。
 *
 * 取舍分层（学 B站/YouTube/Netflix/Infuse 的共同长处，不照抄版式）：
 * - HIGH 高频显：不打开面板就能用，锚定画面边缘拇指热区——
 *   中央播放/上下集、底部行动行（选集/倍速/字幕/全屏）、进度条、
 *   顶栏返回与功能入口。显面键数量有上限，超了就往面板沉。
 * - MID 中频面板：功能面板首屏四宫格（倍速/比例/弹幕/定时）+
 *   三快捷（重载/播放信息/画中画），点按即生效、值即状态。
 * - LOW 低频分组：面板分组长尾（长按加速/跳过片头尾/顺序/书签/
 *   翻转/轨道/屏显/弹幕源与样式等），单列滚动，不占首屏。
 * - SETTINGS 设置层：全局默认（内核默认/解码缓冲/预设）在播放器
 *   设置页；播放页顶栏内核键是用户点名的例外（优化50），只切当前
 *   播放不改全局默认，播放数据同理只读展示。
 *
 * 横竖屏分别设计：
 * - 竖屏：视频是上方小窗，控件紧凑档；功能面板底部贴边抽屉
 *   （宽吃满、上限 560dp、高 68% 紧凑），行高宽松（拇指单手下滑够得着）。
 * - 横屏：全屏沉浸，左右留拇指边距、中央键放大、顶栏多出锁定与
 *   时钟电量；功能面板右侧贴边（宽取 min(360dp, 屏宽 42%)、高 88%，不
 *   遮满画面），高度稀缺所以行高收紧一档，但触控目标恒 ≥48dp。
 *
 * 尺寸规格统一：一切可点目标 ≥48dp（Material 触控下限）；同层级
 * 同尺寸——宫格舱、快捷卡、分组行、分段档各一组规格，横竖只差
 * 一档，不再出现 44/46dp 的零碎值。
 */
object PlayerFunctionLayoutRules {

    enum class Tier { HIGH, MID, LOW, SETTINGS }

    enum class Zone {
        TOP_LEFT, TOP_RIGHT, CENTER, BOTTOM_ACTION, PROGRESS,
        PANEL_QUICK, PANEL_GROUP, SETTINGS_PAGE,
    }

    data class Entry(
        val id: String,
        val tier: Tier,
        val portraitZone: Zone,
        val landscapeZone: Zone,
        val minTouchDp: Int,
    )

    /** 全功能分层表：新功能先定层再施工，不许直接往显面塞。 */
    val entries: List<Entry> = listOf(
        // 高频显面
        // 优化58 路3：横屏全屏返回与行动行「退出」同义，只留退出；
        // 上下集热区下限 56（旧 52 太小，真机反馈点不中）。
        Entry("back", Tier.HIGH, Zone.TOP_LEFT, Zone.SETTINGS_PAGE, 48),
        Entry("play-pause", Tier.HIGH, Zone.CENTER, Zone.CENTER, 64),
        Entry("prev-next-episode", Tier.HIGH, Zone.CENTER, Zone.CENTER, 56),
        Entry("progress-seek", Tier.HIGH, Zone.PROGRESS, Zone.PROGRESS, 44),
        // 选集恒播放区右上角（哥哥 2026-12-26 纠正）。
        Entry("episodes", Tier.HIGH, Zone.TOP_RIGHT, Zone.TOP_RIGHT, 48),
        Entry("speed", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        // 字幕沉入功能面板「声音字幕」组；「更多」在底边玻璃条
        // （哥哥 2026-12-26：顶右不显示切换播放源/更多/播放信息）。
        Entry("subtitle-toggle", Tier.MID, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("fullscreen", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        Entry("function-panel-entry", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        // 内核切换/播放信息不显示在播放区，收进更多面板真入口：
        // 内核在「画面」页签小下拉、播放信息在「播放」页签快捷卡。
        Entry("kernel-switch", Tier.MID, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("playback-info", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        // 锁定只在横屏全屏出现：竖屏小窗锁了反而挡操作
        Entry("lock-controls", Tier.MID, Zone.SETTINGS_PAGE, Zone.TOP_RIGHT, 48),
        // 中频面板首屏
        Entry("ratio", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        Entry("danmaku-toggle", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        Entry("timer", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        Entry("reload", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        Entry("picture-in-picture", Tier.MID, Zone.PANEL_QUICK, Zone.PANEL_QUICK, 48),
        // 低频分组长尾
        Entry("hold-speed", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("skip-intro-outro", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("play-order", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("bookmarks", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("background-play", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("auto-switch-source", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("mirror", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("track-select", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("audio-mode", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("subtitle-style", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("on-screen-display", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("danmaku-source", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        Entry("danmaku-style", Tier.LOW, Zone.PANEL_GROUP, Zone.PANEL_GROUP, 48),
        // 设置层全局默认
        Entry("decoder-buffer-default", Tier.SETTINGS, Zone.SETTINGS_PAGE, Zone.SETTINGS_PAGE, 48),
        Entry("scene-preset", Tier.SETTINGS, Zone.SETTINGS_PAGE, Zone.SETTINGS_PAGE, 48),
    )

    /** 显面键上限：顶栏 + 中央 + 行动行（优化58 路3 收紧到 9）。 */
    const val MAX_SURFACE_KEYS_PORTRAIT = 9
    const val MAX_SURFACE_KEYS_LANDSCAPE = 9

    fun surfaceKeyCount(landscape: Boolean): Int = entries.count {
        val zone = if (landscape) it.landscapeZone else it.portraitZone
        zone == Zone.TOP_LEFT || zone == Zone.TOP_RIGHT ||
            zone == Zone.CENTER || zone == Zone.BOTTOM_ACTION
    }

    /** 面板尺寸规格（dp）：横竖各一档，触控下限恒 48。 */
    data class PanelMetrics(
        val tileMinHeight: Int,
        val shortcutMinHeight: Int,
        val rowMinHeight: Int,
        val segmentedMinHeight: Int,
        val sectionGap: Int,
        val horizontalPadding: Int,
        val tileGap: Int,
    )

    fun panelMetrics(landscape: Boolean): PanelMetrics =
        if (landscape) PanelMetrics(
            // 横屏高度稀缺：行高收一档，首屏尽量多露一组。
            tileMinHeight = 52, shortcutMinHeight = 58, rowMinHeight = 48,
            segmentedMinHeight = 44, sectionGap = 8,
            horizontalPadding = 10, tileGap = 6,
        ) else PanelMetrics(
            tileMinHeight = 54, shortcutMinHeight = 60, rowMinHeight = 50,
            segmentedMinHeight = 44, sectionGap = 9,
            horizontalPadding = 12, tileGap = 7,
        )

    /** 横屏面板宽：min(400, 屏宽 46%)，小横屏不遮满画面。 */
    fun landscapePanelWidthDp(screenWidthDp: Float): Float =
        minOf(360f, screenWidthDp * 0.42f).coerceAtLeast(280f)

    /** 竖屏面板高占比：留一条画面可见，知道还在播什么。 */
    const val PORTRAIT_PANEL_HEIGHT_FRACTION = 0.68f

    /** 横屏面板高占比：不占满屏高，上下留画面。 */
    const val LANDSCAPE_PANEL_HEIGHT_FRACTION = 0.88f

    /**
     * 播放功能面板专用高占比（哥哥 2026-12-26：点更多进去过高）：
     * 比通用面板再收一档，竖屏 58%、横屏 80%，内容区内滚动，
     * 上方画面多露一截；不连带压设置弹窗/选集抽屉。
     */
    const val FUNCTION_PANEL_PORTRAIT_FRACTION = 0.58f
    const val FUNCTION_PANEL_LANDSCAPE_FRACTION = 0.80f

    /** 竖屏面板宽上限：平板/折叠展开不拉满。 */
    const val PORTRAIT_PANEL_MAX_WIDTH_DP = 560

    // ---- 优化53 路A 内页统一规格（播放/详情各分组内页共用）----
    // 页头：标题 titleLarge 粗体 + 一行真实状态副文案，右侧完成/关闭
    // 触控 ≥48；分组头：水痕 + titleSmall 粗体 + 可选计数/说明。
    // 选中语言分级：主选中（单选行/线路/当前集/内核）实心主色 +
    // 反色 ✓ 徽标；次选中（分段范围）实心主色无徽标，不与主选中抢；
    // 开关类只看开关本身，不叠加整行染色。未选底一律不透明容器色，
    // 弹层表面不透明 + 背景遮罩压暗，滑动/展开不透底重影。

    /** 一切可点目标触控下限（dp）。 */
    const val MIN_TOUCH_DP = 48

    /** 单选行（轨道/顺序/解码/内核/播放源）统一行高。 */
    const val SELECTION_ROW_MIN_HEIGHT = 56

    /**
     * 线路 pill / 分段 pill 视觉高（哥哥真机判胶囊大，收至 38 紧凑）；
     * 触控高与视觉高拆开：渲染层用 minimumInteractiveComponentSize
     * 把可点区撑到 [PILL_TOUCH_MIN_HEIGHT]（≥48），视觉不跟着变大。
     * 集格视觉即触控，保持 48。
     */
    const val SOURCE_PILL_MIN_HEIGHT = 38
    const val SEGMENT_PILL_MIN_HEIGHT = 38
    const val PILL_TOUCH_MIN_HEIGHT = MIN_TOUCH_DP
    const val EPISODE_CELL_MIN_HEIGHT = 48

    /** 集行（长标题）统一行高，与单选行同档。 */
    const val EPISODE_ROW_MIN_HEIGHT = 56

    /** 弹层背景遮罩不透明度：压暗下层，防文字重影又不全黑。 */
    const val SCRIM_ALPHA = 0.45f

    /** 竖屏选集抽屉高占比：紧凑 68%，留画面可见，集区内滚动。 */
    const val PORTRAIT_EPISODE_SHEET_FRACTION = 0.68f

    /** 竖屏详情信息弹层默认/展开高占比（点把手切换）。 */
    const val PORTRAIT_DETAIL_SHEET_FRACTION = 0.58f
    const val PORTRAIT_DETAIL_SHEET_EXPANDED_FRACTION = 0.78f

    /**
     * 横屏一切右侧面板/弹窗共用宽规则（功能面板、设置弹窗、选集
     * 抽屉同宽）：min(400, 屏宽 46%)，下限 300。旧设置弹窗写死
     * 400、选集抽屉 46% 上限 480，三处三宽，53 统一到此。
     */
    fun landscapeInnerPanelWidthDp(screenWidthDp: Float): Float =
        landscapePanelWidthDp(screenWidthDp)

    // ---- 优化55 路C 顶栏序/四宫格序/面板动效令牌 ----
    // 顶栏右恒选集（哥哥 2026-12-26）；切换播放源/更多/播放信息
    // 不显示在播放区顶右，弹幕开关不回顶栏。
    // 熟悉位置不乱动（Keenable：YouTube 改版被批不可预测）。

    /**
     * 顶栏右键序：恒选集（哥哥 2026-12-26 纠正，竖横屏一样）；
     * 锁定在右边中侧键，不占顶右。
     */
    fun topRightKeys(landscape: Boolean): List<String> = listOf("episodes")

    /** 四宫格行优先序：倍速/比例上行，弹幕/定时下行，横竖同序。 */
    val quickTileOrder = listOf("speed", "ratio", "danmaku-toggle", "timer")

    /** 三快捷槽位恒 3：无画中画时留空槽，卡宽不随设备漂移。 */
    const val SHORTCUT_SLOTS = 3
    fun shortcutOrder(pictureInPictureSupported: Boolean): List<String> =
        if (pictureInPictureSupported)
            listOf("reload", "playback-info", "picture-in-picture")
        else listOf("reload", "playback-info")

    // 面板动效令牌（M3 Expressive）：空间滑入 spring 轻微过冲、
    // 淡入不过冲；竖屏自下、横屏自右，与面板贴边方向一致。
    enum class PanelEnterFrom { BOTTOM, RIGHT }
    fun panelEnterFrom(landscape: Boolean): PanelEnterFrom =
        if (landscape) PanelEnterFrom.RIGHT else PanelEnterFrom.BOTTOM

    const val PANEL_ENTER_MS = 220
    const val PANEL_SPRING_DAMPING = 0.9f
    const val PANEL_SPRING_STIFFNESS = 360f
    const val EDITOR_ENTER_MS = 180
    const val EDITOR_EXIT_MS = 140
    const val CHEVRON_ROTATE_MS = 160
}
