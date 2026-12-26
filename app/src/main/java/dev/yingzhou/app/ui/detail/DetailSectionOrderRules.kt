package dev.yingzhou.app.ui.detail

import dev.yingzhou.app.recommendation.CommentInfo
import dev.yingzhou.app.recommendation.RatingInfo
import dev.yingzhou.app.recommendation.ReviewInfo

// 作者：无聊
/**
 * 播放预览施工59 路A：详情页分区顺序与徽章行纯规则（可单测）。
 *
 * 哥哥已点头的预览（播放界面预览-20261224）定版顺序，详情正文严格：
 * 选集 → 演职员 → TMDB 剧照 → 视频预告 → 猜你喜欢 → 豆瓣评论。
 * 无真实数据整段隐藏（不摆空壳、不编造），隐藏后其余段相对顺序不变；
 * 短剧/直播/音乐等跳过外部元数据的类目，外部四段（剧照/预告/推荐/
 * 评论）与评分徽章整段不显，选集与站源演职员照常（真实数据不藏）。
 * 徽章分工：豆瓣金（实心金）/ TMDB 玻璃 / 规格玻璃 / 状态蓝，
 * 只认真实字段：评分无效、规格没明写、状态没写，一律不摆。
 */

/** 详情正文分区（枚举声明序即定版展示序，勿重排）。 */
internal enum class DetailSection {
    EPISODES, CAST, STILLS, TRAILERS, RELATED, COMMENTS,
}

internal object DetailSectionOrderRules {

    /** 定版顺序全集；UI 按此渲染，测试锁定不被随手改序。 */
    val CANONICAL_ORDER: List<DetailSection> = DetailSection.entries.toList()

    /**
     * 按真实数据可用性过滤后的可见分区，恒为 [CANONICAL_ORDER] 子序列。
     *
     * @param hasCast 清洗后演职员非空（站源/豆瓣/TMDB 任一真实名单）
     * @param externalAllowed 类目允许外部元数据（短剧/直播/音乐为 false）
     * @param stillCount / trailerCount / relatedCount / commentCount
     *   对应真实条数（评论含长评），0 即整段隐藏
     */
    fun visibleSections(
        hasCast: Boolean,
        externalAllowed: Boolean,
        stillCount: Int,
        trailerCount: Int,
        relatedCount: Int,
        commentCount: Int,
        commentsResolved: Boolean = false,
    ): List<DetailSection> = CANONICAL_ORDER.filter { section ->
        when (section) {
            // 无线路也保留首位：UI 在此位渲染「暂无可播集」空态，
            // 不让下方分区顶到选集位置冒充首段。
            DetailSection.EPISODES -> true
            DetailSection.CAST -> hasCast
            DetailSection.STILLS -> externalAllowed && stillCount > 0
            DetailSection.TRAILERS -> externalAllowed && trailerCount > 0
            DetailSection.RELATED -> externalAllowed && relatedCount > 0
            // 豆瓣评论：有评论照显；补齐已完成仍无评论也保留末段
            // 明说未匹配/暂无（哥哥 2026-12-26），不整段消失。
            DetailSection.COMMENTS -> externalAllowed &&
                (commentCount > 0 || commentsResolved)
        }
    }
}

/** 详情徽章行组装（豆瓣金 / TMDB 玻璃 / 规格玻璃 / 状态蓝）。 */
internal object DetailBadgeRules {

    private val updatedTo = Regex("""更新至\s*0*(\d{1,4})\s*[集期话]""")
    private val totalEpisodes = Regex("""全\s*0*(\d{1,4})\s*[集期话]""")

    /**
     * 全部规格徽章（一项一枚）：分辨率/HDR·杜比视界/编码/音频/
     * 字幕/评级，只认明写 token（见 [BadgeTokenRules]）。
     */
    fun specLabels(sources: List<String>): List<String> =
        BadgeTokenRules.specLabels(sources)

