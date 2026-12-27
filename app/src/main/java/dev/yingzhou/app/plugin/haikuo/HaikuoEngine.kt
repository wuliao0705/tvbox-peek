package dev.yingzhou.app.plugin.haikuo

import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import org.jsoup.Jsoup
import org.mozilla.javascript.BaseFunction
import org.mozilla.javascript.Context
import org.mozilla.javascript.ContextFactory
import org.mozilla.javascript.Scriptable
import org.mozilla.javascript.ScriptableObject
import org.mozilla.javascript.Undefined
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

// 作者：无聊
// 海阔小程序执行引擎（自研，Rhino 沙箱 ClassShutter 全拒 + 指令预算）。
// 支持海阔常见形态：一级/搜索/二级的 js: 页面代码（setResult 出条目）、
// 选择器规格（列表;标题;图片;描述;链接）、class_name/class_url 分类、
// fetch/parseDom/parseDomForArray/getVar/putVar 等宿主函数。
// 不支持的海阔专用接口（Java 桥等）导入层已拦截，运行时调用明说失败，
// 不静默空白。网络走注入 fetcher，单测可换假 fetcher 不联网。

data class HaikuoItem(
    val title: String = "",
    val desc: String = "",
    val pic: String = "",
    val url: String = "",
    val colType: String = "",
    /** 条目自带播放头（lazy 返回 {url,headers} 时），起播时并入。 */
    val headers: Map<String, String> = emptyMap(),
    /** 条目所在页地址：相对链接按本页解析，不按站点根猜（详情相对链不断）。 */
    val baseUrl: String = "",
) {
    val isInput: Boolean get() = colType.startsWith("input")
    val isHeader: Boolean get() = colType.startsWith("text_center") || colType == "header"
    val isBlank: Boolean get() = colType.startsWith("blank_block") ||
        colType.startsWith("line_blank")
    val isButton: Boolean get() = colType.startsWith("scroll_button") ||
        colType.startsWith("flex_button")
}

enum class HaikuoPageKind { HOME, CATEGORY, SEARCH, DETAIL, CUSTOM }

data class HaikuoPage(
    val kind: HaikuoPageKind,
    val title: String,
    /** 本页地址（MY_URL）；分类页为模板展开后的地址。 */
    val url: String = "",
    val classId: String = "",
    val className: String = "",
    val keyword: String = "",
    /** 自定义 js: 页面代码（条目 @rule= 带入），非空时优先执行它。 */
    val jsCode: String = "",
    val page: Int = 1,
    /** lazyRule 解析页：跑出单个播放条目时宿主直接起播，不再让用户点一次。 */
    val resolvePlay: Boolean = false,
)

sealed interface HaikuoClick {
    data class Play(
        val url: String, val title: String,
        val headers: Map<String, String> = emptyMap(),
    ) : HaikuoClick
    data class OpenPage(val page: HaikuoPage) : HaikuoClick
    data class Search(val keyword: String) : HaikuoClick
    data class Notice(val message: String) : HaikuoClick
}

object HaikuoClickRules {
    private val VIDEO_EXT = listOf(".m3u8", ".mp4", ".mkv", ".flv", ".ts", ".webm", ".mov", ".torrent")

    fun looksVideo(url: String): Boolean {
        val u = url.trim().lowercase()
        if (u.startsWith("video://") || u.startsWith("magnet:") ||
            u.startsWith("ed2k://") || u.startsWith("thunder://") ||
            u.startsWith("ftp://")) return true
        // 海阔播放标记：无扩展名的播放地址靠 #isVideo=true# 声明
        if ("#isvideo=true" in u || "isvideo=true#" in u) return true
        val path = u.substringBefore('?').substringBefore('#').substringBefore(';')
        return VIDEO_EXT.any { path.endsWith(it) }
    }

    /**
     * 播放地址清洗：剥 video:// 与 #isVideo=true# 标记，
     * 解析 ;{Referer@…&&User-Agent@…} 头后缀，返回地址 to 头。
     */
    fun cleanPlayUrl(raw: String): Pair<String, Map<String, String>> {
        var u = raw.trim().removePrefix("video://")
        // thunder:// 是 base64(AA真实地址ZZ)，不解开播放器必失败
        if (u.startsWith("thunder://")) {
            val decoded = runCatching {
                String(java.util.Base64.getDecoder()
                    .decode(u.removePrefix("thunder://")), Charsets.UTF_8)
            }.getOrNull()
            if (decoded != null && decoded.length > 4)
                u = decoded.removePrefix("AA").removeSuffix("ZZ")
        }
        val headers = mutableMapOf<String, String>()
        val headerIdx = u.indexOf(";{")
        if (headerIdx >= 0 && u.endsWith("}")) {
            u.substring(headerIdx + 2, u.length - 1).split("&&").forEach { pair ->
                val at = pair.indexOf('@')
                if (at > 0) headers[pair.substring(0, at).trim()] =
                    pair.substring(at + 1).trim()
            }
            u = u.substring(0, headerIdx)
        }
        u = u.replace(Regex("""#isVideo=true#?""", RegexOption.IGNORE_CASE), "")
            .trimEnd('#')
        return u to headers
    }

