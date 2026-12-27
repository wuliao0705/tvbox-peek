package dev.yingzhou.app.plugin.haikuo

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.util.Base64

// 作者：无聊
// 海阔口令导入兼容（哥哥 2026-12-26：海阔很多是复杂口令导入）。
// 真实生态口令形态（逐类认，不猜）：
//  1. 海阔视界首页频道规则【标题】￥home_rule_url￥https://…（链接口令）
//  2. ￥home_rule￥{规则JSON}（内嵌口令，可多条混在一段话里）
//  3. 云6oooole/xxxxxx/<id>（云剪贴板口令，含 $云…$b@import=js:… 复杂式）
//  4. https://pasteme.tyrantg.com/xxxxxx/<id>（云剪贴板直链）
//  5. https://…@import=js:eval(base64Decode('…'))（链接+导入脚本后缀）
//  6. 云口令：标题￥<载荷>￥源名(云N)@import=…（载荷是链接/JSON/base64 时直解；
//     AES 加密的 paste 短链无海阔 sharePaste 后端解不了，明说不支持不假装）
//  7. 合集：规则 JSON 数组 / {data|list|rules:[…]} 包装（道长仓库等）
//  8. 整段 base64 / URL 编码 / 转义 JSON 字符串
//  9. 一段话里多条口令（名称：口令 逐行混排）批量全认
// 解析只做提取与分流，拉取/落盘由调用方递归展开（拉回内容可再是口令/合集）。

sealed class HaikuoPasswordCandidate {
    abstract val hintTitle: String
    abstract val dedupeKey: String

    /** 内嵌规则文本（JSON / JS 对象 / js: 代码 / 合集文本）。 */
    data class Inline(val text: String, override val hintTitle: String = "") :
        HaikuoPasswordCandidate() {
        override val dedupeKey: String get() = "inline:" + HaikuoRuleParser.idOf(text)
    }

    /** 需要拉取的链接（拉回后递归再解析）。 */
    data class Remote(val url: String, override val hintTitle: String = "") :
        HaikuoPasswordCandidate() {
        override val dedupeKey: String get() = "url:$url"
    }

    /** 认得出但解不了（如 AES 云口令），明说原因。 */
    data class Unsupported(
        val reason: String, override val hintTitle: String = "",
        val payload: String = "",
    ) : HaikuoPasswordCandidate() {
        // 同名同因不同载荷是两条口令，不能去重成一条少报失败数
        override val dedupeKey: String
            get() = "unsupported:$hintTitle:$reason:${payload.hashCode()}"
    }
}

object HaikuoPassword {

    private val URL_TAIL_TRIM = charArrayOf('。', '，', ',', '；', ';', ')', '）', ']', '】', '"', '\'', '>', '￥')

