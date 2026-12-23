package dev.yingzhou.app.ui.player

import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.subscription.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

/** Captured catalog, never the currently selected homepage source. Remote scripts load only when searched. */
object SourceSearchCatalog {
    private fun enabled(site: SubscriptionSite?, key: String, default: Boolean = true): Boolean {
        val value = site?.raw?.opt(key) ?: return default
        return value.toString().lowercase() !in setOf("0", "false", "no", "null")
    }
    private fun kind(site: SubscriptionSite): String = when (site.kind) {
        AdapterKind.REMOTE_PYTHON -> "PYTHON"
        AdapterKind.CATVOD -> "JAR"
        AdapterKind.CMS_JSON -> "CMS"
        AdapterKind.T4 -> "T4"
        AdapterKind.LIVE_M3U, AdapterKind.LIVE_TXT -> "LIVE"
        AdapterKind.JAVASCRIPT -> "JS"
        else -> "UNSUPPORTED"
    }
    suspend fun capture(current: RecommendationSnapshot): List<SearchSource> {
        val repo = AppGraph.content
        repo.awaitReady()
        val configs = repo.subscriptions.state.value.configs.toList()
        val locals = repo.local.state.value.entries.toList()
        val sources = configs.flatMap { config -> config.sites.map { site ->
            val snapshot = RecommendationSnapshot(site.id, "", site.extend, kind(site), site)
            SearchSource(snapshot, site.name, config.id, config.label,
                site.runtimeSupported && enabled(site, "searchable"), enabled(site, "quickSearch"))
        } } + locals.map { local ->
            val site = repo.local.siteOf(local)
            val snapshot = if (local.kind == LocalSourceKind.PYTHON)
                RecommendationSnapshot("py:${local.path}", local.path, local.extString, "PYTHON", null)
            else RecommendationSnapshot(local.id, "", local.extString, site?.let(::kind) ?: "UNSUPPORTED", site)
            SearchSource(snapshot, local.name, "local", repo.local.state.value.groupName,
                local.runtimeSupported && (site?.runtimeSupported ?: true), true)
        }
        val existing = sources.firstOrNull { it.id == current.sourceId }
        val currentSource = SearchSource(current, current.site?.name ?: existing?.name ?: "当前播放源",
            current.site?.groupId ?: "local", existing?.groupName ?: "当前播放接口",
            current.kind in setOf("CMS", "T4", "PYTHON", "JAR", "LIVE", "JS") && enabled(current.site, "searchable"),
            enabled(current.site, "quickSearch"))
        // Current snapshot wins over an edited catalog site with the same ID.
        return (listOf(currentSource) + sources).distinctBy { it.id }
    }
    fun select(sources: List<SearchSource>, current: RecommendationSnapshot, scope: PlayerSearchScope,
               selected: Set<String>, quick: Boolean): List<SearchSource> {
        val group = current.site?.groupId ?: "local"
        val filtered = sources.filter { source -> source.searchable && source.snapshot.kind != "UNSUPPORTED" &&
            (!quick || source.quickSearch) && when (scope) {
                PlayerSearchScope.CURRENT -> source.id == current.sourceId
                PlayerSearchScope.SELECTED -> source.id in selected
                PlayerSearchScope.INTERFACE -> source.groupId == group
                PlayerSearchScope.ALL -> true
            }
        }
        // 队列排序（优化20）：当前源最先，其次快源 CMS/T4/LIVE 先出结果，
        // JAR 次之、Python 重活最后——旧版按目录原序，慢源排前占满并发，
        // 快源的结果被堵在后面的批次里，用户感觉「搜索成功不好」。
        // 同档保持目录原序（stable sort），不跳版。
        return filtered.sortedBy { source ->
            when {
                source.id == current.sourceId -> 0
                source.snapshot.kind in setOf("CMS", "T4", "LIVE") -> 1
                source.snapshot.kind == "JAR" -> 2
                else -> 3
            }
        }
    }
}

