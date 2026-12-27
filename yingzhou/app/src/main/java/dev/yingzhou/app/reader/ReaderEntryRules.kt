package dev.yingzhou.app.reader

import dev.yingzhou.app.data.*

/** Resolved episode protocols win. A mixed directory stays on the player until each item resolves. */
object ReaderEntryRules {
    @Suppress("UNUSED_PARAMETER") // Kept for callers; a source name cannot classify all its results.
    fun kind(vod: Vod, groups: List<PlayGroup>, source: String = ""): ContentKind {
        val tokens = groups.flatMap { it.episodes }.map { it.url.trimStart() }
        val actual = tokens.mapNotNull {
            dev.yingzhou.app.reader.legado.ReadingMediaTypes.urlKind(it)
                ?: ContentKind.TEXT.takeIf { _ -> it.startsWith("novel_", true) }
        }.toSet()
        if (actual.size > 1 || ContentKind.VIDEO in actual) return ContentKind.VIDEO
        actual.singleOrNull()?.let { return it }
        dev.yingzhou.app.reader.legado.ReadingMediaTypes.declaredKind(vod.contentType)?.let { return it }
        if (vod.contentType.isNotBlank()) return ContentKind.VIDEO // mixed/unknown awaits actual content.
        if (vod.vodId.startsWith("comics_") || vod.vodId.startsWith("photo_")) return ContentKind.IMAGES
        if (vod.vodId.startsWith("novel_")) return ContentKind.TEXT
        val labels = groups.map { it.name }
        val episodeNames = groups.flatMap { it.episodes }.map { it.name }
        val hints = (labels + episodeNames + listOf(vod.typeName, vod.vodRemarks, vod.vodClass))
            .joinToString(" ")
        // py 漫画常只给不透明 token：线路名「A漫」、集名「开始阅读/第1话-…」
        // 是明确书籍信号，不能因没 pics:// 就套影视详情（封面/选集/播放）。
        val images = hints.contains("漫画") || hints.contains("图集") || hints.contains("图片") ||
            labels.any { it.trim().endsWith("漫") } ||
            Regex("第\\s*\\d+(?:\\.\\d+)?\\s*话").containsMatchIn(hints)
        val text = hints.contains("小说") || hints.contains("正文") ||
            (episodeNames.any { it.contains("开始阅读") } &&
                Regex("第\\s*\\d+(?:\\.\\d+)?\\s*章").containsMatchIn(hints))
        if (images && text) return ContentKind.VIDEO
        return when {
            images -> ContentKind.IMAGES
            text -> ContentKind.TEXT
            else -> ContentKind.VIDEO
        }
    }
}
