package dev.yingzhou.app.subscription.rule

import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.YingzhouException
import dev.yingzhou.app.subscription.SubscriptionParser
import org.json.JSONObject
import org.jsoup.Jsoup
import java.net.URLEncoder

/**
 * XBPQ / XYQ 规则引擎共享层（21 条补充，用户 2026-12-19 拍板「规则先行回退 jar」）。
 *
 * 两方言同名符号三义，必须分开解析（见 compat-expand-20261219/xbpq-xyq-research.md）：
 * XBPQ 的 `&&` 是截取前后界、`||` 是按分类指定截取；
 * XYQ 的 `&&` 是 JSoup 选择器链步进、`||` 是备选链。
 * 本文件只放与方言无关的：方言判定、JSONC 容错、请求头/模板/文本清洗、
 * 播放页嗅探与人话错误。规则是数据不是代码，不执行任何第三方脚本。
 */
enum class RuleDialect { XBPQ, XYQ }

object RuleSite {
    // csp_XBPQ / csp_XYQHiker / csp_XYQ，允许 _后缀形（csp_XYQHiker_兔小贝）。
    // csp_XYQHikerAL 是网盘版，不在本引擎范围，明确不命中、仍走 jar。
    private val pattern = Regex("(?i)^(csp_)?(XBPQ|XYQHiker|XYQ)([_\\-].*)?$")

    fun dialectOf(api: String): RuleDialect? {
        val match = pattern.matchEntire(api.trim()) ?: return null
        return if (match.groupValues[2].equals("XBPQ", true)) RuleDialect.XBPQ else RuleDialect.XYQ
    }

    fun isRuleApi(api: String): Boolean = dialectOf(api) != null
}

/** 规则层失败：message 必须是人话（不带英文类名），供回退判定与最终提示共用。 */
class RuleException(message: String) : Exception(message)

fun ruleFail(message: String): Nothing = throw RuleException(message)

/** 一次抓页结果：正文 + 重定向后的最终地址（相对链接解析基准）。 */
data class RulePage(val text: String, val finalUrl: String)

/**
 * 抓页函数由 RuleSourceRepository 注入（SharedHttp，含 DoH）。
 * 单测注入假抓页，不联网。postBody 非空时以表单方式 POST。
 */
typealias RuleFetch = suspend (url: String, headers: Map<String, String>, postBody: String?) -> RulePage

const val RULE_PC_UA =
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36"
const val RULE_MOBILE_UA =
    "Mozilla/5.0 (Linux; Android 13; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"

/** JSONC 容错：去字符串外的 // 与 /* */ 注释、尾逗号，再交给 JSONObject。 */
fun parseRuleJson(text: String): JSONObject {
    val cleaned = stripJsonComments(text).replace(Regex(",\\s*([}\\]])"), "$1")
    return try {
        JSONObject(cleaned)
    } catch (_: Exception) {
        ruleFail("规则文件不是有效的 JSON，无法按规则运行")
    }
}

private fun stripJsonComments(text: String): String {
    val out = StringBuilder(text.length)
    var i = 0
    var inString = false
    var escaped = false
    while (i < text.length) {
        val c = text[i]
        if (inString) {
            out.append(c)
            when {
                escaped -> escaped = false
                c == '\\' -> escaped = true
                c == '"' -> inString = false
            }
            i++
            continue
        }
        when {
            c == '"' -> { inString = true; out.append(c); i++ }
            c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                while (i < text.length && text[i] != '\n') i++
            }
            c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                i += 2
                while (i + 1 < text.length && !(text[i] == '*' && text[i + 1] == '/')) i++
                i = minOf(i + 2, text.length)
            }
            else -> { out.append(c); i++ }
        }
    }
    return out.toString()
}

/**
 * 请求头字段解析，两方言共用形态：
 * 「手机」→移动 UA；「电脑/PC」→桌面 UA；`键$值#键$值` 集；
 * 值里的 手机/MOBILE_UA/PC_UA 常量替换为对应 UA。
 */
