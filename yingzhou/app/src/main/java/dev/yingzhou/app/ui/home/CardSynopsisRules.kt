package dev.yingzhou.app.ui.home

import dev.yingzhou.app.data.Vod

/**
 * 视频卡简介纯规则（优化46）：卡片下方标题+简介两行，只用源站真实字段，
 * 无简介不编造——回落到演职/类型等真实元信息，再没有就空着不占位造假。
 *
 * 清洗口径：vod_content 常带 HTML 标签/实体/占位词（「暂无简介」等），
 * 直接上卡会露标签或假简介，必须先清洗再判空。
 */
object CardSynopsisRules {
    private val markup = Regex("<[^>]*>")
    private val whitespace = Regex("""\s+""")
    private val numericEntity = Regex("""&#(\d{1,6});""")
    private val hexEntity = Regex("""&#[xX]([0-9a-fA-F]{1,6});""")

    /** 源站占位词：清洗后与这些相等视为无简介，不上卡冒充。 */
    private val placeholders = setOf(
        "暂无简介", "无简介", "暂无介绍", "暂无", "无", "null", "n/a", "--", "-", "…", "...",
    )

    /** 清洗一段源站简介文本；占位词/纯标签返回空串。 */
    fun clean(raw: String): String {
        if (raw.isBlank()) return ""
        var text = raw
            .replace(Regex("(?is)<(script|style)[^>]*>.*?</\\1>"), " ")
            .replace(Regex("(?i)<br\\s*/?>|</p>|</div>"), " ")
            .replace(markup, "")
        text = hexEntity.replace(text) { m ->
            m.groupValues[1].toIntOrNull(16)?.takeIf { it in 32..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: " "
        }
        text = numericEntity.replace(text) { m ->
            m.groupValues[1].toIntOrNull()?.takeIf { it in 32..0x10FFFF }
                ?.let { String(Character.toChars(it)) } ?: " "
        }
        text = text
            .replace("&nbsp;", " ").replace("&amp;", "&")
            .replace("&lt;", "<").replace("&gt;", ">")
            .replace("&quot;", "\"").replace("&apos;", "'").replace("&#39;", "'")
            .replace(whitespace, " ").trim()
            .trim('　', ' ', '·', '—', '-')
        return if (text.lowercase() in placeholders) "" else text
    }

    /**
     * 卡片简介：优先 vod_content 真简介；缺失时用演职真实字段拼一行
     * （主演/导演），再缺失返回空串由卡片隐藏简介行。
     * 与标题完全相同的「简介」是源站灌水，丢弃。
     */
    fun synopsis(vod: Vod): String {
        val title = vod.vodName.trim()
        val content = clean(vod.vodContent)
        if (content.isNotBlank() && content != title) return content
        val cast = listOf(
            vod.vodActor.trim().takeIf { it.isNotBlank() }?.let { "主演：$it" },
            vod.vodDirector.trim().takeIf { it.isNotBlank() }?.let { "导演：$it" },
        ).filterNotNull().joinToString(" · ")
        return clean(cast)
    }

    /** 推荐/TMDB 卡简介：overview 清洗后上卡，占位词不显示。 */
    fun overviewSynopsis(overview: String, title: String = ""): String {
        val text = clean(overview)
        return if (text == title.trim()) "" else text
    }

    /**
     * 简介行数：主题 detail.cardSynopsis 可显式选 two/one/none；
     * auto（默认）全部卡形两行——哥哥定「较为完整的简介在视频下方」，
     * 密排主题靠字号/列距调密度，不靠砍简介。featured 大卡同样两行。
     */
    fun synopsisLines(choice: String): Int = when (choice) {
        "none" -> 0
        "one" -> 1
        // 默认行数认首页规格（定稿简介两行），不在此另写一份数字。
        else -> dev.yingzhou.app.ui.upgrade20261224.SkeletonWiring
            .homeSynopsisMaxLines()
    }
}
