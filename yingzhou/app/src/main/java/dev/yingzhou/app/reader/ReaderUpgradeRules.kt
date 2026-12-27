package dev.yingzhou.app.reader

import dev.yingzhou.app.reader.legado.SourceCapability
import dev.yingzhou.app.reader.legado.SourceDetailSignals

/** 翻页方式（原生面板：覆盖/微读/左右滑动/仿真/上下滚动/无动画）。方向写进名称，避免与滚动混淆。 */
enum class ReaderPageMode(val label: String) {
    COVER("覆盖"), MICRO("微读"), SLIDE("左右滑动"), SIMULATE("仿真"), SCROLL("上下滚动"), NONE("无动画");
    val paged get() = this != SCROLL
    companion object { fun from(raw: String?) = entries.firstOrNull { it.name == raw } ?: SLIDE }
}

/** 翻页动画速度（极速/标准/舒缓/优雅），毫秒为整页动画时长。 */
enum class ReaderPageSpeed(val label: String, val millis: Int) {
    FAST("极速", 160), STANDARD("标准", 300), GENTLE("舒缓", 480), ELEGANT("优雅", 680);
    companion object { fun from(raw: String?) = entries.firstOrNull { it.name == raw } ?: STANDARD }
}

/** 阅读主题预设圆钮：名称 + 日间主题号 + 夜间主题号。 */
data class ReaderThemePreset(val name: String, val day: Int, val night: Int)

object ReaderUpgradeRules {
    /**
     * One-tap direction switch: paged (左右翻页) <-> SCROLL (上下滚动). Returning to
     * paged restores the reader's last paged variant instead of forcing SLIDE, and the
     * caller persists the result as pageMode so panel, bottom bar and textPaged agree.
     */
    fun toggledMode(current: ReaderPageMode, lastPaged: ReaderPageMode): ReaderPageMode =
        if (current.paged) ReaderPageMode.SCROLL
        else lastPaged.takeIf { it.paged } ?: ReaderPageMode.SLIDE

    val themePresets = listOf(
        ReaderThemePreset("暖笺", 3, 6),
        ReaderThemePreset("月白", 0, 4),
        ReaderThemePreset("柿染", 10, 11),
        ReaderThemePreset("雾青", 5, 1),
        ReaderThemePreset("竹影", 8, 9),
        ReaderThemePreset("素笺", 7, 2),
    )

    fun clamp(s: ReaderProgressStore.Settings) = s.copy(
        size = (if (s.size.isFinite()) s.size else 19f).coerceIn(14f, 40f),
        spacing = (if (s.spacing.isFinite()) s.spacing else 1.65f).coerceIn(1.0f, 2.8f),
        theme = s.theme.coerceIn(0, 11),
        paragraphSpacing = (if (s.paragraphSpacing.isFinite()) s.paragraphSpacing else 0.35f).coerceIn(0f, 2f),
        // 文字清晰下限：负字距挤字、100~200 细字重在纸面上发虚，旧存档读回即抬到可读档。
        letterSpacing = (if (s.letterSpacing.isFinite()) s.letterSpacing else 0.02f).coerceIn(0f, 0.3f),
        fontWeight = s.fontWeight.coerceIn(300, 900),
        indent = (if (s.indent.isFinite()) s.indent else 2f).coerceIn(0f, 4f),
        marginDp = (if (s.marginDp.isFinite()) s.marginDp else 0f).coerceIn(-12f, 48f),
    )

    /** 每本书独立布局的紧凑编码（共用布局关闭时使用），字段顺序固定、向后兼容缺省。 */
    fun encode(s: ReaderProgressStore.Settings): String = listOf(
        s.size, s.spacing, s.theme, if (s.serif) 1 else 0, if (s.horizontal) 1 else 0,
        s.paragraphSpacing, s.letterSpacing, s.fontWeight, s.indent, s.marginDp,
        s.pageMode, s.pageSpeed, if (s.sharedLayout) 1 else 0, if (s.infoVisible) 1 else 0,
    ).joinToString("|")

    fun decode(raw: String?, fallback: ReaderProgressStore.Settings): ReaderProgressStore.Settings {
        val p = raw?.split('|') ?: return fallback
        fun f(i: Int, d: Float) = p.getOrNull(i)?.toFloatOrNull()?.takeIf { it.isFinite() } ?: d
        fun b(i: Int, d: Boolean) = when (p.getOrNull(i)) { "1" -> true; "0" -> false; else -> d }
        fun n(i: Int, d: Int) = p.getOrNull(i)?.toIntOrNull() ?: d
        return clamp(fallback.copy(
            size = f(0, fallback.size), spacing = f(1, fallback.spacing), theme = n(2, fallback.theme),
            serif = b(3, fallback.serif),
            horizontal = b(4, fallback.horizontal),
            paragraphSpacing = f(5, fallback.paragraphSpacing), letterSpacing = f(6, fallback.letterSpacing),
            fontWeight = n(7, fallback.fontWeight), indent = f(8, fallback.indent),
            marginDp = f(9, fallback.marginDp),
            pageMode = p.getOrNull(10)?.takeIf { raw -> ReaderPageMode.entries.any { it.name == raw } } ?: fallback.pageMode,
            pageSpeed = p.getOrNull(11)?.takeIf { raw -> ReaderPageSpeed.entries.any { it.name == raw } } ?: fallback.pageSpeed,
            sharedLayout = b(12, fallback.sharedLayout),
            infoVisible = b(13, fallback.infoVisible),
        ))
    }

    /**
     * 段评/书评是否真实可用：只认明确信号，不编造。
     * 无书源定义时（Python 源等）只看详情 actions/detailHtml，行为与旧版一致；
     * 给了定义则并入定义信号（customButton/评论规则键），且视频/下载源整组关闭。
     */
    fun reviewSupport(actions: String, detailHtml: String): ReviewSupport =
        reviewSupport(actions, detailHtml, definitionJson = null)

    /**
     * Reload the open chapter after an explicit source refresh request
     * (java.refreshContent, login saved): only for this source, only once
     * per revision, and only after the source panel closes so the panel
     * itself is never torn down mid-use.
     */
    fun shouldRefreshChapter(handledRevision: Long, revision: Long, refreshSource: String,
                             sourceId: String, pageOpen: Boolean, hasDocument: Boolean): Boolean =
        revision > handledRevision && refreshSource == sourceId && !pageOpen && hasDocument

    fun reviewSupport(actions: String, detailHtml: String, definitionJson: String?): ReviewSupport {
        val caps = SourceCapability.parse(definitionJson, SourceDetailSignals(actions, detailHtml))
        return ReviewSupport(paragraph = caps.paragraphReview, book = caps.bookReview,
            chapter = caps.chapterReview)
    }
}

data class ReviewSupport(val paragraph: Boolean, val book: Boolean, val chapter: Boolean) {
    val any get() = paragraph || book || chapter
}
