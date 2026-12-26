package dev.yingzhou.app.data

import java.util.Locale

/**
 * 媒体徽章全识别（2026-12-25 徽章全显示）：分辨率 / HDR / 编码 /
 * 音频 / 字幕语言 / 产地 / 评级 / 豆瓣·TMDB·站内评分 / 集数状态，
 * 真实识别到的全部返回（不再截断到 2~3 枚），只受徽章设置约束：
 * 关分组/关单枚真隐藏、置顶真排前、多组关只显最高优先级组。
 * 只认文本/字段里明确写出的规格与分数，无数据不编造、无识别返回空。
 */
object MediaBadges {

    /** 文本规格规则：种类 → 正则。顺序不决定展示序（arrange 按组/种排）。 */
    private val rules: List<Pair<BadgeKind, Regex>> = listOf(
        BadgeKind.K8 to Regex("(?i)(8k|4320p)"),
        BadgeKind.K4 to Regex("(?i)(4k|2160p|uhd)"),
        BadgeKind.K2 to Regex("(?i)(\\b2k\\b|1440p)"),
        // 蓝光按既有口径归 1080P（站点蓝光多为 1080P 源，不另编一枚）。
        BadgeKind.P1080 to Regex("(?i)(1080p|fhd|蓝光)"),
        BadgeKind.P720 to Regex("(?i)720p"),
        BadgeKind.P480 to Regex("(?i)480p"),
        BadgeKind.HD to Regex("(?i)(高清|\\bhd\\b)"),
        BadgeKind.SD to Regex("(?i)(标清|\\b360p\\b)"),
        BadgeKind.DOLBY_VISION to Regex("(?i)(杜比视界|dolby\\s*vision|\\bdovi\\b)"),
        BadgeKind.HDR10_PLUS to Regex("(?i)hdr10\\+"),
        BadgeKind.HDR10 to Regex("(?i)hdr10(?!\\+)"),
        BadgeKind.HDR to Regex("(?i)\\bhdr\\b(?!10)"),
        BadgeKind.HLG to Regex("(?i)\\bhlg\\b"),
        BadgeKind.HDR_VIVID to Regex("(?i)(hdr\\s*vivid|菁彩)"),
        BadgeKind.H265 to Regex("(?i)(h\\.?265|hevc|x265)"),
        BadgeKind.H264 to Regex("(?i)(h\\.?264|avc|x264)"),
        BadgeKind.AV1 to Regex("(?i)\\bav1\\b"),
        BadgeKind.VP9 to Regex("(?i)\\bvp9\\b"),
        BadgeKind.MKV to Regex("(?i)\\bmkv\\b"),
        BadgeKind.ATMOS to Regex("(?i)(atmos|杜比全景声)"),
        // Dolby 通用：杜比视界/全景声已单独成枚，不再重复出一枚 Dolby。
        BadgeKind.DOLBY to Regex("(?i)(dolby(?!\\s*(vision|atmos|digital))|杜比(?!视界|全景声|数字))"),
        BadgeKind.DTSX to Regex("(?i)\\bdts[:\\- ]?x\\b"),
        BadgeKind.DTS to Regex("(?i)\\bdts(-hd)?\\b(?![:\\- ]?x)"),
        BadgeKind.EAC3 to Regex("(?i)(e-?ac-?3|\\bddp\\b|杜比数字\\+|dolby\\s*digital\\s*plus)"),
        BadgeKind.AC3 to Regex("(?i)((?<!e)(?<!e-)\\bac-?3\\b|杜比数字(?!\\+)|dolby\\s*digital(?!\\s*plus))"),
        BadgeKind.MP3 to Regex("(?i)\\bmp3\\b"),
        BadgeKind.OPUS to Regex("(?i)\\bopus\\b"),
        BadgeKind.TRUEHD to Regex("(?i)true\\s?hd"),
        BadgeKind.AAC to Regex("(?i)\\baac\\b"),
        BadgeKind.FLAC to Regex("(?i)\\bflac\\b"),
        BadgeKind.CH_7_1 to Regex("(?i)7\\.1\\s*(声道|ch|channel)"),
        BadgeKind.CH_5_1 to Regex("(?i)5\\.1\\s*(声道|ch|channel)"),
        BadgeKind.CH_2_0 to Regex("(?i)2\\.0\\s*(声道|ch|channel)"),
        BadgeKind.STEREO to Regex("(?i)(立体声|\\bstereo\\b)"),
        BadgeKind.ZH_SUB to Regex("(中字|简繁|繁中|简中|中文字幕)"),
        BadgeKind.EN_SUB to Regex("(英字|英文字幕)"),
        BadgeKind.BILINGUAL to Regex("(双语|中英双字|双字)"),
        BadgeKind.MANDARIN to Regex("(国语|普通话|国配)"),
        BadgeKind.CANTONESE to Regex("(粤语|粤配)"),
        BadgeKind.JAPANESE to Regex("(日语|日配)"),
        BadgeKind.KOREAN to Regex("(韩语|韩配)"),
        BadgeKind.ENGLISH to Regex("(英语|英文配音)"),
        BadgeKind.THAI to Regex("(泰语|泰配)"),
        BadgeKind.FRENCH to Regex("(法语|法配)"),
        BadgeKind.NO_SUB to Regex("(无字幕|生肉)"),
        BadgeKind.EMBEDDED_SUB to Regex("(内嵌字幕|内封字幕)"),
        BadgeKind.HARD_SUB to Regex("(?<!内嵌)(?<!内封)硬字幕"),
        BadgeKind.FINISHED to Regex("(完结|全集)"),
        BadgeKind.UPDATING to Regex("(更新至|连载中)"),
        BadgeKind.REMUX to Regex("(?i)(原盘|remux|\\biso\\b)"),
        BadgeKind.WEB to Regex("(?i)(web[- ]?dl|webrip|\\bweb\\b)"),
        // 高帧率/位深/IMAX/平台：只认明写规格，不从分辨率猜。
        BadgeKind.HFR to Regex("(?i)(60\\s*fps|60帧|120\\s*fps|120帧|高帧率|\\bhfr\\b)"),
        BadgeKind.BIT10 to Regex("(?i)(10\\s*-?\\s*bit|10位)"),
        BadgeKind.IMAX to Regex("(?i)\\bimax\\b"),
        // 版本/状态：站源备注明写才认，不从片名猜剧情属性。
        BadgeKind.PREVIEW to Regex("(预告片|先导预告)"),
        BadgeKind.EARLY to Regex("(抢先版|抢先观看)"),
        BadgeKind.CAM to Regex("(?i)(枪版|hdtc|\\btc版|\\bts版|\\bcam\\b)"),
        BadgeKind.UNCUT to Regex("(未删减|无删减)"),
        BadgeKind.DIRECTORS_CUT to Regex("(导演剪辑|导剪版)"),
        BadgeKind.EXTENDED to Regex("加长版"),
        BadgeKind.RESTORED to Regex("(修复版|重制版)"),
        BadgeKind.THREE_D to Regex("(?i)((?<![0-9a-z])3d(?![0-9a-z])|三维版)"),
        BadgeKind.EXCLUSIVE to Regex("独家"),
        BadgeKind.PREMIERE to Regex("首播"),
        BadgeKind.SHORT_DRAMA to Regex("(微短剧|短剧)"),
    )

