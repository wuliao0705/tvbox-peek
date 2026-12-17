package dev.yingzhou.app.recommendation

import dev.yingzhou.app.data.Vod
import java.util.Locale

/**
 * 影视详情补齐层（豆瓣样式详情页的数据面）。
 *
 * 数据优先级：站点 vod 数据优先展示，豆瓣公开接口按「标题 + 年份 + 季」严格匹配后
 * 补评分 / 演员 / 剧照 / 短评 / 预告，TMDB（用户配置 token 时）补 backdrop / 预告。
 * 匹配不到或网络失败时只剩站点数据，绝不编造评分、评论或图片。
 * 本文件只含纯模型与纯函数，可在 JVM 单测中直接验证合并与匹配逻辑。
 */

data class RatingInfo(
    /** 来源标注，如「豆瓣」「TMDB」「站点」。 */
    val source: String,
    /** 10 分制分数；<=0 表示无有效分数。 */
    val score: Double,
    /** 评分人数；0 表示未知。 */
    val count: Int = 0,
)

data class CastMember(
    val name: String, val role: String = "", val photo: String = "",
    /** TMDB 人物 id（>0 时可点开人物详情页）；豆瓣/站点演员为 0。 */
    val personId: Int = 0,
)

/** TMDB 季信息（详情子页「第 N 季」分区）；episodeCount 为该季集数。 */
data class TmdbSeasonInfo(
    val seasonNumber: Int, val name: String = "", val episodeCount: Int = 0,
    val poster: String = "", val overview: String = "", val airDate: String = "",
)

/** TMDB 单集信息（季集卡：剧照 + E 编号 + 标题 + 简介）。 */
data class TmdbEpisodeInfo(
    val episodeNumber: Int, val name: String = "", val still: String = "",
    val overview: String = "", val airDate: String = "", val runtime: Int = 0,
    val voteAverage: Double = 0.0,
)

/** 演员相关作品（TMDB combined_credits；点作品转站源搜索找可播条目）。 */
data class PersonWork(
    val title: String, val year: String = "", val poster: String = "",
    val character: String = "", val mediaType: String = "",
    val rating: Double = 0.0, val popularity: Double = 0.0,
)

/** TMDB 人物详情（点演职头像进入：领域/性别/生卒/出生地/别名/简介/相册/相关作品）。 */
data class TmdbPersonDetail(
    val id: Int, val name: String, val profile: String = "",
    val knownForDepartment: String = "", val genderLabel: String = "",
    val birthday: String = "", val deathday: String = "", val placeOfBirth: String = "",
    val alsoKnownAs: List<String> = emptyList(), val biography: String = "",
    val photos: List<String> = emptyList(),
    val works: List<PersonWork> = emptyList(),
)

data class StillImage(val thumb: String, val full: String, val caption: String = "")

data class TrailerInfo(
    val title: String,
    val cover: String = "",
    /** 可直接打开的地址：豆瓣为 mp4 直链，TMDB 为 YouTube 观看页。 */
    val url: String,
    val runtime: String = "",
    val source: String = "",
)

/** 豆瓣长评（影评）：标题 + 摘要/正文 + 有用数，入口可跳豆瓣原文。 */
data class ReviewInfo(
    val title: String,
    val author: String,
    val avatar: String = "",
    val stars: Int = 0,
    val summary: String = "",
    val time: String = "",
    val votes: Int = 0,
    val url: String = "",
)

data class CommentInfo(
    val author: String,
    val avatar: String = "",
    /** 0..5 星；0 表示该短评未打分。 */
    val stars: Int = 0,
    val text: String,
    val time: String = "",
    val votes: Int = 0,
)

/** 豆瓣 / TMDB 任一外部来源解析出的详情片段；字段为空表示该来源没有此项。 */
data class ExternalDetail(
    val source: String,
    val title: String = "",
    val originalTitle: String = "",
    val year: String = "",
    val poster: String = "",
    val backdrop: String = "",
    val overview: String = "",
    val genres: List<String> = emptyList(),
    val countries: List<String> = emptyList(),
    val duration: String = "",
    val directors: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val rating: RatingInfo? = null,
    val stills: List<StillImage> = emptyList(),
    val trailers: List<TrailerInfo> = emptyList(),
    val comments: List<CommentInfo> = emptyList(),
    val reviews: List<ReviewInfo> = emptyList(),
    /** 豆瓣短评总数（接口 total，未知 0）；豆瓣条目 id/type 供长评入口。 */
    val commentTotal: Int = 0,
    val doubanId: String = "",
    val doubanType: String = "",
    val related: List<DiscoverTitle> = emptyList(),
    /** TMDB 条目身份（详情子页按 id 拉季集/人物）；非 TMDB 来源为 0/空。 */
    val tmdbId: Int = 0,
    val tmdbMediaType: String = "",
    val tagline: String = "",
    val seasons: List<TmdbSeasonInfo> = emptyList(),
    /** 主创团队（导演/编剧/制片等 crew，与 cast 分开呈现）。 */
    val crew: List<CastMember> = emptyList(),
)

