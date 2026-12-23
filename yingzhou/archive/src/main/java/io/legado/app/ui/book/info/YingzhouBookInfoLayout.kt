package io.legado.app.ui.book.info

import io.legado.app.help.config.BookInfoQuickActionItem
import io.legado.app.help.config.BookInfoQuickActionType
import io.legado.app.ui.book.info.compose.BookInfoChapterUi

/**
 * 映舟书籍详情骨架（2026-12-23 阅读大改造路B）：
 * 首屏 = 海报头（真实进度）+ 一行状态格；正文区 = 简介 + 目录预览（真实章节，
 * 点章直达）；底栏 = 加入书架（次）+ 继续/开始阅读（主，宽权重）。
 * 「更多」只留管理本书的动作，不再是 Archive 工具箱长列表。
 * 纯逻辑可单测；数据全部来自真实书籍状态，不编造。
 */
object YingzhouBookInfoLayout {

    /** 「更多」面板保留的动作（顺序即展示顺序）。 */
    enum class MoreAction {
        LOGIN,
        CUSTOM_BUTTON,
        EDIT_INFO,
        GROUP,
        CLOUD_ENTRY,
        ALLOW_UPDATE,
        CLEAR_CACHE
    }

    /**
     * 更多面板瘦身：登录/自定义按钮（书源真实动作）、编辑/分组/云端入口/
     * 允许更新/清除缓存（管理本书）。
     * 已删入口（实现保留）：自动任务、快捷格编辑、复制书籍链接、复制目录链接、
     * 设置书源变量、设置书籍变量——Archive 工具箱项，不占详情页。
     */
    fun moreActions(
        hasSourceLogin: Boolean,
        hasCustomButton: Boolean,
        hasBookSource: Boolean
    ): List<MoreAction> = buildList {
        if (hasSourceLogin) add(MoreAction.LOGIN)
        if (hasCustomButton) add(MoreAction.CUSTOM_BUTTON)
        add(MoreAction.EDIT_INFO)
        add(MoreAction.GROUP)
        add(MoreAction.CLOUD_ENTRY)
        if (hasBookSource) add(MoreAction.ALLOW_UPDATE)
        add(MoreAction.CLEAR_CACHE)
    }

    /**
     * 状态格去重：加入书架/阅读与底栏主按钮重复，恒从状态格剔除
     * （即使用户在旧版快捷格配置里排过）；同类型只留第一个。
     */
    fun statusStripItems(items: List<BookInfoQuickActionItem>): List<BookInfoQuickActionItem> =
        items.filter { it.enabled }
            .filterNot {
                it.type == BookInfoQuickActionType.SHELF ||
                    it.type == BookInfoQuickActionType.READ
            }
            .distinctBy { it.type }

    /** 真实阅读进度 0f..1f；总章数未知或未开始返回 null，UI 不画假进度。 */
    fun progressFraction(currentChapterIndex: Int, chapterCount: Int): Float? {
        if (chapterCount <= 1 || currentChapterIndex <= 0) return null
        return (currentChapterIndex.toFloat() / (chapterCount - 1).toFloat())
            .coerceIn(0f, 1f)
    }

    fun progressPercent(currentChapterIndex: Int, chapterCount: Int): Int? =
        progressFraction(currentChapterIndex, chapterCount)?.let { (it * 100f).toInt() }

    /** 底栏主按钮文案：读过（当前章 > 首章）才是「继续阅读」。 */
    fun readButtonLabel(currentChapterIndex: Int): String =
        if (currentChapterIndex > 0) "继续阅读" else "开始阅读"

    /** 目录预览最多展示的真实章节数（当前章附近窗口）。 */
    const val CHAPTER_PREVIEW_LIMIT = 5

    /**
     * 目录预览行：优先当前章附近窗口，其次开头章节；去重、限量。
     * 卷标题不进预览（点卷无正文），只留可直达的章节。
     */
    fun chapterPreviewRows(
        currentWindow: List<BookInfoChapterUi>,
        headWindow: List<BookInfoChapterUi>,
        limit: Int = CHAPTER_PREVIEW_LIMIT
    ): List<BookInfoChapterUi> {
        val source = currentWindow.ifEmpty { headWindow }
        return source.filterNot { it.isVolume }
            .distinctBy { it.index }
            .take(limit.coerceAtLeast(0))
    }
}