    /** 条目点击分发：播放/开新页/搜索/提示，纯逻辑可单测。 */
    fun classify(item: HaikuoItem, rule: HaikuoRule): HaikuoClick {
        val raw = item.url.trim()
        val base = item.baseUrl.ifBlank { rule.host }
        if (raw.isBlank() || raw == "hiker://empty" || raw == "#")
            return HaikuoClick.Notice(item.desc.ifBlank { item.title })
        if (raw.startsWith("toast://"))
            return HaikuoClick.Notice(raw.removePrefix("toast://"))
        if (raw == "hiker://home" || raw.startsWith("hiker://home?"))
            return HaikuoClick.OpenPage(HaikuoPage(HaikuoPageKind.HOME, rule.title,
                classId = rule.classes.firstOrNull()?.second ?: "",
                className = rule.classes.firstOrNull()?.first ?: ""))
        // 海阔搜索协议 hiker://search?key=xxx
        if (raw.startsWith("hiker://search")) {
            val key = raw.substringAfter("key=", "").substringBefore('&')
            return HaikuoClick.Search(
                runCatching { java.net.URLDecoder.decode(key, "UTF-8") }.getOrDefault(key))
        }
        // lazyRule 解析播放：lazy://<base64函数源码>（引擎 lazyRule 宿主函数产物）
        // 与 地址@lazyRule=js:... 两种形态，跑完直接起播。
        if (raw.startsWith("lazy://")) {
            val fnSrc = runCatching {
                String(java.util.Base64.getUrlDecoder().decode(raw.removePrefix("lazy://")),
                    Charsets.UTF_8)
            }.getOrNull()
            if (fnSrc != null) return HaikuoClick.OpenPage(HaikuoPage(
                kind = HaikuoPageKind.CUSTOM, title = item.title.ifBlank { rule.title },
                url = base, resolvePlay = true,
                jsCode = "js:let __r=($fnSrc)();" +
                    "if(typeof __r==='string')setResult([{title:'播放',url:__r}]);" +
                    "else if(__r&&typeof __r==='object'&&__r.url)" +
                    "setResult([{title:'播放',url:__r.url,headers:__r.headers||{}}]);" +
                    "else setResult(__r)"))
        }
        val lazyIdx = raw.indexOf("@lazyRule=")
        if (lazyIdx >= 0) {
            val basePart = raw.substring(0, lazyIdx)
                .removePrefix("hiker://empty").removePrefix("##").trim()
            var code = raw.substring(lazyIdx + 10).trim()
            if (!code.startsWith("js:")) code = "js:$code"
            return HaikuoClick.OpenPage(HaikuoPage(
                kind = HaikuoPageKind.CUSTOM, title = item.title.ifBlank { rule.title },
                url = resolvePageBase(basePart, rule, base), jsCode = code, resolvePlay = true))
        }
        // @rule=js:... 自定义页面（可带 hiker://empty## 前缀）
        val ruleIdx = raw.indexOf("@rule=")
        if (ruleIdx >= 0) {
            var code = raw.substring(ruleIdx + 6).trim()
            // @rule= 后可直接是 JS 代码（无 js: 前缀），不补前缀会被当选择器规格
            if (!code.startsWith("js:") && !code.startsWith("http")) code = "js:$code"
            val basePart = raw.substring(0, ruleIdx)
                .removePrefix("hiker://empty").removePrefix("##").trim()
            return HaikuoClick.OpenPage(HaikuoPage(
                kind = HaikuoPageKind.CUSTOM, title = item.title.ifBlank { rule.title },
                url = resolvePageBase(basePart, rule, base), jsCode = code))
        }
        if (raw.startsWith("js:")) return HaikuoClick.OpenPage(HaikuoPage(
            kind = HaikuoPageKind.CUSTOM, title = item.title.ifBlank { rule.title },
            url = base, jsCode = raw))
        if (looksVideo(raw)) {
            val (playUrl, playHeaders) = cleanPlayUrl(raw)
            return HaikuoClick.Play(
                playUrl, item.title.ifBlank { rule.title },
                rule.headers + item.headers + playHeaders)
        }
        // 非 http 的专用协议（x5WebView/intent/网盘 App 等）映舟无映射，明说不假装打开
        val scheme = Regex("^([A-Za-z][A-Za-z0-9+.-]*)://").find(raw)
            ?.groupValues?.get(1)?.lowercase()
        if (scheme != null && scheme !in setOf("http", "https", "video", "hiker"))
            return HaikuoClick.Notice(
                "「${item.title.ifBlank { rule.title }}」是 $scheme:// 专用链接，映舟暂不支持打开")
        val abs = resolve(base, raw.removePrefix("hiker://empty##"))
        return HaikuoClick.OpenPage(HaikuoPage(
            kind = HaikuoPageKind.DETAIL, title = item.title.ifBlank { rule.title },
            url = abs))
    }

    /** @rule/@lazyRule 基地址：空/fypage 占位落到规则首页模板展开，不拼成 host/fypage。 */
    fun resolvePageBase(part: String, rule: HaikuoRule, pageBase: String = ""): String {
        val p = part.trim()
        if (p.isBlank() || p == "fypage")
            return expandUrl(rule.url, rule.host,
                classId = rule.classes.firstOrNull()?.second ?: "", page = 1)
                .ifBlank { rule.host }
        if (p.contains("fypage")) return expandUrl(p, rule.host, page = 1)
        return resolve(pageBase.ifBlank { rule.host }, p)
    }

    fun resolve(base: String, url: String): String {
        val u = url.trim()
        if (u.isBlank()) return ""
        if (u.startsWith("http://") || u.startsWith("https://") ||
            u.startsWith("video://") || u.startsWith("hiker://")) return u
        if (base.isBlank()) return u
        return runCatching {
            // 标准相对解析：本页 /list/1.html + detail/9 -> /list/detail/9，
            // 不能给基地址硬加斜杠把文件名段当目录
            java.net.URI(base).resolve(u).toString()
        }.getOrDefault(u)
    }