/** 合并后的详情展示模型。所有列表为空即隐藏对应分区。 */
data class EnrichedTitleDetail(
    val backdrop: String = "",
    val poster: String = "",
    val year: String = "",
    val area: String = "",
    val genres: List<String> = emptyList(),
    val duration: String = "",
    val directors: List<String> = emptyList(),
    val cast: List<CastMember> = emptyList(),
    val overview: String = "",
    val ratings: List<RatingInfo> = emptyList(),
    val stills: List<StillImage> = emptyList(),
    val trailers: List<TrailerInfo> = emptyList(),
    val comments: List<CommentInfo> = emptyList(),
    val reviews: List<ReviewInfo> = emptyList(),
    val commentTotal: Int = 0,
    val doubanId: String = "",
    val doubanType: String = "",
    val related: List<DiscoverTitle> = emptyList(),
    /** 实际命中的外部来源，如 ["豆瓣", "TMDB"]；空表示只有站点数据。 */
    val matchedSources: List<String> = emptyList(),
    /** TMDB 详情子页所需身份与分区数据；tmdbId=0 表示未匹配到 TMDB。 */
    val tmdbId: Int = 0,
    val tmdbMediaType: String = "",
    val tmdbTitle: String = "",
    val tmdbOriginalTitle: String = "",
    val tmdbTagline: String = "",
    val tmdbOverview: String = "",
    val tmdbSeasons: List<TmdbSeasonInfo> = emptyList(),
    val tmdbCast: List<CastMember> = emptyList(),
    val tmdbCrew: List<CastMember> = emptyList(),
)

/** 豆瓣搜索候选（search/movie 同时返回电影与剧集，target_type 区分）。 */
data class DoubanCandidate(
    val id: String,
    val type: String, // movie / tv
    val title: String,
    val year: String = "",
)

object TitleDetailRules {

    private val seasonPattern = Regex("""第\s*([0-9一二三四五六七八九十]+)\s*季""")
    private val seasonEnPattern = Regex("""(?i)\bseason\s*(\d+)\b|\bs(\d{1,2})(?:e\d+)?\b""")
    private val trailingNoise = Regex(
        """(?i)[\s·・:：\-—_]*(\(?(19|20)\d{2}\)?|4k|1080p|720p|hd|bd|web-?dl|国语|粤语|中字|高清|完整版|未删减版?|导演剪辑版?)\s*$"""
    )

    private val chineseNumbers = mapOf(
        '一' to 1, '二' to 2, '三' to 3, '四' to 4, '五' to 5,
        '六' to 6, '七' to 7, '八' to 8, '九' to 9, '十' to 10,
    )

    /** 归一化标题用于精确匹配：小写、去空白与标点、统一全角。 */
    fun normalizeTitle(raw: String): String = raw
        .lowercase(Locale.ROOT)
        .map { ch -> if (ch in '！'..'～') (ch.code - 0xFEE0).toChar() else ch }
        .filter { it.isLetterOrDigit() }
        .joinToString("")

    /** 从标题提取季号；无季信息返回 null。 */
    fun seasonOf(title: String): Int? {
        seasonPattern.find(title)?.groupValues?.get(1)?.let { value ->
            value.toIntOrNull()?.let { return it }
            if (value.length == 1) chineseNumbers[value[0]]?.let { return it }
            if (value.startsWith("十")) return 10 + (value.getOrNull(1)?.let { chineseNumbers[it] } ?: 0)
            if (value.endsWith("十")) return (chineseNumbers[value[0]] ?: 1) * 10
        }
        seasonEnPattern.find(title)?.let { match ->
            (match.groupValues[1].ifBlank { match.groupValues[2] }).toIntOrNull()?.let { return it }
        }
        return null
    }

