package dev.yingzhou.app.subscription.rule

import dev.yingzhou.app.data.Vod
import org.jsoup.Jsoup
import org.jsoup.nodes.Element

/**
 * 字段省略时的有限启发式（XBPQ「省略即猜」的本地近似，不承诺与原 jar 等覆盖）。
 * freeok 样本只写分类url+副标题+线路/详情字段，列表与选集全靠引擎猜，
 * 没有这一层这类规则会识别成功但列表为空。猜测只认结构信号：
 * 带图/标题的详情链接、成组出现的集数链接；猜不到返回空，由回退 jar 兜底。
 */
object RuleHeuristics {

    private fun usableHref(href: String): Boolean {
        val value = href.trim()
        return value.isNotEmpty() && !value.startsWith("#") &&
            !value.startsWith("javascript:", true) && !value.startsWith("mailto:", true)
    }

    private fun imageOf(anchor: Element): String {
        val img = anchor.selectFirst("img") ?: anchor.parent()?.selectFirst("img")
        return img?.let {
            it.attr("data-original").ifBlank { it.attr("data-src") }
                .ifBlank { it.attr("src") }
        }.orEmpty()
    }

    private fun titleOf(anchor: Element): String {
        val fromAttr = anchor.attr("title").trim()
        if (fromAttr.isNotBlank()) return fromAttr
        val imgAlt = anchor.selectFirst("img")?.attr("alt")?.trim().orEmpty()
        if (imgAlt.isNotBlank()) return imgAlt
        val heading = anchor.selectFirst("h1,h2,h3,h4,h5,.title,.name")?.text()?.trim().orEmpty()
        if (heading.isNotBlank()) return heading
        return anchor.text().trim()
    }

    /** 列表猜测：带海报或标题属性、指向详情页的链接，按 href 去重。 */
    fun guessList(html: String, baseUrl: String, remarksExpr: String = ""): List<Vod> {
        val doc = Jsoup.parse(html, baseUrl)
        val seen = mutableSetOf<String>()
        val items = mutableListOf<Vod>()
        for (anchor in doc.select("a[href]")) {
            val href = anchor.attr("href")
            if (!usableHref(href)) continue
            val absolute = resolveRuleUrl(baseUrl, href)
            if (absolute.isEmpty() || !seen.add(absolute)) continue
            val pic = imageOf(anchor)
            val title = titleOf(anchor)
            // 导航/页脚链接通常无图且标题短；详情卡至少有图或明确 title。
            val hasCardSignal = pic.isNotBlank() || anchor.hasAttr("title")
            if (!hasCardSignal || title.isBlank() || title.length > 80) continue
            if (absolute == baseUrl || absolute == originOf(baseUrl) + "/") continue
            val remarks = if (remarksExpr.isNotBlank()) {
                cleanText(XbpqCut.cut(anchor.outerHtml(), remarksExpr))
            } else {
                anchor.parent()?.selectFirst(".pic-text,.module-item-note,.remarks,.note")
                    ?.text()?.trim().orEmpty()
            }
            items += Vod(
                vodId = absolute,
                vodName = cleanText(title),
                vodPic = if (pic.isBlank()) "" else resolveRuleUrl(baseUrl, pic),
                vodRemarks = remarks,
            )
            if (items.size >= 120) break
        }
        return items
    }

    private val episodeText = Regex(
        "^(第\\s*[0-9零一二三四五六七八九十百]+\\s*[集话期]|EP?\\s*\\d+|\\d{1,4}|正片|全集|预告|花絮|HD|BD|4K|1080P|720P)$",
        RegexOption.IGNORE_CASE,
    )

    private fun isEpisodeLink(anchor: Element): Boolean {
        val href = anchor.attr("href")
        if (!usableHref(href)) return false
        val text = anchor.text().trim()
        if (episodeText.matches(text)) return true
        val lower = href.lowercase()
        return ("play" in lower || "vodplay" in lower) && text.length in 1..20
    }

    /**
     * 选集猜测：找成组出现的集数链接容器（ul/ol/div），
     * 按容器分组、去掉被父容器包含的重复组，组内按文档序。
     */
    fun guessEpisodeGroups(html: String, baseUrl: String): List<List<Pair<String, String>>> {
        val doc = Jsoup.parse(html, baseUrl)
        data class Group(val element: Element, val episodes: List<Pair<String, String>>)
        val groups = mutableListOf<Group>()
        for (container in doc.select("ul, ol, div")) {
            val links = container.select("> li > a[href], > a[href]")
                .filter { isEpisodeLink(it) }
            if (links.size < 1) continue
            // 容器里混杂大量非集数链接时多半是导航，不算选集组。
            val allLinks = container.select("> li > a[href], > a[href]").size
            if (allLinks > links.size * 2 + 2) continue
            val episodes = links.map { anchor ->
                cleanEpisodeName(anchor.text().ifBlank { anchor.attr("title") }) to
                    resolveRuleUrl(baseUrl, anchor.attr("href"))
            }.filter { it.second.isNotEmpty() }.distinctBy { it.second }
            if (episodes.isNotEmpty()) groups += Group(container, episodes)
        }
        // 去掉子容器组（父组已包含同一批链接）与完全重复组。
        val kept = mutableListOf<Group>()
        for (group in groups.sortedByDescending { it.episodes.size }) {
            val duplicate = kept.any { existing ->
                existing.episodes.map { it.second }.toSet() ==
                    group.episodes.map { it.second }.toSet()
            }
            if (!duplicate) kept += group
            if (kept.size >= 12) break
        }
        return kept.map { it.episodes }
    }
}
