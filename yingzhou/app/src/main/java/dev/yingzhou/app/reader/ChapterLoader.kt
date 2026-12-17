package dev.yingzhou.app.reader

import dev.yingzhou.app.player.PlaybackItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Job
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

// 作者：无聊
// Legado 式章节加载器：内存 LRU + 磁盘缓存双层、in-flight 去重、
// 失败分类退避自动重试、相邻章预加载窗口并发封顶。解决加载慢/切章卡。

class ChapterLoader(
    private val repo: ReaderRepository,
    private val disk: ReaderChapterCache,
) {
    private val memory get() = sharedMemory
    private val inFlight = mutableMapOf<String, Deferred<ResolvedDocument>>()
    private val preloadJobs = mutableMapOf<String, Job>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private fun key(item: PlaybackItem): String =
        item.sourceId + "\u0000" + item.vodId + "\u0000" + item.episodeToken

    /** 秒开路径：内存 → 磁盘 → 网络（自动重试）。forceRefresh 跳过缓存并重解析章节 token。 */
    suspend fun load(item: PlaybackItem, forceRefresh: Boolean = false,
                     foreground: Boolean = true): ResolvedDocument {
        val key = key(item)
        // 用户点章优先：旧预加载（同源串行锁上排队）全部让路，
        // 否则跳章要等下2/下3/上1 预加载逐个跑完才轮到正文。
        if (foreground) cancelPreloadsExcept(key)
        if (!forceRefresh) {
            var cached = memory.get(key) ?: disk.read(item)?.also { memory.put(key, it) }
            if (cached != null && (!ReaderChapterCache.isUsable(cached) ||
                    ReaderChapterCache.isPaywallNotice(cached))) {
                // Blank/paywall poison entry: never serve it over a fresh
                // resolve (login state may have changed since it was cached).
                memory.remove(key); cached = null
            }
            if (cached != null) {
                if (cached is ResolvedDocument.Text && cached.incomplete) {
                    // 不完整缓存先秒开，后台补全替换，不阻塞阅读。
                    scope.async { runCatching { load(item, forceRefresh = true, foreground = false) } }
                }
                return cached
            }
        }
        val deferred = synchronized(inFlight) {
            inFlight.getOrPut(key) {
                scope.async {
                    try {
                        loadWithRetry(item, forceRefresh).also {
                            if (!ReaderChapterCache.isPaywallNotice(it)) {
                                memory.put(key, it)
                                disk.write(item, it)
                            }
                        }
                    } finally {
                        synchronized(inFlight) { inFlight.remove(key) }
                    }
                }
            }
        }
        return deferred.await()
    }

    private suspend fun loadWithRetry(item: PlaybackItem, refresh: Boolean): ResolvedDocument {
        var attempt = 0
        while (true) {
            try {
                // 重试时重新解析章节 token（签名 URL 可能已过期），不只重抓旧地址。
                val resolved = if (refresh || attempt > 0) repo.refresh(item) else item
                val document = repo.load(resolved)
                if (!ReaderChapterCache.isUsable(document)) throw ReaderException(
                    "本章没有可读正文：上游已返回但提取结果为空；可能是付费/登录章节、正文已下架或正文规则不匹配，请刷新目录后重试或换源")
                return document
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val kind = LegadoLoadRules.classify(e.message)
                if (!LegadoLoadRules.shouldAutoRetry(kind, attempt)) throw e
                delay(LegadoLoadRules.backoffMillis(kind, attempt))
                attempt++
            }
        }
    }

    fun isCached(item: PlaybackItem): Boolean =
        memory.contains(key(item)) || disk.has(item)

    /**
     * 相邻章预加载：窗口优先级下1>上1>下2>下3，并发按源类型封顶，
     * 已缓存跳过，失败静默（切章时走正常加载+重试）。
     */
    fun preload(item: PlaybackItem, chapterItem: (Int) -> PlaybackItem?) {
        val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: return
        // Legado 同源串行锁：只预加载下一章（Archive 口径），窗口越大
        // 用户跳章时排在锁前的预加载越多，正文越像卡死。
        val window = if (item.sourceKind == "LEGADO")
            LegadoLoadRules.preloadWindow(item.episodeIndex, count, ahead = 1, behind = 0)
        else LegadoLoadRules.preloadWindow(item.episodeIndex, count)
        cancelPreloadsExcept(null)
        if (window.isEmpty()) return
        val semaphore = preloadSemaphore(item.sourceKind)
        window.forEach { index ->
            val target = chapterItem(index) ?: return@forEach
            if (isCached(target)) return@forEach
            val job = scope.async {
                semaphore.withPermit {
                    // A comment/settings panel owns the source gate while open;
                    // queued preloads must not start ahead of its bridge calls.
                    if (dev.yingzhou.app.reader.legado.account.ReadingActions.page.value == null)
                        runCatching { load(target, forceRefresh = true, foreground = false) }
                }
            }
            synchronized(preloadJobs) { preloadJobs[key(target)] = job }
        }
    }

    private fun cancelPreloadsExcept(keepKey: String?) {
        val stale = synchronized(preloadJobs) {
            val keys = preloadJobs.keys.filter { it != keepKey }
            keys.mapNotNull { preloadJobs.remove(it)?.let { job -> it to job } }
        }
        for ((staleKey, job) in stale) {
            job.cancel()
            // Also cancel the shared in-flight load so a not-yet-started
            // preload never reaches the per-source gate ahead of the user.
            synchronized(inFlight) { inFlight[staleKey] }?.cancel()
        }
    }

    /** 批量缓存：从当前章起 size 章，并发封顶 3，返回成功数。 */
    suspend fun download(item: PlaybackItem, size: Int = 10,
        chapterItem: (Int) -> PlaybackItem?): Int {
        val count = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: return 0
        val window = LegadoLoadRules.downloadWindow(item.episodeIndex, count, size)
        val semaphore = downloadSemaphore
        val jobs = window.mapNotNull { index ->
            val target = chapterItem(index) ?: return@mapNotNull null
            scope.async {
                semaphore.withPermit {
                    if (isCached(target)) true
                    else runCatching { load(target, forceRefresh = true, foreground = false) }.isSuccess
                }
            }
        }
        return jobs.count { runCatching { it.await() }.getOrDefault(false) }
    }

    fun invalidate(item: PlaybackItem) = memory.remove(key(item))

    companion object {
        // 全局并发闸：多轮预加载/下载共用，不叠加超限打爆源站。
        private val legadoPreload = Semaphore(LegadoLoadRules.concurrency("LEGADO", download = false))
        private val pythonPreload = Semaphore(LegadoLoadRules.concurrency("PYTHON", download = false))
        private val downloadSemaphore = Semaphore(LegadoLoadRules.concurrency("LEGADO", download = true))
        private fun preloadSemaphore(sourceKind: String) =
            if (sourceKind == "LEGADO") legadoPreload else pythonPreload
        // 跨阅读页共享：退出再进同一章仍秒开；上限 24 章/约 8M 字符。
        private val sharedMemory = MemoryLruCache<String, ResolvedDocument>(
            maxEntries = 24, maxSize = 8_000_000L,
            sizeOf = { doc ->
                when (doc) {
                    is ResolvedDocument.Text -> doc.content.length.toLong()
                    is ResolvedDocument.Images -> doc.pages.sumOf { it.length }.toLong()
                }
            })
    }
}
