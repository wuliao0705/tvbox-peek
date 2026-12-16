package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.reader.legado.ReadingMediaTypes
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
        wordCount = wordCount.ifBlank { listing.wordCount })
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

internal fun readingFacts(book: Vod, sourceName: String, format: ReadingFormat): String {
    val excluded = setOf(sourceName.trim(), book.vodName.trim(), book.author.trim(), book.latest.trim(), "")
    return listOf(format.label, book.typeName, book.wordCount, book.vodRemarks)
        .map { it.trim() }.filterNot { it in excluded }.distinct().joinToString(" · ")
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
