package dev.yingzhou.app.plugin.haikuo

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

// 作者：无聊
// 海阔小程序单独区块：导入/落盘/清单。规则原文存 filesDir/haikuo/<id>.rule，
// 清单存 minis.json；每个小程序独立 id（规则内容哈希），重复导入同规则
// 只更新不堆重复。解析只认真实字段：JSON 规则对象 / var rule JS 对象 /
// 裸 js: 页面代码（setResult 形态），识别不了明说，不摆假小程序。

data class HaikuoMini(
    val id: String,
    val title: String,
    val author: String = "",
    val version: String = "",
    val icon: String = "",
    val sourceUrl: String = "",
    val importedAtMs: Long = 0L,
    val lastOpenedAtMs: Long = 0L,
    val enabled: Boolean = true,
    val favorite: Boolean = false,
    /** 规则原文（运行时从文件读，清单里不存）。 */
    val ruleText: String = "",
)

/** 解析后的海阔规则字段（海阔原名与中文别名归一）。 */
data class HaikuoRule(
    val title: String,
    val author: String = "",
    val version: String = "",
    val icon: String = "",
    /** 站点根（host/url 推导），相对链接解析基准。 */
    val host: String = "",
    /** 一级列表页地址模板（fyclass/fypage 占位）。 */
    val url: String = "",
    val className: String = "",
    val classUrl: String = "",
    /** 动态分类解析（class_parse）：选择器规格 列表;名称;链接 或 js: 出条目。 */
    val classParse: String = "",
    /** 一级规则：js: 代码或选择器规格。 */
    val findRule: String = "",
    val searchUrl: String = "",
    val searchRule: String = "",
    /** 二级/详情规则：js: 代码或选择器规格。 */
    val detailRule: String = "",
    val preRule: String = "",
    val headers: Map<String, String> = emptyMap(),
) {
    /** 海阔分类：class_name/class_url 以 & 对位；无 class_url 时分类值=分类名。 */
    val classes: List<Pair<String, String>>
        get() {
            fun splitField(v: String): List<String> {
                val t = v.trim()
                if (t.startsWith("[")) {
                    val arr = runCatching { JSONArray(t) }.getOrNull()
                    if (arr != null) return (0 until arr.length())
                        .map { arr.optString(it).trim() }
                }
                return t.split('&').map { it.trim() }
            }
            // class_name 是 js: 动态代码时不是静态分类，交给 class_parse/条目按钮，
            // 不把代码切成假分类 chip。
            if (className.trimStart().startsWith("js:")) return emptyList()
            val names = splitField(className).filter { it.isNotEmpty() }
            var urls = splitField(classUrl)
            // class_url 是完整链接且链接带 & 查询参数时，按 & 切会切碎：
            // 片段数多于分类数且 http 开头片段数恰等于分类数时，按链接重组。
            if (names.isNotEmpty() && urls.size > names.size &&
                urls.count { it.startsWith("http://") || it.startsWith("https://") } == names.size) {
                val regrouped = mutableListOf<String>()
                for (piece in urls) {
                    if (piece.startsWith("http://") || piece.startsWith("https://") ||
                        regrouped.isEmpty()) regrouped += piece
                    else regrouped[regrouped.lastIndex] =
                        regrouped.last() + "&" + piece
                }
                urls = regrouped
            }
            return names.mapIndexed { i, n -> n to urls.getOrElse(i) { n }.ifBlank { n } }
                .distinctBy { it.first to it.second }
        }
    val searchable: Boolean get() = searchUrl.isNotBlank() || searchRule.isNotBlank()
}

object HaikuoRuleParser {