    // 台湾分级：明写级名，或「分级 12+」式年龄标；不从片名数字猜。
    private val ratingTw = Regex(
        "(普遍级|保护级|辅导12级|辅导15级|辅导级|限制级)" +
            "|分级\\s*[:：]?\\s*(0\\+|6\\+|12\\+|15\\+|18\\+)")
    // 美国分级：PG-13/NC-17/TV-* 本身即分级标；G/PG/R 须带分级/Rated 前缀防误认。
    private val ratingUs = Regex(
        "(?i)(NC-17|PG-13|TV-MA|TV-14|TV-PG|TV-Y7|TV-G)" +
            "|(?:分级|rated)\\s*[:：]?\\s*(PG|R|G)\\b")

    /** 从任意文本识别全部徽章（规格+评级），经设置过滤排序后返回。 */
    fun detect(
        vararg texts: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): List<MediaBadge> {
        val joined = texts.joinToString(" ")
        if (joined.isBlank()) return emptyList()
        val found = mutableListOf<MediaBadge>()
        rules.forEach { (kind, regex) ->
            if (regex.containsMatchIn(joined)) found += MediaBadge(kind, kind.title)
        }
        ratingTw.find(joined)?.let { m ->
            val label = m.groupValues[1].ifBlank { m.groupValues[2] }
            if (label.isNotBlank()) found += MediaBadge(BadgeKind.RATING_TW, label)
        }
        ratingUs.find(joined)?.let { m ->
            val label = m.groupValues[1].ifBlank { m.groupValues[2] }.uppercase()
            if (label.isNotBlank()) found += MediaBadge(BadgeKind.RATING_US, label)
        }
        return settings.normalized().arrange(found)
    }

