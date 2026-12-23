package dev.yingzhou.app.ui.player

// 作者：无聊
/**
 * 播放界面重设计（2026-12-23，第一优先级）纯规则，可单测。
 *
 * 新骨架口径（控件层级/下半区/选集线路/功能区整体重排）：
 * - 控件三层（优化41 重做，尺寸/文案规则见 PlayerControlsRules）：
 *   顶栏一行（返回+片名集名 / 时钟电量(仅横屏) / 内核切换 / 播放数据 /
 *   锁定(仅横屏) / 功能，弹幕不回顶栏只在功能面板四宫格，
 *   无底同解剖）、中央（上一集·播放暂停·下一集，上下集实心大图标
 *   加暗盘、播放键唯一实心白圆）、底部无面板两行（进度行时间合并
 *   左侧+进度条吃满宽度 / 行动行选集显当前集·倍速显当前值·字幕·
 *   全屏，开着的状态走主题强调色）。
 * - 线路与选集同入口：行动行只留「选集」键，面板顶部即线路行。
 * - 下半区与详情同一骨架单流滚动，不再有选集/推荐/搜索三页签：
 *   头部（海报+标题+元信息+评分+正在播放+简介，一处说清）→
 *   选集区（线路 pill 并入、预览窗直接可点）→ 详情区块 → 推荐货架；
 *   搜索是图标入口打开的覆盖层，不是常驻页签。
 * - 功能面板取消五页签，常用四项（倍速/比例/弹幕/定时）一屏宫格
 *   在最上，其余按组单列滚动，弹幕链接输入在弹幕组首行。
 */
object PlayerLayoutRules {

    /** 下半区单流分区顺序（与 PlayerOverview 实际渲染顺序一致）。 */
    val lowerPaneSections = listOf(
        "title", "episodes",
        "detail-sections", "recommendations",
    )

    /** 功能面板分组顺序：常用宫格恒在最上，弹幕组含链接输入。 */
    val functionPanelSections = listOf(
        "quick", "playback", "picture", "audio-subtitle",
        "on-screen", "danmaku",
    )

    /** 行动行倍速键文案：直接显当前倍速，不显泛称「倍速」让人猜状态。 */
    fun speedDockLabel(speed: Float): String {
        val safe = if (speed.isFinite() && speed > 0f) speed else 1f
        val text = if (safe == safe.toInt().toFloat()) {
            safe.toInt().toString()
        } else {
            // 最多两位小数，去尾零：1.25 / 1.5 / 0.75。
            String.format(java.util.Locale.ROOT, "%.2f", safe)
                .trimEnd('0').trimEnd('.')
        }
        return "${text}x"
    }

    /** 行动行选集键文案：显当前集名（截断由 UI 负责），无集名回泛称。 */
    fun episodeDockLabel(episodeName: String, episodeCount: Int): String {
        val name = episodeName.trim()
        return when {
            name.isNotBlank() && episodeCount > 1 -> "选集 · $name"
            name.isNotBlank() -> name
            episodeCount > 1 -> "选集 · 共 $episodeCount 集"
            else -> "选集"
        }
    }

    /**
     * 双击快退/快进分区：左三分之一快退、右三分之一快进、中间播放暂停。
     * 返回 -1/0/1；offsetFraction 越界钳制，不误触。
     */
    fun doubleTapZone(offsetFraction: Float): Int {
        val fraction = offsetFraction.coerceIn(0f, 1f)
        return when {
            fraction < 1f / 3f -> -1
            fraction > 2f / 3f -> 1
            else -> 0
        }
    }

    /** 内核顶栏键文案（优化50）：键面写当前内核名，点开切换。 */
    fun kernelTopLabel(kernelId: String): String = when (kernelId.lowercase()) {
        "ijk" -> "IJK"
        "mpv" -> "MPV"
        else -> "Exo"
    }
}
