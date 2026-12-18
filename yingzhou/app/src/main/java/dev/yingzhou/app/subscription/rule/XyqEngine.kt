package dev.yingzhou.app.subscription.rule

import dev.yingzhou.app.data.FilterOption
import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import dev.yingzhou.app.data.VodFilter
import org.json.JSONObject
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.select.Elements

/**
 * XYQ / XYQHiker 规则引擎（JSoup 选择器链方言）。
 * `&&` 是链步进、`||` 是备选链，与 XBPQ 截取语义完全不同，分开实现。
 * 「是否Jsoup写法=0」的字段退化为 XBPQ 截取表达式（共用 XbpqCut 原语）。
 */
class XyqEngine(
    private val rule: JSONObject,
    private val configBaseUrl: String,
    private val fetch: RuleFetch,
) : RuleEngine {

    private fun field(name: String): String = rule.optString(name).trim()
    private fun flag(name: String): Boolean = field(name) == "1" || field(name).equals("true", true)

    private val categoryTemplate: String get() = field("分类链接")
    private val homeUrl: String
        get() = field("首页推荐链接").takeIf { it.isNotBlank() }
            ?.let { resolveRuleUrl(configBaseUrl, it) }
            ?: originOf(resolveRuleUrl(configBaseUrl, categoryTemplate.substringBefore('{')))
    private val headers: Map<String, String>
        get() = parseRuleHeaders(field("请求头参数"), defaultMobile = true)

    // ---------- 选择器链求值 ----------
    private val valueGetters = setOf(
        "text", "html", "href", "src", "style", "title", "alt", "value",
    )

    private fun isValueStep(step: String): Boolean {
        val lower = step.lowercase()
        return lower in valueGetters || lower.startsWith("data-") ||
            (step.matches(Regex("[A-Za-z][A-Za-z0-9_-]*")) && step !in setOf("body", "html", "head") &&
                step.lowercase() !in setOf(
                    "div", "span", "a", "li", "ul", "ol", "p", "img", "h1", "h2", "h3", "h4", "h5",
                    "table", "tr", "td", "section", "article", "header", "footer", "nav", "main",
                ))
    }

    /** 真实规则常见 a[href^=#playlist] 这类未引号属性值，jsoup 需补引号才收。 */
    private fun sanitizeSelector(step: String): String =
        Regex("""\[([A-Za-z-]+)([\^$*~|]?=)([^\]"'\s]+)]""").replace(step) { match ->
            "[${match.groupValues[1]}${match.groupValues[2]}\"${match.groupValues[3]}\"]"
        }

    private fun selectStep(context: Elements, step: String): Elements {
        val result = Elements()
        for (element in context) {
            val found = runCatching {
                if (step.startsWith("//") || step.startsWith("(//")) {
                    Elements(element.selectXpath(step))
                } else {
                    element.select(sanitizeSelector(step))
                }
            }.getOrDefault(Elements())
            result.addAll(found)
        }
        return result
    }

    /** 链求值返回元素集（数组规则用）；末步是取值器时返回其前一步元素。 */
    fun chainElements(root: Element, expr: String): Elements {
        if (expr.isBlank()) return Elements()
        for (alternative in expr.split("||")) {
            val steps = alternative.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
            if (steps.isEmpty()) continue
            val selectSteps = if (steps.size > 1 && isValueStep(steps.last())) steps.dropLast(1) else steps
            var current = Elements(root)
            for (step in selectSteps) {
                current = selectStep(current, step)
                if (current.isEmpty()) break
            }
            if (current.isNotEmpty()) return current
        }
        return Elements()
    }

    /** 链求值返回字符串（标题/链接/图片等）；备选链逐个试，取首个非空。 */
    fun chainValue(root: Element, expr: String, baseUrl: String): String {
        if (expr.isBlank()) return ""
        for (alternative in expr.split("||")) {
            val steps = alternative.split("&&").map { it.trim() }.filter { it.isNotEmpty() }
            if (steps.isEmpty()) continue
            val value = evalAlternative(root, steps, baseUrl)
            if (value.isNotBlank()) return value
        }
        return ""
    }

    private fun evalAlternative(root: Element, steps: List<String>, baseUrl: String): String {
        // 单步且是属性名（如备选链尾的 data-original）：对当前元素取值。
        if (steps.size == 1 && isValueStep(steps[0])) {
            return elementValue(root, steps[0], baseUrl)
        }
        val hasGetter = steps.size > 1 && isValueStep(steps.last())
        val selectSteps = if (hasGetter) steps.dropLast(1) else steps
        var current = Elements(root)
        for (step in selectSteps) {
            current = selectStep(current, step)
            if (current.isEmpty()) return ""
        }
        val element = current.first() ?: return ""
        return if (hasGetter) elementValue(element, steps.last(), baseUrl)
        else elementValue(element, "", baseUrl)
    }

    private fun elementValue(element: Element, getter: String, baseUrl: String): String {
        val lower = getter.lowercase()
        val raw = when {
            lower == "text" -> element.text()
            lower == "html" -> element.html()
            lower == "style" -> {
                val style = element.attr("style")
                Regex("""url\(['"]?([^'")]+)['"]?\)""").find(style)?.groupValues?.get(1)
                    ?: element.attr("data-original").ifBlank { element.attr("src") }
            }
            getter.isEmpty() -> {
                // 链尾是元素本身（如 .lazyload）：按图片/链接常识取值。
                element.attr("data-original").ifBlank { element.attr("data-src") }
                    .ifBlank { element.attr("src") }
                    .ifBlank { element.attr("href") }
                    .ifBlank { element.text() }
            }
            else -> element.attr(getter)
        }
        val value = raw.trim()
        return if (lower in setOf("href", "src") || value.startsWith("/") || value.startsWith("./")) {
            resolveRuleUrl(baseUrl, value)
        } else value
    }

    /** 字段取值：JSoup 写法走选择器链，否则走 XBPQ 截取。 */
    private fun fieldValue(
        element: Element, expr: String, jsoupMode: Boolean, baseUrl: String,
    ): String = if (jsoupMode) chainValue(element, expr, baseUrl)
    else cleanText(XbpqCut.cut(element.outerHtml(), expr))

    // ---------- 分类与筛选 ----------
    fun classes(): List<VodClass> {
        val names = field("分类名称").split('&').map { it.trim() }.filter { it.isNotEmpty() }
        val values = field("分类名称替换词").split('&').map { it.trim() }
        return names.mapIndexed { index, name ->
            VodClass(values.getOrNull(index)?.takeIf { it.isNotEmpty() } ?: name, name)
        }
    }

    private fun filterDimension(
        key: String, label: String, nameField: String, valueField: String, classIndex: Int,
    ): VodFilter? {
        fun pick(raw: String): List<String> {
            if (raw.isBlank()) return emptyList()
            val groups = raw.split("||")
            val group = groups.getOrNull(classIndex) ?: groups.firstOrNull().orEmpty()
            return group.split('&').map { it.trim() }
        }
        val names = pick(field(nameField)).filter { it.isNotEmpty() }
        if (names.isEmpty()) return null
        val values = pick(field(valueField))
        val options = names.mapIndexed { index, name ->
            FilterOption(name, values.getOrNull(index)?.takeIf { it != "*" }.orEmpty())
        }
        return VodFilter(key, label, options)
    }

    private fun filtersFor(classIndex: Int): List<VodFilter> {
        // 筛选数据为 TVBox filter 对象时优先（{cateId:[{key,name,value:[{n,v}]}]}）。
        val data = rule.optJSONObject("筛选数据")
        if (data != null && data.length() > 0) {
            val classId = classes().getOrNull(classIndex)?.typeId.orEmpty()
            val array = data.optJSONArray(classId) ?: data.optJSONArray("default")
            if (array != null) {
                return (0 until array.length()).mapNotNull { i ->
                    val item = array.optJSONObject(i) ?: return@mapNotNull null
                    val values = item.optJSONArray("value")
                    val options = if (values == null) emptyList() else
                        (0 until values.length()).mapNotNull { j ->
                            val option = values.optJSONObject(j) ?: return@mapNotNull null
                            FilterOption(option.optString("n"), option.optString("v"))
                        }
                    VodFilter(item.optString("key"), item.optString("name"), options)
                }.filter { it.key.isNotBlank() && it.values.isNotEmpty() }
            }
        }
        return listOfNotNull(
            filterDimension("class", "类型", "筛选类型名称", "筛选类型替换词", classIndex),
            filterDimension("area", "地区", "筛选地区名称", "筛选地区替换词", classIndex),
            filterDimension("year", "年份", "筛选年份名称", "筛选年份替换词", classIndex),
            filterDimension("lang", "语言", "筛选语言名称", "筛选语言替换词", classIndex),
            filterDimension("by", "排序", "筛选排序名称", "筛选排序替换词", classIndex),
        )
    }

    private fun categoryUrl(tid: String, page: Int, filterValues: Map<String, String>): String {
        var template = categoryTemplate
        if (template.isBlank()) ruleFail("XYQ 规则缺少分类链接，无法按规则运行")
        // [firstPage=…]：第一页用括号内片段，其余页去掉。
        val firstPage = Regex("""\[firstPage=([^\]]*)]""").find(template)
        if (firstPage != null) {
            template = if (page <= 1) template.replaceRange(firstPage.range, firstPage.groupValues[1])
            else template.removeRange(firstPage.range)
        }
        val startPage = field("分类起始页码").toIntOrNull()?.coerceAtLeast(0) ?: 1
        val filled = fillTemplate(
            template,
            mapOf(
                "cateId" to tid,
                "catePg" to (page - 1 + startPage).coerceAtLeast(0).toString(),
                "class" to filterValues["class"].orEmpty(),
                "area" to filterValues["area"].orEmpty(),
                "year" to filterValues["year"].orEmpty(),
                "lang" to filterValues["lang"].orEmpty(),
                "letter" to filterValues["letter"].orEmpty(),
                "by" to filterValues["by"].orEmpty(),
            ),
        )
        return requireHttpUrl(resolveRuleUrl(configBaseUrl, filled), "分类链接")
    }

    // ---------- 列表 ----------
    private fun extractItems(
        doc: Element, arrayRule: String, itemRule: String,
        prefix: String, baseUrl: String,
    ): List<Vod> {
        val jsoupMode = flag("${prefix}片单是否Jsoup写法") ||
            field("${prefix}片单是否Jsoup写法").isBlank()
        val containers = if (arrayRule.isNotBlank()) chainElements(doc, arrayRule)
        else Elements(doc)
        val items = mutableListOf<Element>()
        for (container in containers) {
            if (itemRule.isNotBlank()) items.addAll(chainElements(container, itemRule))
            else items.add(container)
        }
        if (items.isEmpty()) return emptyList()
        val linkPrefix = field("${prefix}片单链接加前缀")
        val linkSuffix = field("${prefix}片单链接加后缀")
        return items.mapNotNull { item ->
            val title = cleanText(fieldValue(item, field("${prefix}片单标题"), jsoupMode, baseUrl))
            var link = fieldValue(item, field("${prefix}片单链接"), jsoupMode, baseUrl)
            if (title.isBlank() || link.isBlank()) return@mapNotNull null
            if (linkPrefix.isNotBlank() && !link.startsWith("http")) link = linkPrefix + link
            link = resolveRuleUrl(baseUrl, link + linkSuffix)
            if (link.isEmpty()) return@mapNotNull null
            var pic = fieldValue(item, field("${prefix}片单图片"), jsoupMode, baseUrl)
            if (pic.isNotBlank() && !pic.startsWith("http")) pic = resolveRuleUrl(baseUrl, pic)
            Vod(
                vodId = link,
                vodName = title,
                vodPic = pic,
                vodRemarks = cleanText(fieldValue(item, field("${prefix}片单副标题"), jsoupMode, baseUrl)),
            )
        }.distinctBy { it.vodId }
    }

    override suspend fun home(): HomeData {
        val classes = classes()
        if (classes.isEmpty()) ruleFail("XYQ 规则没有可用的分类，无法按规则运行")
        var list: List<Vod> = emptyList()
        if (flag("是否开启获取首页数据") && field("首页推荐链接").isNotBlank()) {
            val page = fetch(requireHttpUrl(homeUrl, "首页链接"), headers, null)
            val doc = Jsoup.parse(page.text, page.finalUrl)
            list = extractItems(
                doc, field("首页列表数组规则"), field("首页片单列表数组规则"),
                "分类", page.finalUrl,
            )
        }
        if (list.isEmpty()) list = category(classes.first().typeId, 1, emptyMap()).list
        val filters = classes.mapIndexed { index, vodClass ->
            vodClass.typeId to filtersFor(index)
        }.filter { it.second.isNotEmpty() }.toMap()
        return HomeData(classes = classes, list = list.take(120), filters = filters)
    }

    override suspend fun category(tid: String, page: Int, filters: Map<String, String>): PageData {
        val url = categoryUrl(tid, page, filters)
        val fetched = fetch(url, headers, null)
        val list = if (field("分类截取模式") == "0") {
            // JSON 截取模式：字段是路径/截取表达式，借 XBPQ 原语在原文上提取。
            extractJsonList(fetched.text, fetched.finalUrl, "分类")
        } else {
            val doc = Jsoup.parse(fetched.text, fetched.finalUrl)
            extractItems(doc, field("分类列表数组规则"), "", "分类", fetched.finalUrl)
        }
        val classIndex = classes().indexOfFirst { it.typeId == tid }.coerceAtLeast(0)
        return PageData(list = list, page = page, filters = filtersFor(classIndex))
    }

    /** JSON 模式列表：数组规则是 JSON 路径，片单字段是相对路径。 */
    private fun extractJsonList(text: String, baseUrl: String, prefix: String): List<Vod> {
        val arrayExpr = field("${prefix}列表数组规则")
        if (arrayExpr.isBlank()) return emptyList()
        return XbpqCut.cuts(text, arrayExpr).mapNotNull { block ->
            val title = cleanText(XbpqCut.cut(block, field("${prefix}片单标题")))
            val link = resolveRuleUrl(baseUrl, XbpqCut.cut(block, field("${prefix}片单链接")))
            if (title.isBlank() || link.isEmpty()) return@mapNotNull null
            Vod(
                vodId = link, vodName = title,
                vodPic = resolveRuleUrl(baseUrl, XbpqCut.cut(block, field("${prefix}片单图片"))),
                vodRemarks = cleanText(XbpqCut.cut(block, field("${prefix}片单副标题"))),
            )
        }.distinctBy { it.vodId }
    }

    override suspend fun detail(id: String): Vod? {
        val detailUrl = requireHttpUrl(resolveRuleUrl(homeUrl, id), "详情链接")
        val page = fetch(detailUrl, headers, null)
        val base = page.finalUrl
        if (flag("链接是否直接播放")) {
            var target = detailUrl
            val prefix = field("直接播放链接加前缀")
            if (prefix.isNotBlank() && !target.startsWith(prefix)) target = prefix + target
            target += field("直接播放链接加后缀")
            return Vod(
                vodId = id, vodName = pageTitle(page.text, base).ifBlank { "正片" },
                vodPic = pagePoster(page.text, base),
                vodPlayFrom = "直链", vodPlayUrl = "正片$$target",
            )
        }
        val doc = Jsoup.parse(page.text, base)
        val jsoupMode = flag("详情是否Jsoup写法") || field("详情是否Jsoup写法").isBlank()
        fun detailField(name: String): String =
            cleanText(fieldValue(doc, field(name), jsoupMode, base))
        // 线路标题
        val lineElements = chainElements(doc, field("线路列表数组规则"))
        var lineNames = lineElements.map { element ->
            cleanText(fieldValue(element, field("线路标题").ifBlank { "Text" }, jsoupMode, base))
        }.filter { it.isNotBlank() }
        // 播放组与选集
        val groupElements = chainElements(doc, field("播放列表数组规则"))
        val episodeJsoup = flag("选集标题链接是否Jsoup写法") ||
            field("选集标题链接是否Jsoup写法").isBlank()
        var groups = groupElements.map { group ->
            val episodeElements = if (field("选集列表数组规则").isNotBlank()) {
                chainElements(group, field("选集列表数组规则"))
            } else Elements(group)
            episodeElements.mapNotNull { episode ->
                val title = cleanText(fieldValue(episode, field("选集标题"), episodeJsoup, base))
                var link = fieldValue(episode, field("选集链接"), episodeJsoup, base)
                if (link.isBlank()) return@mapNotNull null
                val prefix = field("选集链接加前缀")
                if (prefix.isNotBlank() && !link.startsWith("http")) link = prefix + link
                link = resolveRuleUrl(base, link + field("选集链接加后缀"))
                if (link.isEmpty()) null else title.ifBlank { "正片" } to link
            }.distinctBy { it.second }
        }.filter { it.isNotEmpty() }
        if (groups.isEmpty()) {
            // 规则字段对不上页面结构时有限启发式兜底，仍为空则抛错回退 jar。
            groups = RuleHeuristics.guessEpisodeGroups(page.text, base)
        }
        if (groups.isEmpty()) ruleFail("XYQ 规则在详情页没有提取到选集")
        if (flag("是否反转选集序列")) groups = groups.map { it.reversed() }
        if (lineNames.size < groups.size) {
            lineNames = lineNames + (lineNames.size until groups.size).map { "线路${it + 1}" }
        }
        val (from, playUrl) = playFields(groups.mapIndexed { index, episodes ->
            lineNames[index] to episodes
        })
        return Vod(
            vodId = id,
            vodName = pageTitle(page.text, base),
            vodPic = pagePoster(page.text, base),
            vodYear = detailField("年代详情"),
            vodArea = detailField("地区详情"),
            typeName = detailField("类型详情"),
            vodContent = detailField("简介详情"),
            vodPlayFrom = from,
            vodPlayUrl = playUrl,
            vodActor = detailField("演员详情"),
            vodDirector = detailField("导演详情"),
        )
    }

    override suspend fun search(keyword: String, page: Int): PageData {
        val template = field("搜索链接")
        if (template.isBlank()) ruleFail("XYQ 规则没有搜索链接，无法按规则搜索")
        val filled = fillTemplate(
            template,
            mapOf(
                "wd" to urlEncode(keyword),
                "SearchPg" to page.toString(), "catePg" to page.toString(), "pg" to page.toString(),
            ),
        )
        val url = requireHttpUrl(resolveRuleUrl(configBaseUrl, filled), "搜索链接")
        val searchHeaders = field("搜索请求头参数").takeIf { it.isNotBlank() }
            ?.let { parseRuleHeaders(it, defaultMobile = true) } ?: headers
        val postData = field("POST请求数据")
        val postBody = postData.takeIf { it.isNotBlank() }
            ?.let { fillTemplate(it, mapOf("wd" to urlEncode(keyword))) }
        val fetched = fetch(url, searchHeaders, postBody)
        val list = if (field("搜索截取模式") == "0") {
            extractJsonList(fetched.text, fetched.finalUrl, "搜索")
        } else {
            val doc = Jsoup.parse(fetched.text, fetched.finalUrl)
            extractItems(doc, field("搜索列表数组规则"), "", "搜索", fetched.finalUrl)
        }
        return PageData(list = list, page = page)
    }

    override suspend fun player(flag: String, id: String): PlayerData {
        val target = resolveRuleUrl(homeUrl, id)
        if (target.isEmpty()) ruleFail("播放地址无效")
        val directHeaders = field("直接播放直链视频请求头").takeIf { it.isNotBlank() }
            ?.let { parseRuleHeaders(it, defaultMobile = true) } ?: headers
        if (isDirectMedia(target)) {
            return PlayerData(url = target, parse = 0, header = directHeaders)
        }
        val page = fetch(requireHttpUrl(target, "播放页链接"), headers, null)
        val keywords = field("手动嗅探视频链接关键词").split('#')
            .map { it.trim() }.filter { it.isNotEmpty() }
        val filters = field("手动嗅探视频链接过滤词").split('#')
            .map { it.trim() }.filter { it.isNotEmpty() }
        // 分析MacPlayer 与手动嗅探共用嗅探器（player_aaaa 优先）。
        val sniffed = sniffMediaUrl(page.text, keywords, filters)
        return if (sniffed.isNotBlank()) {
            PlayerData(url = sniffed, parse = 0, header = directHeaders)
        } else {
            PlayerData(url = target, parse = 1, header = directHeaders)
        }
    }
}
