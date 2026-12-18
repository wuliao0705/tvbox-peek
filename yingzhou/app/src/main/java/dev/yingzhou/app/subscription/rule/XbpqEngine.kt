package dev.yingzhou.app.subscription.rule

import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.data.VodFilter
import org.json.JSONObject

/**
 * XBPQ 规则引擎（字符串截取方言）。ext 为内联 JSON 对象（或规则文件拉回的同形 JSON）。
 * 覆盖显式字段全链路 + 省略字段的有限启发式（RuleHeuristics）；
 * 猜不到/提取为空时抛人话 RuleException，由分发层回退 jar。
 */
class XbpqEngine(
    private val rule: JSONObject,
    private val configBaseUrl: String,
    private val fetch: RuleFetch,
) : RuleEngine {

    private fun field(name: String): String = rule.optString(name).trim()
    private fun flag(name: String): Boolean = field(name) == "1" || field(name).equals("true", true)

    private val categoryTemplate: String get() = field("分类url")
    private val homeUrl: String
        get() = field("主页url").takeIf { it.isNotBlank() }
            ?.let { resolveRuleUrl(configBaseUrl, it) }
            ?: originOf(resolveRuleUrl(configBaseUrl, categoryTemplate.substringBefore('{')))
    private val headers: Map<String, String>
        get() = parseRuleHeaders(field("头部集合").ifBlank { field("请求头") })

    /** 分类表：`电影$1#电视剧$2` 或海阔模式 `电影&电视剧` + 分类值 `1&2`。 */
    fun classes(): List<VodClass> {
        val names = field("分类")
        if (names.isBlank()) return emptyList()
        return if ('&' in names && '$' !in names) {
            val values = field("分类值").split('&')
            names.split('&').mapIndexed { index, name ->
                VodClass(values.getOrNull(index)?.trim().orEmpty().ifBlank { name.trim() }, name.trim())
            }.filter { it.typeName.isNotBlank() }
        } else {
            names.split('#').mapNotNull { item ->
                val parts = item.split('$', limit = 2)
                val name = parts[0].trim()
                if (name.isBlank()) null
                else VodClass(parts.getOrNull(1)?.trim().orEmpty().ifBlank { name }, name)
            }
        }
    }

    private fun filterOptions(nameField: String, valueField: String): List<FilterOption> {
        val names = field(nameField)
        if (names.isBlank()) return emptyList()
        val cleaned = XbpqCut.cut(names, names) // 容忍 [替换:…] 尾缀
        return if ('&' in cleaned && '$' !in cleaned) {
            val values = field(valueField).split('&')
            cleaned.split('&').mapIndexed { index, name ->
                FilterOption(name.trim(), values.getOrNull(index)?.trim().orEmpty())
            }
        } else {
            cleaned.split('#').map { item ->
                val parts = item.split('$', limit = 2)
                FilterOption(parts[0].trim(), parts.getOrNull(1)?.trim().orEmpty())
            }
        }.filter { it.name.isNotBlank() }
    }

    private fun filters(): List<VodFilter> {
        val template = categoryTemplate
        val result = mutableListOf<VodFilter>()
        if ("{class}" in template) filterOptions("剧情", "剧情值").takeIf { it.isNotEmpty() }
            ?.let { result += VodFilter("class", "剧情", it) }
        if ("{area}" in template) filterOptions("地区", "地区值").takeIf { it.isNotEmpty() }
            ?.let { result += VodFilter("area", "地区", it) }
        if ("{year}" in template) {
            val years = filterOptions("年份", "年份值")
            val options = years.ifEmpty {
                val range = field("年份").split('-').mapNotNull { it.trim().toIntOrNull() }
                if (range.size == 2) (range[1] downTo range[0]).map {
                    FilterOption(it.toString(), it.toString())
                } else emptyList()
            }
            if (options.isNotEmpty()) result += VodFilter("year", "年份", options)
        }
        if ("{by}" in template) filterOptions("排序", "排序值").takeIf { it.isNotEmpty() }
            ?.let { result += VodFilter("by", "排序", it) }
        return result
    }

    private fun categoryUrl(tid: String, page: Int, filterValues: Map<String, String>): String {
        var template = categoryTemplate.substringBefore(";;").trim()
        if (template.isBlank()) ruleFail("XBPQ 规则缺少分类地址，无法按规则运行")
        val startPage = field("起始页").toIntOrNull()?.coerceAtLeast(1) ?: 1
        // 第一页特殊形：末尾 [...] 段只在非第一页出现。
        val bracket = Regex("""\[([^\]]*)]\s*$""").find(template)
        if (bracket != null && '{' in bracket.groupValues[1]) {
            template = if (page <= 1) template.removeRange(bracket.range)
            else template.replaceRange(bracket.range, bracket.groupValues[1])
        }
        val filled = fillTemplate(
            template,
            mapOf(
                "cateId" to tid,
                "catePg" to (page - 1 + startPage).coerceAtLeast(1).toString(),
                "class" to filterValues["class"].orEmpty(),
                "area" to filterValues["area"].orEmpty(),
                "year" to filterValues["year"].orEmpty(),
                "by" to filterValues["by"].orEmpty(),
                "lang" to filterValues["lang"].orEmpty(),
                "letter" to filterValues["letter"].orEmpty(),
            ),
        )
        return requireHttpUrl(resolveRuleUrl(configBaseUrl, filled), "分类地址")
    }

    /** 列表提取：二次截取圈范围 → 数组切块 → 逐块取字段；数组省略走启发式。 */
    private fun extractList(html: String, baseUrl: String, context: String, search: Boolean = false): List<Vod> {
        fun pick(searchName: String, normalName: String): String =
            if (search) field(searchName).ifBlank { field(normalName) } else field(normalName)
        val scoped = XbpqCut.scope(html, pick("搜索二次截取", "二次截取"), context)
        val arrayExpr = pick("搜索数组", "数组")
        if (arrayExpr.isBlank()) {
            return RuleHeuristics.guessList(scoped, baseUrl, field("副标题"))
        }
        val linkPrefix = pick("搜索链接前缀", "链接前缀")
        val linkSuffix = pick("搜索链接后缀", "链接后缀")
        return XbpqCut.cuts(scoped, arrayExpr, context).mapNotNull { block ->
            val title = cleanText(XbpqCut.cut(block, pick("搜索标题", "标题"), context))
            var link = XbpqCut.cut(block, pick("搜索链接", "链接"), context)
            if (link.isBlank() || title.isBlank()) return@mapNotNull null
            if (linkPrefix.isNotBlank() && !link.startsWith("http")) link = linkPrefix + link
            link += linkSuffix
            val pic = XbpqCut.cut(block, pick("搜索图片", "图片"), context)
            Vod(
                vodId = resolveRuleUrl(baseUrl, link),
                vodName = title,
                vodPic = if (pic.isBlank()) "" else resolveRuleUrl(baseUrl, pic),
                vodRemarks = cleanText(XbpqCut.cut(block, field("副标题"), context)),
            )
        }.filter { it.vodId.isNotEmpty() }.distinctBy { it.vodId }
    }

    override suspend fun home(): HomeData {
        var classes = classes()
        // 分类截取式：规则没写静态分类时去主页截。
        if (classes.isEmpty() && field("分类数组").isNotBlank()) {
            val page = fetch(requireHttpUrl(homeUrl, "主页地址"), headers, null)
            val scoped = XbpqCut.scope(page.text, field("分类二次截取"))
            classes = XbpqCut.cuts(scoped, field("分类数组")).mapNotNull { block ->
                val name = cleanText(XbpqCut.cut(block, field("分类标题")))
                val id = XbpqCut.cut(block, field("分类ID"))
                if (name.isBlank() || id.isBlank()) null else VodClass(id, name)
            }
        }
        if (classes.isEmpty()) ruleFail("XBPQ 规则没有可用的分类，无法按规则运行")
        // 首页字段「电影$20」：指定分类与数量时直接拉该分类第一页。
        val homeSpec = field("首页")
        val specParts = homeSpec.split('$', limit = 2)
        val specClass = classes.firstOrNull { it.typeName == specParts[0].trim() }
        val limit = specParts.getOrNull(1)?.trim()?.toIntOrNull() ?: 40
        val list = if (specClass != null) {
            category(specClass.typeId, 1, emptyMap()).list
        } else {
            val page = fetch(requireHttpUrl(homeUrl, "主页地址"), headers, null)
            extractList(page.text, page.finalUrl, "首页")
                .ifEmpty { category(classes.first().typeId, 1, emptyMap()).list }
        }
        val filterList = filters()
        return HomeData(
            classes = classes,
            list = list.take(limit.coerceIn(1, 120)),
            filters = if (filterList.isEmpty()) emptyMap()
            else classes.associate { it.typeId to filterList },
        )
    }

    override suspend fun category(tid: String, page: Int, filters: Map<String, String>): PageData {
        val url = categoryUrl(tid, page, filters)
        val fetched = fetch(url, headers, null)
        val context = classes().firstOrNull { it.typeId == tid }?.typeName.orEmpty()
        val list = extractList(fetched.text, fetched.finalUrl, context)
        return PageData(list = list, page = page, filters = filters())
    }

    override suspend fun detail(id: String): Vod? {
        val detailUrl = requireHttpUrl(resolveRuleUrl(homeUrl, id), "详情地址")
        val page = fetch(detailUrl, headers, null)
        val html = page.text
        val base = page.finalUrl
        if (isDirectPlay()) {
            return Vod(
                vodId = id, vodName = pageTitle(html, base).ifBlank { "正片" },
                vodPic = pagePoster(html, base),
                vodPlayFrom = "直链", vodPlayUrl = "正片$$detailUrl",
            )
        }
        // 线路标题
        val lineScoped = XbpqCut.scope(html, field("线路二次截取"))
        var lineNames = if (field("线路数组").isNotBlank()) {
            val (_, directives) = XbpqCut.splitDirectives(field("线路数组"))
            val names = XbpqCut.cuts(lineScoped, field("线路数组")).map { block ->
                cleanText(
                    if (field("线路标题").isNotBlank()) XbpqCut.cut(block, field("线路标题"))
                    else block,
                )
            }.filter { it.isNotBlank() }
            if (directives.sort.isEmpty()) names
            else names.sortedBy { name ->
                directives.sort.indexOfFirst { it in name }.takeIf { it >= 0 } ?: Int.MAX_VALUE
            }
        } else emptyList()
        // 播放组：多线链接（选集不在详情页）优先，其次播放数组/播放列表/启发式。
        var groups: List<List<Pair<String, String>>> = emptyList()
        if (field("多线链接").isNotBlank()) {
            val multiScoped = XbpqCut.scope(html, field("多线二次截取"))
            val links = XbpqCut.cuts(multiScoped, field("多线数组")).map { block ->
                var link = XbpqCut.cut(block, field("多线链接"))
                val prefix = field("多线链接前缀")
                if (prefix.isNotBlank() && !link.startsWith("http")) link = prefix + link
                resolveRuleUrl(base, link + field("多线链接后缀"))
            }.filter { it.isNotEmpty() }
            groups = links.map { link ->
                val sub = fetch(requireHttpUrl(link, "线路地址"), headers, null)
                extractEpisodes(sub.text, sub.finalUrl)
            }
        } else {
            groups = extractPlayGroups(html, base)
        }
        if (groups.all { it.isEmpty() }) ruleFail("XBPQ 规则在详情页没有提取到选集")
        if (lineNames.size < groups.size) {
            lineNames = lineNames + (lineNames.size until groups.size).map { "线路${it + 1}" }
        }
        val paired = groups.mapIndexed { index, episodes -> lineNames[index] to episodes }
        val (from, playUrl) = playFields(paired)
        return Vod(
            vodId = id,
            vodName = pageTitle(html, base),
            vodPic = pagePoster(html, base),
            vodRemarks = cleanText(XbpqCut.cut(html, field("影片状态"))),
            vodYear = cleanText(XbpqCut.cut(html, field("影片年代"))),
            vodArea = cleanText(XbpqCut.cut(html, field("影片地区"))),
            typeName = cleanText(XbpqCut.cut(html, field("影片类型"))),
            vodContent = cleanText(XbpqCut.cut(html, field("简介"))),
            vodPlayFrom = from,
            vodPlayUrl = playUrl,
            vodActor = cleanText(XbpqCut.cut(html, field("主演"))),
            vodDirector = cleanText(XbpqCut.cut(html, field("导演"))),
        )
    }

    private fun isDirectPlay(): Boolean {
        val value = field("直接播放")
        return value == "1" || flag("短视频")
    }

    private fun extractEpisodes(html: String, base: String): List<Pair<String, String>> {
        val scoped = XbpqCut.scope(html, field("列表二次截取"))
        if (field("播放列表").isBlank()) {
            return RuleHeuristics.guessEpisodeGroups(scoped, base).firstOrNull().orEmpty()
        }
        return XbpqCut.cuts(scoped, field("播放列表")).mapNotNull { block ->
            var link = XbpqCut.cut(block, field("播放链接"))
            if (link.isBlank()) return@mapNotNull null
            val prefix = field("播放链接前缀")
            if (prefix.isNotBlank() && !link.startsWith("http")) link = prefix + link
            val title = cleanText(XbpqCut.cut(block, field("播放标题")))
            title.ifBlank { "正片" } to resolveRuleUrl(base, link + field("播放链接后缀"))
        }.filter { it.second.isNotEmpty() }
    }

    private fun extractPlayGroups(html: String, base: String): List<List<Pair<String, String>>> {
        val scoped = XbpqCut.scope(html, field("播放二次截取"))
        if (field("播放数组").isNotBlank()) {
            return XbpqCut.cuts(scoped, field("播放数组")).map { block ->
                extractEpisodes(block, base)
            }.filter { it.isNotEmpty() }
        }
        if (field("播放列表").isNotBlank()) {
            return listOf(extractEpisodes(scoped, base)).filter { it.isNotEmpty() }
        }
        return RuleHeuristics.guessEpisodeGroups(scoped, base)
    }

    override suspend fun search(keyword: String, page: Int): PageData {
        val template = field("搜索url")
        if (template.isBlank()) {
            // 有限启发式：常见 CMS 搜索路径逐个试，提取到列表即用。
            val origin = originOf(homeUrl)
            val guesses = listOf(
                "$origin/vodsearch/{wd}----------{pg}---.html",
                "$origin/index.php/vod/search/wd/{wd}/page/{pg}.html",
                "$origin/search/{wd}----------{pg}---/",
            )
            for (guess in guesses) {
                val url = fillTemplate(guess, mapOf("wd" to urlEncode(keyword), "pg" to page.toString()))
                val list = runCatching {
                    val fetched = fetch(url, headers, null)
                    extractList(fetched.text, fetched.finalUrl, "搜索", search = true)
                }.getOrDefault(emptyList())
                if (list.isNotEmpty()) return PageData(list = list, page = page)
            }
            ruleFail("XBPQ 规则没有搜索地址，自动猜测的搜索路径也没有结果")
        }
        // 形态：网址 或 网址;post;键=值&键=值
        val parts = template.split(';')
        val isPost = parts.size >= 3 && parts[1].trim().equals("post", true)
        val urlTemplate = parts[0].trim()
        val filled = fillTemplate(
            urlTemplate,
            mapOf(
                "wd" to urlEncode(keyword),
                "catePg" to page.toString(), "SearchPg" to page.toString(), "pg" to page.toString(),
            ),
        )
        val url = requireHttpUrl(resolveRuleUrl(configBaseUrl, filled), "搜索地址")
        val postBody = if (isPost) {
            fillTemplate(parts.drop(2).joinToString(";"), mapOf("wd" to urlEncode(keyword)))
        } else null
        val fetched = fetch(url, headers, postBody)
        val list = extractList(fetched.text, fetched.finalUrl, "搜索", search = true)
        return PageData(list = list, page = page)
    }

    override suspend fun player(flag: String, id: String): PlayerData {
        val playHeaders = parseRuleHeaders(field("播放请求头").ifBlank { field("头部集合") })
        val target = resolveRuleUrl(homeUrl, id)
        if (target.isEmpty()) ruleFail("播放地址无效")
        if (flag("免嗅") || isDirectMedia(target)) {
            return PlayerData(url = target, parse = 0, header = playHeaders)
        }
        if (flag("强制解析")) return PlayerData(url = target, parse = 1, header = playHeaders)
        val page = fetch(requireHttpUrl(target, "播放页地址"), headers, null)
        val keywords = field("嗅探词").split('#').map { it.trim() }.filter { it.isNotEmpty() }
        val filters = field("过滤词").split('#').map { it.trim() }.filter { it.isNotEmpty() }
        val sniffed = sniffMediaUrl(page.text, keywords, filters)
        return if (sniffed.isNotBlank()) {
            PlayerData(url = sniffed, parse = 0, header = playHeaders)
        } else {
            // 交现有解析/WebView 嗅探链，不假装已取到直链。
            PlayerData(url = target, parse = 1, header = playHeaders)
        }
    }
}