fun parseRuleHeaders(raw: String, defaultMobile: Boolean = false): Map<String, String> {
    val text = raw.trim()
    if (text.isEmpty()) return mapOf("User-Agent" to if (defaultMobile) RULE_MOBILE_UA else RULE_PC_UA)
    if (text == "手机") return mapOf("User-Agent" to RULE_MOBILE_UA)
    if (text == "电脑" || text.equals("PC", true)) return mapOf("User-Agent" to RULE_PC_UA)
    val headers = linkedMapOf<String, String>()
    for (part in text.split('#')) {
        val pair = part.split('$', limit = 2)
        if (pair.size != 2) continue
        val key = pair[0].trim()
        var value = pair[1].trim()
        value = when (value) {
            "手机", "MOBILE_UA" -> RULE_MOBILE_UA
            "电脑", "PC_UA" -> RULE_PC_UA
            else -> value
        }
        if (key.isNotEmpty() && value.isNotEmpty() &&
            key.matches(Regex("[!#$%&'*+.^_`|~0-9A-Za-z-]+")) && '\r' !in value && '\n' !in value &&
            !key.equals("host", true)
        ) headers[key] = value
    }
    if (headers.keys.none { it.equals("User-Agent", true) }) {
        headers["User-Agent"] = if (defaultMobile) RULE_MOBILE_UA else RULE_PC_UA
    }
    return headers
}

/** URL 模板占位符填充；未知占位符填空，避免把 {xxx} 原样发给源站。 */
fun fillTemplate(template: String, values: Map<String, String>): String =
    Regex("\\{([A-Za-z]+)}").replace(template) { values[it.groupValues[1]].orEmpty() }

fun urlEncode(value: String): String = URLEncoder.encode(value, "UTF-8").replace("+", "%20")

/** 规则里出现的地址只允许 http/https；clan://、file:// 一律拒绝（不读本地任意文件）。 */
fun requireHttpUrl(url: String, what: String = "规则地址"): String {
    val trimmed = url.trim()
    if (!trimmed.startsWith("http://", true) && !trimmed.startsWith("https://", true)) {
        ruleFail("$what 不是可访问的网络地址，已拒绝")
    }
    return trimmed
}

fun resolveRuleUrl(base: String, value: String): String {
    val trimmed = value.trim()
    if (trimmed.isEmpty()) return ""
    if (trimmed.startsWith("clan://", true) || trimmed.startsWith("file:", true)) return ""
    return SubscriptionParser.resolve(base, trimmed)
}

fun originOf(url: String): String {
    val match = Regex("^(https?://[^/]+)").find(url.trim()) ?: return url
    return match.groupValues[1]
}

/** HTML 片段转纯文本（去标签、解实体、压空白）。 */
fun cleanText(html: String): String {
    if (html.isBlank()) return ""
    val text = if ('<' in html) Jsoup.parseBodyFragment(html).text() else html
    return text.replace(Regex("\\s+"), " ").trim()
}

/** 集名/线路名清洗：vod_play_url 的 $ # 分隔符不能出现在名字里。 */
fun cleanEpisodeName(name: String): String =
    cleanText(name).replace('$', ' ').replace('#', ' ').replace(Regex("\\s+"), " ").trim()
        .ifBlank { "正片" }

/** 把线路组拼成 TVBox 的 vod_play_from / vod_play_url（$$$ 分线、# 分集、$ 分名链）。 */
fun playFields(groups: List<Pair<String, List<Pair<String, String>>>>): Pair<String, String> {
    val usable = groups.filter { it.second.isNotEmpty() }
    val from = usable.joinToString("$$$") { cleanEpisodeName(it.first) }
    val url = usable.joinToString("$$$") { group ->
        group.second.joinToString("#") { "${cleanEpisodeName(it.first)}$${it.second}" }
    }
    return from to url
}

fun isDirectMedia(url: String): Boolean {
    val path = url.substringBefore('?').substringBefore('#').lowercase()
    return listOf(".m3u8", ".mp4", ".flv", ".mkv", ".avi", ".mov", ".mp3", ".m4a", ".aac")
        .any { path.endsWith(it) } || "#isVideo=true" in url
}

/**
 * 播放页嗅探（两方言共用）：MacPlayer 的 player_aaaa url 字段优先，
 * 其次按嗅探词找媒体地址，最后通用媒体后缀正则。过滤词命中的地址排除。
 * 找不到返回空，调用方以 parse=1 交现有解析/WebView 嗅探链兜底。
 */
