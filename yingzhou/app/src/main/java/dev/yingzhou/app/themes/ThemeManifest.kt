package dev.yingzhou.app.themes

import dev.yingzhou.app.data.LocalStrictJson
import dev.yingzhou.app.ui.home.HomeLayoutSpec
import org.json.JSONObject

/** Yingzhou owns this protocol. It describes presentation, never executable widgets or sources. */
data class ThemeManifest(
    val id: String, val name: String, val version: String, val author: String,
    val description: String, val home: HomeLayoutSpec,
    val mode: String, val palette: String, val fontScale: Float, val navigation: String,
    val light: Map<String, Long>, val dark: Map<String, Long>,
    val wallpaper: String?, val wallpaperOpacity: Float, val wallpaperBlur: Float,
    val wallpaperScrim: Float, val original: String,
) {
    fun json(): JSONObject = JSONObject(original)
    companion object {
        const val FORMAT = "yingzhou.theme"
        const val MAX_MANIFEST = 256 * 1024
        val roles = setOf("primary", "onPrimary", "primaryContainer", "onPrimaryContainer", "background", "onBackground",
            "surface", "onSurface", "surfaceVariant", "onSurfaceVariant", "outline", "outlineVariant")
        private fun keys(j: JSONObject): Set<String> = j.keys().asSequence().toSet()
        private fun fields(j: JSONObject, allowed: Set<String>, title: String) {
            require((keys(j) - allowed).isEmpty()) { "$title 含当前版本未支持的字段：${(keys(j) - allowed).joinToString()}" }
        }
        private fun value(j: JSONObject, key: String, default: String, max: Int = 100): String {
            val v = if (j.has(key)) j.get(key) else default
            require(v is String && v.length <= max && v.none { it.code < 32 || it.code == 127 }) { "$key 内容无效" }; return v
        }
        private fun number(j: JSONObject, key: String, default: Double, range: ClosedFloatingPointRange<Double>): Float {
            val v = if (j.has(key)) j.get(key) else default
            require(v is Number && v.toDouble().isFinite() && v.toDouble() in range) { "$key 超出支持范围" }; return v.toFloat()
        }
        private fun obj(j: JSONObject, key: String): JSONObject {
            if (!j.has(key)) return JSONObject()
            return j.get(key) as? JSONObject ?: error("$key 必须为对象")
        }
        private fun integer(j: JSONObject, key: String, default: Int, range: IntRange): Int {
            val v = if (j.has(key)) j.get(key) else default
            require((v is Int || v is Long) && (v as Number).toLong() in range.first.toLong()..range.last.toLong()) { "$key 需要范围内的整数" }
            return v.toInt()
        }
        // JSONObject differs across Android/JVM on duplicate members; reject them before parsing.
        private fun uniqueMembers(text: String) {
            val stack = java.util.ArrayDeque<MutableSet<String>>()
            var i = 0
            while (i < text.length) {
                when (text[i]) {
                    '{' -> { stack.push(mutableSetOf()); i++ }
                    '}' -> { require(stack.isNotEmpty()) { "JSON 结构无效" }; stack.pop(); i++ }
                    '"' -> {
                        val start = i++
                        while (i < text.length) {
                            if (text[i] == '\\') { i += 2; continue }
                            if (text[i++] == '"') break
                        }
                        var next = i
                        while (next < text.length && text[next].isWhitespace()) next++
                        if (next < text.length && text[next] == ':') {
                            val key = JSONObject("{" + text.substring(start, i) + ":0}").keys().next()
                            require(stack.peek().add(key)) { "JSON 包含重复字段：$key" }
                        }
                    }
                    else -> i++
                }
            }
        }
        private fun colors(j: JSONObject?): Map<String, Long> {
            if (j == null) return emptyMap()
            fields(j, roles, "配色")
            return keys(j).associateWith { role ->
                val text = j.get(role)
                require(text is String && Regex("#[0-9a-fA-F]{6}").matches(text)) { "$role 需要 #RRGGBB 实色" }
                0xFF000000L or (text as String).substring(1).toLong(16)
            }
        }
        fun assetPath(text: String): String {
            require(text.length in 1..120 && text.startsWith("assets/") && '\\' !in text && ':' !in text && !text.startsWith('/')) { "主题资源路径无效" }
            require(text.none { it.code < 32 || it.code == 127 || it == '%' } && text.split('/').none { it.isBlank() || it == "." || it == ".." }) { "主题资源路径无效" }
            require(text.substringAfterLast('.').lowercase() in setOf("png", "jpg", "jpeg", "webp")) { "主题资源需为 PNG、JPEG 或 WebP" }
            return text
        }
        fun parse(bytes: ByteArray): ThemeManifest {
            require(bytes.size in 1..MAX_MANIFEST) { "主题清单超过 256 KiB 或为空" }
            val text = Charsets.UTF_8.newDecoder().onMalformedInput(java.nio.charset.CodingErrorAction.REPORT)
                .onUnmappableCharacter(java.nio.charset.CodingErrorAction.REPORT).decode(java.nio.ByteBuffer.wrap(bytes)).toString().removePrefix("\uFEFF")
            LocalStrictJson(text).check(); uniqueMembers(text)
            val j = JSONObject(text)
            fields(j, setOf("format", "schemaVersion", "id", "name", "version", "author", "description", "minAppVersion", "home", "appearance", "colors", "wallpaper"), "主题")
            require(value(j, "format", "") == FORMAT && j.has("schemaVersion") && integer(j, "schemaVersion", 1, 1..1) == 1) { "请导入映舟 v1 主题文件" }
            val id = value(j, "id", "")
            require(Regex("[a-z][a-z0-9._-]{2,63}").matches(id)) { "主题 ID 需为 3–64 位小写英文标识" }
            val name = value(j, "name", "", 48).trim(); require(name.isNotBlank()) { "主题名称为空" }
            val version = value(j, "version", "1.0.0", 24)
            require(Regex("[0-9]+\\.[0-9]+\\.[0-9]+").matches(version)) { "主题版本需为 x.y.z" }
            val minimum = value(j, "minAppVersion", "0.6.1", 24)
            require(Regex("[0-9]+\\.[0-9]+\\.[0-9]+").matches(minimum)) { "最低 App 版本格式无效" }
            // 支持上限跟随当前版本：写死旧版本会把要求新版的合法主题误拒。
            val min = minimum.split('.').map { it.toBigInteger() }; val supported = listOf(0, 16, 22).map { it.toBigInteger() }
            require((0..2).firstOrNull { min[it] != supported[it] }?.let { min[it] < supported[it] } ?: true) { "主题需要更高版本的映舟" }
            val a = obj(j, "appearance")
            fields(a, setOf("mode", "palette", "fontScale", "navigation"), "外观")
            val mode = value(a, "mode", "system"); require(mode in setOf("system", "light", "dark")) { "深浅模式无效" }
            val palette = value(a, "palette", "ocean"); require(palette in setOf("ocean", "teal", "slate")) { "基础配色无效" }
            val nav = value(a, "navigation", "liquid"); require(nav in setOf("liquid", "frosted", "minimal")) { "底栏样式无效" }
            val c = obj(j, "colors"); fields(c, setOf("light", "dark"), "深浅配色")
            val w = obj(j, "wallpaper"); fields(w, setOf("asset", "opacity", "blurDp", "scrim"), "壁纸")
            val asset = if (w.has("asset")) assetPath(value(w, "asset", "", 120)) else null
            val h = obj(j, "home")
            fields(h, setOf("schemaVersion", "id", "heroStyle", "heroHeightDp", "accentRole", "filterStyle", "cardStyle", "toolbarStyle", "gridColumns", "radiusDp", "tone", "fontScale", "borderWidthDp", "detail"), "首页布局")
            dev.yingzhou.app.ui.home.HomeDetail.parse(h)
            integer(h, "schemaVersion", 2, 2..2)
            require(value(h, "id", "custom", 64) in setOf("custom", "layered-default", "cinema-banner", "clean-library")) { "首页 ID 无效" }
            integer(h, "heroHeightDp", 224, 140..360); integer(h, "gridColumns", 3, 2..4); integer(h, "radiusDp", 14, 8..20)
            number(h, "fontScale", 1.0, .9..1.1); number(h, "borderWidthDp", .5, 0.0..1.0)
            require(value(h, "accentRole", "primary") == "primary" && value(h, "toolbarStyle", "pill-scroll") == "pill-scroll") { "首页固定样式无效" }
            require(value(h, "heroStyle", "portrait") in setOf("none", "banner", "stacked", "portrait", "flat", "split", "deck", "immersive")) { "轮播样式无效" }
            require(value(h, "cardStyle", "posterGrid") in setOf("posterGrid", "landscape", "list", "square", "overlay", "magazine")) { "卡片样式无效" }
            require(value(h, "filterStyle", "compact") in setOf("compact", "expanded", "chips")) { "筛选样式无效" }
            require(value(h, "tone", "inherit") in setOf("inherit", "white", "ice")) { "首页色调无效" }
            val home = HomeLayoutSpec.parse(h.toString()).copy(id = "custom")
            return ThemeManifest(id, name, version, value(j, "author", "", 80), value(j, "description", "", 500), home,
                mode, palette, number(a, "fontScale", .95, .85..1.15), nav, colors(obj(c, "light")), colors(obj(c, "dark")),
                asset, number(w, "opacity", .78, 0.0..1.0), number(w, "blurDp", 4.0, 0.0..32.0), number(w, "scrim", .12, 0.0..0.85), j.toString())
        }
    }
}
