package dev.yingzhou.app.ui.reader

// 作者：无聊
// 评论入口纯规则（学 Archive 按能力显隐逻辑、独立重写）：详情页只放书籍层
// 入口，章评/段评归阅读器内；互动面板页签只出现源真实支持的那几类。
// 无 Compose 依赖，可本地单测。

internal data class BookAction(val title: String, val script: String)

/**
 * 详情页「书友互动」可见行：只留书籍讨论与非评论的源自定义入口。
 * 章评/段评动作即使被源塞进详情 actions 也不在详情页成排出现——
 * 它们的上下文是具体章节/段落，入口在阅读器章末与段落气泡。
 * 视频条目不套书籍讨论；bookReview=false（源明确不支持）时同样隐藏，
 * null（能力未知）保留源已给出的真实入口。
 */
internal fun detailVisibleActions(
    rows: List<BookAction>,
    bookReview: Boolean?,
    isVideo: Boolean,
): List<BookAction> = rows.filter { row ->
    when (row.reviewKind()) {
        null -> true
        "book" -> !isVideo && bookReview != false
        else -> false
    }
}

/**
 * 章节互动面板页签（标签 to kind）：只列源真实支持的层级。
 * support 来自能力判定，rowKinds 是本章 actions 实际给出的层级，
 * 任一成立即出现；全不支持时保留单个「本章说」页签承载不支持说明，
 * 不摆作家说/讨论圈这类没有独立数据的假页签。
 */
internal fun interactionTabs(
    book: Boolean,
    chapter: Boolean,
    paragraph: Boolean,
    rowKinds: Set<String?>,
): List<Pair<String, String>> {
    val tabs = buildList {
        if (chapter || "chapter" in rowKinds) add("本章说" to "chapter")
        if (book || "book" in rowKinds) add("书籍讨论" to "book")
        if (paragraph || "paragraph" in rowKinds) add("段评" to "paragraph")
    }
    return tabs.ifEmpty { listOf("本章说" to "chapter") }
}

/**
 * 详情页书源自定义按钮可见性：评论类按钮按对应能力门控，视频/下载
 * 条目不套评论；已有书籍讨论入口时同类自定义按钮不重复出现。
 * 非评论按钮（签到/设置等源功能）照常显示。
 */
internal fun customButtonVisible(
    name: String,
    bookReview: Boolean,
    chapterReview: Boolean,
    paragraphReview: Boolean,
    isVideoOrDownload: Boolean,
    hasDiscussionEntry: Boolean,
): Boolean {
    val kind = dev.yingzhou.app.reader.legado.SourceCapability.reviewKindOfLabel(name)
        ?: return true
    if (isVideoOrDownload) return false
    return when (kind) {
        "book" -> bookReview && !hasDiscussionEntry
        "chapter" -> chapterReview
        else -> paragraphReview
    }
}

/** Declared "mode" inside an action's base64 context token, if any. */
private fun BookAction.declaredMode(): String? {
    val token = Regex("[A-Za-z0-9_\\-]{24,}").find(script)?.value ?: return null
    val decoded = runCatching {
        String(java.util.Base64.getUrlDecoder().decode(token + "=".repeat((4 - token.length % 4) % 4)),
            Charsets.UTF_8)
    }.getOrNull() ?: return null
    return Regex("\"mode\"\\s*:\\s*\"(book|chapter|paragraph)\"")
        .find(decoded)?.groupValues?.get(1)
}

/** Book-discussion (书籍评论) action: explicit label or declared book mode in its context. */
internal fun BookAction.isBookDiscussion(): Boolean {
    // No bare 讨论: the untitled-action placeholder 查看讨论 must not turn
    // every paragraph bubble / chapter card into a book discussion.
    val label = title.lowercase()
    if (listOf("书籍讨论", "书籍评论", "本书记评论", "书评", "评论与回复", "讨论区")
            .any { it in label }) return true
    return declaredMode() == "book"
}

/** Declared review kind of an action: book / chapter / paragraph, or null. */
internal fun BookAction.reviewKind(): String? {
    // The script's declared mode is what actually opens; labels are only a
    // fallback for sources that do not encode a context token. Label
    // classification is the single SourceCapability contract, shared with
    // definition keys and detail-signal capability detection.
    declaredMode()?.let { return it }
    return dev.yingzhou.app.reader.legado.SourceCapability.reviewKindOfLabel(title)
        ?: if (isBookDiscussion()) "book" else null
}