    /** 去掉季后缀与画质/年份等站点噪声，得到可搜索、可比较的主标题。 */
    fun baseTitle(raw: String): String {
        var title = raw.trim()
        title = seasonPattern.replace(title, " ")
        title = seasonEnPattern.replace(title, " ")
        repeat(3) { title = trailingNoise.replace(title.trim(), "").trim() }
        return title.trim(' ', '·', '・', ':', '：', '-', '—', '_')
    }

    /** 站点年份可能是「2024」「2024-2025」「2024年」；取首个四位年份。 */
    fun yearOf(raw: String): Int? = Regex("""(19|20)\d{2}""").find(raw)?.value?.toIntOrNull()

    /**
     * 在豆瓣候选中挑唯一可信匹配；不确定就返回 null（只显示站点数据）。
     * 规则：主标题归一化后必须完全相等；季号双方都有时必须一致，站点无季号时
     * 优先无季号/第一季候选；年份双方都有时相差超过 1 年淘汰（首播与站点标注常差 1 年）。
     */
    fun pickDoubanMatch(
        candidates: List<DoubanCandidate>,
        siteTitle: String,
        siteYear: String,
        preferTv: Boolean? = null,
    ): DoubanCandidate? {
        val base = normalizeTitle(baseTitle(siteTitle))
        if (base.isBlank()) return null
        val siteSeason = seasonOf(siteTitle)
        val siteYearInt = yearOf(siteYear)
        val scored = candidates.mapNotNull { candidate ->
            if (normalizeTitle(baseTitle(candidate.title)) != base) return@mapNotNull null
            val candidateSeason = seasonOf(candidate.title)
            if (siteSeason != null && candidateSeason != null && siteSeason != candidateSeason) {
                return@mapNotNull null
            }
            // 站点写了第 N 季而候选无季号：只有 N==1 时才可能指同一条目。
            if (siteSeason != null && siteSeason > 1 && candidateSeason == null) return@mapNotNull null
            val candidateYear = yearOf(candidate.year)
            if (siteYearInt != null && candidateYear != null &&
                kotlin.math.abs(siteYearInt - candidateYear) > 1
            ) return@mapNotNull null
            var score = 0
            if (siteYearInt != null && candidateYear == siteYearInt) score += 4
            if (siteSeason != null && candidateSeason == siteSeason) score += 4
            if (siteSeason == null && (candidateSeason == null || candidateSeason == 1)) score += 2
            if (preferTv != null && (candidate.type == "tv") == preferTv) score += 1
            candidate to score
        }
        if (scored.isEmpty()) return null
        val best = scored.maxOf { it.second }
        val winners = scored.filter { it.second == best }.map { it.first }
        // 同分多条且指向不同条目时不猜，宁可只显示站点数据。
        return winners.distinctBy { it.id }.singleOrNull()
    }

    /** 站点 typeName 推断剧集/电影倾向；判断不出返回 null（不参与加权）。 */
    fun preferTv(typeName: String, remarks: String = ""): Boolean? {
        val text = typeName + remarks
        return when {
            listOf("电影", "影片").any { it in text } -> false
            listOf("剧", "综艺", "动漫", "动画", "番").any { it in text } -> true
            else -> null
        }
    }

    /** 站点演员/导演串拆名：兼容 / 、 , ， | 与空格分隔，去重保序。 */
    fun splitNames(raw: String): List<String> = raw
        .split('/', '、', ',', '，', '|', '·')
        .map { it.trim() }
        .filter { it.isNotBlank() && it != "未知" && it != "暂无" }
        .distinct()

    /** 解析站点分数字符串；0、空、非数字、越界都视为无分。 */
    fun parseScore(raw: String): Double? {
        val value = raw.trim().toDoubleOrNull() ?: return null
        return value.takeIf { it > 0.0 && it <= 10.0 }
    }

