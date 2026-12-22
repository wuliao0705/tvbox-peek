package dev.yingzhou.app.ui.player

// 作者：无聊
/**
 * 播放界面重设计（2026-12-23，第一优先级）纯规则，可单测。
 *
 * 新骨架口径（控件层级/下半区/选集线路/功能区整体重排）：
 * - 控件三层：顶栏（返回+标题集名 / 弹幕状态键+功能）、中央
 *   （上一集·播放暂停·下一集，播放键唯一实心大圆）、底部 dock
 *   （进度行与行动行同舱：选集宽键 / 倍速显当前值 / 字幕 / 全屏）。
 * - 线路与选集同入口：dock 只留「选集」宽键，面板顶部即线路行；
 *   旧 dock 的「线路」键与「选集」键同目的地，已删（见施工回报）。
 * - 下半区与详情同一骨架单流滚动，不再有选集/推荐/搜索三页签：
 *   标题元信息 → 本集卡 → 线路 → 选集集卡 → 详情区块 → 推荐货架；
 *   搜索是图标入口打开的覆盖层，不是常驻页签。
 * - 功能面板取消五页签，常用四项（倍速/比例/弹幕/定时）一屏宫格
 *   在最上，其余按组单列滚动，弹幕链接输入在弹幕组首行。
 */
object PlayerLayoutRules {

    /** 下半区单流分区顺序（与 PlayerOverview 实际渲染顺序一致）。 */
    val lowerPaneSections = listOf(
        "title", "episode-card", "sources", "episodes",
        "detail-sections", "recommendations",
    )

    /** 功能面板分组顺序：常用宫格恒在最上，弹幕组含链接输入。 */
    val functionPanelSections = listOf(
        "quick", "playback", "picture", "audio-subtitle",
        "on-screen", "danmaku",
    )

    /** dock 倍速键文案：直接显当前倍速，不显泛称「倍速」让人猜状态。 */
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

    /** dock 选集宽键文案：显当前集名（截断由 UI 负责），无集名回泛称。 */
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

    /** 弹幕顶栏键文案：状态写在键上（开/关），不只靠图标变色。 */
    fun danmakuTopLabel(showDanmaku: Boolean): String =
        if (showDanmaku) "弹幕开" else "弹幕关"
}