    /** 规则文本 -> HaikuoRule；识别不了返回 null（调用方明说原因）。 */
    fun parse(text: String, sourceUrl: String = ""): HaikuoRule? {
        val raw = text.trim().trimStart('﻿')
        if (raw.isBlank()) return null
        // 裸 JS 页面代码：js: 开头或含 setResult，按单页小程序收。
        if (raw.startsWith("js:") || ("setResult" in raw && !raw.startsWith("{"))) {
            return HaikuoRule(
                title = titleFromSource(sourceUrl).ifBlank { "海阔小程序" },
                host = originOf(sourceUrl),
                findRule = if (raw.startsWith("js:")) raw else "js:$raw",
            )
        }
        val jsonText = extractRuleJson(raw) ?: return null
        // 复杂规则常是 JS 对象字面量（无引号键/单引号/反引号/尾逗号），
        // 标准 JSON 解析失败时走 JS 对象归一再解析。
        var o = runCatching { JSONObject(jsonText) }.getOrNull()
            ?: runCatching { JSONObject(jsObjectToJson(jsonText)) }.getOrNull()
            ?: return null
        o.optJSONObject("rule")?.let { o = it }
        fun s(vararg keys: String): String =
            keys.firstNotNullOfOrNull { k -> o.optString(k).takeIf { it.isNotBlank() } } ?: ""
        val title = s("title", "name", "小程序名称")
        val find = s("find_rule", "一级", "home_rule", "主页", "homeFind", "home_find")
        val url = s("url", "homeUrl", "home_url")
        // 海阔规则至少要有标题或一级规则，否则不是海阔小程序。
        if (title.isBlank() && find.isBlank()) return null
        val headers = mutableMapOf<String, String>()
        // headers 可为对象或 JSON 字符串（海阔两种写法都有）
        val headersObj = o.optJSONObject("headers")
            ?: o.optString("headers").takeIf { it.trimStart().startsWith("{") }
                ?.let { runCatching { JSONObject(it) }.getOrNull() }
        headersObj?.let { h ->
            h.keys().forEach { k -> headers[k] = expandUa(h.optString(k)) }
        }
        s("ua", "UA", "user_agent").takeIf { it.isNotBlank() }
            ?.let { headers.putIfAbsent("User-Agent", expandUa(it)) }
        val host = s("host").ifBlank { originOf(url) }.ifBlank { originOf(sourceUrl) }
        return HaikuoRule(
            title = title.ifBlank { titleFromSource(sourceUrl).ifBlank { "海阔小程序" } },
            author = s("author", "作者"),
            version = s("version", "ver", "版本"),
            icon = s("icon", "pic", "logo", "图标"),
            host = host,
            url = url,
            className = s("class_name", "分类名"),
            classUrl = s("class_url", "分类链接"),
            classParse = s("class_parse", "classParse", "分类解析"),
            findRule = find,
            searchUrl = s("search_url", "searchUrl", "搜索链接"),
            searchRule = s("searchFind", "search_find", "搜索"),
            detailRule = s("detail_find_rule", "二级", "detail_rule"),
            preRule = s("preRule", "预处理", "pre_rule"),
            headers = headers,
        )
    }

    /** 从 JSON 文本或 var rule = {...} JS 文本里抠出规则对象 JSON。 */
    fun extractRuleJson(raw: String): String? {
        val t = raw.trim()
        if (t.startsWith("{")) {
            // 容忍尾随分号/注释行：截到最后一个 }。
            val end = t.lastIndexOf('}')
            return if (end > 0) t.substring(0, end + 1) else null
        }
        val m = Regex("""(?:var|let|const)\s+rule\s*=\s*\{""").find(t) ?: return null
        val start = t.indexOf('{', m.range.first)
        var depth = 0; var inStr = false; var esc = false; var quote = '"'
        for (i in start until t.length) {
            val c = t[i]
            if (inStr) {
                if (esc) esc = false
                else if (c == '\\') esc = true
                else if (c == quote) inStr = false
            } else when (c) {
                '"', '\'', '`' -> { inStr = true; quote = c }
                '{' -> depth++
                '}' -> { depth--; if (depth == 0) return t.substring(start, i + 1) }
            }
        }
        return null
    }