/** One bounded batch. Browser instances are per request and cannot evict the playing instance. */
class SourceSearchResolver(
    private val sourceTimeoutMs: Long = 12_000,
    private val batchTimeoutMs: Long = 28_000,
    concurrency: Int = CONCURRENCY,
) {
    // 批次 12 + 并发 4（优化20）：旧版 6/批、并发 3，且下一批要等整批
    // 完成才启动，一个 9 秒超时的慢源堵住后面所有源；加大批次让快源
    // 先到先显、慢源在批内超时不拖整队。单源超时 9→12 秒，公网慢站
    // 冷启动更少误报超时；批预算 28 秒封顶，失败仍明示可单源重试。
    companion object { const val BATCH_SIZE = 12; const val CONCURRENCY = 4; const val MAX_BATCH = 24 }
    @Volatile private var closed = false
    private val permits = Semaphore(concurrency.coerceIn(1, 8))
    private val cleanup = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val browsers = java.util.Collections.synchronizedMap(mutableMapOf<String, RecommendationResolver>())
    private fun browser(snapshot: RecommendationSnapshot): RecommendationResolver = synchronized(browsers) {
        check(!closed)
        browsers.getOrPut(snapshot.sourceId) { RecommendationResolver(snapshot) }
    }
    private suspend fun materialize(snapshot: RecommendationSnapshot): RecommendationSnapshot =
        if (snapshot.kind == "PYTHON" && snapshot.pythonPath.isBlank()) snapshot.copy(
            pythonPath = AppGraph.content.subscriptions.pythonPath(snapshot.site ?: throw YingzhouException("源快照不完整")))
        else snapshot

    suspend fun batch(sources: List<SearchSource>, keyword: String, quick: Boolean,
                      pages: Map<String, Int> = emptyMap(), onGroup: (SourceSearchGroup) -> Unit) = supervisorScope {
        require(sources.size <= MAX_BATCH)
        check(!closed)
        val completed = java.util.Collections.synchronizedSet(mutableSetOf<String>())
        try {
            withTimeout(batchTimeoutMs) {
                // 阻塞式搜索（套接字/Python/JAR）统一走 IO 池，信号量限并发；
                // 旧版继承调用方调度器，推荐找源时占满核数有限的 Default 池拖卡全 App。
                sources.map { source -> async(Dispatchers.IO) {
                    permits.withPermit {
                        val requested = pages[source.id] ?: 1
                        val result = try {
                            withTimeout(sourceTimeoutMs) {
                                val snapshot = materialize(source.snapshot)
                                val page = browser(snapshot).search(keyword, requested, quick)
                                val items = recommendationItems(page.list).map { SourceSearchResult(it, snapshot) }
                                SourceSearchGroup(source.copy(snapshot = snapshot), items, page = maxOf(requested, page.page),
                                    pageCount = page.pageCount, hasMore = page.list.isNotEmpty() && page.hasNext(requested))
                            }
                        } catch (_: TimeoutCancellationException) {
                            SourceSearchGroup(source, error = "搜索超时，可重试", page = requested - 1)
                        } catch (e: CancellationException) { throw e }
                        catch (_: Exception) { SourceSearchGroup(source, error = "搜索失败，可重试", page = requested - 1) }
                        ensureActive()
                        // completed.add 原子去重：与批超时补发竞态时只发一次，不双计进度。
                        if (!closed && completed.add(source.id)) onGroup(result)
                    }
                } }.awaitAll()
            }
        } catch (_: TimeoutCancellationException) {
            // 只补发尚未回调的源（add 去重）；迟到的阻塞搜索回来时 ensureActive 会拦下，不再回写。
            sources.filter { completed.add(it.id) }
                .forEach { onGroup(SourceSearchGroup(it, error = "本批搜索预算已用尽，可重试")) }
        }
    }
    suspend fun detail(result: SourceSearchResult): Vod {
        check(!closed)
        return withTimeout(sourceTimeoutMs) { browser(result.origin).detail(result.vod.vodId) }
    }
    fun close() {
        val values = synchronized(browsers) { closed = true; browsers.values.toList().also { browsers.clear() } }
        values.forEach { browser -> cleanup.launch { browser.close() } }
    }
}