    /**
     * 文案列便捷入口：默认全显不截断；limit 仅供确需限枚的调用方，
     * 负数返回空。受徽章设置（分组/单枚/置顶/多组）约束。
     */
    fun of(vararg texts: String, limit: Int = Int.MAX_VALUE): List<String> {
        if (limit <= 0) return emptyList()
        return detect(*texts).map { it.label }.take(limit)
    }

    /** 评分数解析：0/空/非数字/越界视为无分，不编造。 */
    fun parseScore(raw: String): Double? {
        val value = raw.trim().toDoubleOrNull() ?: return null
        return value.takeIf { it > 0.0 && it <= 10.0 }
    }

    fun formatScore(value: Double): String =
        String.format(Locale.US, "%.1f", value)

    /**
     * 评分徽章：provider 决定种类与前缀（tmdb→TMDB、douban→豆瓣、
     * 其余→站内评分），分数真实才出；开关关了返回 null 真隐藏。
     */
    fun scoreBadge(
        provider: String, rawScore: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val score = parseScore(rawScore) ?: return null
        val (kind, prefix) = when (provider.lowercase()) {
            "tmdb" -> BadgeKind.TMDB_SCORE to "TMDB"
            "douban" -> BadgeKind.DOUBAN_SCORE to "豆瓣"
            else -> BadgeKind.SITE_SCORE to "评分"
        }
        if (!settings.normalized().isKindEnabled(kind)) return null
        return MediaBadge(kind, "$prefix ${formatScore(score)}")
    }

    /**
     * 产地徽章：只认 vod_area 字段原样首段（中国大陆/美国…），
     * 空/未知不显，不从片名猜产地。
     */
    fun originBadge(
        area: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val first = area.split('/', '、', ',', '，', ' ')
            .map { it.trim() }.firstOrNull { it.isNotBlank() } ?: return null
        if (first.length > 8 || first in setOf("未知", "其他", "其它")) return null
        if (!settings.normalized().isKindEnabled(BadgeKind.ORIGIN)) return null
        return MediaBadge(BadgeKind.ORIGIN, first)
    }

    /** 平台徽章（多平台）：只认明写的平台名，写了几个显几个（同平台去重）。 */
    fun platformBadges(
        vararg texts: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): List<MediaBadge> {
        if (!settings.normalized().isKindEnabled(BadgeKind.PLATFORM)) return emptyList()
        val joined = texts.joinToString(" ")
        if (joined.isBlank()) return emptyList()
        return listOf(
            Regex("优酷|youku", RegexOption.IGNORE_CASE) to "优酷",
            Regex("腾讯视频") to "腾讯视频",
            Regex("爱奇艺|iqiyi", RegexOption.IGNORE_CASE) to "爱奇艺",
            Regex("芒果\\s*tv|芒果tv", RegexOption.IGNORE_CASE) to "芒果TV",
            Regex("哔哩哔哩|bilibili|\\bb站", RegexOption.IGNORE_CASE) to "哔哩哔哩",
            Regex("(?i)netflix") to "Netflix",
            Regex("(?i)disney\\s*\\+") to "Disney+",
            Regex("(?i)hbo\\s*max") to "Max",
            Regex("(?i)\\bhbo\\b(?!\\s*max)") to "HBO",
            Regex("(?i)apple\\s*tv\\s*\\+") to "Apple TV+",
            Regex("(?i)prime\\s*video") to "Prime Video",
            Regex("(?i)\\byoutube\\b") to "YouTube",
            Regex("(?i)\\bhulu\\b") to "Hulu",
            Regex("(?i)paramount\\s*\\+") to "Paramount+",
            Regex("(?i)\\bpeacock\\b") to "Peacock",
        ).filter { it.first.containsMatchIn(joined) }
            .map { MediaBadge(BadgeKind.PLATFORM, it.second) }
    }