fun sniffMediaUrl(html: String, keywords: List<String>, filters: List<String>): String {
    fun acceptable(url: String): Boolean =
        url.startsWith("http") && filters.none { it.isNotBlank() && it in url }
    // player_aaaa={...,"url":"..."}，url 可能是明文、\/ 转义或 base64。
    Regex(""""url"\s*:\s*"([^"]+)"""").findAll(html).forEach { match ->
        var candidate = match.groupValues[1].replace("\\/", "/")
        if (!candidate.startsWith("http")) {
            candidate = runCatching {
                String(java.util.Base64.getDecoder().decode(candidate), Charsets.UTF_8)
            }.getOrDefault("")
        }
        if (acceptable(candidate) && (isDirectMedia(candidate) || keywords.any { it in candidate })) {
            return candidate
        }
    }
    val urlPattern = Regex("""https?://[^\s"'<>\\]+""")
    val candidates = urlPattern.findAll(html).map { it.value.trimEnd(')', ']', '}') }.toList()
    if (keywords.isNotEmpty()) {
        candidates.firstOrNull { url -> acceptable(url) && keywords.any { it.isNotBlank() && it in url } }
            ?.let { return it }
    }
    return candidates.firstOrNull { acceptable(it) && isDirectMedia(it) }.orEmpty()
}

/** 详情页名称/海报的通用兜底（规则没给标题字段时）。 */
fun pageTitle(html: String, baseUrl: String): String {
    val doc = Jsoup.parse(html, baseUrl)
    val h1 = doc.selectFirst("h1")?.text()?.trim().orEmpty()
    if (h1.isNotBlank()) return h1
    return doc.title().substringBefore('-').substringBefore('|').trim()
}

fun pagePoster(html: String, baseUrl: String): String {
    val doc = Jsoup.parse(html, baseUrl)
    val og = doc.selectFirst("meta[property=og:image]")?.attr("content").orEmpty()
    if (og.isNotBlank()) return resolveRuleUrl(baseUrl, og)
    val img = doc.selectFirst("img[src], img[data-original]")
    val src = img?.attr("data-original")?.ifBlank { img.attr("src") }.orEmpty()
    return if (src.isBlank()) "" else resolveRuleUrl(baseUrl, src)
}

/** 规则引擎五动作的统一入口形状，与 jar/py 同签名、同模型。 */
interface RuleEngine {
    suspend fun home(): dev.yingzhou.app.data.HomeData
    suspend fun category(tid: String, page: Int, filters: Map<String, String>): dev.yingzhou.app.data.PageData
    suspend fun detail(id: String): Vod?
    suspend fun search(keyword: String, page: Int): dev.yingzhou.app.data.PageData
    suspend fun player(flag: String, id: String): PlayerData
}

/**
 * 回退判定（纯函数，单测锁定）：
 * 规则成功且核心结果非空 → 用规则；规则抛错或核心为空且有 spider → 回退 jar；
 * 无 spider 时规则抛错给人话、核心为空按空结果返回（搜索无结果/末页是合法空）。
 */
enum class RuleOutcome { USE_RULE, FALLBACK_JAR, RULE_ERROR, EMPTY_OK }

fun decideRuleOutcome(ruleFailed: Boolean, coreEmpty: Boolean, hasSpider: Boolean, emptyIsLegit: Boolean): RuleOutcome = when {
    !ruleFailed && !coreEmpty -> RuleOutcome.USE_RULE
    hasSpider -> RuleOutcome.FALLBACK_JAR
    ruleFailed -> RuleOutcome.RULE_ERROR
    emptyIsLegit -> RuleOutcome.EMPTY_OK
    else -> RuleOutcome.RULE_ERROR
}

/** 两条路都失败时的人话汇总，不带英文类名。 */
fun combinedRuleJarError(siteName: String, ruleMessage: String, jarError: Throwable): YingzhouException {
    val jarMessage = (jarError as? YingzhouException)?.message
        ?: "JAR 运行失败，请更新接口后重试"
    return YingzhouException(
        "$siteName：规则与 JAR 两条路都失败。规则：$ruleMessage；JAR：$jarMessage",
    )
}
