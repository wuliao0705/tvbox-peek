package dev.yingzhou.app.ui.upgrade20261224

import java.util.Locale

/**
 * 无元数据兜底规则（总案第三节）。
 * 站点数据支撑完整基础布局，元数据逐项增强：缺哪项收起哪项，不留空位占位；
 * 评分带来源与量纲、双源不融合；无封面用标题版卡；不编社交数据。
 */

/** 可逐项增强/收起的元数据项。 */
enum class MetaItem { RATING_TMDB, RATING_DOUBAN, CAST, STILLS, SYNOPSIS, COVER, YEAR, GENRE }

/** 各元数据项是否真实存在（来自站点或可信匹配的元数据）。 */
data class MetadataPresence(
    val tmdbRating: Boolean = false,
    val doubanRating: Boolean = false,
    val cast: Boolean = false,
    val stills: Boolean = false,
    val synopsis: Boolean = false,
    val cover: Boolean = false,
    val year: Boolean = false,
    val genre: Boolean = false,
)

object MetadataFallback {

    /** 固定展示顺序：评分在前，其后演员/剧照/简介/封面/年份/类型。 */
    private val displayOrder: List<Pair<MetaItem, (MetadataPresence) -> Boolean>> = listOf(
        MetaItem.RATING_TMDB to { it.tmdbRating },
        MetaItem.RATING_DOUBAN to { it.doubanRating },
        MetaItem.CAST to { it.cast },
        MetaItem.STILLS to { it.stills },
        MetaItem.SYNOPSIS to { it.synopsis },
        MetaItem.COVER to { it.cover },
        MetaItem.YEAR to { it.year },
        MetaItem.GENRE to { it.genre },
    )

    /** 只返回真实存在的项（按固定顺序）；缺失项直接收起，不产生占位。 */
    fun visibleItems(presence: MetadataPresence): List<MetaItem> =
        displayOrder.filter { (_, present) -> present(presence) }.map { it.first }

    /** 缺失项列表（调试/验收用）：这些项在界面上必须完全收起。 */
    fun collapsedItems(presence: MetadataPresence): List<MetaItem> =
        displayOrder.filter { (_, present) -> !present(presence) }.map { it.first }

    /** 缺失项是否预留空间：永远 false（不留空位、不摆空评分栏）。 */
    fun reservesSpaceForMissing(item: MetaItem): Boolean = false

    /** 是否展示评分栏：至少一源有真实评分才展示整栏。 */
    fun showsRatingBar(presence: MetadataPresence): Boolean =
        presence.tmdbRating || presence.doubanRating

    // ---- 评分：带来源与量纲，双源不融合不平均 ----

    enum class RatingSource(val label: String, val scaleMax: Double) {
        TMDB("TMDB", 10.0),
        DOUBAN("豆瓣", 10.0),
    }

    /**
     * 单源评分徽标。displayText 形如「TMDB 8.4/10」「豆瓣 8.7/10」，
     * 来源与量纲始终可见，去色亦可认。
     */
    data class RatingBadge(
        val source: RatingSource,
        val value: Double,
        val scaleMax: Double,
        val displayText: String,
    )

    private fun badge(source: RatingSource, value: Double?): RatingBadge? {
        if (value == null || value.isNaN() || value <= 0.0 || value > source.scaleMax) return null
        val text = String.format(Locale.US, "%s %.1f/%s", source.label, value, formatScale(source.scaleMax))
        return RatingBadge(source, value, source.scaleMax, text)
    }

    private fun formatScale(scaleMax: Double): String =
        if (scaleMax == scaleMax.toInt().toDouble()) scaleMax.toInt().toString() else scaleMax.toString()

    /**
     * 生成评分徽标列表：每源独立一条，绝不融合/平均成一个分数。
     * 无效值（null、NaN、<=0、超量纲）直接丢弃，该源收起。
     */
    fun ratingBadges(tmdb: Double?, douban: Double?): List<RatingBadge> =
        listOfNotNull(badge(RatingSource.TMDB, tmdb), badge(RatingSource.DOUBAN, douban))

    // ---- 封面兜底：差/无封面用标题版卡 ----

    enum class CoverKind { SOURCE_COVER, METADATA_POSTER, TITLE_CARD }

    /**
     * 封面选择：源封面质量可用优先用源封面；源封面差/缺失但有可信海报用海报；
     * 两者皆无用标题版卡（标题排版加来源标识），不用模糊拉伸图充数。
     */
    fun coverKind(
        hasSourceCover: Boolean,
        sourceCoverQualityOk: Boolean,
        hasTrustedPoster: Boolean,
    ): CoverKind = when {
        hasSourceCover && sourceCoverQualityOk -> CoverKind.SOURCE_COVER
        hasTrustedPoster -> CoverKind.METADATA_POSTER
        else -> CoverKind.TITLE_CARD
    }

    /** 标题版卡规格：标题排版 + 来源标识。 */
    data class TitleCardSpec(
        val title: String,
        val sourceLabel: String,
        val showSourceBadge: Boolean = true,
    )

    /** 标题为空时退到来源名，再空退到占位符，不编造片名。 */
    fun titleCard(title: String, sourceLabel: String): TitleCardSpec {
        val t = title.trim().ifBlank { sourceLabel.trim() }.ifBlank { "—" }
        return TitleCardSpec(title = t, sourceLabel = sourceLabel.trim())
    }

    // ---- 匹配可信度：身份不清不自动挂图/评分/演员 ----

    /**
     * 元数据匹配证据。null 表示该维度无数据可比（不判死，但也不算通过）。
     */
    data class MatchEvidence(
        val titleMatch: Boolean,
        val yearMatch: Boolean? = null,
        val typeMatch: Boolean? = null,
        val seasonMatch: Boolean? = null,
    )

    /**
     * 可信判定：标题必须对上；年份/类型/季任一明确对不上即不可信；
     * 且年份、类型至少一项明确对上（只有标题像不足以挂图评分）。
     */
    fun metadataTrusted(evidence: MatchEvidence): Boolean {
        if (!evidence.titleMatch) return false
        if (evidence.yearMatch == false) return false
        if (evidence.typeMatch == false) return false
        if (evidence.seasonMatch == false) return false
        return evidence.yearMatch == true || evidence.typeMatch == true
    }

    // ---- 社交数据：只用真实数据 ----

    /** 是否允许展示点赞/评论/热度/播放量/在线人数：无真实来源一律不展示、不编造。 */
    fun visibleSocialStats(hasRealSourceData: Boolean): List<String> =
        if (hasRealSourceData) listOf("likes", "comments", "plays") else emptyList()
}
