package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.reader.legado.ReadingMediaTypes
import dev.yingzhou.app.reader.legado.SourceCapabilities
import dev.yingzhou.app.reader.legado.SourceDetailField
import dev.yingzhou.app.data.ContentKind
import java.util.Locale

/** Only presentation fields can be filled from a listing. Never recycle a stale chapter token or action. */
internal fun Vod.withListing(listing: Vod): Vod {
    if (vodId.isNotBlank() && listing.vodId != vodId) return this
    return copy(vodId = vodId.ifBlank { listing.vodId }, vodName = vodName.ifBlank { listing.vodName },
        vodPic = vodPic.ifBlank { listing.vodPic },
        vodPicHeaders = if (vodPic.isBlank()) listing.vodPicHeaders else vodPicHeaders.ifBlank { listing.vodPicHeaders }, typeName = typeName.ifBlank { listing.typeName },
        vodRemarks = vodRemarks.ifBlank { listing.vodRemarks }, vodContent = vodContent.ifBlank { listing.vodContent },
        author = author.ifBlank { listing.author }, latest = latest.ifBlank { listing.latest },
        wordCount = wordCount.ifBlank { listing.wordCount },
        updateTime = updateTime.ifBlank { listing.updateTime })
}

internal data class ReadingFormat(val label: String, val unit: String, val directory: String, val verb: String)

internal fun readingFormat(book: Vod, groups: List<PlayGroup> = emptyList()): ReadingFormat {
    val declaration = book.contentType.substringBefore(';').trim().lowercase(Locale.ROOT)
    val actual = groups.asSequence().flatMap { it.episodes.asSequence() }
        .mapNotNull { ReadingMediaTypes.urlKind(it.url) }.distinct().take(2).toList()
    val kind = if (actual.size > 1) null else actual.singleOrNull() ?: ReadingMediaTypes.declaredKind(declaration)
    return when {
        actual.size > 1 -> ReadingFormat("多媒体", "项", "内容目录", "打开")
        kind == ContentKind.VIDEO && (declaration.startsWith("audio") || declaration in setOf("music", "application/ogg") ||
            // 选集本身是音频直链（mp3/m4a 等）也判音频，不只靠声明（轻音类音频源）。
            groups.asSequence().flatMap { it.episodes.asSequence() }.take(8).any {
                dev.yingzhou.app.reader.legado.MediaDispatchRules.classifyChapter(it.url) ==
                    dev.yingzhou.app.reader.legado.MediaKind.AUDIO
            }) ->
            ReadingFormat("音频", "集", "音频列表", "收听")
        kind == ContentKind.VIDEO -> ReadingFormat("视频", "集", "视频选集", "播放")
        kind == ContentKind.IMAGES || (kind == null && ReaderContentLabels.isImageContent(book, groups)) -> {
            if (ReaderContentLabels.isManga(book, groups) || book.typeName.contains("漫画")) ReadingFormat("漫画", "话", "漫画目录", "阅读")
            else ReadingFormat("图片", "组", "图集目录", "查看")
        }
        kind == ContentKind.TEXT -> ReadingFormat("文字", "章", "章节目录", "阅读")
        else -> ReadingFormat("", "项", "内容目录", "打开")
    }
}

/** remarks 拆段（Legado 运行时把 kind·wordCount 合成进 vod_remarks）。 */
internal fun remarkParts(book: Vod): List<String> =
    book.vodRemarks.split('·', '/', '／', '|', '，', ',')
        .map { it.trim() }.filter { it.isNotBlank() }.distinct()

/**
 * remarks 里真正新增的信息段：剔除已由分类/字数/最新/作者单独展示的段，
 * 避免大卡出现「玄幻 · 10万字 · 玄幻 · 10万字」式合成重复。
 */
internal fun extraRemarkParts(book: Vod): List<String> {
    // typeName itself is compound ("玄幻·热血") while remarks carry its split
    // parts; excluding only the whole string left 玄幻/热血 as "extra" and
    // readingFacts repeated them after the compound kind.
    val kindParts = book.typeName.split('·', '/', '／', '|', '，', ',')
        .map { it.trim() }.filter { it.isNotBlank() }
    val shown = setOf(book.typeName.trim(), book.wordCount.trim(), book.latest.trim(),
        book.author.trim(), book.vodName.trim(), book.updateTime.trim()) + kindParts
    return remarkParts(book).filterNot { it in shown }
}

internal fun readingFacts(book: Vod, sourceName: String, format: ReadingFormat): String {
    val excluded = setOf(sourceName.trim(), book.vodName.trim(), book.author.trim(),
        book.latest.trim(), book.updateTime.trim(), "")
    return (listOf(format.label, book.typeName, book.wordCount) + extraRemarkParts(book))
        .map { it.trim() }.filterNot { it in excluded }.distinct().joinToString(" · ")
}

/**
 * 大卡/详情标签胶囊：分类段 + 字数 + remarks 新增段。不按空格拆
 * （英文分类名/状态短语会被拆碎），不重复作者/最新/书名。
 */
