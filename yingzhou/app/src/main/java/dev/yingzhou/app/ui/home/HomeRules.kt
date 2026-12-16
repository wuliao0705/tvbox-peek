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
            Regex("第\\s*\\d+\\s*集"), Regex("已完结|完结|全集"),
        )
        return patterns.firstNotNullOfOrNull { it.find(remark)?.value?.replace(" ", "") }.orEmpty()
    }

    /** 海报徽章：评分（真实）+ 画质规格（文本明确）+ 集数，最多 3 个。 */
    fun posterBadges(vod: Vod, limit: Int = 3): List<String> {
        val badges = mutableListOf<String>()
        heroScore(vod)?.let { badges += "★ ${formatScore(it)}" }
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
}

/** 首页板块：typeId 为空表示派生分组（无「全部」入口）。 */
data class HomeSection(val typeId: String, val title: String, val items: List<Vod>)