    /**
     * 合并站点 vod 与外部详情（豆瓣优先于 TMDB 补文字资料，backdrop 优先 TMDB 真大图）。
     * 站点已有字段不被外部覆盖（海报、年份、地区、简介、演员、导演以站点为准），
     * 外部只补空缺与站点没有的分区（评分人数、剧照、预告、短评、演员头像/角色）。
     */
    fun merge(vod: Vod, douban: ExternalDetail?, tmdb: ExternalDetail?): EnrichedTitleDetail {
        val externals = listOfNotNull(douban, tmdb)
        val siteCast = splitNames(vod.vodActor).map { CastMember(it) }
        val externalCast = externals.firstOrNull { it.cast.isNotEmpty() }?.cast.orEmpty()
        // 站点演员名单与外部同名时借用其头像/角色；外部有完整演员表时直接用外部表。
        val cast = when {
            externalCast.isNotEmpty() -> externalCast
            siteCast.isNotEmpty() -> siteCast
            else -> emptyList()
        }
        val ratings = buildList {
            douban?.rating?.let { add(it) }
            tmdb?.rating?.let { add(it) }
            if (isEmpty()) {
                parseScore(vod.vodDoubanScore)?.let { add(RatingInfo("豆瓣", it)) }
                    ?: parseScore(vod.vodScore)?.let { add(RatingInfo("站点", it)) }
            }
        }
        return EnrichedTitleDetail(
            backdrop = tmdb?.backdrop?.takeIf { it.isNotBlank() }
                ?: vod.vodBackdrop.takeIf { it.isNotBlank() }
                ?: douban?.backdrop.orEmpty(),
            poster = vod.vodPic.ifBlank { externals.firstOrNull { it.poster.isNotBlank() }?.poster.orEmpty() },
            year = vod.vodYear.ifBlank { externals.firstOrNull { it.year.isNotBlank() }?.year.orEmpty() },
            area = vod.vodArea.ifBlank {
                externals.firstOrNull { it.countries.isNotEmpty() }?.countries?.joinToString(" / ").orEmpty()
            },
            genres = splitNames(vod.vodClass).ifEmpty {
                externals.firstOrNull { it.genres.isNotEmpty() }?.genres.orEmpty()
            },
            duration = vod.vodDuration.ifBlank {
                externals.firstOrNull { it.duration.isNotBlank() }?.duration.orEmpty()
            },
            directors = splitNames(vod.vodDirector).ifEmpty {
                externals.firstOrNull { it.directors.isNotEmpty() }?.directors.orEmpty()
            },
            cast = cast,
            overview = vod.vodContent.ifBlank {
                externals.firstOrNull { it.overview.isNotBlank() }?.overview.orEmpty()
            },
            ratings = ratings,
            stills = externals.firstOrNull { it.stills.isNotEmpty() }?.stills.orEmpty(),
            trailers = externals.flatMap { it.trailers }.distinctBy { it.url },
            comments = douban?.comments.orEmpty(),
            reviews = douban?.reviews.orEmpty(),
            commentTotal = douban?.commentTotal ?: 0,
            doubanId = douban?.doubanId.orEmpty(),
            doubanType = douban?.doubanType.orEmpty(),
            related = tmdb?.related.orEmpty(),
            matchedSources = externals.map { it.source },
            tmdbId = tmdb?.tmdbId ?: 0,
            tmdbMediaType = tmdb?.tmdbMediaType.orEmpty(),
            tmdbTitle = tmdb?.title.orEmpty(),
            tmdbOriginalTitle = tmdb?.originalTitle.orEmpty(),
            tmdbTagline = tmdb?.tagline.orEmpty(),
            tmdbOverview = tmdb?.overview.orEmpty(),
            tmdbSeasons = tmdb?.seasons.orEmpty(),
            tmdbCast = tmdb?.cast.orEmpty(),
            tmdbCrew = tmdb?.crew.orEmpty(),
        )
    }

    /** TMDB 功能键状态：已匹配可进详情子页；未配置 token / 未匹配给出明确文案，键不消失。 */
    enum class TmdbEntryState { MATCHED, NOT_CONFIGURED, NOT_MATCHED, LOADING }

    /**
     * enriching=true 表示豆瓣/TMDB 补齐还在路上：此时 detail 只是站点
     * 合并版、tmdbId 必为 0，旧版直接报「未匹配」是误报（进页先闪
     * 未匹配、几秒后才补齐）。未配置不等待，直接 NOT_CONFIGURED。
     */
    fun tmdbEntryState(
        detail: EnrichedTitleDetail, tmdbConfigured: Boolean,
        enriching: Boolean = false,
    ): TmdbEntryState = when {
        detail.tmdbId > 0 -> TmdbEntryState.MATCHED
        !tmdbConfigured -> TmdbEntryState.NOT_CONFIGURED
        enriching -> TmdbEntryState.LOADING
        else -> TmdbEntryState.NOT_MATCHED
    }

