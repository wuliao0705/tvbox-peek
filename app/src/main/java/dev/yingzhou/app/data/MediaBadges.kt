package dev.yingzhou.app.data

/**
 * 媒体徽章：从片名/备注/线路名里识别画质与规格，列表海报角标展示。
 * 只识别文本里明确写出的规格，不猜测、不编造。
 */
object MediaBadges {
    private val rules: List<Pair<String, Regex>> = listOf(
        "4K" to Regex("(?i)(4k|2160p|uhd)"),
        "1080P" to Regex("(?i)(1080p|fhd|蓝光)"),
        "720P" to Regex("(?i)720p"),
        "HDR" to Regex("(?i)(hdr10\\+?|hdr|杜比视界|dolby\\s*vision|dovi)"),
        "Dolby" to Regex("(?i)(dolby(?!\\s*vision)|杜比(?!视界))"),
        "Web" to Regex("(?i)(web[- ]?dl|webrip|\\bweb\\b)"),
        "杜比全景声" to Regex("(?i)(atmos|杜比全景声)"),
        "H.265" to Regex("(?i)(h\\.?265|hevc|x265)"),
        "原盘" to Regex("(?i)(原盘|remux|\\biso\\b)"),
        "国语" to Regex("(国语|普通话)"),
        "中字" to Regex("(中字|简繁|双字)"),
        "完结" to Regex("(完结|全集|已完结)"),
        "更新中" to Regex("(更新至|连载中)"),
    )

    /**
     * 最多返回 limit 个徽章，按规则优先级排序、去重；
     * 再受徽章设置「每行最多」约束（设置页写入 BadgeSettingsState）。
     * 只识别真实写出的规格，无识别返回空（调用方隐藏徽章行）。
     */
    fun of(vararg texts: String, limit: Int = 3): List<String> {
        val joined = texts.joinToString(" ")
        if (joined.isBlank()) return emptyList()
        val cap = minOf(limit, BadgeSettingsState.current.normalized().perRow)
        return rules.filter { it.second.containsMatchIn(joined) }
            .map { it.first }.distinct().take(cap.coerceAtLeast(0))
    }
}
