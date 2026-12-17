package dev.yingzhou.app.player

/** Cross-source danmaku merge/dedupe (danmu_api aggregation idea). Pure logic. */
object DanmakuMerger {
    data class Item(val timeMs: Long, val text: String, val source: String = "")
    // 正则只编译一次：旧版每条弹幕 norm 都新建 Regex，合并上万条时纯浪费。
    private val normPattern = Regex("[\\s，。！？!?~～]+")
    private fun norm(s: String): String = s.trim().lowercase().replace(normPattern, "")
    /** Merge lists, drop near-duplicates within [windowMs], cap density per second. */
    fun merge(lists: List<List<Item>>, windowMs: Long = 2_000L, maxPerSecond: Int = 12): List<Item> {
        val all = lists.flatten().filter { it.text.isNotBlank() }.sortedBy { it.timeMs }
        val kept = ArrayList<Item>(); val seen = HashMap<String, Long>()
        for (item in all) {
            val key = norm(item.text); if (key.isEmpty()) continue
            val last = seen[key]
            if (last != null && item.timeMs - last <= windowMs) continue
            seen[key] = item.timeMs; kept.add(item)
        }
        if (maxPerSecond <= 0) return kept
        val out = ArrayList<Item>(); var bucket = Long.MIN_VALUE; var count = 0
        for (item in kept) {
            val b = item.timeMs / 1000L
            if (b != bucket) { bucket = b; count = 0 }
            if (count < maxPerSecond) { out.add(item); count++ }
        }
        return out
    }
}
