package dev.yingzhou.app.reader

/**
 * 漫画/连载追更增量（蒸馏自 mihonapp/mihon 的追更与章节状态思路，Apache-2.0 只学概念）。
 * 首次导入只建基线不报新；章节身份优先源内 ID 其次规范化 URL，标题/序号含糊不自动合并；
 * 序号缺失标顺序未知不计未读；元数据更名保留已读。
 */
object FollowedSeriesDeltaPolicy {
    data class Chapter(val sourceId: String = "", val url: String = "", val title: String = "",
        val number: Double? = null, val read: Boolean = false)
    data class Result(val chapters: List<Chapter>, val newChapters: List<Chapter>, val unreadCount: Int, val baseline: Boolean)

    fun identity(c: Chapter): String? = when {
        c.sourceId.isNotBlank() -> "id:" + c.sourceId.trim()
        c.url.isNotBlank() -> "url:" + c.url.trim().trimEnd('/').lowercase()
        else -> null // 无稳定身份：不自动合并，调用方按新条目但不计未读处理
    }
    fun diff(old: List<Chapter>, fresh: List<Chapter>, firstImport: Boolean): Result {
        if (firstImport || old.isEmpty()) {
            val sorted = sortChapters(fresh)
            return Result(sorted, emptyList(), sorted.count { !it.read && it.number != null }, baseline = true)
        }
        val oldById = old.mapNotNull { c -> identity(c)?.let { it to c } }.toMap()
        val merged = mutableListOf<Chapter>(); val newOnes = mutableListOf<Chapter>()
        val seen = mutableSetOf<String>()
        for (c in fresh) {
            val id = identity(c)
            if (id != null && !seen.add(id)) continue
            val prev = id?.let { oldById[it] }
            when {
                prev != null -> merged += c.copy(read = prev.read) // 更名保留已读
                id != null -> { merged += c; if (c.number != null) newOnes += c }
                else -> merged += c // 身份不明：保留展示，不报新不计未读
            }
        }
        val sorted = sortChapters(merged)
        return Result(sorted, sortChapters(newOnes), sorted.count { !it.read && it.number != null }, baseline = false)
    }
    /** 有序号按序号升序；无序号排末尾保持原相对序（源重排不改变新旧判断）。 */
    fun sortChapters(list: List<Chapter>): List<Chapter> =
        list.withIndex().sortedWith(compareBy<IndexedValue<Chapter>> { it.value.number == null }
            .thenBy { it.value.number ?: Double.MAX_VALUE }.thenBy { it.index }).map { it.value }
}
