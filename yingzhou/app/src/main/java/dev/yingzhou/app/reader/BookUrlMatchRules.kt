package dev.yingzhou.app.reader

import java.net.URI

/**
 * 粘贴网址加书的反查源纯规则（学 Archive 思路、独立重写）：
 * 先按源声明的 bookUrlPattern 匹配，再按域名反查；同级多命中交用户选，
 * 绝不猜一个就打开。网址本身不落盘、不进日志文案。
 */

/** 反查所需的最小书源事实。非 Legado 源只有站点地址、没有 pattern。 */
data class UrlSourceCandidate(
    val id: String,
    val name: String,
    /** bookSourceUrl 或站点 api 地址；只取其域名参与反查。 */
    val sourceUrl: String,
    /** 源声明的详情地址正则；空＝未声明。 */
    val bookUrlPattern: String = "",
    val enabled: Boolean = true,
)

enum class BookUrlMatchVia(val label: String) {
    PATTERN_FULL("地址规则匹配"),
    PATTERN_PART("地址规则匹配"),
    DOMAIN("域名匹配"),
}

sealed interface BookUrlMatch {
    /** 唯一最优命中，可直接打开详情加书。 */
    data class Matched(val candidate: UrlSourceCandidate, val via: BookUrlMatchVia) : BookUrlMatch

    /** 同级多源命中，须用户挑一个。 */
    data class Ambiguous(val candidates: List<UrlSourceCandidate>, val via: BookUrlMatchVia) : BookUrlMatch

    /** 无命中；[reason] 是给用户看的一句话下一步。 */
    data class None(val reason: String) : BookUrlMatch
}

private val URL_IN_TEXT = Regex("""https?://[^\s<>"'，。；、）】》]+""", RegexOption.IGNORE_CASE)
private val BARE_HOST = Regex("""^[\w-]+(\.[\w-]+)+(:\d+)?([/?#]\S*)?$""")

/**
 * 从粘贴文本里提取书籍网址：优先文本中第一个 http(s) 链接（分享文案常带书名）；
 * 整段是裸域名/路径时补 https。提取不出或域名无效返回 null。
 */
fun extractBookUrl(pasted: String): String? {
    val text = pasted.trim()
    if (text.isEmpty()) return null
    val found = URL_IN_TEXT.find(text)?.value?.trimEnd('.', ',', ';', ':', '!', '?', ')', ']', '}')
        ?: text.takeIf { BARE_HOST.matches(it) }?.let { "https://$it" }
        ?: return null
    val uri = runCatching { URI(found) }.getOrNull() ?: return null
    if (uri.scheme?.lowercase() !in setOf("http", "https")) return null
    if (uri.host.isNullOrBlank() || '.' !in uri.host) return null
    return found
}

private fun hostOf(url: String): String =
    runCatching { URI(url.trim()).host }.getOrNull()?.lowercase()?.removePrefix("www.").orEmpty()

/** 域名命中：同域或网址是源域名的子域（如 m.example.com 对 example.com）。 */
private fun domainMatches(bookHost: String, sourceHost: String): Boolean =
    bookHost.isNotEmpty() && sourceHost.isNotEmpty() &&
        (bookHost == sourceHost || bookHost.endsWith(".$sourceHost"))

/**
 * 反查顺序：pattern 全匹配 > pattern 部分匹配 > 域名。禁用源不参与；
 * pattern 本身写坏（正则非法）时跳过该源的 pattern、仍可走域名。
 */
fun matchBookUrl(bookUrl: String, candidates: List<UrlSourceCandidate>): BookUrlMatch {
    val url = extractBookUrl(bookUrl)
        ?: return BookUrlMatch.None("没识别出有效网址，请粘贴书籍详情页链接")
    val pool = candidates.filter { it.enabled && it.id.isNotBlank() }.distinctBy { it.id }
    if (pool.isEmpty()) return BookUrlMatch.None("还没有启用的书源，先导入或启用书源再粘贴网址")

    fun tier(via: BookUrlMatchVia, hits: List<UrlSourceCandidate>): BookUrlMatch? = when {
        hits.size == 1 -> BookUrlMatch.Matched(hits.single(), via)
        hits.size > 1 -> BookUrlMatch.Ambiguous(hits, via)
        else -> null
    }

    val patterns = pool.mapNotNull { candidate ->
        val raw = candidate.bookUrlPattern.trim()
        if (raw.isEmpty()) null
        else runCatching { Regex(raw) }.getOrNull()?.let { candidate to it }
    }
    tier(BookUrlMatchVia.PATTERN_FULL,
        patterns.filter { (_, regex) -> regex.matches(url) }.map { it.first })?.let { return it }
    tier(BookUrlMatchVia.PATTERN_PART,
        patterns.filter { (_, regex) -> regex.containsMatchIn(url) }.map { it.first })?.let { return it }

    val bookHost = hostOf(url)
    tier(BookUrlMatchVia.DOMAIN,
        pool.filter { domainMatches(bookHost, hostOf(it.sourceUrl)) })?.let { return it }

    return BookUrlMatch.None("没有书源能打开这个网址，可先导入对应站点的书源")
}
