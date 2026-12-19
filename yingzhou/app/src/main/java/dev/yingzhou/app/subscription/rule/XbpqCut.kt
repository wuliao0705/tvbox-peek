package dev.yingzhou.app.subscription.rule

import org.json.JSONArray
import org.json.JSONObject
import java.util.Base64

/**
 * XBPQ 截取原语（字符串截取方言，与 XYQ 选择器链完全分开）。
 *
 * 语法（教程字段表，见 xbpq-xyq-research.md §1.2）：
 * - `前&&后`（或 `$$`）取两串之间；无 && 是固定字符串；
 * - 前缀可带一个通配符 `*`（如 `<a*>&&`）；
 * - 末尾指令 `[包含:词1#词2]` / `[不包含:…]`（数组还可按序号 `1#9-11`）/
 *   `[替换:旧>>新#…]`（新=空表示删除、旧可含 `(*)` 通配、`<序号>` 编号）/
 *   `[排序:名1>名2]`（线路排序，调用方处理）；
 * - `+` 拼接固定串与截取串；`默认--a&&b||分类名--c&&d` 指定截取；
 * - `\# \$ \& \* \[ \]` 转义本义；`Base64` / `Base64(表达式)` 解码；
 * - JSON 模式：响应是 JSON 时表达式写路径 `data.list[1].name`、`list[]`、`list[3,]`。
 */
object XbpqCut {

    private const val ESC = '\uE000'

    private fun protect(expr: String): String {
        var out = expr
        listOf('#', '$', '&', '*', '[', ']', '+').forEachIndexed { index, ch ->
            out = out.replace("\\$ch", "$ESC$index")
        }
        return out
    }

    private fun restore(text: String): String {
        var out = text
        listOf('#', '$', '&', '*', '[', ']', '+').forEachIndexed { index, ch ->
            out = out.replace("$ESC$index", ch.toString())
        }
        return out
    }

    data class Directives(
        val include: List<String> = emptyList(),
        val exclude: List<String> = emptyList(),
        val replace: List<Pair<String, String>> = emptyList(),
        val sort: List<String> = emptyList(),
    )

    /** 拆末尾指令，返回（主体表达式， 指令）。指令可叠多个。 */
    fun splitDirectives(expr: String): Pair<String, Directives> {
        var body = expr.trim()
        var include = emptyList<String>()
        var exclude = emptyList<String>()
        var replace = emptyList<Pair<String, String>>()
        var sort = emptyList<String>()
        while (true) {
            val match = Regex("""\[(包含|不包含|替换|排序):([^\]]*)]\s*$""").find(body) ?: break
            val values = match.groupValues[2].split('#').map { restore(it.trim()) }.filter { it.isNotEmpty() }
            when (match.groupValues[1]) {
                "包含" -> include = values
                "不包含" -> exclude = values
                "排序" -> sort = match.groupValues[2].split('>').map { it.trim() }.filter { it.isNotEmpty() }
                "替换" -> replace = values.mapNotNull { item ->
                    val parts = item.split(">>", limit = 2)
                    if (parts.size == 2) parts[0] to parts[1] else null
                }
            }
            body = body.substring(0, match.range.first).trim()
        }
        return body to Directives(include, exclude, replace, sort)
    }

    /** 指定截取：按上下文（分类名/首页/搜索）选组，未命中用默认组或第一组。 */
    fun pickGroup(expr: String, context: String): String {
        if ("||" !in expr) return expr
        val groups = expr.split("||").map { it.trim() }
        var fallback: String? = null
        for (group in groups) {
            val sep = listOf("--", "––", "—").firstOrNull { it in group } ?: continue
            val name = group.substringBefore(sep).trim()
            val body = group.substringAfter(sep).trim()
            if (name == context && context.isNotBlank()) return body
            if (name == "默认" || fallback == null) fallback = body
        }
        return fallback ?: groups.first()
    }

    private fun applyReplace(text: String, directives: Directives, index: Int): String {
        var out = text
        for ((old, newRaw) in directives.replace) {
            val new = newRaw.replace("<序号>", (index + 1).toString())
                .let { if (it == "空") "" else it }
            out = when {
                old.contains("(*)") -> {
                    val regex = Regex(
                        Regex.escape(old.substringBefore("(*)")) + ".*?" +
                            Regex.escape(old.substringAfter("(*)")),
                    )
                    regex.replace(out, Regex.escapeReplacement(new.replace("*", "")))
                }
                old.contains('*') -> {
                    val regex = Regex(old.split('*').joinToString(".*?") { Regex.escape(it) })
                    regex.replace(out, Regex.escapeReplacement(new.replace("*", "")))
                }
                old.isEmpty() -> out
                else -> out.replace(old, new)
            }
        }
        return out
    }

