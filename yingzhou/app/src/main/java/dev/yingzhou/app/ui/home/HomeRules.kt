package dev.yingzhou.app.ui.home

// 作者：无聊
import dev.yingzhou.app.data.MediaBadges
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import java.util.Locale

/**
 * 首页展示规则（纯逻辑，可单测）：只呈现站点真实字段。
 * 没有评分就不留占位、不编造 IMDb/豆瓣分；画质徽章只识别文本里明确写出的规格。
 */
object HomeRules {

    /** 解析站点分数字符串；0、空、非数字、越界都视为无分。 */
    fun parseScore(raw: String): Double? {
        val value = raw.trim().toDoubleOrNull() ?: return null
        return value.takeIf { it > 0.0 && it <= 10.0 }
    }

    fun formatScore(value: Double): String = String.format(Locale.US, "%.1f", value)

    /** Hero 主评分：站点分优先（vod_score），缺失时用豆瓣分；都没有返回 null。 */
    fun heroScore(vod: Vod): Double? = parseScore(vod.vodScore) ?: parseScore(vod.vodDoubanScore)

    /** 豆瓣徽章文案：仅当站点给了 vod_douban_score 才显示。 */
    fun doubanBadge(vod: Vod): String? = parseScore(vod.vodDoubanScore)?.let { "豆瓣 ${formatScore(it)}" }

    /** Hero 元信息行：年份 / 地区 / 类型（vod_class 优先于 type_name），去重保序。 */
    fun heroMeta(vod: Vod): List<String> {
        val genre = vod.vodClass.ifBlank { vod.typeName }
        return listOf(vod.vodYear, vod.vodArea, genre, vod.vodDuration)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
    }

    /** 简介纯文本：去 HTML 标签、折叠空白；空则返回空串，UI 据此隐藏。 */
    fun overview(vod: Vod): String = vod.vodContent
        .replace(Regex("<[^>]*>"), " ")
        .replace(Regex("&nbsp;|&amp;|&lt;|&gt;|&quot;"), " ")
        .replace(Regex("\\s+"), " ").trim()

    /** 集数/更新状态：只取备注里明确的「更新至X集/全X集/完结」等片段。 */
    fun episodeLabel(vod: Vod): String {
        val remark = vod.vodRemarks.trim()
        if (remark.isBlank()) return ""
        val patterns = listOf(
            Regex("更新至第?\\s*\\d+\\s*集"), Regex("全\\s*\\d+\\s*集"),
            Regex("第\\s*\\d+\\s*集"), Regex("已完结|完结|全集"), Regex("正片"),
        )
        return patterns.firstNotNullOfOrNull { it.find(remark)?.value?.replace(" ", "") }.orEmpty()
    }

    /**
     * 海报徽章全显：豆瓣/站内评分+分辨率/HDR/编码/音频/字幕/产地/
     * 评级/集数状态，真实识别到的全部返回，受徽章设置开关/置顶约束。
     */
    fun posterBadges(vod: Vod, limit: Int = Int.MAX_VALUE): List<String> {
        if (limit <= 0) return emptyList()
        return MediaBadges.forVod(vod).map { it.label }.take(limit)
    }

    /**
     * 主视觉徽章全显（哥哥 2026-12-26 参考图口径）：分级/豆瓣·站内
     * 评分/画质/编码/音频/语言/产地/集数状态，真实识别到多少显多少，
     * 不截断、不编造；TMDB 分不在 Vod 字段里，有真实来源才由调用方并入。
     */
    fun heroBadges(vod: Vod): List<String> = posterBadges(vod)

    /** 主视觉状态行：集数状态 + 年份 + 类型，真实有才显，去重保序。 */
    fun heroStatusLine(vod: Vod): String {
        val genre = vod.vodClass.ifBlank { vod.typeName }
        return listOf(episodeLabel(vod), vod.vodYear, genre)
            .map { it.trim() }.filter { it.isNotBlank() }.distinct()
            .joinToString("  ·  ")
    }