    /**
     * JS 对象字面量 -> JSON：无引号键补引号、单引号/反引号串转双引号串、
     * 去尾逗号与注释。函数值（function/箭头）转成其源码字符串保留不丢。
     */
    fun jsObjectToJson(src: String): String {
        val out = StringBuilder()
        var i = 0
        fun readString(quote: Char): String {
            // src[i] 是起始引号，读到配对引号，返回解码后内容
            i++
            val sb = StringBuilder()
            while (i < src.length) {
                val c = src[i]
                if (c == '\\' && i + 1 < src.length) {
                    val n = src[i + 1]
                    when (n) {
                        'n' -> sb.append('\n'); 't' -> sb.append('\t')
                        'r' -> sb.append('\r'); else -> sb.append(n)
                    }
                    i += 2
                } else if (c == quote) { i++; break }
                else { sb.append(c); i++ }
            }
            return sb.toString()
        }
        fun writeJsonString(v: String) {
            out.append('"')
            v.forEach { c -> when (c) {
                '"' -> out.append("\\\""); '\\' -> out.append("\\\\")
                '\n' -> out.append("\\n"); '\r' -> out.append("\\r")
                '\t' -> out.append("\\t")
                else -> if (c.code < 0x20) out.append("\\u%04x".format(c.code)) else out.append(c)
            } }
            out.append('"')
        }
        var expectKey = false
        fun isArrowAt(text: String, from: Int): Boolean {
            var j = from
            if (text[j] == '(') {
                var depth = 0
                while (j < text.length) {
                    if (text[j] == '(') depth++
                    else if (text[j] == ')') { depth--; if (depth == 0) { j++; break } }
                    j++
                }
            } else {
                while (j < text.length &&
                    (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '$')) j++
            }
            while (j < text.length && text[j].isWhitespace()) j++
            return text.startsWith("=>", j)
        }
        fun readFunctionSource(text: String, from: Int): String {
            var j = from; var depth = 0; var inStr = false; var esc = false
            var quote = '"'; var seenBrace = false
            while (j < text.length) {
                val ch = text[j]
                if (inStr) {
                    if (esc) esc = false
                    else if (ch == '\\') esc = true
                    else if (ch == quote) inStr = false
                } else when (ch) {
                    '"', '\'', '`' -> { inStr = true; quote = ch }
                    '{', '[', '(' -> { depth++; if (ch == '{') seenBrace = true }
                    '}', ']', ')' -> {
                        depth--
                        if (depth == 0 && seenBrace) return text.substring(from, j + 1)
                        if (depth < 0) return text.substring(from, j)
                    }
                    ',' -> if (depth == 0) return text.substring(from, j)
                }
                j++
            }
            return text.substring(from, j)
        }
        fun isBareIdentifierValue(text: String, from: Int): Boolean {
            var j = from
            while (j < text.length &&
                (text[j].isLetterOrDigit() || text[j] == '_' || text[j] == '$')) j++
            val word = text.substring(from, j)
            if (word in setOf("true", "false", "null", "undefined")) return false
            while (j < text.length && text[j].isWhitespace()) j++
            return j >= text.length || text[j] in ",}]"
        }
        while (i < src.length) {
            val c = src[i]
            when {
                c == '/' && i + 1 < src.length && src[i + 1] == '/' -> {
                    while (i < src.length && src[i] != '\n') i++
                }
                c == '/' && i + 1 < src.length && src[i + 1] == '*' -> {
                    val end = src.indexOf("*/", i + 2)
                    i = if (end < 0) src.length else end + 2
                }
                c == '"' || c == '\'' || c == '`' -> { writeJsonString(readString(c)); expectKey = false }
                c == '{' -> { out.append(c); i++; expectKey = true }
                c == ',' -> {
                    // 尾逗号（下一个非空是 } 或 ]）丢弃
                    var j = i + 1
                    while (j < src.length && src[j].isWhitespace()) j++
                    if (j < src.length && (src[j] == '}' || src[j] == ']')) i++
                    else { out.append(c); i++; expectKey = true }
                }
                // 函数值（一级: function(){...} / 箭头函数）：整段源码转成
                // "js:(fn)()" 字符串保留，引擎照常执行，不让整条规则解析失败
                (src.startsWith("function", i) &&
                    src.getOrNull(i + 8)?.let { it == '(' || it == ' ' } == true ||
                    (c == '(' && isArrowAt(src, i)) ||
                    ((c.isLetter() || c == '_' || c == '$') && isArrowAt(src, i))) -> {
                    writeJsonString("js:(" + readFunctionSource(src, i).also {
                        i += it.length
                    } + ")()")
                }
                // 裸标识符值（ua: MOBILE_UA 等）转字符串，不让整条规则解析失败
                !expectKey && (c.isLetter() || c == '_' || c == '$') &&
                    isBareIdentifierValue(src, i) -> {
                    val start = i
                    while (i < src.length &&
                        (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '$')) i++
                    writeJsonString(src.substring(start, i))
                }
                expectKey && (c.isLetter() || c == '_' || c == '$' || c.code > 127) -> {
                    val start = i
                    while (i < src.length &&
                        (src[i].isLetterOrDigit() || src[i] == '_' || src[i] == '$' || src[i].code > 127)) i++
                    writeJsonString(src.substring(start, i))
                    expectKey = false
                }
                else -> { out.append(c); i++; if (c == ':') expectKey = false }
            }
        }
        return out.toString()
    }

