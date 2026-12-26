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
    /** 星级分布百分比（5 星→1 星，0..100）；空表示来源未给，不编造。 */
    val starDistribution: List<Double> = emptyList(),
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
    /** 饰演角色或职务（导演/编剧等），同作多身份合并为「A / B」。 */
    val character: String = "", val mediaType: String = "",
    val rating: Double = 0.0, val popularity: Double = 0.0,
    /** TMDB 条目 id（去重主键；0 表示来源未给）。 */
    val id: Int = 0,
    /** TMDB 评分人数（同热度时排序参考；0 表示未知）。 */
    val voteCount: Int = 0,
)

/** TMDB /3/search/person 候选（豆瓣/站点演员无 personId 时按姓名解析）。 */
data class TmdbPersonCandidate(
    val id: Int, val name: String, val profile: String = "",
    val knownForDepartment: String = "", val popularity: Double = 0.0,
    /** known_for 代表作标题（中/原名），与当前作品重合是同名消歧的最强证据。 */
    val knownForTitles: List<String> = emptyList(),
)

/** 人物解析失败原因：未配置/已关闭/无匹配/同名难分/网络失败，UI 分开说、不编造作品。 */
enum class PersonLookupFailure { NOT_CONFIGURED, DISABLED, NO_MATCH, AMBIGUOUS, NETWORK }

/** 人物解析结果：Found 带真实 TMDB 人物与作品；Unavailable 只给诚实状态与重试/站源搜入口。 */
sealed class PersonLookupResult {
    data class Found(
        val person: TmdbPersonDetail,
        /** true 表示豆瓣/站点演员经姓名解析命中（UI 可标注来源）。 */
        val resolvedByName: Boolean = false,
    ) : PersonLookupResult()