    fun tmdbEntryLabel(state: TmdbEntryState, rating: Double?): String = when (state) {
        TmdbEntryState.MATCHED ->
            if (rating != null && rating > 0) "TMDB 详情 · ${String.format(Locale.ROOT, "%.1f", rating)}"
            else "TMDB 详情"
        TmdbEntryState.NOT_CONFIGURED -> "TMDB 详情 · 未配置"
        TmdbEntryState.NOT_MATCHED -> "TMDB 详情 · 未匹配"
        TmdbEntryState.LOADING -> "TMDB 详情 · 匹配中…"
    }

    /** 季标题：优先源名（非「第 N 季」空名时），否则「第 N 季」；特别篇 season 0 单独标注。 */
    fun seasonLabel(season: TmdbSeasonInfo): String = when {
        season.seasonNumber == 0 -> season.name.ifBlank { "特别篇" }
        season.name.isNotBlank() && !season.name.startsWith("Season", ignoreCase = true) -> season.name
        else -> "第 ${season.seasonNumber} 季"
    }

    /** 集编号标签：E03 形态（视频同款），>=100 不截断。 */
    fun episodeLabel(episodeNumber: Int): String =
        "E" + episodeNumber.coerceAtLeast(0).toString().padStart(2, '0')

    /**
     * 图片候选链：按优先级去空去重（大图→海报→站点图）。UI 逐个尝试，
     * 首选加载失败自动切下一候选，全失败才留占位——豆瓣/TMDB/站点图
     * 任一源挂掉都不再整块灰图。纯函数可单测。
     */
    fun imageCandidates(vararg urls: String): List<String> =
        urls.map { it.trim() }.filter { it.isNotBlank() }.distinct()

    /** TMDB 页空分区引导文案：未配置/未匹配/已匹配无数据三态分开说，不编造内容。 */
    fun tmdbEmptyHint(state: TmdbEntryState, section: String): String = when (state) {
        TmdbEntryState.NOT_CONFIGURED ->
            "配置 TMDB 后这里会显示$section。在「设置 · TMDB」填入 API Read Access Token 并打开集成即可。"
        TmdbEntryState.NOT_MATCHED ->
            "TMDB 未匹配到这部作品，暂无$section。可点「搜同名」换一条站源条目再试。"
        TmdbEntryState.MATCHED -> "TMDB 暂未提供$section。"
        TmdbEntryState.LOADING -> "正在匹配 TMDB 资料，$section" + "稍后自动补齐。"
    }

    /**
     * TMDB 候选年份是否可信。电影/第一季：与站点年份差 <=1。
     * 第 2 季以后站点年份是本季年份、TMDB first_air_date 是首季年份，
     * 只要求首播不晚于本季+1（旧版一律 ±1，后续季必然假阴性未匹配）。
     */
    fun tmdbYearOk(siteYear: Int?, candidateYear: Int?, siteSeason: Int?, media: String): Boolean {
        if (siteYear == null || candidateYear == null) return true
        return if (media == "tv" && (siteSeason ?: 1) > 1) candidateYear <= siteYear + 1
        else kotlin.math.abs(siteYear - candidateYear) <= 1
    }

    /**
     * TMDB 候选评分：-1 淘汰。标题必须精确相等（主标题归一化）；
     * 年份精确、媒体类型与站点倾向一致加分，避免 search/multi 首条
     * 同名异片（电影版 vs 剧版）抢先命中。
     */
    fun tmdbMatchScore(
        query: String, candidateTitles: List<String>, media: String,
        siteYear: Int?, candidateYear: Int?, siteSeason: Int?, preferTv: Boolean?,
    ): Int {
        if (media !in listOf("movie", "tv")) return -1
        val wanted = normalizeTitle(query)
        if (wanted.isBlank() || candidateTitles.none {
                it.isNotBlank() && normalizeTitle(baseTitle(it)) == wanted
            }) return -1
        if (!tmdbYearOk(siteYear, candidateYear, siteSeason, media)) return -1
        if (siteSeason != null && siteSeason > 1 && media != "tv") return -1
        var score = 0
        if (siteYear != null && candidateYear == siteYear) score += 4
        if (preferTv != null && (media == "tv") == preferTv) score += 2
        if (siteSeason != null && siteSeason > 1 && media == "tv") score += 2
        return score
    }

    /** 人物性别码（TMDB：0 未知/1 女性/2 男性/3 非二元）转中文，未知返回空不展示。 */
    fun genderLabel(code: Int): String = when (code) {
        1 -> "女性"; 2 -> "男性"; 3 -> "非二元"; else -> ""
    }
}
