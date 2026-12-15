package dev.yingzhou.app.data

/** Android's JSONObject parser accepts unquoted keys/trailing commas; editors require real JSON. */
internal class LocalStrictJson(private val text: String) {
    private var position = 0
    fun check() {
        parseValue(0); whitespace()
        require(position == text.length) { "JSON 末尾有多余内容" }
    }
    private fun whitespace() { while (position < text.length && text[position] in " \t\r\n") position++ }
    private fun consume(c: Char): Boolean {
        whitespace()
        return if (position < text.length && text[position] == c) { position++; true } else false
    }
    private fun expect(c: Char) { require(consume(c)) { "JSON 格式无效" } }
    private fun parseValue(depth: Int) {
        require(depth < 64) { "JSON 层级过深" }
        whitespace(); require(position < text.length) { "JSON 不完整" }
        when (text[position]) {
            '{' -> {
                position++
                if (!consume('}')) {
                    do { whitespace(); string(); expect(':'); parseValue(depth + 1) } while (consume(','))
                    expect('}')
                }
            }
            '[' -> {
                position++
                if (!consume(']')) {
                    do { parseValue(depth + 1) } while (consume(','))
                    expect(']')
                }
            }
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            else -> {
                val match = Regex("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?").find(text, position)
                require(match != null && match.range.first == position) { "JSON 数值无效" }
                position = match.range.last + 1
            }
        }
    }
    private fun literal(word: String) {
        require(text.startsWith(word, position)) { "JSON 值无效" }; position += word.length
    }
    private fun string() {
        require(position < text.length && text[position++] == '"') { "JSON 字符串须用双引号" }
        while (position < text.length) {
            val c = text[position++]
            if (c == '"') return
            require(c >= ' ') { "JSON 字符串含控制字符" }
            if (c == '\\') {
                require(position < text.length) { "JSON 转义不完整" }
                val escaped = text[position++]
                if (escaped == 'u') {
                    require(position + 4 <= text.length && text.substring(position, position + 4).all { it in "0123456789abcdefABCDEF" }) { "JSON Unicode 转义无效" }
                    position += 4
                } else require(escaped in "\"\\/bfnrt") { "JSON 转义无效" }
            }
        }
        error("JSON 字符串不完整")
    }
}