    /** 海阔 UA 常量 MOBILE_UA/PC_UA 展开成真 UA，原样发出去站点必拒。 */
    fun expandUa(value: String): String = when (value.trim()) {
        "MOBILE_UA" -> "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36"
        "PC_UA" -> "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0 Safari/537.36"
        else -> value
    }

    fun originOf(url: String): String {
        val m = Regex("""^(https?://[^/]+)""").find(url.trim()) ?: return ""
        return m.groupValues[1]
    }

    fun titleFromSource(sourceUrl: String): String =
        sourceUrl.substringBefore('?').trimEnd('/').substringAfterLast('/')
            .substringBefore('.').takeIf { it.isNotBlank() && it.length <= 24 } ?: ""

    fun idOf(ruleText: String): String {
        // 同一规则换排版/键序重导不堆重复：JSON 规则按键排序规范化后哈希
        val canonical = runCatching {
            val o = JSONObject(ruleText.trim())
            fun canon(v: Any?): String = when (v) {
                is JSONObject -> v.keys().asSequence().sorted()
                    .joinToString(",", "{", "}") { k ->
                        JSONObject.quote(k) + ":" + canon(v.opt(k))
                    }
                is JSONArray -> (0 until v.length())
                    .joinToString(",", "[", "]") { canon(v.opt(it)) }
                is String -> JSONObject.quote(v.trim())
                else -> v.toString()
            }
            canon(o)
        }.getOrDefault(ruleText.trim().replace(Regex("\\s+"), " "))
        val digest = MessageDigest.getInstance("SHA-256")
            .digest(canonical.toByteArray(Charsets.UTF_8))
        return "hk-" + digest.joinToString("") { "%02x".format(it) }.take(16)
    }
}

class HaikuoMiniStore(context: Context) {
    private val dir = File(context.filesDir, "haikuo").apply { mkdirs() }
    private val indexFile = File(dir, "minis.json")

    @Synchronized
    fun list(): List<HaikuoMini> = readIndex()
        .map { it.copy(ruleText = ruleFile(it.id)
            .takeIf { f -> f.exists() }?.readText().orEmpty()) }
        .filter { it.ruleText.isNotBlank() }
        .sortedWith(compareByDescending<HaikuoMini> { it.favorite }
            .thenByDescending { it.importedAtMs })