internal fun readingCardTags(book: Vod, includeKind: Boolean = true): List<String> {
    val kindParts = if (includeKind) book.typeName.split('·', '/', '／', '|', '，', ',')
        .map { it.trim() }.filter { it.isNotBlank() } else emptyList()
    val excluded = setOf(book.author.trim(), book.latest.trim(), book.vodName.trim(), "")
    return (kindParts + listOf(book.wordCount.trim()) + extraRemarkParts(book))
        .filterNot { it in excluded }.distinct().take(6)
}

/**
 * 详情头图事实行，按源能力门控：定义可解析时只显示源规则声明过的字段
 * （detailFields 已含列表规则字段，列表并入的数据不会被误藏）；
 * 无定义（Python/CMS 等）时按非空显示，保持旧行为。
 */
internal fun readingDetailFacts(book: Vod, caps: SourceCapabilities?): List<String> {
    val known = caps?.takeIf { it.parseOk }
    fun allowed(field: SourceDetailField) = known == null || field in known.detailFields
    return listOfNotNull(
        book.author.takeIf { it.isNotBlank() && allowed(SourceDetailField.AUTHOR) }
            ?.let { "作者 · ${it.trim()}" },
        book.typeName.takeIf { it.isNotBlank() && allowed(SourceDetailField.KIND) }
            ?.let { "分类 · ${it.trim()}" },
        book.wordCount.takeIf { it.isNotBlank() && allowed(SourceDetailField.WORD_COUNT) }
            ?.let { "字数 · ${it.trim()}" },
        book.latest.takeIf { it.isNotBlank() && allowed(SourceDetailField.LAST_CHAPTER) }
            ?.let { "最新 · ${it.trim()}" },
        book.updateTime.takeIf { it.isNotBlank() && allowed(SourceDetailField.UPDATE_TIME) }
            ?.let { "更新时间 · ${it.trim()}" },
        extraRemarkParts(book).takeIf { it.isNotEmpty() }
            ?.let { "来源备注 · ${it.joinToString(" · ")}" },
    ).distinct()
}

/** 简介区是否显示：有真实简介且（无定义或源声明了 intro 规则），或有讨论入口行。 */
internal fun readingIntroVisible(book: Vod, caps: SourceCapabilities?, hasDiscussion: Boolean): Boolean {
    if (hasDiscussion) return true
    if (book.vodContent.isBlank()) return false
    val known = caps?.takeIf { it.parseOk } ?: return true
    return SourceDetailField.INTRO in known.detailFields
}

internal fun discoveryCanGrid(widthDp: Int, fontScale: Float) = widthDp >= 360 && fontScale < 1.3f

internal fun readingDiscoveryStatus(state: ReadingHubState): String = when {
    state.books.isNotEmpty() -> "已显示 ${state.books.size} 项"
    state.loading || state.refreshing -> "正在加载书目信息…"
    state.error.isNotBlank() || state.catalogError.isNotBlank() -> "加载未完成，可重试"
    state.keyword.isNotBlank() -> "当前书源暂无匹配结果"
    state.selected == null -> "选择书源开始发现"
    else -> "当前栏目暂无内容"
}

/**
 * Archive 大卡信息行：作者 · 字数 · 状态，一行看全（截图口径）。
 * 状态只认源真实给的段（remarks/分类里的连载/完结类词），不编造；
 * 字数优先 wordCount 字段，缺失时认 remarks 里带「字」的段。
 */
internal fun readingCardMetaLine(book: Vod): String {
    val parts = remarkParts(book) + book.typeName.split('·', '/', '／', '|', '，', ',')
        .map { it.trim() }.filter { it.isNotBlank() }
    val wordCount = book.wordCount.trim().ifBlank {
        parts.firstOrNull { it.contains('字') && it.length <= 16 }.orEmpty()
    }
    val statusWords = listOf("已完结", "完结", "连载中", "连载", "更新中", "已完本", "完本", "停更", "暂停更新")
    val status = parts.firstOrNull { part -> statusWords.any { part == it } }
        ?: parts.firstOrNull { part -> part.length <= 8 && statusWords.any { part.contains(it) } }
    return listOf(book.author.trim(), wordCount, status.orEmpty())
        .filter { it.isNotBlank() }.distinct().joinToString(" · ")
}

/**
 * 分页修正迭代的下一步：渲染高度与页预算差超过一行时，按差值调整修正量
 * （欠填减小修正放宽预算、溢出增大修正收紧预算）；已贴合返回 null 停迭代。
 * 旧版只把修正设为本轮渲染修正，离散跳变时 4 轮内可能仍欠填半屏。
 */
internal fun nextPageCorrectionPx(correctionPx: Int, renderedPx: Int,
                                  budgetPx: Int, linePx: Float): Int? {
    val deficit = budgetPx - renderedPx
    if (kotlin.math.abs(deficit) <= linePx) return null
    return correctionPx - deficit
}
