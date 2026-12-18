package dev.yingzhou.app.data

/** 源名友好显示：绝不把 custom_UUID/纯UUID/长十六进制ID直显给用户。 */
object FriendlySourceName {
    private val uuid = Regex("(?i)^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val customUuid = Regex("(?i)^custom[_-][0-9a-f-]{8,}$")
    private val longHex = Regex("(?i)^[0-9a-f]{24,}$")
    private val idLike = Regex("(?i)^(custom|source|site|interface)[_-][0-9a-f-]{8,}$")

    fun of(raw: String?, fallback: String = "自定义源"): String {
        var name = raw.orEmpty().trim()
            .substringAfterLast('/').substringAfterLast('\\')
            .substringBefore('?').substringBefore('#')
        for (ext in listOf(".py", ".js", ".json", ".txt", ".m3u", ".m3u8")) {
            if (name.lowercase().endsWith(ext)) name = name.dropLast(ext.length)
        }
        name = name.trim().trim('_', '-', ' ', '·')
        if (name.isBlank() || uuid.matches(name) || customUuid.matches(name) ||
            longHex.matches(name) || idLike.matches(name)) return fallback
        // 形如 名称_custom_uuid：只留人话部分
        val cut = Regex("(?i)[_-]custom[_-][0-9a-f-]{8,}$").find(name)
        if (cut != null) name = name.substring(0, cut.range.first).trim('_', '-', ' ')
        return name.ifBlank { fallback }
    }

    /** 组合标签如「接口 · 站源」逐段清洗。 */
    fun label(raw: String?, fallback: String = "自定义源"): String {
        val parts = raw.orEmpty().split(" · ").map { it.trim() }.filter { it.isNotBlank() }
        if (parts.isEmpty()) return fallback
        return parts.joinToString(" · ") { of(it, fallback) }
            .replace(Regex("(自定义源 · )+(自定义源)"), "自定义源")
    }
}