    /** 只读清单不读规则原文：批量导入/启停等写路径走这里，不 O(n²) 读文件。 */
    private fun readIndex(): List<HaikuoMini> {
        if (!indexFile.exists()) return emptyList()
        val arr = runCatching { JSONArray(indexFile.readText()) }.getOrNull()
            ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id")
            if (id.isBlank()) return@mapNotNull null
            HaikuoMini(
                id = id,
                title = o.optString("title").ifBlank { "海阔小程序" },
                author = o.optString("author"),
                version = o.optString("version"),
                icon = o.optString("icon"),
                sourceUrl = o.optString("sourceUrl"),
                importedAtMs = o.optLong("importedAtMs"),
                lastOpenedAtMs = o.optLong("lastOpenedAtMs"),
                enabled = o.optBoolean("enabled", true),
                favorite = o.optBoolean("favorite", false),
            )
        }
    }

    /** 原子写：先写临时文件再改名，进程被杀不留半截清单/规则。 */
    private fun writeAtomic(file: File, text: String) {
        val tmp = File(file.parentFile, file.name + ".tmp")
        tmp.writeText(text)
        if (!tmp.renameTo(file)) {
            file.writeText(text); tmp.delete()
        }
    }

    /** 导入规则文本；解析失败抛人话错误。重复导入同规则更新原条目。 */
    @Synchronized
    fun importText(text: String, sourceUrl: String = ""): HaikuoMini {
        val rule = HaikuoRuleParser.parse(text, sourceUrl)
            ?: throw IllegalArgumentException(
                "这不是海阔小程序规则：需要 JSON 规则（含 title/一级/find_rule）或 js: 页面代码")
        // 静态扫描：Java 桥/反射类禁用面导入时就明说（与沙箱闸门口径一致）。
        val forbidden = HaikuoSandboxGate.scanRuleText(text)
        if (forbidden.isNotEmpty()) throw IllegalArgumentException(
            "规则含映舟不支持的海阔专用接口：${forbidden.joinToString("、")}，已拒绝导入")
        val id = HaikuoRuleParser.idOf(text)
        writeAtomic(ruleFile(id), text)
        // 重复导入只更新规则本身，保留用户已设的启停/收藏/最近打开，
        // 不因批量重导把停用的小程序悄悄启用、收藏清掉。
        val existing = readIndex().firstOrNull { it.id == id }
        val mini = HaikuoMini(
            id = id, title = rule.title, author = rule.author,
            version = rule.version, icon = rule.icon,
            sourceUrl = sourceUrl.ifBlank { existing?.sourceUrl.orEmpty() },
            importedAtMs = existing?.importedAtMs ?: System.currentTimeMillis(),
            lastOpenedAtMs = existing?.lastOpenedAtMs ?: 0L,
            enabled = existing?.enabled ?: true,
            favorite = existing?.favorite ?: false,
            ruleText = text,
        )
        save(readIndex().filter { it.id != id } + mini)
        return mini
    }

    /** 批量导入：逐条成败互不影响，返回成功清单与失败原因清单。 */
    @Synchronized
    fun importMany(items: List<Pair<String, String>>): Pair<List<HaikuoMini>, List<String>> {
        val ok = mutableListOf<HaikuoMini>()
        val failed = mutableListOf<String>()
        items.forEach { (text, source) ->
            runCatching { importText(text, source) }
                .onSuccess { ok += it }
                .onFailure { failed += (it.message ?: "导入失败") }
        }
        return ok to failed
    }

    @Synchronized
    fun remove(id: String) {
        ruleFile(id).delete()
        varsFile(id).delete()
        save(readIndex().filter { it.id != id })
    }

    @Synchronized
    fun markOpened(id: String) {
        save(readIndex().map {
            if (it.id == id) it.copy(lastOpenedAtMs = System.currentTimeMillis()) else it
        })
    }

    @Synchronized
    fun setEnabled(id: String, enabled: Boolean) {
        save(readIndex().map { if (it.id == id) it.copy(enabled = enabled) else it })
    }

    /** 小程序独立变量存储（getVar/putVar 落盘，互不可读）。 */
    @Synchronized
    fun setFavorite(id: String, favorite: Boolean) {
        save(readIndex().map { if (it.id == id) it.copy(favorite = favorite) else it })
    }

    @Synchronized
    fun loadVars(id: String): MutableMap<String, String> {
        val f = varsFile(id)
        if (!f.exists()) return mutableMapOf()
        val o = runCatching { JSONObject(f.readText()) }.getOrNull()
            ?: return mutableMapOf()
        return o.keys().asSequence().associateWith { o.optString(it) }.toMutableMap()
    }

    @Synchronized
    fun saveVars(id: String, vars: Map<String, String>) {
        writeAtomic(varsFile(id), JSONObject(vars).toString())
    }

    private fun ruleFile(id: String) = File(dir, "$id.rule")
    private fun varsFile(id: String) = File(dir, "$id.vars.json")

    private fun save(minis: List<HaikuoMini>) {
        val arr = JSONArray()
        minis.forEach { m ->
            arr.put(JSONObject()
                .put("id", m.id).put("title", m.title).put("author", m.author)
                .put("version", m.version).put("icon", m.icon)
                .put("sourceUrl", m.sourceUrl).put("importedAtMs", m.importedAtMs)
                .put("lastOpenedAtMs", m.lastOpenedAtMs)
                .put("enabled", m.enabled).put("favorite", m.favorite))
        }
        writeAtomic(indexFile, arr.toString())
    }
}