    private fun passes(text: String, directives: Directives, index: Int): Boolean {
        fun indexHit(token: String): Boolean {
            val range = token.split('-')
            return when {
                range.size == 2 && range.all { it.all(Char::isDigit) && it.isNotEmpty() } ->
                    (index + 1) in range[0].toInt()..range[1].toInt()
                token.all { it.isDigit() } && token.isNotEmpty() -> index + 1 == token.toInt()
                else -> false
            }
        }
        if (directives.include.isNotEmpty() &&
            directives.include.none { it in text || indexHit(it) }
        ) return false
        if (directives.exclude.any { it in text || indexHit(it) }) return false
        return true
    }

    /** 在 text 里找 pattern（可含一个 * 通配）的首个匹配，返回匹配结束位置与匹配文本。 */
    private fun findPattern(text: String, pattern: String, from: Int): Pair<Int, Int>? {
        if (pattern.isEmpty()) return from to from
        // pattern 里的转义占位（ESC+序号）须按本义字面匹配，不能拿占位串去原文里找；
        // 未转义的 * 才是通配。统一转正则处理。
        val escChars = listOf('#', '$', '&', '*', '[', ']', '+')
        val regex = StringBuilder()
        var i = 0
        while (i < pattern.length) {
            val ch = pattern[i]
            when {
                ch == ESC && i + 1 < pattern.length && pattern[i + 1].isDigit() -> {
                    regex.append(Regex.escape(escChars[pattern[i + 1].digitToInt()].toString())); i += 2
                }
                ch == '*' -> { regex.append(".*?"); i++ }
                else -> { regex.append(Regex.escape(ch.toString())); i++ }
            }
        }
        var searchFrom = from
        while (true) {
            val match = Regex(regex.toString(), RegexOption.DOT_MATCHES_ALL).find(text, searchFrom)
                ?: return null
            // 通配不应跨越过长距离，避免把整页吞成一个匹配。
            if (match.value.length > pattern.length + 2000) {
                searchFrom = match.range.first + 1
                continue
            }
            return match.range.first to match.range.last + 1
        }
    }

    private fun isJsonText(text: String): Boolean {
        val trimmed = text.trimStart()
        return trimmed.startsWith('{') || trimmed.startsWith('[')
    }

    private fun isJsonPath(expr: String): Boolean =
        expr.matches(Regex("[A-Za-z_][\\w]*(\\.[A-Za-z_][\\w]*|\\[[0-9,]*])*(\\.[A-Za-z_][\\w]*)?")) &&
            ('.' in expr || '[' in expr)

    /** JSON 路径求值：下标从 1 起，`list[]` 全数组，`list[3,]` 从第 3 个起。 */
    fun jsonPath(root: Any?, path: String): Any? {
        var current: Any? = root
        val tokens = Regex("([A-Za-z_][\\w]*)|\\[([0-9,]*)]").findAll(path)
        for (token in tokens) {
            val key = token.groupValues[1]
            val bracket = token.groupValues[2]
            current = when {
                key.isNotEmpty() -> (current as? JSONObject)?.opt(key)
                current is JSONArray -> when {
                    bracket.isEmpty() -> current
                    bracket.endsWith(",") -> {
                        val start = bracket.dropLast(1).toIntOrNull()?.minus(1)?.coerceAtLeast(0) ?: 0
                        JSONArray().apply {
                            for (i in start until current.length()) put(current.opt(i))
                        }
                    }
                    else -> bracket.toIntOrNull()?.let { current.opt(it - 1) }
                }
                else -> return null
            }
            if (current == null || current === JSONObject.NULL) return null
        }
        return current
    }

    private fun parseJsonRoot(text: String): Any? = runCatching {
        val trimmed = text.trim()
        if (trimmed.startsWith('[')) JSONArray(trimmed) else JSONObject(trimmed)
    }.getOrNull()

    private fun jsonScalar(value: Any?): String = when (value) {
        null, JSONObject.NULL -> ""
        is JSONObject, is JSONArray -> ""
        else -> value.toString()
    }