    /** 平台徽章（单枚兼容入口）：多平台时取首枚。 */
    fun platformBadge(
        vararg texts: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? = platformBadges(*texts, settings = settings).firstOrNull()

    /** 年份徽章：只认 vod_year 明写的四位年份（1900–2099）。 */
    fun yearBadge(
        year: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val y = Regex("(19|20)\\d{2}").find(year)?.value ?: return null
        if (!settings.normalized().isKindEnabled(BadgeKind.YEAR)) return null
        return MediaBadge(BadgeKind.YEAR, y)
    }

    /** 时长徽章：只认 vod_duration 明写的分钟/时分，不猜。 */
    fun durationBadge(
        duration: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val raw = duration.trim()
        val label = when {
            Regex("^\\d{1,3}\\s*(分钟|min)$", RegexOption.IGNORE_CASE)
                .matches(raw) ->
                raw.replace(Regex("(?i)\\s*(分钟|min)$"), "") + "分钟"
            Regex("^\\d+\\s*小时(\\d+\\s*分?)?$").matches(raw) ->
                raw.replace(" ", "")
            Regex("^\\d{1,2}:\\d{2}(:\\d{2})?$").matches(raw) -> {
                val parts = raw.split(":").map { it.toInt() }
                val mins = if (parts.size == 3) parts[0] * 60 + parts[1]
                    else parts[0]
                if (mins in 1..600) mins.toString() + "分钟" else return null
            }
            Regex("^\\d{1,3}$").matches(raw) &&
                (raw.toIntOrNull() ?: 0) in 1..600 -> raw + "分钟"
            else -> return null
        }
        if (!settings.normalized().isKindEnabled(BadgeKind.DURATION)) return null
        return MediaBadge(BadgeKind.DURATION, label)
    }

    /** 类型徽章：只认 vod_class 首段（如 剧情/动作），空/未知不显。 */
    fun genreBadge(
        genre: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val first = genre.split('/', '、', ',', '，', ' ', '|')
            .map { it.trim() }.firstOrNull { it.isNotBlank() } ?: return null
        if (first.length > 6 || first in setOf("未知", "其他", "其它")) return null
        if (!settings.normalized().isKindEnabled(BadgeKind.GENRE)) return null
        return MediaBadge(BadgeKind.GENRE, first)
    }

    /** 集数徽章：只认备注明写的更新至X集/全X集/第X集。 */
    fun episodeBadge(
        remarks: String,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): MediaBadge? {
        val label = listOf(
            Regex("更新至第?\\s*\\d+\\s*[集话]"), Regex("全\\s*\\d+\\s*[集话]"),
            Regex("第\\s*\\d+\\s*[集话]"),
        ).firstNotNullOfOrNull { it.find(remarks)?.value?.replace(" ", "") }
            ?: return null
        if (!settings.normalized().isKindEnabled(BadgeKind.EPISODES)) return null
        return MediaBadge(BadgeKind.EPISODES, label)
    }

    /**
     * 一部片的全部徽章：豆瓣分+站内分（都有都显，不互相顶替）+
     * 片名/备注/线路/语言文本规格与评级 + 产地 + 集数，全经设置
     * 过滤排序。集数已明写时去掉含糊的「更新中」，「完结」保留。
     * TMDB 分不在 Vod 字段里（推荐/详情走 scoreBadge("tmdb",…)），不编造。
     */
    fun forVod(
        vod: Vod,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): List<MediaBadge> {
        val s = settings.normalized()
        val all = mutableListOf<MediaBadge>()
        scoreBadge("douban", vod.vodDoubanScore, s)?.let { all += it }
        scoreBadge("site", vod.vodScore, s)?.let { all += it }
        all += detect(vod.vodName, vod.vodRemarks, vod.vodPlayFrom,
            vod.vodLang, vod.vodClass, vod.typeName, settings = s)
        originBadge(vod.vodArea, s)?.let { all += it }
        yearBadge(vod.vodYear, s)?.let { all += it }
        durationBadge(vod.vodDuration, s)?.let { all += it }
        genreBadge(vod.vodClass, s)?.let { all += it }
        all += platformBadges(vod.vodName, vod.vodRemarks, vod.vodPlayFrom,
            vod.vodClass, vod.typeName, settings = s)
        val episode = episodeBadge(vod.vodRemarks, s)
        if (episode != null) {
            all.removeAll { it.kind == BadgeKind.UPDATING }
            all += episode
        }
        return s.arrange(all)
    }

    /** 多个来源同一部片的徽章并集（搜索聚合卡）：同种类留首枚，全显。 */
    fun union(
        badgeLists: List<List<MediaBadge>>,
        settings: BadgeSettings = BadgeSettingsState.current,
    ): List<MediaBadge> = settings.normalized()
        .arrange(badgeLists.flatten())
}