    /** 从任意粘贴文本提取全部口令候选（批量、去重、保序）。 */
    fun extract(rawText: String): List<HaikuoPasswordCandidate> {
        val text = unescapeHtml(rawText).trim().trimStart('﻿')
        if (text.isBlank()) return emptyList()
        val out = mutableListOf<HaikuoPasswordCandidate>()
        fun add(c: HaikuoPasswordCandidate) {
            if (out.none { it.dedupeKey == c.dedupeKey }) out += c
        }

        // 1) ￥home_rule_url￥链接（含海阔视界…【标题】前缀）
        Regex("""￥\s*home_rule_url\s*￥\s*(https?://[^\s￥"'<>]+)""")
            .findAll(text).forEach { m ->
                add(HaikuoPasswordCandidate.Remote(
                    cleanUrl(m.groupValues[1]), hintBefore(text, m.range.first)))
            }

        // 2) ￥home_rule￥内嵌（JSON 对象/数组、base64、链接），排除 home_rule_url
        Regex("""￥\s*home_rule(?!_url)[A-Za-z0-9_]*\s*￥""").findAll(text).forEach { m ->
            val rest = text.substring(m.range.last + 1).trimStart()
            val hint = hintBefore(text, m.range.first)
            when {
                rest.startsWith("{") || rest.startsWith("[") ->
                    braceSlice(rest)?.let { add(HaikuoPasswordCandidate.Inline(it, hint)) }
                rest.startsWith("http://") || rest.startsWith("https://") ->
                    add(HaikuoPasswordCandidate.Remote(
                        cleanUrl(rest.substringBefore('\n').substringBefore(' ')), hint))
                else -> {
                    val blob = rest.takeWhile { !it.isWhitespace() && it != '￥' }
                    decodeBase64Rule(blob)?.let { add(HaikuoPasswordCandidate.Inline(it, hint)) }
                        ?: if (blob.isNotBlank()) add(HaikuoPasswordCandidate.Unsupported(
                            "home_rule 口令载荷识别不了（不是 JSON/链接/base64）", hint))
                        else Unit
                }
            }
        }

        // 3) 云口令：标题￥载荷￥源名(云N)@import=…（载荷可解则解，AES 明说）
        Regex("""云口令\s*[:：]?\s*([^￥\n]{0,60})￥([^￥\s]{4,})￥([^\n@]{0,60})@import=""")
            .findAll(text).forEach { m ->
                val title = m.groupValues[1].trim()
                val payload = m.groupValues[2].trim()
                val name = m.groupValues[3].trim()
                add(payloadCandidate(payload, title.ifBlank { name })
                    ?: HaikuoPasswordCandidate.Unsupported(
                        "云口令载荷是海阔 AES 加密短链，映舟无海阔云剪贴板后端解不了；" +
                            "请在海阔里打开后导出规则 JSON/链接口令再导入",
                        title.ifBlank { name }, payload))
            }

        // 4) 云剪贴板：云6oooole/xxxxxx/<id>（含 $云…$b@import 复杂式）
        Regex("""云\s*6\s*oooole/xxxxxx/([A-Za-z0-9_-]{6,})""").findAll(text).forEach { m ->
            add(HaikuoPasswordCandidate.Remote(
                "https://pasteme.tyrantg.com/xxxxxx/${m.groupValues[1]}",
                hintBefore(text, m.range.first)))
        }
        // pasteme 直链（xxxxxx 段或普通 paste 路径）
        Regex("""https?://pasteme\.tyrantg\.com/[^\s￥"'<>]+""").findAll(text).forEach { m ->
            add(HaikuoPasswordCandidate.Remote(cleanUrl(m.value), hintBefore(text, m.range.first)))
        }
        // netcut 剪贴板链接
        Regex("""https?://netcut\.cn/p/[A-Za-z0-9_-]+""").findAll(text).forEach { m ->
            add(HaikuoPasswordCandidate.Remote(m.value, hintBefore(text, m.range.first)))
        }

        // 5) 链接@import=js:…（导入脚本后缀剥掉，拉链接本体递归解析）
        Regex("""(https?://[^\s￥"'<>@]+)@import=""").findAll(text).forEach { m ->
            add(HaikuoPasswordCandidate.Remote(cleanUrl(m.groupValues[1]),
                hintBefore(text, m.range.first)))
        }

        // 6) hiker:// 链接里嵌的 http 链接
        Regex("""hiker://[^\s￥"'<>]+""").findAll(text).forEach { m ->
            val inner = Regex("""https?://[^\s￥"'<>]+""").find(m.value)?.value
            if (inner != null) add(HaikuoPasswordCandidate.Remote(cleanUrl(inner),
                hintBefore(text, m.range.first)))
            else add(HaikuoPasswordCandidate.Unsupported(
                "hiker:// 口令未内嵌规则链接，映舟解不了", hintBefore(text, m.range.first)))
        }

        if (out.isNotEmpty()) {
            // 混排批量：一段话里口令之外还夹着裸规则 JSON / 裸链接时一并认，
            // 不因先认出口令就把后面的丢掉。只在短粘贴文本里扫裸链接，
            // 避免递归拉回的 HTML 落地页把导航链接全当规则拉。
            if (text.length <= 4000) {
                var brace = text.indexOf('{')
                var bareCount = 0
                while (brace >= 0 && bareCount < 20) {
                    val slice = braceSlice(text.substring(brace))
                    if (slice != null && ("find_rule" in slice || "home_rule" in slice ||
                            ("title" in slice && "一级" in slice))) {
                        add(HaikuoPasswordCandidate.Inline(slice, hintBefore(text, brace)))
                        bareCount++
                        brace = text.indexOf('{', brace + slice.length)
                    } else brace = text.indexOf('{', brace + 1)
                }
                // 裸链接只认像规则链接的（.json/.js/.txt/raw/paste/rule）
                // 或独占一行带短标题的；规则 JSON 内部的站点链接不算。
                val inlineTexts = out.filterIsInstance<HaikuoPasswordCandidate.Inline>()
                    .map { it.text }
                val matches = Regex("""https?://[^\s￥"'<>]+""").findAll(text).toList()
                if (matches.size <= 20) matches.forEach { m ->
                    val url = cleanUrl(m.value)
                    if (url.length <= 10 || inlineTexts.any { url in it }) return@forEach
                    val line = text.substring(
                        text.lastIndexOf('\n', m.range.first) + 1,
                        text.indexOf('\n', m.range.last).takeIf { it >= 0 } ?: text.length)
                    val likely = Regex("""\.(json|js|txt)(\?|$)""").containsMatchIn(url) ||
                        "raw" in url || "paste" in url || "rule" in url
                    if (likely || line.length - m.value.length <= 30)
                        add(HaikuoPasswordCandidate.Remote(url, hintBefore(text, m.range.first)))
                }
            }
            return out
        }

        // 以下为整段形态（无口令标记时才判，避免散文里的无关链接被误拉）
        // 7) 整段就是规则 JSON / 合集数组 / var rule / js: 代码
        if (text.startsWith("{") || text.startsWith("[") ||
            Regex("""(?:var|let|const)\s+rule\s*=""").containsMatchIn(text) ||
            text.startsWith("js:") || "setResult" in text) {
            return listOf(HaikuoPasswordCandidate.Inline(text))
        }
        // 8) 转义 JSON 字符串 "{\\"title\\":…}"
        unescapeJsonString(text)?.let {
            return listOf(HaikuoPasswordCandidate.Inline(it))
        }
        // 9) URL 编码整段
        if (text.contains("%7B", ignoreCase = true) || text.contains("%5B", ignoreCase = true)) {
            runCatching { URLDecoder.decode(text, "UTF-8") }.getOrNull()
                ?.takeIf { it.trimStart().startsWith("{") || it.trimStart().startsWith("[") }
                ?.let { return listOf(HaikuoPasswordCandidate.Inline(it)) }
        }
        // 10) 整段 base64 规则
        decodeBase64Rule(text.replace(Regex("""\s+"""), ""))?.let {
            return listOf(HaikuoPasswordCandidate.Inline(it))
        }
        // 11) 纯链接清单（一行一条或空格分隔，批量）
        val urls = Regex("""https?://[^\s￥"'<>]+""").findAll(text)
            .map { cleanUrl(it.value) }.filter { it.length > 10 }.toList()
        if (urls.isNotEmpty() && text.replace(Regex("""https?://[^\s￥"'<>]+"""), "")
                .replace(Regex("""[\s:：,，;；、]"""), "").length <= urls.size * 24) {
            // 散文里带标题的链接清单也认（标题在链接前一行/同行冒号前）
            return urls.map { HaikuoPasswordCandidate.Remote(it) }
                .distinctBy { it.dedupeKey }
        }
        return emptyList()
    }