    /**
     * 地址模板展开（海阔分类/分页机制）：
     * fyclass=分类值、fypage=页码、** / fykeyword=关键词；
     * 分类值本身是完整链接且模板无 fyclass 时直接用分类链接作模板；
     * 分页算术 (fypage-1)*20、fypage*20-20 真计算，不原样发出去 404。
     */
    fun expandUrl(template: String, host: String, classId: String = "",
                  page: Int = 1, keyword: String = ""): String {
        var u = template
        // 分类值是完整链接（class_url 全链/class_parse 绝对 href）时它就是模板本身，
        // 再往模板 fyclass 里塞会拼出 host/https://… 双链 404
        if ((classId.startsWith("http://") || classId.startsWith("https://")) &&
            u.trim() != classId)
            u = classId
        u = u.replace("fyclass", classId)
        // 括号分页表达式先算：(fypage-1)*20 / (fypage*20)
        u = Regex("""\(([^()]*fypage[^()]*)\)""").replace(u) { m ->
            evalPageExpr(m.groupValues[1], page)?.toString() ?: m.value
        }
        // 裸算术 fypage*20 / fypage-1（两侧是分隔符才认，防误伤路径段）
        u = Regex("""fypage\s*([*+\-/])\s*(\d+)""").replace(u) { m ->
            evalPageExpr("fypage${m.groupValues[1]}${m.groupValues[2]}", page)?.toString()
                ?: m.value
        }
        u = u.replace("fypage", page.toString())
        if (keyword.isNotBlank()) {
            val enc = URLEncoder.encode(keyword, "UTF-8")
            u = u.replace("**", enc).replace("fykeyword", enc)
        }
        return resolve(host, u)
    }

    /** 安全整数表达式求值（只认数字、fypage 与加减乘除括号），不执行任意代码。 */
    fun evalPageExpr(expr: String, page: Int): Int? {
        val s = expr.replace("fypage", page.toString()).replace(" ", "")
        if (s.isBlank() || !s.all { it.isDigit() || it in "+-*/()" }) return null
        var pos = 0
        // 三层互递归：局部函数不能前向引用，先声明函数变量再赋值。
        lateinit var parseExpr: () -> Int
        lateinit var parseTerm: () -> Int
        lateinit var parseFactor: () -> Int
        parseExpr = {
            var v = parseTerm()
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]; val r = parseTerm()
                v = if (op == '+') v + r else v - r
            }
            v
        }
        parseTerm = {
            var v = parseFactor()
            while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                val op = s[pos++]; val r = parseFactor()
                v = if (op == '*') v * r else if (r == 0) 0 else v / r
            }
            v
        }
        parseFactor = {
            if (pos >= s.length) 0
            else when {
                s[pos] == '(' -> { pos++; val v = parseExpr()
                    if (pos < s.length && s[pos] == ')') pos++; v }
                s[pos] == '-' -> { pos++; -parseFactor() }
                else -> { val start = pos
                    while (pos < s.length && s[pos].isDigit()) pos++
                    s.substring(start, pos).toIntOrNull() ?: 0 }
            }
        }
        val v = parseExpr()
        return if (pos == s.length) v else null
    }
}

fun interface HaikuoFetcher {
    fun fetch(url: String, headers: Map<String, String>, method: String, body: String): String
}

class HaikuoException(message: String) : Exception(message)

