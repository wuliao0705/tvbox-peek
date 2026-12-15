package dev.yingzhou.app.ui.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.reader.ReaderEntryRules

/** Presentation-only labels; resolved protocol and source metadata remain untouched. */
internal object ReaderContentLabels {
    fun isImageContent(vod: Vod, groups: List<PlayGroup>, source: String = ""): Boolean =
        ReaderEntryRules.kind(vod, groups, source) == ContentKind.IMAGES

    fun isManga(vod: Vod, groups: List<PlayGroup>): Boolean {
        val hints = buildList {
            add(vod.vodId)
            add(vod.contentType)
            groups.forEach { group ->
                add(group.name)
                group.episodes.forEach { add(it.name) }
            }
        }.joinToString(" ").lowercase()
        return vod.vodId.startsWith("comics_", ignoreCase = true) ||
            listOf("漫画", "comic", "manga", "话数", "话 ", "话\n").any(hints::contains) ||
            Regex("第\\s*\\d+(?:\\.\\d+)?\\s*话").containsMatchIn(hints)
    }

    fun directoryTitle(images: Boolean, manga: Boolean): String = when {
        !images -> "章节目录"
        manga -> "漫画话数"
        else -> "图集目录"
    }

    fun unit(images: Boolean, manga: Boolean): String = when {
        !images -> "章"
        manga -> "话"
        else -> "图集"
    }
}
