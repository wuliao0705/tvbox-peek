package dev.yingzhou.app.reader

import dev.yingzhou.app.data.ContentKind
import dev.yingzhou.app.data.PlayGroup
import dev.yingzhou.app.data.Vod

/**
 * py 小说/漫画详情分流（哥哥 2026-12-26 定）：书籍不套影视详情——
 * 无播放视频、无封面/视频切换、无 TMDB/豆瓣补齐、无选集/剧照/预告；
 * 小说走书籍详情+章节目录+开始/继续阅读，漫画走漫画详情+话目录+阅读。
 * 判定只认已解析协议（novel://、pics://）与源声明类型，不猜源名。
 */
object PyBookDetailRules {
    enum class Form { FILM, NOVEL, COMIC }

    fun form(vod: Vod, groups: List<PlayGroup>): Form =
        when (ReaderEntryRules.kind(vod, groups)) {
            ContentKind.TEXT -> Form.NOVEL
            ContentKind.IMAGES -> Form.COMIC
            ContentKind.VIDEO -> Form.FILM
        }

    fun isBook(form: Form): Boolean = form != Form.FILM

    /** 目录标题：小说「章节目录」、漫画「漫画目录」。 */
    fun directoryTitle(form: Form): String = when (form) {
        Form.NOVEL -> "章节目录"
        Form.COMIC -> "漫画目录"
        Form.FILM -> "选集"
    }

    /** 单位：小说「章」、漫画「话」。 */
    fun unit(form: Form): String = when (form) {
        Form.NOVEL -> "章"
        Form.COMIC -> "话"
        Form.FILM -> "集"
    }

    /** 目录文案：漫画恒「第X话」、小说恒「第X章」；源集名有真标题则保留副题。 */
    fun chapterLabel(form: Form, index: Int, rawName: String): String {
        val name = rawName.trim()
        val unit = unit(form)
        val numbered = Regex("^第\\s*(\\d+(?:\\.\\d+)?)\\s*$unit\\s*[-—:：]?\\s*(.*)$")
            .find(name)
        return when {
            numbered != null -> {
                val subtitle = numbered.groupValues[2].trim()
                val number = numbered.groupValues[1]
                if (subtitle.isBlank()) "第$number$unit"
                else "第$number$unit · $subtitle"
            }
            name.isBlank() || name == "开始阅读" || name == "继续阅读" ->
                "第${index + 1}$unit"
            form == Form.FILM -> name
            else -> "第${index + 1}$unit · $name"
        }
    }

    fun readLabel(form: Form, continuing: Boolean, chapterName: String): String {
        val name = chapterName.trim()
        return when {
            continuing && name.isNotBlank() -> "继续阅读 · $name"
            continuing -> "继续阅读"
            form == Form.COMIC -> "开始阅读"
            else -> "开始阅读"
        }
    }

    /** 书籍详情恒不出现的影视区块（验收清单，UI 不得渲染）。 */
    val filmOnlySections = listOf(
        "播放视频", "正在播放", "封面/视频切换", "TMDB", "豆瓣评论",
        "选集", "全部选集", "剧照", "视频预告", "演职员", "播放内核",
    )
}