class HaikuoEngine(
    private val rule: HaikuoRule,
    private val fetcher: HaikuoFetcher = defaultFetcher(),
    private val vars: MutableMap<String, String> = mutableMapOf(),
    private val onVarsChanged: (Map<String, String>) -> Unit = {},
    private val timeoutMs: Long = 25_000,
    /** toast() 宿主提示（UI 显示），不静默吞。 */
    private val onToast: (String) -> Unit = {},
    /** copy/refreshPage/back 宿主动作：(动作名, 参数)。 */
    private val onAction: (String, String) -> Unit = { _, _ -> },
) {
    private class Limit : RuntimeException("海阔规则执行超时")

    private inner class BudgetFactory(private val deadlineNanos: Long) : ContextFactory() {
        override fun makeContext(): Context = super.makeContext().apply {
            optimizationLevel = -1
            languageVersion = Context.VERSION_ES6
            setClassShutter { false }
            instructionObserverThreshold = 10_000
            maximumInterpreterStackDepth = 1000
        }
        override fun observeInstructionCount(cx: Context, instructionCount: Int) {
            if (Thread.currentThread().isInterrupted || System.nanoTime() > deadlineNanos)
                throw Limit()
        }
    }

    /** 执行一页，返回条目列表。调用方切 IO 线程。 */
    @Synchronized
    fun runPage(page: HaikuoPage): List<HaikuoItem> {
        val code: String
        val myUrl: String
        when (page.kind) {
            HaikuoPageKind.CUSTOM -> { code = page.jsCode; myUrl = page.url }
            HaikuoPageKind.HOME, HaikuoPageKind.CATEGORY -> {
                code = rule.findRule
                myUrl = page.url.ifBlank {
                    HaikuoClickRules.expandUrl(rule.url, rule.host, page.classId, page.page)
                }
            }
            HaikuoPageKind.SEARCH -> {
                code = rule.searchRule.ifBlank { rule.findRule }
                myUrl = page.url.ifBlank {
                    HaikuoClickRules.expandUrl(rule.searchUrl, rule.host,
                        page = page.page, keyword = page.keyword)
                }
            }
            HaikuoPageKind.DETAIL -> {
                code = rule.detailRule.ifBlank { rule.findRule }
                myUrl = page.url
            }
        }
        if (code.isBlank()) throw HaikuoException(
            "「${rule.title}」没有声明${pageLabel(page.kind)}规则，无法打开")
        // 只声明 searchFind/find_rule js、无 url 的规则：MY_URL 落站点根，
        // 否则 JS 里相对 fetch 解析不出地址必失败
        val effectiveUrl = myUrl.ifBlank { rule.host }
        return if (code.trimStart().startsWith("js:"))
            runJs(code.trimStart().removePrefix("js:"), page, effectiveUrl)
        else runSelectorSpec(code, effectiveUrl)
    }

    /**
     * 动态分类（class_parse）：选择器规格 列表;名称;链接 从一级页解析，
     * 或 js: 代码 setResult 出条目（title/url 即分类名/分类值）。
     * 无 class_parse 返回空；解析失败抛明说错误由 UI 显示。
     */
    @Synchronized
    fun parseClasses(): List<Pair<String, String>> {
        val spec = rule.classParse.trim()
        if (spec.isBlank()) return emptyList()
        val baseUrl = HaikuoClickRules.expandUrl(rule.url, rule.host, page = 1)
            .replace("fyclass", "").replace(Regex("""(?<!:)//+"""), "/")
        if (spec.startsWith("js:")) {
            val page = HaikuoPage(HaikuoPageKind.CUSTOM, rule.title, url = baseUrl,
                jsCode = spec)
            return runJs(spec.removePrefix("js:"), page, baseUrl)
                .filter { it.title.isNotBlank() }
                .map { it.title to (extractClassValue(rule.url, it.url)
                    ?: it.url.ifBlank { it.title }) }
                .distinctBy { it.first to it.second }
        }
        if (baseUrl.isBlank()) throw HaikuoException(
            "「${rule.title}」声明了 class_parse 但缺少页面地址（url）")
        val html = fetch(baseUrl)
        val parts = spec.split(';').map { it.trim() }
        if (parts.isEmpty() || parts[0].isBlank())
            throw HaikuoException("「${rule.title}」class_parse 选择器无法解析")
        val doc = Jsoup.parse(html, baseUrl)
        return selectAll(doc, parts[0]).mapNotNull { node ->
            fun field(idx: Int): String {
                val rawSpec = parts.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: return ""
                return extract(node, rawSpec, baseUrl)
            }
            val name = field(1).ifBlank { node.text().trim() }
            val value = field(2).ifBlank { name }
            if (name.isBlank()) null
            else {
                val abs = if (value.startsWith("/") || value.startsWith("./") ||
                    value.startsWith("../")) HaikuoClickRules.resolve(baseUrl, value)
                else value
                // href 与 url 模板 fyclass 段对位时抽出分类值（如 /list/1 -> 1），
                // 这样分页模板 /list/fyclass/fypage 还能真展开；抽不出才用全链
                name to (extractClassValue(rule.url, abs) ?: abs)
            }
        }.distinctBy { it.first to it.second }
    }

    /** 按 url 模板 fyclass 前后文从分类 href 抽分类值；对不上返回 null。 */
    internal fun extractClassValue(template: String, href: String): String? {
        val idx = template.indexOf("fyclass")
        if (idx < 0 || !href.startsWith("http")) return null
        val prefix = template.substring(0, idx)
        val suffix = template.substring(idx + "fyclass".length)
            .substringBefore("fypage").trimEnd('/')
        if (!href.startsWith(prefix)) return null
        var rest = href.removePrefix(prefix)
        if (suffix.isNotBlank()) {
            val cut = rest.indexOf(suffix)
            if (cut <= 0) return null
            rest = rest.substring(0, cut)
        }
        val value = rest.trim('/').substringBefore('/').substringBefore('?')
            .substringBefore('#')
        return value.takeIf { it.isNotBlank() && !it.contains("://") }
    }

    private fun pageLabel(kind: HaikuoPageKind): String = when (kind) {
        HaikuoPageKind.HOME, HaikuoPageKind.CATEGORY -> "一级"
        HaikuoPageKind.SEARCH -> "搜索"
        HaikuoPageKind.DETAIL -> "二级"
        HaikuoPageKind.CUSTOM -> "页面"
    }

    // ---- 选择器规格：列表;标题;图片;描述;链接（海阔 find_rule 形态） ----

    private fun runSelectorSpec(spec: String, pageUrl: String): List<HaikuoItem> {
        if (pageUrl.isBlank()) throw HaikuoException("「${rule.title}」规则缺少页面地址（url）")
        val html = fetch(pageUrl)
        val parts = spec.split(';').map { it.trim() }
        if (parts.isEmpty() || parts[0].isBlank())
            throw HaikuoException("「${rule.title}」选择器规则无法解析")
        val doc = Jsoup.parse(html, pageUrl)
        val nodes = selectAll(doc, parts[0])
        return nodes.mapNotNull { node ->
            fun field(idx: Int): String {
                val raw = parts.getOrNull(idx)?.takeIf { it.isNotBlank() } ?: return ""
                return extract(node, raw, pageUrl)
            }
            val title = field(1)
            val link = field(4).ifBlank { field(1).takeIf { it.startsWith("http") } ?: "" }
            if (title.isBlank() && link.isBlank()) null else HaikuoItem(
                title = title,
                pic = HaikuoClickRules.resolve(pageUrl, field(2)),
                desc = field(3),
                url = HaikuoClickRules.resolve(pageUrl, link),
                colType = "movie_3",
                baseUrl = pageUrl,
            )
        }
    }

    /** 海阔选择器：a&&href / img&&src / .title&&Text / 纯选择器取文本；
     *  段尾 ,n 取第 n 个（如 .item,1&&a&&Text）。 */
    private fun extract(root: org.jsoup.nodes.Element, spec: String, base: String): String {
        val seg = spec.split("&&").map { it.trim() }
        var el: org.jsoup.nodes.Element = root
        for (i in 0 until seg.size - 1) {
            el = segSelect(el, seg[i]).firstOrNull() ?: return ""
        }
        val last = seg.last()
        return when {
            last.equals("Text", true) || last.equals("text", true) -> el.text().trim()
            last.equals("Html", true) -> el.html()
            seg.size == 1 -> segSelect(root, last).firstOrNull()?.text()?.trim().orEmpty()
            else -> el.attr(last).trim()
        }
    }

    /** 选择器段：尾随 ,n 为下标（海阔约定），其余按 CSS 选择器。 */
    private fun segSelect(
        root: org.jsoup.nodes.Element, segment: String,
    ): List<org.jsoup.nodes.Element> {
        val m = Regex("""^(.+),(\d+)$""").find(segment.trim())
        if (m != null && ',' !in m.groupValues[1]) {
            val all = selectAll(root, m.groupValues[1].trim())
            val idx = m.groupValues[2].toIntOrNull() ?: return all
            return listOfNotNull(all.getOrNull(idx))
        }
        return selectAll(root, segment)
    }

    /** parseDomForArray 的 && 链：逐段下钻，最后一段出全部节点。 */
    private fun chainSelect(
        root: org.jsoup.nodes.Element, spec: String,
    ): List<org.jsoup.nodes.Element> {
        var current = listOf(root)
        for (segment in spec.split("&&").map { it.trim() }.filter { it.isNotEmpty() }) {
            current = current.flatMap { segSelect(it, segment) }
            if (current.isEmpty()) break
        }
        return current
    }

    private fun selectAll(root: org.jsoup.nodes.Element, selector: String) =
        if (selector.isBlank()) listOf(root)
        else runCatching { root.select(selector).toList() }.getOrDefault(emptyList())

    // ---- JS 页面代码 ----

    private fun runJs(code: String, page: HaikuoPage, myUrl: String): List<HaikuoItem> {
        val cx = BudgetFactory(System.nanoTime() + timeoutMs * 1_000_000).enterContext()
        try {
            val sc = cx.initSafeStandardObjects()
            var captured: String? = null
            installGlobals(cx, sc, page, myUrl) { captured = it }
            if (rule.preRule.isNotBlank()) {
                val pre = rule.preRule.trimStart().removePrefix("js:")
                try {
                    cx.evaluateString(sc, pre, "haikuo-pre.js", 1, null)
                } catch (e: Limit) {
                    throw e
                } catch (e: Exception) {
                    // 预处理失败不再静默吞：后面页面多半也跑不通，明说根因。
                    throw HaikuoException("「${rule.title}」预处理（preRule）失败：" +
                        (e.message?.take(120) ?: e.javaClass.simpleName))
                }
            }
            val returned = cx.evaluateString(sc, code, "haikuo-page.js", 1, null)
            val json = captured ?: when {
                // lazy/@lazyRule 代码直接 return 播放地址或条目数组时也认
                returned is String && returned.isNotBlank() ->
                    JSONArray().put(JSONObject().put("title", "播放")
                        .put("url", returned)).toString()
                returned is Scriptable -> jsToJson(cx, sc, returned)
                else -> throw HaikuoException("「${rule.title}」页面没有 setResult 出条目")
            }
            return itemsFromJson(json, myUrl)
        } catch (e: Limit) {
            throw HaikuoException("「${rule.title}」执行超时，已停止")
        } catch (e: HaikuoException) {
            throw e
        } catch (e: Exception) {
            throw HaikuoException(
                "「${rule.title}」运行失败：${e.message?.take(160) ?: e.javaClass.simpleName}")
        } finally {
            Context.exit()
        }
    }

    private fun installGlobals(
        cx: Context, sc: Scriptable, page: HaikuoPage, myUrl: String,
        onResult: (String) -> Unit,
    ) {
        fun put(name: String, fn: (Context, Array<out Any?>) -> Any) {
            ScriptableObject.putProperty(sc, name, object : BaseFunction() {
                override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                    args: Array<out Any?>): Any = fn(c, args)
            })
        }
        ScriptableObject.putProperty(sc, "MY_URL", myUrl)
        ScriptableObject.putProperty(sc, "MY_PAGE", page.page)
        ScriptableObject.putProperty(sc, "MY_TYPE", page.classId)
        ScriptableObject.putProperty(sc, "MY_CATE", page.className)
        ScriptableObject.putProperty(sc, "MY_KEYWORD", page.keyword)
        ScriptableObject.putProperty(sc, "input", page.keyword.ifBlank { myUrl })
        ScriptableObject.putProperty(sc, "KEY", page.keyword)
        ScriptableObject.putProperty(sc, "MY_KEY", page.keyword)
        ScriptableObject.putProperty(sc, "HOST", rule.host)
        ScriptableObject.putProperty(sc, "MY_TITLE", rule.title)
        put("setResult") { c, args -> onResult(jsToJson(c, sc, args.getOrNull(0))); Undefined.instance }
        put("setHomeResult") { c, args -> onResult(jsToJson(c, sc, args.getOrNull(0))); Undefined.instance }
        put("setSearchResult") { c, args -> onResult(jsToJson(c, sc, args.getOrNull(0))); Undefined.instance }
        put("fetch") { c, args -> doFetchCallback(c, sc, args, myUrl) }
        put("fetchPC") { c, args -> doFetchCallback(c, sc, args, myUrl) }
        put("request") { c, args -> doFetchCallback(c, sc, args, myUrl) }
        put("post") { c, args -> doFetchCallback(c, sc, args, myUrl, "POST") }
        put("toast") { _, args ->
            Context.toString(args.getOrNull(0)).takeIf { it.isNotBlank() }
                ?.let { onToast(it) }
            Undefined.instance
        }
        put("log") { _, _ -> Undefined.instance }
        put("print") { _, _ -> Undefined.instance }
        put("copy") { _, args ->
            onAction("copy", Context.toString(args.getOrNull(0))); Undefined.instance
        }
        put("refreshPage") { _, _ -> onAction("refresh", ""); Undefined.instance }
        put("back") { _, _ -> onAction("back", ""); Undefined.instance }
        // 变量：getVar/putVar 与 getMyVar/putMyVar 同为每小程序独立存储，
        // 第二参为默认值（海阔签名），clearVar() 无参清全部。
        fun varGet(prefix: String, args: Array<out Any?>): String {
            val k = prefix + Context.toString(args.getOrNull(0))
            return vars[k] ?: args.getOrNull(1)
                ?.takeIf { it !== Undefined.instance }
                ?.let { Context.toString(it) } ?: ""
        }
        fun varPut(prefix: String, args: Array<out Any?>): Any {
            vars[prefix + Context.toString(args.getOrNull(0))] =
                Context.toString(args.getOrNull(1))
            onVarsChanged(vars); return Undefined.instance
        }
        fun varClear(prefix: String, args: Array<out Any?>): Any {
            val k = Context.toString(args.getOrNull(0))
            if (k.isBlank() || k == "undefined") {
                vars.keys.removeAll { it.startsWith(prefix) }
            } else vars.remove(prefix + k)
            onVarsChanged(vars); return Undefined.instance
        }
        put("getVar") { _, args -> varGet("", args) }
        put("putVar") { _, args -> varPut("", args) }
        put("clearVar") { _, args -> varClear("", args) }
        put("getMyVar") { _, args -> varGet("my:", args) }
        put("putMyVar") { _, args -> varPut("my:", args) }
        put("clearMyVar") { _, args -> varClear("my:", args) }
        put("getItem") { _, args -> varGet("item:", args) }
        put("setItem") { _, args -> varPut("item:", args) }
        put("clearItem") { _, args -> varClear("item:", args) }
        put("parseDom") { _, args ->
            val html = Context.toString(args.getOrNull(0))
            val spec = Context.toString(args.getOrNull(1))
            extract(Jsoup.parse(html, myUrl), spec, myUrl)
        }
        put("parseDomForHtml") { _, args ->
            val html = Context.toString(args.getOrNull(0))
            val spec = Context.toString(args.getOrNull(1)).trim()
            // parseDomForHtml 语义是取选中节点 HTML；规格没写 &&Html 时补上，
            // 否则 extract 按纯选择器只回文本，规则拿不到内部链接
            val full = if (spec.endsWith("Html", true)) spec else "$spec&&Html"
            extract(Jsoup.parse(html, myUrl), full, myUrl)
        }
        put("parseDomForArray") { c, args ->
            val html = Context.toString(args.getOrNull(0))
            val selector = Context.toString(args.getOrNull(1))
            val items = chainSelect(Jsoup.parse(html, myUrl), selector)
                .map { it.outerHtml() }
            c.newArray(sc, Array<Any>(items.size) { items[it] })
        }
        put("urljoin") { _, args ->
            HaikuoClickRules.resolve(
                Context.toString(args.getOrNull(0)), Context.toString(args.getOrNull(1)))
        }
        put("md5") { _, args ->
            val text = Context.toString(args.getOrNull(0))
            java.security.MessageDigest.getInstance("MD5")
                .digest(text.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
        }
        put("base64Encode") { _, args ->
            java.util.Base64.getEncoder()
                .encodeToString(Context.toString(args.getOrNull(0)).toByteArray(Charsets.UTF_8))
        }
        put("base64Decode") { _, args ->
            val blob = Context.toString(args.getOrNull(0)).trim()
            val padded = blob + "=".repeat((4 - blob.length % 4) % 4)
            runCatching {
                String(java.util.Base64.getDecoder().decode(padded), Charsets.UTF_8)
            }.recoverCatching {
                String(java.util.Base64.getUrlDecoder().decode(padded), Charsets.UTF_8)
            }.getOrDefault("")
        }
        put("sha1") { _, args -> digestHex("SHA-1", Context.toString(args.getOrNull(0))) }
        put("sha256") { _, args -> digestHex("SHA-256", Context.toString(args.getOrNull(0))) }
        put("deleteItem") { _, args -> varClear("item:", args) }
        put("getTitle") { _, _ -> page.title }
        put("getUrl") { _, _ -> myUrl }
        // buildUrl(base, {k:v}) / getQuery(url[,key])：海阔常用拼链/取参
        put("buildUrl") { _, args ->
            val baseUrl = Context.toString(args.getOrNull(0))
            val params = args.getOrNull(1) as? Scriptable
            if (params == null) baseUrl else {
                val qs = params.ids.joinToString("&") { id ->
                    URLEncoder.encode(id.toString(), "UTF-8") + "=" +
                        URLEncoder.encode(
                            Context.toString(
                                ScriptableObject.getProperty(params, id.toString())),
                            "UTF-8")
                }
                if (qs.isBlank()) baseUrl
                else baseUrl + (if ("?" in baseUrl) "&" else "?") + qs
            }
        }
        put("getQuery") { _, args ->
            val url = Context.toString(args.getOrNull(0))
            val key = Context.toString(args.getOrNull(1))
            val query = url.substringAfter('?', "").substringBefore('#')
            val pairs = query.split('&').filter { it.isNotBlank() }.map {
                it.substringBefore('=') to runCatching {
                    java.net.URLDecoder.decode(it.substringAfter('=', ""), "UTF-8")
                }.getOrDefault(it.substringAfter('=', ""))
            }
            if (key.isBlank() || key == "undefined")
                pairs.joinToString("&") { "${it.first}=${it.second}" }
            else pairs.firstOrNull { it.first == key }?.second ?: ""
        }
        // aesEncode/aesDecode(data, key[, iv])：AES/CBC/PKCS5，key/iv 原始字节
        // （16/24/32）或 base64；解不了回空串不抛崩整页
        put("aesEncode") { _, args -> aesCrypt(true, args) }
        put("aesDecode") { _, args -> aesCrypt(false, args) }
        // lazyRule(fn)：把函数源码编码进条目 url，点击时引擎再执行解析播放。
        val lazyFn: (Context, Array<out Any?>) -> Any = { _, args ->
            val fn = args.getOrNull(0)
            val src = if (fn is org.mozilla.javascript.Function)
                Context.toString(fn) else Context.toString(fn)
            "lazy://" + java.util.Base64.getUrlEncoder().withoutPadding()
                .encodeToString(src.toByteArray(Charsets.UTF_8))
        }
        put("lazyRule", lazyFn)
        put("videoLazyRule", lazyFn)
        // require(url) / $.require(url)：拉远程 JS 在同一沙箱执行，
        // 取 $.exports / module.exports 返回，按地址缓存只拉一次。
        val requireFn: (Context, Array<out Any?>) -> Any = { c, args ->
            doRequire(c, sc, Context.toString(args.getOrNull(0)), myUrl)
        }
        put("require", requireFn)
        installDollar(cx, sc, requireFn)
    }

    private fun aesCrypt(encrypt: Boolean, args: Array<out Any?>): String {
        val data = Context.toString(args.getOrNull(0))
        fun keyBytes(raw: String): ByteArray? {
            val b = raw.toByteArray(Charsets.UTF_8)
            if (b.size in setOf(16, 24, 32)) return b
            val decoded = runCatching {
                java.util.Base64.getDecoder().decode(raw)
            }.getOrNull()
            return decoded?.takeIf { it.size in setOf(16, 24, 32) }
        }
        val key = keyBytes(Context.toString(args.getOrNull(1))) ?: return ""
        val ivRaw = Context.toString(args.getOrNull(2))
        val iv = if (ivRaw.isBlank() || ivRaw == "undefined") key.copyOf(16)
            else keyBytes(ivRaw)?.copyOf(16) ?: return ""
        return runCatching {
            val cipher = javax.crypto.Cipher.getInstance("AES/CBC/PKCS5Padding")
            cipher.init(
                if (encrypt) javax.crypto.Cipher.ENCRYPT_MODE
                else javax.crypto.Cipher.DECRYPT_MODE,
                javax.crypto.spec.SecretKeySpec(key, "AES"),
                javax.crypto.spec.IvParameterSpec(iv))
            if (encrypt) java.util.Base64.getEncoder()
                .encodeToString(cipher.doFinal(data.toByteArray(Charsets.UTF_8)))
            else String(cipher.doFinal(
                java.util.Base64.getDecoder().decode(data.trim())), Charsets.UTF_8)
        }.getOrDefault("")
    }

    /** fetch/request 三参回调形态：同步拉完再回调，返回值仍是响应文本。 */
    private fun doFetchCallback(
        cx: Context, sc: Scriptable, args: Array<out Any?>, myUrl: String,
        forceMethod: String = "",
    ): String {
        val result = doFetch(args, myUrl, forceMethod)
        (args.getOrNull(2) as? org.mozilla.javascript.Function)
            ?.call(cx, sc, sc, arrayOf(result))
        return result
    }

    private fun digestHex(algorithm: String, text: String): String =
        java.security.MessageDigest.getInstance(algorithm)
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun doRequire(cx: Context, sc: Scriptable, rawUrl: String, myUrl: String): Any {
        val url = HaikuoClickRules.resolve(myUrl, rawUrl)
        // 源码跨页缓存（每页新建引擎也不重拉 lib）；JS 对象不跨 Context 缓存
        val code = requireSourceCache[url] ?: fetch(url).also {
            if (requireSourceCache.size < 32) requireSourceCache[url] = it
        }
        val prevModule = ScriptableObject.getProperty(sc, "module")
        val prevExports = ScriptableObject.getProperty(sc, "exports")
        val module = cx.newObject(sc)
        val exports = cx.newObject(sc)
        ScriptableObject.putProperty(module, "exports", exports)
        ScriptableObject.putProperty(sc, "module", module)
        ScriptableObject.putProperty(sc, "exports", exports)
        val dollar = ScriptableObject.getProperty(sc, "$") as? Scriptable
        if (dollar != null) ScriptableObject.putProperty(dollar, "exports", exports)
        try {
            cx.evaluateString(sc, code, url, 1, null)
        } finally {
            // 还原页面全局，嵌套/多次 require 不互相污染 module/exports
            if (prevModule != null && prevModule !== Undefined.instance)
                ScriptableObject.putProperty(sc, "module", prevModule)
            if (prevExports != null && prevExports !== Undefined.instance)
                ScriptableObject.putProperty(sc, "exports", prevExports)
        }
        return ScriptableObject.getProperty(module, "exports")
            ?.takeIf { it !== Undefined.instance && it !== exports }
            ?: dollar?.let { ScriptableObject.getProperty(it, "exports") }
                ?.takeIf { it !== Undefined.instance }
            ?: exports
    }

    /** $ 工具对象：$.require / $.stringify / $.parseJSON / $.toString(fn)。 */
    private fun installDollar(
        cx: Context, sc: Scriptable,
        requireFn: (Context, Array<out Any?>) -> Any,
    ) {
        val dollar = object : BaseFunction() {
            override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                args: Array<out Any?>): Any = Undefined.instance
        }
        fun method(name: String, fn: (Context, Array<out Any?>) -> Any) {
            ScriptableObject.putProperty(dollar, name, object : BaseFunction() {
                override fun call(c: Context, s: Scriptable, thisObj: Scriptable,
                    args: Array<out Any?>): Any = fn(c, args)
            })
        }
        method("require", requireFn)
        method("stringify") { c, args -> jsToJson(c, sc, args.getOrNull(0)) }
        method("parseJSON") { c, args ->
            val json = ScriptableObject.getProperty(sc, "JSON") as? Scriptable
            val parse = json?.let { ScriptableObject.getProperty(it, "parse") }
                as? org.mozilla.javascript.Function
            parse?.call(c, sc, json, arrayOf(Context.toString(args.getOrNull(0))))
                ?: Undefined.instance
        }
        method("toString") { _, args -> Context.toString(args.getOrNull(0)) }
        ScriptableObject.putProperty(sc, "$", dollar)
    }

    private fun doFetch(
        args: Array<out Any?>, myUrl: String, forceMethod: String = "",
    ): String {
        val url = HaikuoClickRules.resolve(myUrl, Context.toString(args.getOrNull(0)))
        val headers = rule.headers.toMutableMap()
        var method = forceMethod.ifBlank { "GET" }; var body = ""
        // options 可为对象或 JSON 字符串（海阔两种写法都有）
        val optJson = (args.getOrNull(1) as? String)
            ?.let { runCatching { JSONObject(it) }.getOrNull() }
        if (optJson != null) {
            optJson.optJSONObject("headers")?.let { h ->
                h.keys().forEach { k -> headers[k] = h.optString(k) }
            }
            optJson.optString("method").takeIf { it.isNotBlank() }
                ?.let { method = it.uppercase() }
            body = optJson.optString("body")
        }
        (args.getOrNull(1) as? Scriptable)?.let { opt ->
            when (val h = ScriptableObject.getProperty(opt, "headers")) {
                is Scriptable -> h.ids.forEach { id ->
                    headers[id.toString()] =
                        Context.toString(ScriptableObject.getProperty(h, id.toString()))
                }
                is String -> runCatching { JSONObject(h) }.getOrNull()?.let { hj ->
                    hj.keys().forEach { k -> headers[k] = hj.optString(k) }
                }
                else -> Unit
            }
            val m = ScriptableObject.getProperty(opt, "method")
            if (m != null && m !== Undefined.instance) method = Context.toString(m).uppercase()
            // body 可为字符串或表单对象（对象按 k=v& 拼表单）
            when (val b = ScriptableObject.getProperty(opt, "body")) {
                null, Undefined.instance -> Unit
                is Scriptable -> body = b.ids.joinToString("&") { id ->
                    URLEncoder.encode(id.toString(), "UTF-8") + "=" +
                        URLEncoder.encode(
                            Context.toString(ScriptableObject.getProperty(b, id.toString())),
                            "UTF-8")
                }
                else -> body = Context.toString(b)
            }
        }
        if (body.isNotBlank() && method == "GET") method = "POST"
        return fetch(url, headers, method, body)
    }

    private fun fetch(url: String, headers: Map<String, String> = rule.headers,
                      method: String = "GET", body: String = ""): String =
        try {
            fetcher.fetch(url, headers, method, body)
        } catch (e: HaikuoException) { throw e }
        catch (e: Exception) {
            throw HaikuoException("请求失败：${e.message?.take(120) ?: "网络异常"}")
        }

    private fun jsToJson(cx: Context, sc: Scriptable, value: Any?): String = when (value) {
        null, Undefined.instance -> "[]"
        is String -> value
        else -> {
            val json = ScriptableObject.getProperty(sc, "JSON") as? Scriptable
            val stringify = json?.let { ScriptableObject.getProperty(it, "stringify") }
                as? org.mozilla.javascript.Function
            stringify?.call(cx, sc, json, arrayOf(value))
                ?.let { Context.toString(it) } ?: "[]"
        }
    }

    private fun itemsFromJson(json: String, myUrl: String): List<HaikuoItem> {
        val text = json.trim()
        if (text.isBlank() || text == "null") return emptyList()
        val array = runCatching { JSONArray(text) }.getOrNull()
            ?: runCatching { JSONObject(text).optJSONArray("data") }.getOrNull()
            ?: runCatching {
                // setResult 单个条目对象（非数组）也认
                JSONObject(text).takeIf { it.has("title") || it.has("url") }
                    ?.let { JSONArray().put(it) }
            }.getOrNull()
            ?: return emptyList()
        return (0 until array.length()).mapNotNull { i ->
            val o = array.optJSONObject(i) ?: return@mapNotNull null
            val title = cleanText(o.optString("title").ifBlank { o.optString("name") })
            // url 可为字符串 / 数组（多清晰度取首个）/ 对象 {url:…}
            val url = o.optString("url").ifBlank { o.optString("link") }.ifBlank {
                o.optJSONArray("url")?.optString(0).orEmpty()
            }.ifBlank {
                o.optJSONObject("url")?.optString("url").orEmpty()
            }
            val itemHeaders = mutableMapOf<String, String>()
            o.optJSONObject("headers")?.let { h ->
                h.keys().forEach { k -> itemHeaders[k] = h.optString(k) }
            }
            if (title.isBlank() && url.isBlank()) null else HaikuoItem(
                title = title,
                desc = cleanText(
                    o.optString("desc").ifBlank { o.optString("description") }),
                pic = HaikuoClickRules.resolve(myUrl, cleanPic(
                    o.optString("pic_url").ifBlank { o.optString("pic") }
                        .ifBlank { o.optString("img") })),
                // 纯相对链接按本页补全；@rule/@lazyRule/js:/协议链原样留给分发
                url = if (url.startsWith("/") || url.startsWith("./") ||
                    url.startsWith("../")) HaikuoClickRules.resolve(myUrl, url) else url,
                colType = o.optString("col_type").ifBlank { o.optString("colType") },
                headers = itemHeaders,
                baseUrl = myUrl,
            )
        }
    }

    /** 标题/描述里的 HTML 标签与实体清成纯文本。 */
    private fun cleanText(raw: String): String {
        val t = raw.trim()
        if ('<' !in t && '&' !in t) return t
        return runCatching { Jsoup.parse(t).text().trim() }.getOrDefault(t)
    }

    /** 图片地址剥 @Referer=… 类头后缀，否则图片加载必失败。 */
    private fun cleanPic(raw: String): String {
        val t = raw.trim()
        val at = t.indexOf('@', t.indexOf("://").coerceAtLeast(0) + 3)
        return if (at > 0 && '=' in t.substring(at)) t.substring(0, at) else t
    }

    companion object {
        private val requireSourceCache =
            java.util.concurrent.ConcurrentHashMap<String, String>()
        private val sharedClient: OkHttpClient by lazy {
            OkHttpClient.Builder()
                .connectTimeout(15, TimeUnit.SECONDS)
                .readTimeout(30, TimeUnit.SECONDS)
                .followRedirects(true)
                .build()
        }

        fun defaultFetcher(): HaikuoFetcher = HaikuoFetcher { url, headers, method, body ->
            val builder = Request.Builder().url(url)
            headers.forEach { (k, v) -> builder.header(k, v) }
            if (headers.keys.none { it.equals("User-Agent", true) })
                builder.header("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
                        "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36")
            // 规则声明的 Content-Type（JSON POST 等）必须真用上，
            // 写死表单类型会让接口拒收；PUT/PATCH/DELETE 同理真发不降级 GET
            val contentType = headers.entries
                .firstOrNull { it.key.equals("Content-Type", true) }?.value
                ?: "application/x-www-form-urlencoded"
            when (method.uppercase()) {
                "POST", "PUT", "PATCH", "DELETE" -> builder.method(
                    method.uppercase(),
                    body.toRequestBody(contentType.toMediaTypeOrNull()))
                else -> builder.get()
            }
            sharedClient.newCall(builder.build()).execute().use { resp ->
                if (!resp.isSuccessful)
                    throw HaikuoException("HTTP ${resp.code}")
                resp.body?.string().orEmpty()
            }
        }
    }
}