    /** 规格合并文案（状态判定等旧口径用）；没明写返回 null。 */
    fun specLabel(sources: List<String>): String? =
        specLabels(sources).takeIf { it.isNotEmpty() }?.joinToString(" ")

    /**
     * 状态徽章文案：只认备注明写的状态。
     * 「更新至12集」→「连载中 · 更新至12集」；「全40集/已完结」→
     * 「已完结 · 全40集」或「已完结」；短备注（如「独家」）原样；
     * 备注为空/纯规格/过长返回 null，绝不凭集数编「连载中」。
     */
    fun statusLabel(remarks: String): String? {
        val clean = cleanDetailMeta(remarks)
        if (clean.isBlank()) return null
        updatedTo.find(clean)?.groupValues?.getOrNull(1)?.toIntOrNull()
            ?.takeIf { it > 0 }?.let { return "连载中 · 更新至${it}集" }
        val total = totalEpisodes.find(clean)?.groupValues?.getOrNull(1)
            ?.toIntOrNull()?.takeIf { it > 0 }
        if (clean.contains("完结") || clean.contains("全集")) {
            return if (total != null) "已完结 · 全${total}集" else "已完结"
        }
        if (total != null && clean.length <= 12) return "全${total}集"
        if (clean.contains("连载") || clean.contains("更新")) {
            return clean.takeIf { it.length <= 12 }
        }
        // 短备注状态（如「独家」「抢先」）原样上蓝徽章；纯规格备注
        // 已由规格徽章承载，不重复；长备注不塞徽章。
        if (clean.length in 1..6 && specLabel(listOf(clean)) == null) {
            return clean
        }
        return null
    }

    /**
     * 徽章行（哥哥口径：真实识别到的都显示）：全部评分来源
     * （豆瓣金 → TMDB 玻璃 → 站点/其他玻璃，各标来源不混分）
     * → 产地 → 规格逐枚（分辨率/HDR/编码/音频/字幕/评级）
     * → 状态蓝。评分只在 [externalAllowed] 时上行且只认有效分
     * （同源去重见 [detailRatingBadges]）；产地/规格/状态是站源
     * 真实字段，跳过类目也照显。无数据整枚消失，不写「暂无」。
     */
    fun build(
        ratings: List<RatingInfo>,
        qualitySources: List<String>,
        remarks: String,
        externalAllowed: Boolean,
        area: String = "",
        certification: String = "",
    ): List<HeaderBadge> {
        val badges = mutableListOf<HeaderBadge>()
        if (externalAllowed) {
            val valid = detailRatingBadges(ratings)
            // 九门式：平台徽章多点，平台名色块+分数，各标来源。
            fun rank(source: String): Int = when {
                source.equals("TMDB", ignoreCase = true) -> 0
                source == "豆瓣" -> 1
                source.equals("IMDb", ignoreCase = true) -> 2
                source == "烂番茄" -> 3
                source.equals("Metacritic", ignoreCase = true) -> 4
                source == "站点" -> 6
                else -> 5
            }
            fun kind(source: String): HeaderBadgeKind = when {
                source.equals("TMDB", ignoreCase = true) -> HeaderBadgeKind.PLATFORM_TMDB
                source == "豆瓣" -> HeaderBadgeKind.PLATFORM_DOUBAN
                source.equals("IMDb", ignoreCase = true) -> HeaderBadgeKind.PLATFORM_IMDB
                source == "烂番茄" -> HeaderBadgeKind.PLATFORM_RT
                source.equals("Metacritic", ignoreCase = true) -> HeaderBadgeKind.PLATFORM_META
                else -> HeaderBadgeKind.GLASS
            }
            valid.sortedBy { rank(it.source) }.forEach { rating ->
                badges += HeaderBadge(
                    "${rating.source} ${detailRatingText(rating.score)}",
                    kind(rating.source),
                    isRating = true)
            }
            // 分级徽章（如 12+ / 輔12級）：TMDB 真分级才显。
            cleanDetailMeta(certification).takeIf { it.isNotBlank() }?.let {
                badges += HeaderBadge(it, HeaderBadgeKind.GOLD)
            }
        }
        BadgeTokenRules.areaLabel(area)?.let {
            badges += HeaderBadge(it, HeaderBadgeKind.GLASS)
        }
        specLabels(qualitySources).forEach { label ->
            badges += HeaderBadge(label, HeaderBadgeKind.GLASS)
        }
        statusLabel(remarks)?.let {
            badges += HeaderBadge(it, HeaderBadgeKind.STATUS_BLUE)
        }
        return badges.distinctBy { it.label }
    }
}

