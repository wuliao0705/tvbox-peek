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
        val images = labels.any { it.contains("漫画") || it.contains("图集") || it.contains("图片") }
        val text = labels.any { it.contains("小说") || it.contains("正文") }
        if (images && text) return ContentKind.VIDEO
        return when {
            images -> ContentKind.IMAGES
            text -> ContentKind.TEXT
            else -> ContentKind.VIDEO
        }
    }
}