    data class Unavailable(val reason: PersonLookupFailure) : PersonLookupResult()
}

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
    /** TMDB 关键词（append keywords，真数据才有）。 */
    val keywords: List<String> = emptyList(),
    /** TMDB 观看渠道（append watch/providers，按设置地区取 flatrate/rent/buy 名）。 */
    val watchProviders: List<String> = emptyList(),
    val watchRegion: String = "",
    /** 分级（movie release_dates / tv content_ratings，优先设置地区再 US）。 */
    val certification: String = "",
    /** 剧集下一集播出（next_episode_to_air，如「第2季第5集 · 2026-01-03」）。 */
    val nextEpisodeAir: String = "",
    /** TMDB 状态/播出平台（如「Returning Series · Netflix」原文拼接）。 */
    val statusText: String = "",
    val imdbId: String = "",
    /** 完整上映/首播日期 yyyy-MM-dd（TMDB 真字段，无则空）。 */
    val releaseDate: String = "",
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
    /** 豆瓣评分（含人数/分布），不受评分来源设置过滤，评论区汇总专用。 */
    val doubanRating: RatingInfo? = null,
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
    /** 豆瓣/TMDB 补齐进行中：评论空态先报加载中，不误报未匹配。 */
    val enriching: Boolean = false,
    val keywords: List<String> = emptyList(),
    val watchProviders: List<String> = emptyList(),
    val watchRegion: String = "",
    val certification: String = "",
    val nextEpisodeAir: String = "",
    val statusText: String = "",
    val imdbId: String = "",
    val releaseDate: String = "",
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

    /**
     * 站点文本明写的平台评分解析：IMDb/烂番茄/Metacritic/Bangumi
     * 后跟数字才认（如「IMDb 8.5」「烂番茄 92%」→9.2），
     * 没明写绝不编造。10 分制归一，% 除以 10。
     */
    fun explicitPlatformRatings(text: String): List<RatingInfo> {
        if (text.isBlank()) return emptyList()
        val specs = listOf(
            "IMDb" to Regex("""(?i)imdb\s*[:：]?\s*(\d+(?:\.\d+)?)\s*(%|/\s*10)?"""),
            "烂番茄" to Regex("""(?:烂番茄|rotten\s*tomatoes)\s*[:：]?\s*(\d+(?:\.\d+)?)\s*(%|/\s*10)?""", RegexOption.IGNORE_CASE),
            "Metacritic" to Regex("""(?i)metacritic\s*[:：]?\s*(\d+(?:\.\d+)?)\s*(%|/\s*100|/\s*10)?"""),
            "Bangumi" to Regex("""(?i)bangumi\s*[:：]?\s*(\d+(?:\.\d+)?)\s*(/\s*10)?"""),
        )
        return specs.mapNotNull { (source, regex) ->
            val m = regex.find(text) ?: return@mapNotNull null
            var score = m.groupValues[1].toDoubleOrNull() ?: return@mapNotNull null
            val suffix = m.groupValues.getOrNull(2).orEmpty()
            if (suffix.contains('%') || suffix.contains("100") || score > 10.0) score /= 10.0
            score.takeIf { it in 0.1..10.0 }?.let { RatingInfo(source, it) }
        }
    }

    fun merge(
        vod: Vod, douban: ExternalDetail?, tmdb: ExternalDetail?,
        ratingSource: RatingSource = RatingSource.BOTH,
        enhance: TmdbEnhanceToggles = TmdbEnhanceToggles(),
    ): EnrichedTitleDetail {
        val externals = listOfNotNull(douban, tmdb)
        val siteCast = splitNames(vod.vodActor).map { CastMember(it) }
        // 增强开关真生效（此前只落盘无人消费）：关演员回落站点名单，
        // 关海报/背景只用站点图，关剧照/预告整段隐藏。
        val externalCast = if (enhance.cast)
            externals.firstOrNull { it.cast.isNotEmpty() }?.cast.orEmpty() else emptyList()
        // 站点演员名单与外部同名时借用其头像/角色；外部有完整演员表时直接用外部表。
        val cast = when {
            externalCast.isNotEmpty() -> externalCast
            siteCast.isNotEmpty() -> siteCast
            else -> emptyList()
        }
        // 评分来源真生效：按设置选展示哪边，缺边回落另一边/站点，不编分。
        val siteRating = parseScore(vod.vodDoubanScore)?.let { RatingInfo("豆瓣", it) }
            ?: parseScore(vod.vodScore)?.let { RatingInfo("站点", it) }
        // 九门口径：评分平台徽章多点——真实有的都上（TMDB/豆瓣/站点
        // 分开标来源不混分）；站点文本里明写的 IMDb/烂番茄等平台分
        // 一并解析（只认明写数字，不编造）。
        val explicit = explicitPlatformRatings(
            listOf(vod.vodRemarks, vod.vodContent, vod.vodScore).joinToString(" "))
        val ratings = when (ratingSource) {
            RatingSource.BOTH -> (listOfNotNull(douban?.rating, tmdb?.rating) +
                listOfNotNull(parseScore(vod.vodScore)?.let { RatingInfo("站点", it) }) +
                explicit).distinctBy { it.source.lowercase() }
                .ifEmpty { listOfNotNull(siteRating) }
            RatingSource.DOUBAN_FIRST ->
                listOfNotNull(douban?.rating ?: tmdb?.rating ?: siteRating)
            RatingSource.TMDB_FIRST ->
                listOfNotNull(tmdb?.rating ?: douban?.rating ?: siteRating)
            RatingSource.SITE_ONLY -> listOfNotNull(
                parseScore(vod.vodScore)?.let { RatingInfo("站点", it) })
        }
        return EnrichedTitleDetail(
            backdrop = (if (enhance.backdrop)
                tmdb?.backdrop?.takeIf { it.isNotBlank() } else null)
                ?: vod.vodBackdrop.takeIf { it.isNotBlank() }
                ?: (if (enhance.backdrop) douban?.backdrop.orEmpty() else ""),
            poster = vod.vodPic.ifBlank {
                if (enhance.poster)
                    externals.firstOrNull { it.poster.isNotBlank() }?.poster.orEmpty()
                else ""
            },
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
            stills = if (enhance.stills)
                externals.firstOrNull { it.stills.isNotEmpty() }?.stills.orEmpty()
                else emptyList(),
            trailers = if (enhance.trailer)
                externals.flatMap { it.trailers }.distinctBy { it.url }
                else emptyList(),
            comments = douban?.comments.orEmpty(),
            reviews = douban?.reviews.orEmpty(),
            commentTotal = douban?.commentTotal ?: 0,
            doubanRating = douban?.rating,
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
            tmdbCast = if (enhance.cast) tmdb?.cast.orEmpty() else emptyList(),
            tmdbCrew = tmdb?.crew.orEmpty(),
            keywords = tmdb?.keywords.orEmpty(),
            watchProviders = tmdb?.watchProviders.orEmpty(),
            watchRegion = tmdb?.watchRegion.orEmpty(),
            certification = tmdb?.certification.orEmpty(),
            nextEpisodeAir = tmdb?.nextEpisodeAir.orEmpty(),
            statusText = tmdb?.statusText.orEmpty(),
            imdbId = tmdb?.imdbId.orEmpty(),
            releaseDate = tmdb?.releaseDate.orEmpty(),
        )
    }

    /** TMDB 功能键状态：已匹配可进详情子页；未配置 token / 未匹配给出明确文案，键不消失。 */
    enum class TmdbEntryState { MATCHED, NOT_CONFIGURED, NOT_MATCHED, LOADING }

    /**
     * enriching=true 表示豆瓣/TMDB 补齐还在路上：此时 detail 只是站点
     * 合并版、tmdbId 必为 0，旧版直接报「未匹配」是误报（进页先闪
     * 未匹配、几秒后才补齐）。未配置不等待，直接 NOT_CONFIGURED。
     */
    /**
     * 无 TMDB 条目的类目直接跳过自动匹配（短剧/漫剧/成人等）：
     * 匹配不到是常态，弹窗/等待只挡播放。手动匹配仍可从详情内发起。
     */
    fun shouldSkipTmdbMatch(typeName: String, vodClass: String, contentType: String, remarks: String): Boolean {
        val text = listOf(typeName, vodClass, contentType, remarks).joinToString(" ").lowercase()
        if (text.isBlank()) return false
        val keywords = listOf(
            "短剧", "漫剧", "真人短剧", "ai剧", "微短剧", "竖屏剧",
            "成人", "伦理", "福利", "涩", "18+", "av", "写真", "直播",
            "综艺直播", "体育直播", "音乐", "mv", "演唱会",
        )
        return keywords.any { it in text }
    }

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
        // 匹配失败/进行中不挂在入口上吓人：中性文案，手动匹配在详情内。
        TmdbEntryState.NOT_MATCHED -> "TMDB 详情"
        TmdbEntryState.LOADING -> "TMDB 详情"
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

    /** TMDB known_for_department 转中文；未知原样返回，空返回空。 */
    fun departmentLabel(raw: String): String = when (raw.trim()) {
        "" -> ""
        "Acting" -> "演员"
        "Directing" -> "导演"
        "Writing" -> "编剧"
        "Production" -> "制片"
        "Camera" -> "摄影"
        "Editing" -> "剪辑"
        "Sound" -> "音乐音效"
        "Art" -> "美术"
        "Costume & Make-Up" -> "服装化妆"
        "Visual Effects" -> "视觉特效"
        "Crew" -> "幕后"
        else -> raw.trim()
    }

    /** TMDB 职务名转中文（作品卡角色行）；角色名原样保留。 */
    fun jobLabel(raw: String): String = when (raw.trim()) {
        "Director" -> "导演"
        "Writer", "Screenplay", "Story" -> "编剧"
        "Creator" -> "主创"
        "Producer" -> "制片人"
        "Executive Producer" -> "执行制片"
        "Original Music Composer", "Music" -> "作曲"
        "Novel", "Book" -> "原著"
        "Characters" -> "角色原案"
        else -> raw.trim()
    }

    /** 标题是否指向同一作品：主标题归一化相等，或一方完整包含另一方（季/副标题差异）。 */
    fun sameWorkTitle(a: String, b: String): Boolean {
        val left = normalizeTitle(baseTitle(a))
        val right = normalizeTitle(baseTitle(b))
        if (left.isBlank() || right.isBlank()) return false
        return left == right ||
            (minOf(left.length, right.length) >= 3 && (left.contains(right) || right.contains(left)))
    }

    /**
     * search/person 候选评分：-1 淘汰（姓名毫不相干的模糊结果不冒充）。
     * 姓名精确相等是门槛分；known_for 与当前作品重合权重最高（同名消歧），
     * 其次有头像、代表作非空、知名度（封顶，防流量明星压过真身）。
     */
    fun personCandidateScore(
        candidate: TmdbPersonCandidate, queryName: String, currentTitle: String,
    ): Int {
        if (candidate.id <= 0 || candidate.name.isBlank()) return -1
        val wanted = normalizeTitle(queryName)
        val actual = normalizeTitle(candidate.name)
        if (wanted.isBlank() || actual.isBlank()) return -1
        var score = when {
            wanted == actual -> 60
            minOf(wanted.length, actual.length) >= 2 &&
                (wanted.contains(actual) || actual.contains(wanted)) -> 25
            else -> return -1
        }
        if (currentTitle.isNotBlank() &&
            candidate.knownForTitles.any { sameWorkTitle(it, currentTitle) }) score += 70
        if (candidate.profile.isNotBlank()) score += 12
        if (candidate.knownForTitles.isNotEmpty()) score += 6
        if (candidate.knownForDepartment in
            listOf("Acting", "Directing", "Writing")) score += 4
        score += (candidate.popularity.coerceIn(0.0, 100.0) / 5).toInt()
        return score
    }

    /** 候选按评分降序（同分知名度高者先）；淘汰项不入列。 */
    fun rankPersonCandidates(
        candidates: List<TmdbPersonCandidate>, queryName: String, currentTitle: String,
    ): List<Pair<TmdbPersonCandidate, Int>> = candidates
        .distinctBy { it.id }
        .map { it to personCandidateScore(it, queryName, currentTitle) }
        .filter { it.second >= 0 }
        .sortedWith(compareByDescending<Pair<TmdbPersonCandidate, Int>> { it.second }
            .thenByDescending { it.first.popularity })

    /**
     * 同名难分判定：前两名分差 <=6 且榜首没有 known_for 与当前作品重合的
     * 硬证据时不猜（调用方可用 combined_credits 二次核对或报 AMBIGUOUS）。
     */
    fun personPickAmbiguous(
        ranked: List<Pair<TmdbPersonCandidate, Int>>, currentTitle: String,
    ): Boolean {
        if (ranked.size < 2) return false
        val (top, topScore) = ranked[0]
        val secondScore = ranked[1].second
        val topHasHardEvidence = currentTitle.isNotBlank() &&
            top.knownForTitles.any { sameWorkTitle(it, currentTitle) }
        return !topHasHardEvidence && topScore - secondScore <= 6
    }

    /**
     * 作品归一：同作（TMDB id 优先，否则标题+年份+类型）合并角色/职务、
     * 补齐封面与年份、取最高评分/热度；按热度→评分人数→年份→评分排序，
     * 封顶 [limit]（默认 60，横滑+网格够用且不拖慢页面）。
     */
    fun normalizePersonWorks(works: List<PersonWork>, limit: Int = 120): List<PersonWork> {
        val merged = linkedMapOf<String, PersonWork>()
        for (work in works) {
            if (work.title.isBlank()) continue
            if (work.mediaType.isNotBlank() && work.mediaType !in listOf("movie", "tv")) continue
            val key = if (work.id > 0) "id:${work.mediaType}:${work.id}"
                else "t:${normalizeTitle(work.title)}|${work.year}|${work.mediaType}"
            val old = merged[key]
            merged[key] = if (old == null) work else old.copy(
                year = old.year.ifBlank { work.year },
                poster = old.poster.ifBlank { work.poster },
                character = (old.character.split(" / ") + work.character.split(" / "))
                    .map { it.trim() }.filter { it.isNotBlank() }.distinct()
                    .joinToString(" / "),
                rating = maxOf(old.rating, work.rating),
                popularity = maxOf(old.popularity, work.popularity),
                voteCount = maxOf(old.voteCount, work.voteCount),
            )
        }
        return merged.values
            .sortedWith(compareByDescending<PersonWork> { it.popularity }
                .thenByDescending { it.voteCount }
                .thenByDescending { it.year }
                .thenByDescending { it.rating })
            .take(limit.coerceIn(1, 120))
    }

    /** 作品页签筛选：0 全部 / 1 电影 / 2 剧集（类型未知只进全部）。 */
    fun worksForTab(works: List<PersonWork>, tab: Int): List<PersonWork> = when (tab) {
        1 -> works.filter { it.mediaType == "movie" }
        2 -> works.filter { it.mediaType == "tv" }
        else -> works
    }

    /** 作品卡元信息行：「2024 · 电影 · 8.1」；缺项自动省略。 */
    fun workMetaLabel(work: PersonWork): String = listOf(
        work.year,
        when (work.mediaType) { "tv" -> "剧集"; "movie" -> "电影"; else -> "" },
        if (work.rating > 0) String.format(Locale.ROOT, "%.1f", work.rating) else "",
    ).filter { it.isNotBlank() }.joinToString(" · ")

    /** 作品卡角色行：职务转中文、角色名原样，多身份逐段处理。 */
    fun workRoleLabel(work: PersonWork): String = work.character
        .split(" / ").map { jobLabel(it) }.filter { it.isNotBlank() }
        .distinct().joinToString(" / ")

    /** 生卒/年龄标签：today 为 yyyy-MM-dd（调用方传当天，纯函数可测）。 */
    fun lifespanLabel(birthday: String, deathday: String, today: String): String {
        fun parts(date: String): Triple<Int, Int, Int>? {
            val seg = date.trim().split("-")
            if (seg.size != 3) return null
            val y = seg[0].toIntOrNull() ?: return null
            val m = seg[1].toIntOrNull() ?: return null
            val d = seg[2].toIntOrNull() ?: return null
            return Triple(y, m, d)
        }
        val birth = parts(birthday) ?: return ""
        val end = parts(deathday) ?: parts(today) ?: return birthday.trim()
        var age = end.first - birth.first
        if (end.second < birth.second ||
            (end.second == birth.second && end.third < birth.third)) age--
        if (age < 0 || age > 130) return birthday.trim()
        return if (deathday.isNotBlank()) "享年 $age 岁" else "$age 岁"
    }

    /** 简介是否需要展开按钮（超过约 6 行）。 */
    fun biographyNeedsExpand(biography: String): Boolean = biography.trim().length > 220

    /** 人物解析失败的诚实文案（标题 to 说明）；不出现假作品承诺。 */
    fun personLookupHint(reason: PersonLookupFailure, name: String): Pair<String, String> =
        when (reason) {
            PersonLookupFailure.NOT_CONFIGURED -> "尚未配置 TMDB" to
                "「$name」来自豆瓣/站源，只有姓名与角色。配置 TMDB（设置 · TMDB 填入 API Read Access Token）后，这里会按姓名匹配人物并显示介绍与作品。"
            PersonLookupFailure.DISABLED -> "TMDB 集成已关闭" to
                "「$name」来自豆瓣/站源，只有姓名与角色。在「设置 · TMDB」打开集成后，这里会按姓名匹配人物并显示介绍与作品。"
            PersonLookupFailure.NO_MATCH -> "TMDB 未匹配到该人物" to
                "已按姓名在 TMDB 搜索，未找到可信的「$name」。不展示猜测的作品，可在站源里搜该演员找可播条目。"
            PersonLookupFailure.AMBIGUOUS -> "同名人物较多，无法确定" to
                "TMDB 有多位同名「$name」，且代表作与当前作品对不上，为避免张冠李戴不展示作品。可在站源里搜该演员。"
            PersonLookupFailure.NETWORK -> "人物资料加载失败" to
                "网络或 TMDB 接口暂时不可用，未能加载「$name」的介绍与作品。可重试，或先在站源里搜该演员。"
        }
}