    /**
     * 主视觉文字层级（对齐参考视频感觉，左下排布）：片名大字
     * 38sp 起、长片名逐档收小防溢出，状态 13sp、简介 14sp/21sp。
     * 三种主视觉共用，主题 fontScale 只做 ±10% 微调。
     */
    fun heroTitleSp(name: String, fontScale: Float = 1f, compact: Boolean = false): Float {
        val len = name.trim().length
        val base = when {
            len <= 8 -> 38f
            len <= 12 -> 30f
            len <= 18 -> 26f
            else -> 23f
        } - if (compact) 6f else 0f
        val scale = if (fontScale.isFinite()) fontScale.coerceIn(.9f, 1.1f) else 1f
        return (base * scale).coerceIn(20f, 38f)
    }
    const val HERO_STATUS_SP = 13f
    const val HERO_SYNOPSIS_SP = 14f
    const val HERO_SYNOPSIS_LINE_SP = 21f

    /** 主视觉简介：只用清洗后的真实 vod_content，占位词/灌水标题隐藏。 */
    fun heroSynopsis(vod: Vod): String =
        CardSynopsisRules.overviewSynopsis(vod.vodContent, vod.vodName)

    /** 站点胶囊副标：从站点名/分组文本识别明确画质（如 4K），没有则用分组名。 */
    fun siteCapsuleMeta(siteName: String, group: String): String {
        val quality = MediaBadges.of(siteName, group, limit = 1)
            .firstOrNull { it in setOf("4K", "1080P", "720P", "HDR") }
        return quality ?: group.trim()
    }

    /** 板块标题：分类名原样使用；空名回退「精选」。 */
    fun sectionTitle(category: VodClass): String = category.typeName.trim().ifBlank { "精选" }

    /**
     * 预览/无网络时的板块分组：按 typeName 分组（每组至少 3 部），
     * 华语地区单独成「华语热门」置于最前。真实首页优先用分类接口数据。
     */
    fun deriveSections(list: List<Vod>, maxSections: Int = 4): List<HomeSection> {
        if (list.isEmpty()) return emptyList()
        val sections = mutableListOf<HomeSection>()
        val chineseAreas = listOf("中国", "大陆", "香港", "台湾", "华语", "国产")
        val chinese = list.filter { vod -> chineseAreas.any { it in vod.vodArea } }
        if (chinese.size >= 3) sections += HomeSection("", "华语热门", chinese.take(12))
        list.groupBy { it.typeName.trim() }
            .filterKeys { it.isNotBlank() }
            .entries.sortedByDescending { it.value.size }
            .forEach { (name, items) ->
                if (sections.size >= maxSections) return@forEach
                if (items.size >= 3 && sections.none { it.title == name }) {
                    sections += HomeSection("", name, items.take(12))
                }
            }
        return sections.take(maxSections)
    }

    /** Hero 轮播取材：优先有横版大图/海报且有简介或评分的，最多 6 部，保序去重。 */
    fun heroItems(list: List<Vod>, max: Int = 6): List<Vod> {
        val seen = mutableSetOf<String>()
        val ranked = list.filter { seen.add(it.vodId.ifBlank { it.vodName }) }
            .sortedByDescending { vod ->
                (if (vod.vodBackdrop.isNotBlank()) 4 else 0) +
                    (if (vod.vodPic.isNotBlank()) 2 else 0) +
                    (if (heroScore(vod) != null) 1 else 0) +
                    (if (overview(vod).isNotBlank()) 1 else 0)
            }
        // 保持站点原有顺序中的相对次序只做轻量重排：有图优先，其余按原序。
        val withArt = ranked.filter { it.vodBackdrop.isNotBlank() || it.vodPic.isNotBlank() }
        // Artwork first, then fill remaining slots in ranked order.
        return (withArt + ranked.filter { it !in withArt }).take(max)
    }

