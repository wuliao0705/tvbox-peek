package dev.yingzhou.app.reader

enum class InkAction(val label: String) {
    PREV("上页"), MENU("菜单"), NEXT("下页"), DIRECTORY("目录"),
    PREV_CHAPTER("上章"), NEXT_CHAPTER("下章"), NIGHT("明暗"), TYPE("排版")
}

/** Row major, in screen coordinates. Never leave a custom layout without a menu. */
internal object InkReaderRules {
    val defaultZones = List(9) { listOf(InkAction.PREV, InkAction.MENU, InkAction.NEXT)[it % 3] }
    fun parseZones(encoded: String?): List<InkAction>? {
        val zones = encoded?.split(',')?.map { code -> InkAction.entries.firstOrNull { it.name == code } ?: return null }
        return zones?.takeIf { it.size == 9 && InkAction.MENU in it }
    }

    fun zone(x: Float, y: Float): Int = (y * 3).toInt().coerceIn(0, 2) * 3 + (x * 3).toInt().coerceIn(0, 2)

    fun night(theme: Int) = theme in setOf(1, 2, 4, 6, 9, 11)
    fun toggleTheme(theme: Int, daylight: Int): Int = when (theme) {
        0 -> 4; 4 -> 0
        1 -> 5; 5 -> 1
        3 -> 6; 6 -> 3
        2 -> 7; 7 -> 2
        8 -> 9; 9 -> 8
        10 -> 11; 11 -> 10
        else -> daylight.takeIf { !night(it) } ?: 3
    }

    // No reliable word counts for unloaded chapters. Give each chapter in this volume equal weight.
    fun bookProgress(index: Int, count: Int, fraction: Float): Float {
        val safe = if (fraction.isFinite()) fraction.coerceIn(0f, 1f) else 0f
        return if (count < 1) safe
        else (index.coerceIn(0, count - 1) + safe) / count
    }

    /** py 源章节名常带 %20 等百分号编码残留，显示前解码；字面量 + 不当空格。 */
    fun cleanTitle(title: String): String {
        val raw = title.trim().replace('\n', ' ')
        if (!raw.contains('%')) return raw
        val decoded = runCatching {
            java.net.URLDecoder.decode(raw.replace("+", "%2B"), "UTF-8")
        }.getOrDefault(raw)
        return decoded.replace(Regex("""\s+"""), " ").trim()
    }

    private val number = Regex("""^(第\s*[零〇一二两三四五六七八九十百千万廿0-9０-９]+\s*[章节回话卷篇集部])(?:[ \t　:：·-]*)(.*)$""")
    fun chapter(title: String): Pair<String, String> {
        val name = cleanTitle(title)
        val match = number.matchEntire(name)
        return if (match == null || match.groupValues[2].isBlank()) "" to name
            else match.groupValues[1] to match.groupValues[2]
    }
}