    /** 合集拆分：数组/包装对象拆成逐条规则文本；单规则原样一条。 */
    fun splitRules(text: String): List<String> {
        val t = text.trim()
        // 数组合集
        if (t.startsWith("[")) {
            val arr = runCatching { JSONArray(t) }.getOrNull() ?: return listOf(text)
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                when (val e = arr.opt(i)) {
                    is JSONObject -> out += splitRules(e.toString())
                    is JSONArray -> out += splitRules(e.toString())
                    is String -> if (e.isNotBlank()) out += e
                }
            }
            return out.ifEmpty { listOf(text) }
        }
        if (t.startsWith("{")) {
            val o = runCatching { JSONObject(t) }.getOrNull() ?: return listOf(text)
            // 本身就是规则（有一级/find_rule）时 data 等字段是规则自有数据，
            // 不能当合集包装拆掉把规则本体丢了
            val isRule = o.has("find_rule") || o.has("一级") || o.has("home_rule")
            if (!isRule) {
            // 包装合集 {data|list|rules|items|home_rules:[…]}
            for (key in listOf("data", "list", "rules", "items", "home_rules", "result")) {
                // 值是字符串时可能是内嵌 JSON 合集/口令，交调用方递归再拆
                val strVal = o.optString(key)
                if (strVal.isNotBlank() && (strVal.trimStart().startsWith("[") ||
                        strVal.trimStart().startsWith("{")))
                    return splitRules(strVal)
                if (strVal.isNotBlank() && "home_rule" in strVal)
                    return listOf(strVal)
                o.optJSONObject(key)?.let { inner ->
                    if (inner.has("title") || inner.has("find_rule") || inner.has("一级"))
                        return splitRules(inner.toString())
                }
                val arr = o.optJSONArray(key) ?: continue
                if (arr.length() == 0) continue
                val out = mutableListOf<String>()
                for (i in 0 until arr.length()) {
                    when (val e = arr.opt(i)) {
                        is JSONObject -> out += splitRules(e.toString())
                        is JSONArray -> out += splitRules(e.toString())
                        is String -> if (e.isNotBlank()) out += e
                    }
                }
                if (out.isNotEmpty()) return out
            }
            }
            // {rule:{…}} / {rule:"…口令…"} 单层包装
            o.optJSONObject("rule")?.let { return splitRules(it.toString()) }
            o.optString("rule").takeIf { it.isNotBlank() }?.let { return listOf(it) }
        }
        return listOf(text)
    }

    /** 载荷直解：链接 / JSON / base64 规则；解不了返回 null。 */
    private fun payloadCandidate(payload: String, hint: String): HaikuoPasswordCandidate? = when {
        payload.startsWith("http://") || payload.startsWith("https://") ->
            HaikuoPasswordCandidate.Remote(cleanUrl(payload), hint)
        payload.startsWith("{") || payload.startsWith("[") ->
            HaikuoPasswordCandidate.Inline(payload, hint)
        else -> decodeBase64Rule(payload)?.let { HaikuoPasswordCandidate.Inline(it, hint) }
    }

    /** base64（标准/URL 安全/缺 padding）解出规则文本才认。 */
    fun decodeBase64Rule(blob: String): String? {
        val b = blob.trim()
        if (b.length < 40 || !b.all { it.isLetterOrDigit() || it in "+/=_-" }) return null
        val padded = b + "=".repeat((4 - b.length % 4) % 4)
        val bytes = runCatching { Base64.getDecoder().decode(padded) }.getOrNull()
            ?: runCatching { Base64.getUrlDecoder().decode(padded) }.getOrNull()
            ?: return null
        val decoded = runCatching { String(bytes, Charsets.UTF_8) }.getOrNull() ?: return null
        val t = decoded.trim()
        val looksRule = t.startsWith("{") || t.startsWith("[") || t.startsWith("js:") ||
            "home_rule" in t || "find_rule" in t || "setResult" in t || "云6oooole" in t
        return if (looksRule) decoded else null
    }

    private fun unescapeJsonString(text: String): String? {
        val t = text.trim()
        if (!t.startsWith("\"")) return null
        val inner = runCatching { JSONObject("{\"v\":$t}").optString("v") }.getOrNull()
            ?: return null
        val s = inner.trim()
        return if (s.startsWith("{") || s.startsWith("[") || "home_rule" in s) inner else null
    }

    /** 从 { 或 [ 起按括号配平截取（字符串内括号不算）。 */
    fun braceSlice(s: String): String? {
        if (s.isEmpty() || (s[0] != '{' && s[0] != '[')) return null
        var depth = 0; var inStr = false; var esc = false; var quote = '"'
        for (i in s.indices) {
            val c = s[i]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == quote) inStr = false
            } else when (c) {
                '"', '\'', '`' -> { inStr = true; quote = c }
                '{', '[' -> depth++
                '}', ']' -> { depth--; if (depth == 0) return s.substring(0, i + 1) }
            }
        }
        return null
    }

    /** 口令前面的【标题】或同行冒号前名称作提示标题。 */
    private fun hintBefore(text: String, index: Int): String {
        val before = text.substring(0, index)
        Regex("""【([^】]{1,40})】\s*$""").find(before)?.let { return it.groupValues[1].trim() }
        val line = before.substringAfterLast('\n').trim()
        val name = line.substringBefore('：').substringBefore(':').trim()
            .removePrefix("海阔视界首页频道规则").removePrefix("海阔视界")
            .removePrefix("云口令").trim(' ', '，', ',', '。')
        return if (name.length in 1..40 && "http" !in name) name else ""
    }

    private fun cleanUrl(url: String): String =
        url.substringBefore("@import=").trimEnd(*URL_TAIL_TRIM)

    private fun unescapeHtml(text: String): String = text
        .replace("&quot;", "\"").replace("&#34;", "\"")
        .replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&#39;", "'").replace("&nbsp;", " ")
}