    /** 货架卡形：同一首页内轮换，避免每架都是同一种海报卡。 */
    enum class RailVariant { POSTER, LANDSCAPE, RANK }

    /**
     * 按货架序号轮换卡形（海报 → 横卡 → 榜单大数字 → 海报…）。
     * 纯按位置决定，不看数据：同一架在数据刷新前后卡形不变，
     * 用户滑回去找片时形态稳定；负数序号按海报处理。
     */
    fun railVariant(index: Int): RailVariant = when {
        index < 0 -> RailVariant.POSTER
        index % 3 == 1 -> RailVariant.LANDSCAPE
        index % 3 == 2 -> RailVariant.RANK
        else -> RailVariant.POSTER
    }

}

/** 首页板块：typeId 为空表示派生分组（无「全部」入口）。 */
data class HomeSection(val typeId: String, val title: String, val items: List<Vod>)


/** 分类分页守卫状态：连续无新增页数 + 已见页指纹（有界，只留最近若干页）。 */
data class CategoryPageGuard(
    val stallStreak: Int = 0,
    val pageSignatures: List<String> = emptyList(),
)

/** 一次续页的裁决：真正新增条目、是否还许翻下一页、更新后的守卫。 */
data class CategoryPageAppend(
    val additions: List<Vod>,
    val hasMore: Boolean,
    val guard: CategoryPageGuard,
)

/**
 * 分类分页不空转（纯逻辑）：站点不响应翻页时自行收住。
 * - 空页 / 整页都是已见 id（重复页）：无新增，连续 [MAX_STALL] 页即停
 *   （留一页余地：个别源中间页为空、后面仍有内容）；
 * - 整页指纹与已见某页完全相同（标题/备注/年份同序），即使 id 被
 *   站点换新也判重复页，新增条目不入列，避免同屏刷重复卡；
 * - 有真新增即清零连击；源声明无下一页时无条件停。
 * 指纹不含 id 与封面（这两者最易被站点每请求改写），含备注与年份，
 * 同名不同季/不同更新状态的整页不会被误判为重复。
 */
object CategoryPaging {
    const val MAX_STALL = 2
    const val MAX_SIGNATURES = 64

    fun signature(list: List<Vod>): String =
        list.joinToString(separator = "\u0001") { vod ->
            listOf(vod.vodName, vod.vodRemarks, vod.vodYear)
                .joinToString(separator = "\u0002") { field ->
                    val value = field.trim().lowercase()
                    "${value.length}:$value"
                }
        }

    /** 首屏播种：记下第一页指纹，续页回第一页内容时能识别；首屏空页计一次停滞。 */
    fun firstPageGuard(list: List<Vod>): CategoryPageGuard = CategoryPageGuard(
        stallStreak = if (list.isEmpty()) 1 else 0,
        pageSignatures = if (list.isEmpty()) emptyList() else listOf(signature(list)),
    )

    fun append(
        previous: List<Vod>,
        incoming: List<Vod>,
        declaredHasNext: Boolean,
        guard: CategoryPageGuard,
    ): CategoryPageAppend {
        val incomingSignature = if (incoming.isEmpty()) "" else signature(incoming)
        val repeatedPage = incomingSignature.isNotEmpty() &&
            incomingSignature in guard.pageSignatures
        val additions = if (repeatedPage) emptyList() else {
            val known = previous.map { it.vodId }.toHashSet()
            incoming.filter { known.add(it.vodId) }
        }
        val stall = if (additions.isEmpty()) guard.stallStreak + 1 else 0
        val signatures = when {
            incomingSignature.isEmpty() || repeatedPage -> guard.pageSignatures
            else -> (guard.pageSignatures + incomingSignature).takeLast(MAX_SIGNATURES)
        }
        return CategoryPageAppend(
            additions = additions,
            hasMore = declaredHasNext && stall < MAX_STALL,
            guard = CategoryPageGuard(stallStreak = stall, pageSignatures = signatures),
        )
    }
}
