package dev.yingzhou.app.recommendation

/**
 * TMDB 增强设置（2026-12-24 预览核对补齐）纯逻辑：
 * 评分来源 / 资料语言 / 详情页增强开关 / Key 脱敏。
 * 铁律：无 TMDB/短剧/无匹配时不摆空区块、不编评分、
 * 不拿站点分冒充豆瓣或 TMDB。
 */
enum class RatingSource(val title: String) {
    DOUBAN_FIRST("豆瓣优先"), TMDB_FIRST("TMDB优先"),
    BOTH("双评分"), SITE_ONLY("仅站点");

    companion object {
        fun of(name: String?): RatingSource =
            entries.firstOrNull { it.name == name } ?: BOTH
    }
}

enum class TmdbLanguage(val title: String, val apiValue: String) {
    ZH_CN("简体中文", "zh-CN"), ZH_TW("繁體中文", "zh-TW"), EN("English", "en-US");

    companion object {
        fun of(name: String?): TmdbLanguage =
            entries.firstOrNull { it.name == name } ?: ZH_CN
    }
}

/** 详情页增强五开关：关掉整段隐藏，不留空位。 */
data class TmdbEnhanceToggles(
    val poster: Boolean = true,
    val backdrop: Boolean = true,
    val stills: Boolean = true,
    val trailer: Boolean = true,
    val cast: Boolean = true,
)

object TmdbEnhanceRules {
    /** Key 脱敏显示：只露末 4 位；太短一律全掩，不露原文片段。 */
    fun maskedKey(key: String): String {
        val value = key.trim()
        if (value.isEmpty()) return "未填写"
        return if (value.length <= 8) "····" else "····" + value.takeLast(4)
    }

    data class RatingBadge(val source: String, val value: Double)

    /**
     * 按评分来源决定展示哪些真实评分：只有真值才出徽章，
     * 缺哪边少哪边；仅站点只出站点分且标明「站点」，不冒充。
     */
    fun ratingBadges(source: RatingSource, douban: Double?,
        tmdb: Double?, site: Double?): List<RatingBadge> {
        fun valid(v: Double?) = v?.takeIf { it > 0.0 && it <= 10.0 }
        val d = valid(douban)?.let { RatingBadge("豆瓣", it) }
        val t = valid(tmdb)?.let { RatingBadge("TMDB", it) }
        val s = valid(site)?.let { RatingBadge("站点", it) }
        return when (source) {
            RatingSource.BOTH -> listOfNotNull(d, t)
            RatingSource.DOUBAN_FIRST -> listOfNotNull(d ?: t)
            RatingSource.TMDB_FIRST -> listOfNotNull(t ?: d)
            RatingSource.SITE_ONLY -> listOfNotNull(s)
        }
    }

    /** 增强区块是否渲染：开关开且有真数据才渲染，任一缺失整段隐藏。 */
    fun sectionVisible(enabled: Boolean, hasData: Boolean): Boolean =
        enabled && hasData
}
