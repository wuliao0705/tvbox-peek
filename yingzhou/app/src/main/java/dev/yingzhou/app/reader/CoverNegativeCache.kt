package dev.yingzhou.app.reader

/**
 * 封面负缓存：失败过的封面在一段时间内不再发请求，直接显占位。
 * 此前失败封面每次重组/滚动回来都重试两遍（原 Referer + 去 Referer），
 * 坏图床的书单滚动就是一排重复请求。退避递增：首次 60s，翻倍封顶 30min；
 * 成功即清。只记 URL+请求头的哈希，不落盘、不记原文。
 */
internal class CoverNegativeCache(
    private val clock: () -> Long = System::currentTimeMillis,
    private val maxEntries: Int = 512,
) {
    private data class Entry(val failures: Int, val untilMs: Long)

    private val entries = LinkedHashMap<String, Entry>(16, .75f, true)

    @Synchronized
    fun isSuppressed(url: String, headers: String = ""): Boolean {
        if (url.isBlank()) return false
        val key = readerImageKey(url, headers)
        val entry = entries[key] ?: return false
        if (clock() >= entry.untilMs) {
            // 过期不清失败计数：下次再失败接着退避，成功才清。
            return false
        }
        return true
    }

    @Synchronized
    fun recordFailure(url: String, headers: String = "") {
        if (url.isBlank()) return
        val key = readerImageKey(url, headers)
        val failures = (entries[key]?.failures ?: 0) + 1
        entries[key] = Entry(failures, clock() + backoffMs(failures))
        while (entries.size > maxEntries) entries.remove(entries.keys.first())
    }

    @Synchronized
    fun recordSuccess(url: String, headers: String = "") {
        if (url.isBlank()) return
        entries.remove(readerImageKey(url, headers))
    }

    @Synchronized
    fun clear() = entries.clear()

    internal fun size(): Int = synchronized(this) { entries.size }

    companion object {
        const val BASE_BACKOFF_MS = 60_000L
        const val MAX_BACKOFF_MS = 30L * 60_000L

        /** 第 n 次失败的退避时长：60s 起翻倍，封顶 30min。 */
        fun backoffMs(failures: Int): Long {
            var ms = BASE_BACKOFF_MS
            repeat((failures - 1).coerceIn(0, 10)) { ms = minOf(MAX_BACKOFF_MS, ms * 2) }
            return ms
        }
    }
}

/** 全 App 共用一份：发现/书架/详情同一封面失败只退避一次。 */
internal object CoverNegativeCaches {
    val shared = CoverNegativeCache()
}