/** 豆瓣评论空态文案：加载中 / 已匹配暂无 / 未匹配，三态分清不编造。 */
internal object DoubanCommentRules {
    fun emptyHint(doubanId: String, enriching: Boolean): String = when {
        enriching -> "豆瓣评论加载中，匹配后显示热门短评、长评与评分。"
        doubanId.isNotBlank() ->
            "已匹配豆瓣条目，但暂无短评/长评。"
        else -> "未匹配到豆瓣条目，暂无豆瓣短评/长评与评分。"
    }

    /** 短评排序：0 热门（接口原序）/ 1 最新 / 2 高赞（有用数）。 */
    fun sortComments(comments: List<CommentInfo>, mode: Int): List<CommentInfo> = when (mode) {
        1 -> comments.sortedByDescending { it.time }
        2 -> comments.sortedWith(
            compareByDescending<CommentInfo> { it.votes }.thenByDescending { it.time })
        else -> comments
    }

    /** 长评排序：0 热门（有用数）/ 1 最新。 */
    fun sortReviews(reviews: List<ReviewInfo>, mode: Int): List<ReviewInfo> = when (mode) {
        1 -> reviews.sortedByDescending { it.time }
        else -> reviews.sortedWith(
            compareByDescending<ReviewInfo> { it.votes }.thenByDescending { it.time })
    }

    /**
     * 星级分布百分比（5→1）：接口真分布优先；没有就用已抓短评样本
     * 统计（调用方须标注「样本」），样本无星级返回空不摆假条。
     */
    fun distributionPercents(
        rating: RatingInfo?, comments: List<CommentInfo>,
    ): Pair<List<Double>, Boolean> {
        val real = rating?.starDistribution.orEmpty()
        if (real.size == 5 && real.sum() > 0) return real to true
        val counts = (5 downTo 1).map { star -> comments.count { it.stars == star } }
        val total = counts.sum()
        if (total == 0) return emptyList<Double>() to false
        return counts.map { it * 100.0 / total } to false
    }

    /**
     * 相对时间：yyyy-MM-dd[ HH:mm] → 今天/昨天/N天前/N个月前/N年前；
     * 解析不了原样返回日期部分，空串返回空。today 同格式注入可单测。
     */
    fun relativeTime(raw: String, today: String): String {
        val date = raw.trim().take(10)
        if (date.length < 10) return date
        fun days(d: String): Long? {
            val parts = d.split("-").map { it.toIntOrNull() ?: return null }
            if (parts.size != 3) return null
            // 民用日期转天数（Howard Hinnant 算法），不依赖时区。
            var y = parts[0]; val m = parts[1]; val day = parts[2]
            if (m <= 2) y -= 1
            val era = Math.floorDiv(y, 400)
            val yoe = y - era * 400
            val mp = (m + 9) % 12
            val doy = (153 * mp + 2) / 5 + day - 1
            val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
            return era.toLong() * 146097 + doe
        }
        val a = days(date) ?: return date
        val b = days(today.trim().take(10)) ?: return date
        return when (val diff = b - a) {
            in Long.MIN_VALUE..0 -> "今天"
            1L -> "昨天"
            in 2..30 -> "${diff}天前"
            in 31..364 -> "${diff / 30}个月前"
            else -> "${diff / 365}年前"
        }
    }
}
