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
 *   （宽吃满、上限 560dp、高 92%），行高宽松（拇指单手下滑够得着）。
 * - 横屏：全屏沉浸，左右留拇指边距、中央键放大、顶栏多出锁定与
 *   时钟电量；功能面板右侧贴边（宽取 min(400dp, 屏宽 46%)，不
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
        Entry("back", Tier.HIGH, Zone.TOP_LEFT, Zone.TOP_LEFT, 48),
        Entry("play-pause", Tier.HIGH, Zone.CENTER, Zone.CENTER, 56),
        Entry("prev-next-episode", Tier.HIGH, Zone.CENTER, Zone.CENTER, 52),
        Entry("progress-seek", Tier.HIGH, Zone.PROGRESS, Zone.PROGRESS, 44),
        Entry("episodes", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        Entry("speed", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        Entry("subtitle-toggle", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        Entry("fullscreen", Tier.HIGH, Zone.BOTTOM_ACTION, Zone.BOTTOM_ACTION, 48),
        Entry("function-panel-entry", Tier.HIGH, Zone.TOP_RIGHT, Zone.TOP_RIGHT, 48),
        // 用户点名顶栏例外（优化50）：切当前内核/看播放数据
        Entry("kernel-switch", Tier.MID, Zone.TOP_RIGHT, Zone.TOP_RIGHT, 48),
        Entry("playback-info", Tier.MID, Zone.TOP_RIGHT, Zone.TOP_RIGHT, 48),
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

    /** 显面键上限：顶栏右 + 中央 + 行动行，超限必须下沉面板。 */
    const val MAX_SURFACE_KEYS_PORTRAIT = 11
    const val MAX_SURFACE_KEYS_LANDSCAPE = 12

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
            tileMinHeight = 64, shortcutMinHeight = 72, rowMinHeight = 52,
            segmentedMinHeight = 48, sectionGap = 14,
            horizontalPadding = 14, tileGap = 8,
        ) else PanelMetrics(
            tileMinHeight = 72, shortcutMinHeight = 84, rowMinHeight = 56,
            segmentedMinHeight = 48, sectionGap = 20,
            horizontalPadding = 16, tileGap = 10,
        )

    /** 横屏面板宽：min(400, 屏宽 46%)，小横屏不遮满画面。 */
    fun landscapePanelWidthDp(screenWidthDp: Float): Float =
        minOf(400f, screenWidthDp * 0.46f).coerceAtLeast(300f)

    /** 竖屏面板高占比：留一条画面可见，知道还在播什么。 */
    const val PORTRAIT_PANEL_HEIGHT_FRACTION = 0.92f

    /** 竖屏面板宽上限：平板/折叠展开不拉满。 */
    const val PORTRAIT_PANEL_MAX_WIDTH_DP = 560
}
