package dev.yingzhou.app.gapfix

/**
 * 宽松 JSON 规范化（纯逻辑）：TVBox/订阅配置常见非标准写法。
 *
 * 背景：真实订阅配置常带 // 与 /* */ 注释、尾逗号、单引号字符串，
 * 严格 JSONObject 直接报错表现为「接口导入失败」。
 * 本对象用词法状态机把宽松写法规范化为严格 JSON 文本再交解析器：
 * 字符串内部的 //、逗号、引号绝不误伤；无法安全规范化的原样返回，
 * 让上层报原始错误而不是 silently 改坏数据。
 */
object LooseJson {

    /** 返回规范化文本；无可规范化内容时返回原文。 */
    fun normalize(text: String): String {
        val noComments = stripComments(text) ?: return text
        val doubleQuoted = convertSingleQuotes(noComments) ?: return text
        return stripTrailingCommas(doubleQuoted)
    }

    /** 去 // 与块注释；字符串内不处理。未闭合字符串/块注释返回 null。 */
    private fun stripComments(text: String): String? {
        val out = StringBuilder(text.length)
        var i = 0
        var inString = false
        var quote = '"'
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1]); i += 2; continue
                }
                if (c == quote) inString = false
                i++; continue
            }
            when {
                c == '"' || c == '\'' -> { inString = true; quote = c; out.append(c); i++ }
                c == '/' && i + 1 < text.length && text[i + 1] == '/' -> {
                    while (i < text.length && text[i] != '\n') i++
                }
                c == '/' && i + 1 < text.length && text[i + 1] == '*' -> {
                    val end = text.indexOf("*/", i + 2)
                    if (end < 0) return null
                    i = end + 2
                }
                else -> { out.append(c); i++ }
            }
        }
        return if (inString) null else out.toString()
    }

    /** 单引号字符串转双引号，内部双引号转义、\' 还原。未闭合返回 null。 */
    private fun convertSingleQuotes(text: String): String? {
        val out = StringBuilder(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when (c) {
                '"' -> {
                    out.append(c); i++
                    var closed = false
                    while (i < text.length) {
                        val d = text[i]; out.append(d); i++
                        if (d == '\\' && i < text.length) { out.append(text[i]); i++; continue }
                        if (d == '"') { closed = true; break }
                    }
                    if (!closed) return null
                }
                '\'' -> {
                    out.append('"'); i++
                    var closed = false
                    while (i < text.length) {
                        val d = text[i]
                        when {
                            d == '\\' && i + 1 < text.length && text[i + 1] == '\'' -> {
                                out.append('\''); i += 2
                            }
                            d == '\\' && i + 1 < text.length -> {
                                out.append(d); out.append(text[i + 1]); i += 2
                            }
                            d == '"' -> { out.append("\\\""); i++ }
                            d == '\'' -> { out.append('"'); i++; closed = true; break }
                            else -> { out.append(d); i++ }
                        }
                    }
                    if (!closed) return null
                }
                else -> { out.append(c); i++ }
            }
        }
        return out.toString()
    }

    /** 去掉 } 或 ] 前的尾逗号，字符串内不处理。 */
    private fun stripTrailingCommas(text: String): String {
        val out = StringBuilder(text.length)
        var i = 0
        var inString = false
        while (i < text.length) {
            val c = text[i]
            if (inString) {
                out.append(c)
                if (c == '\\' && i + 1 < text.length) {
                    out.append(text[i + 1]); i += 2; continue
                }
                if (c == '"') inString = false
                i++; continue
            }
            if (c == '"') { inString = true; out.append(c); i++; continue }
            if (c == ',') {
                var j = i + 1
                while (j < text.length && text[j].isWhitespace()) j++
                if (j < text.length && (text[j] == '}' || text[j] == ']')) {
                    i++; continue // 跳过尾逗号
                }
            }
            out.append(c); i++
        }
        return out.toString()
    }
}
