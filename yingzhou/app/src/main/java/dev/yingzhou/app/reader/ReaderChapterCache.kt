package dev.yingzhou.app.reader

import android.content.Context
import dev.yingzhou.app.player.PlaybackItem
import java.io.File
import java.security.MessageDigest

/**
 * 章节离线缓存：只存已解析正文/图片列表，不存源 URL、token 与请求头。
 * 键为 sourceId+bookId+章节 token 的哈希，文件在 filesDir/reader_chapters。
 */
class ReaderChapterCache(context: Context) {
    private val dir = File(context.applicationContext.filesDir, "reader_chapters").apply { mkdirs() }

    private fun file(item: PlaybackItem): File = file(item.sourceId, item.vodId, item.episodeToken)

    private fun file(sourceId: String, vodId: String, episodeToken: String): File {
        val raw = sourceId + "\u0000" + vodId + "\u0000" + episodeToken
        val digest = MessageDigest.getInstance("SHA-256").digest(raw.toByteArray(Charsets.UTF_8))
        return File(dir, digest.joinToString("") { "%02x".format(it.toInt() and 255) } + ".txt")
    }

    /** 只清本书（按目录章节标识定位），不碰其他书的缓存；返回实际删除的文件数。 */
    fun clearBook(sourceId: String, vodId: String, episodeTokens: Collection<String>): Int {
        if (sourceId.isBlank() || vodId.isBlank()) return 0
        var removed = 0
        episodeTokens.filter { it.isNotBlank() }.distinct().forEach { token ->
            val f = file(sourceId, vodId, token)
            if (f.isFile && f.delete()) removed++
            File(dir, f.name + ".tmp").delete()
        }
        return removed
    }

    fun has(item: PlaybackItem): Boolean = file(item).let { it.isFile && it.length() in 1..MAX_BYTES }

    fun read(item: PlaybackItem): ResolvedDocument? {
        val f = file(item)
        return try {
        if (!f.isFile || f.length() == 0L || f.length() > MAX_BYTES) null else {
            val raw = f.readText(Charsets.UTF_8)
            val split = raw.indexOf('\n')
            if (split < 0) { f.delete(); null } else {
                val title = raw.substring(0, split)
                val body = raw.substring(split + 1)
                val document = when {
                    body.startsWith(IMAGE_MARK) -> ResolvedDocument.Images(title,
                        body.removePrefix(IMAGE_MARK).lines().filter { it.isNotBlank() })
                    body.startsWith(INCOMPLETE_MARK) ->
                        ResolvedDocument.Text(title, body.removePrefix(INCOMPLETE_MARK), incomplete = true)
                    else -> ResolvedDocument.Text(title, body)
                }
                // Poison/blank entries (failed or truncated loads from older
                // builds) must not white-screen forever: drop and refetch.
                if (isUsable(document) && !isPaywallNotice(document)) document else { f.delete(); null }
            }
        }
        } catch (_: Exception) {
            runCatching { f.delete() }
            null
        }
    }

    fun write(item: PlaybackItem, document: ResolvedDocument) {
        try {
            val body = when (document) {
                is ResolvedDocument.Text ->
                    (if (document.incomplete) INCOMPLETE_MARK else "") + document.content
                is ResolvedDocument.Images -> IMAGE_MARK + document.pages.joinToString("\n")
            }
            if (body.length > MAX_CHARS || !isUsable(document) || isPaywallNotice(document)) return
            val bytes = (document.title.replace('\n', ' ') + "\n" + body).toByteArray(Charsets.UTF_8)
            if (bytes.size > MAX_BYTES) return
            val tmp = File(dir, file(item).name + "." + System.nanoTime() + ".tmp")
            try {
                tmp.writeBytes(bytes)
                if (!tmp.renameTo(file(item))) tmp.copyTo(file(item), overwrite = true)
            } finally { tmp.delete() }
            prune()
        } catch (_: Exception) { /* 缓存失败不影响阅读 */ }
    }

    fun count(): Int = dir.listFiles { f -> f.name.endsWith(".txt") }?.size ?: 0
    fun bytes(): Long = dir.listFiles { f -> f.name.endsWith(".txt") }?.sumOf { it.length() } ?: 0L
    fun clear(): Int {
        var removed = 0
        dir.listFiles()?.forEach { if (it.delete()) removed++ }
        return removed
    }

    /** 缓存管理统计：只暴露文件名哈希/大小/时间，不含书名与 token。 */
    fun entries(): List<CacheEntry> =
        dir.listFiles { f -> f.name.endsWith(".txt") }
            ?.map { CacheEntry(it.name, it.length(), it.lastModified()) } ?: emptyList()

    fun stats(): CacheStats = ReaderCacheRules.stats(entries())

    /** 按清理计划删最旧章节，保留最近 [keepNewest] 章（且总量不超 [maxBytes]，<=0 不限）。返回删除数。 */
    fun cleanup(keepNewest: Int, maxBytes: Long = 0L): Int {
        var removed = 0
        ReaderCacheRules.cleanupPlan(entries(), keepNewest, maxBytes).forEach { entry ->
            // 只删本目录内哈希命名的缓存文件，防计划数据被篡改时越界删除。
            if (entry.name.matches(CACHE_NAME) && File(dir, entry.name).delete()) removed++
        }
        return removed
    }

    // 字节上限与条数双控：单章上限 8MB 时只控 600 条理论可达 4.8GB，
    // 且在 filesDir（系统不自动清）。256MB 与图片磁盘缓存同量级，
    // cleanupPlan 保证最新一章不删，淘汰只影响离线重读需回源。
    private fun prune() { cleanup(MAX_FILES, MAX_TOTAL_BYTES) }

    companion object {
        /** A cached document is usable only if it has visible text or pages. */
        internal fun isUsable(document: ResolvedDocument): Boolean = when (document) {
            is ResolvedDocument.Text -> TextPagination.hasVisibleText(document.content)
            is ResolvedDocument.Images -> document.pages.any { it.isNotBlank() }
        }

        /**
         * 短文本付费/登录提示不是正文：未登录时缓存下来，登录后仍被端出来
         * 直到手动重试。命中即不落盘、命中缓存即淘汰重抓（登录态变化后自愈）。
         * 长正文里出现「登录/VIP」字样不误伤（长度门槛 + 提示语双条件）。
         */
        internal fun isPaywallNotice(document: ResolvedDocument): Boolean {
            if (document !is ResolvedDocument.Text) return false
            val text = document.content.trim()
            if (text.length > 600) return false
            return PAYWALL_NOTICE.containsMatchIn(text)
        }

        private val PAYWALL_NOTICE = Regex(
            "请(先)?登录|登录后(可|查看|阅读)|付费章节|购买(本章|后)|订阅(本章|后)|" +
                "开通会员|会员专享|VIP章节|试读结束|本章为付费|未登录|" +
                // 爱丽丝全站实测（2026-12-17 harness）：未登录正文只回
                // 「正文暂时取不到。接口返回：请通过浏览器正常访问阅读页面」112 字，
                // 不命中旧词表会被当正文缓存，登录后仍端旧提示。
                "正文暂时取不到|请通过浏览器正常访问|浏览器正常访问阅读")

        private const val IMAGE_MARK = "\u0001IMG\u0001"
        private const val INCOMPLETE_MARK = "\u0001INC\u0001"
        private const val MAX_CHARS = 2_000_000
        private const val MAX_BYTES = 8_000_000L
        private const val MAX_FILES = 600
        private const val MAX_TOTAL_BYTES = 256L * 1024 * 1024
        private val CACHE_NAME = Regex("[0-9a-f]{64}\\.txt")
    }
}

