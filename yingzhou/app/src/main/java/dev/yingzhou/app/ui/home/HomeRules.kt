package dev.yingzhou.app.ui.home

// 作者：无聊
import dev.yingzhou.app.data.LibraryStore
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
            Regex("第\\s*\\d+\\s*集"), Regex("已完结|完结|全集"),
        )
        return patterns.firstNotNullOfOrNull { it.find(remark)?.value?.replace(" ", "") }.orEmpty()
    }

    /** 海报徽章：评分（真实）+ 画质规格（文本明确）+ 集数，最多 3 个。 */
    fun posterBadges(vod: Vod, limit: Int = 3): List<String> {
        val badges = mutableListOf<String>()
        heroScore(vod)?.let { badges += "${formatScore(it)}分" }
        badges += MediaBadges.of(vod.vodName, vod.vodRemarks, vod.vodPlayFrom, limit = 2)
            .filter { it !in setOf("完结", "更新中") }
        episodeLabel(vod).takeIf { it.isNotBlank() }?.let { badges += it }
        return badges.distinct().take(limit)
    }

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

    /**
     * 继续观看取材（真实历史，不编进度）：只收当前站源下真正播过、
     * 还没看完的条目。
     *
     * - 只认当前 sourceId：首页点开走当前站源详情，异源历史的 vodId
     *   在当前源可能不存在或串成另一部片，宁可不显也不播错；
     *   全部历史在历史页按源打开，不受影响。
     * - isMetadataOnly（只打开过详情没播过）与 positionMs<=0 不算
     *   继续观看；时长已知且进度 ≥95% 视为看完，不再占首屏。
     * - 同片多条按最近更新去重，最多 [max] 部，按更新时间倒序。
     */
    fun continueWatching(
        history: List<LibraryStore.HistoryEntry>,
        currentSourceId: String,
        max: Int = 12,
    ): List<LibraryStore.HistoryEntry> {
        if (currentSourceId.isBlank() || max <= 0) return emptyList()
        val seen = mutableSetOf<String>()
        return history.asSequence()
            .filter { it.sourceId == currentSourceId }
            .filter { it.vodId.isNotBlank() && !it.isMetadataOnly && it.positionMs > 0 }
            .filter { it.durationMs <= 0 || it.positionMs < it.durationMs * 95 / 100 }
            .sortedByDescending { it.updatedAt }
            .filter { seen.add(it.vodId) }
            .take(max)
            .toList()
    }

    /** 继续观看进度比例 0..1；时长未知返回 0（UI 据此不画假进度条）。 */
    fun continueProgress(entry: LibraryStore.HistoryEntry): Float {
        if (entry.durationMs <= 0 || entry.positionMs <= 0) return 0f
        return (entry.positionMs.toFloat() / entry.durationMs.toFloat()).coerceIn(0f, 1f)
    }

    /** 继续观看副标：集名优先，其次备注，都没有返回空串隐藏。 */
    fun continueSubtitle(entry: LibraryStore.HistoryEntry): String =
        entry.episodeName.trim().ifBlank { entry.vodRemarks.trim() }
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