    /**
     * 单值截取。expr 为空返回空；固定串原样返回；截不到返回空。
     * context 用于指定截取选组（分类名/首页/搜索）。
     */
    fun cut(text: String, expr: String, context: String = "", index: Int = 0): String {
        if (expr.isBlank()) return ""
        val picked = pickGroup(expr.trim(), context)
        if (picked == "Base64") return decodeBase64(text.trim())
        if (picked.startsWith("Base64(") && picked.endsWith(")")) {
            return decodeBase64(cut(text, picked.removePrefix("Base64(").removeSuffix(")"), context, index))
        }
        val (bodyRaw, directives) = splitDirectives(protect(picked))
        val body = bodyRaw
        // JSON 模式：单引号拼接 '固定'+path+'固定' 或纯路径。
        if (isJsonText(text) && ("&&" !in body && "$$" !in body)) {
            val root = parseJsonRoot(text)
            if (root != null) {
                val value = when {
                    '\'' in body -> body.split('+').joinToString("") { part ->
                        val p = part.trim()
                        if (p.startsWith("'") && p.endsWith("'") && p.length >= 2) {
                            p.substring(1, p.length - 1)
                        } else jsonScalar(jsonPath(root, p))
                    }
                    isJsonPath(body) -> jsonScalar(jsonPath(root, body))
                    else -> restore(body)
                }
                return applyReplace(restore(value), directives, index).trim()
            }
        }
        // + 拼接：每段或截取或固定串。URL 里的 + 已被转义保护或属固定段时
        // 只有含 && 的段才截取，其余原样拼，避免误伤。
        if ('+' in body && ("&&" in body || "$$" in body)) {
            val joined = body.split('+').joinToString("") { part ->
                if ("&&" in part || "$$" in part) cutSegment(text, part) else restore(part)
            }
            return applyReplace(joined, directives, index).trim()
        }
        if ("&&" !in body && "$$" !in body) {
            return applyReplace(restore(body), directives, index).trim()
        }
        val value = cutSegment(text, body)
        if (!passes(value, directives, index)) return ""
        return applyReplace(value, directives, index).trim()
    }

    private fun cutSegment(text: String, segment: String): String {
        val sep = if ("&&" in segment) "&&" else "$$"
        val before = segment.substringBefore(sep)
        val after = segment.substringAfter(sep)
        val start = findPattern(text, before, 0)?.second ?: return ""
        if (after.isEmpty()) return restore(text.substring(start))
        val end = findPattern(text, after, start)?.first ?: return ""
        return restore(text.substring(start, end))
    }

    /**
     * 数组截取：按 `前&&后` 找全部重复块，返回每块的内部文本。
     * 后缀为空时块界为下一个前置匹配。JSON 模式返回数组元素序列化文本。
     */
    fun cuts(text: String, expr: String, context: String = ""): List<String> {
        if (expr.isBlank()) return emptyList()
        val picked = pickGroup(expr.trim(), context)
        if (picked == "Base64") return listOf(decodeBase64(text.trim()))
        val (body, directives) = splitDirectives(protect(picked))
        if (isJsonText(text) && "&&" !in body && "$$" !in body && isJsonPath(body)) {
            val root = parseJsonRoot(text) ?: return emptyList()
            val array = jsonPath(root, body) as? JSONArray ?: return emptyList()
            return (0 until array.length()).map { array.opt(it)?.toString().orEmpty() }
                .filterIndexed { index, item -> passes(item, directives, index) }
                .mapIndexed { index, item -> applyReplace(item, directives, index) }
        }
        if ("&&" !in body && "$$" !in body) return emptyList()
        val sep = if ("&&" in body) "&&" else "$$"
        val before = body.substringBefore(sep)
        val after = body.substringAfter(sep)
        val blocks = mutableListOf<String>()
        var from = 0
        while (from < text.length && blocks.size < 500) {
            val match = findPattern(text, before, from) ?: break
            val contentStart = match.second
            val contentEnd: Int
            val nextFrom: Int
            if (after.isEmpty()) {
                val next = findPattern(text, before, contentStart)
                contentEnd = next?.first ?: text.length
                nextFrom = contentEnd
            } else {
                val endMatch = findPattern(text, after, contentStart) ?: break
                contentEnd = endMatch.first
                nextFrom = endMatch.second
            }
            blocks += restore(text.substring(contentStart, contentEnd))
            from = maxOf(nextFrom, match.first + 1)
        }
        return blocks.filterIndexed { index, block -> passes(block, directives, index) }
            .mapIndexed { index, block -> applyReplace(block, directives, index) }
    }

    /** 二次截取圈范围：表达式为空或截不到时返回原文（不把整页误杀）。 */
    fun scope(text: String, expr: String, context: String = ""): String {
        if (expr.isBlank()) return text
        if (expr.trim() == "Base64") return decodeBase64(text.trim())
        val scoped = cut(text, expr, context)
        return scoped.ifBlank { text }
    }

    fun decodeBase64(value: String): String = runCatching {
        String(Base64.getMimeDecoder().decode(value), Charsets.UTF_8)
    }.getOrDefault(value)
}
