package dev.yingzhou.app.ui.drama

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.*
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.ui.player.RecommendationResolver
import dev.yingzhou.app.ui.player.RecommendationSnapshot
import java.io.File
import kotlinx.coroutines.*

internal data class DramaSite(val record: LocalSource, val adapter: String, val hash: String) {
    val key = "${record.id}:$hash:${record.updatedAt}"
    val origin = RecommendationSnapshot("py:${record.path}", record.path, record.extString, "PYTHON", null)
}
internal data class Series(val vod: Vod, val groups: List<PlayGroup>)
internal data class DramaList(val cards: List<Vod> = emptyList(), val category: String = "",
    val keyword: String = "", val filters: List<VodFilter> = emptyList(), val picks: Map<String,String> = emptyMap(),
    val page: Int = 0, val more: Boolean = false, val busy: Boolean = false, val error: String = "")

/** Short-drama browsing never activates a homepage source. Every change retires the old slot. */
internal class DramaCatalog(context: Context, private val scope: CoroutineScope) {
    private val prefs = context.applicationContext.getSharedPreferences("drama-v1", Context.MODE_PRIVATE)
    private val local = AppGraph.content.local
    var sites by mutableStateOf<List<DramaSite>>(emptyList()); private set
    var site by mutableStateOf<DramaSite?>(null); private set
    var scanning by mutableStateOf(true); private set
    var importing by mutableStateOf(false); private set
    var note by mutableStateOf(""); private set
    var classes by mutableStateOf<List<VodClass>>(emptyList()); private set
    var list by mutableStateOf(DramaList()); private set
    var feed by mutableStateOf(DramaList()); private set
    private var recommendations: DramaFeedQueue? = null
    var epoch by mutableIntStateOf(0); private set
    var feedIndex by mutableIntStateOf(0)
    private var browser: RecommendationResolver? = null
    private var generation = 0L
    private var pageJob: Job? = null
    private var home: HomeData? = null
    private val cleanup = CoroutineScope(Dispatchers.IO + SupervisorJob())
    private var importedId = ""

    suspend fun scan(records: List<LocalSource>) {
        val next = withContext(Dispatchers.IO) { records.filter { it.kind == LocalSourceKind.PYTHON }.mapNotNull {
            ensureActive()
            val (kind, sha) = DramaRules.inspect(File(it.path)) ?: return@mapNotNull null
            DramaSite(it, kind, sha)
        } }
        sites = next; scanning = false
        val saved = prefs.getString("source", "")
        val match = next.firstOrNull { it.key == saved }
            ?: next.firstOrNull { DramaRules.isBuiltin(it.adapter) }
            ?: next.firstOrNull { DramaRules.isBundledRevision(it.hash) }
        if (match != site) select(match)
        if (importedId.isNotBlank()) {
            if (next.none { it.record.id == importedId }) note = "文件已保存到自定义源，短剧专区适配红果与映舟内置精选。"
            importedId = ""
        }
    }
    fun import(uri: Uri) {
        if (importing) return
        importing = true; note = ""
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { local.displayName(uri).removeSuffix(".py").take(120) }
                val record = local.importFromUri(uri, LocalSourceDraft(name.ifBlank { "短剧" }, LocalSourceKind.PYTHON))
                importedId = record.id
                val recognized = withContext(Dispatchers.IO) { DramaRules.inspect(File(record.path)) != null }
                note = if (recognized) "已导入，选择下方来源即可观看" else "已保存到自定义源，专区适配红果与映舟内置精选。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { note = "导入失败，请选择完整的红果短剧 .py 文件。" }
            finally { importing = false }
        }
    }
    fun close() {
        generation++; pageJob?.cancel(); pageJob = null
        browser?.let { old -> cleanup.launch { old.close() } }; browser = null
        recommendations?.close(cleanup); recommendations = null
    }
    fun select(value: DramaSite?) {
        if (value != null && value !in sites) return
        close(); site = value; home = null; classes = emptyList(); list = DramaList(); feed = DramaList(); feedIndex = 0; note = ""
        if (value == null) return
        prefs.edit().putString("source", value.key).apply()
        browser = RecommendationResolver(value.origin)
        recommendations = DramaFeedQueue(scope, ResolverDramaFeedSource(RecommendationResolver(value.origin)), { feed = it })
        load(DramaList())
        recommendations?.retry()
    }
    fun retryFeed() = recommendations?.retry()
    fun moreFeed() = recommendations?.more()
    fun refreshFeed() {
        val current = site ?: return
        if (feed.busy) return
        recommendations?.close(cleanup)
        feed = DramaList(busy = true)
        feedIndex = 0
        recommendations = DramaFeedQueue(scope, ResolverDramaFeedSource(RecommendationResolver(current.origin)), { feed = it })
        recommendations?.retry()
    }
    fun category(id: String) = load(DramaList(category = id, filters = home?.filters?.get(id).orEmpty()))
    fun filter(key: String, value: String) {
        val picks = if (value.isEmpty()) list.picks - key else list.picks + (key to value)
        load(DramaList(category = list.category, filters = list.filters, picks = picks))
    }
    fun search(text: String) = load(DramaList(keyword = text.trim().take(80)))
    fun refresh() {
        if (list.busy) return
        if (list.category.isEmpty() && list.keyword.isEmpty()) {
            home = null; classes = emptyList()
            load(DramaList())
        } else load(list.copy(cards = emptyList(), page = 0, more = false))
    }
    fun retry() {
        if (list.more && list.cards.isNotEmpty()) more() else refresh()
    }
    fun more() { if (!list.busy && list.more) load(list, true) }

    private fun load(base: DramaList, append: Boolean = false) {
        val resolver = browser ?: return
        val token = ++generation
        pageJob?.cancel()
        list = base.copy(busy = true, error = "")
        pageJob = scope.launch {
            try {
                val page = base.page + 1
                if (home == null) {
                    val data = resolver.catalogHome()
                    ensureActive(); if (generation != token) return@launch
                    home = data
                    classes = data.classes.filter { it.typeId.isNotBlank() }.distinctBy { it.typeId }
                }
                val first = classes.firstOrNull()?.typeId.orEmpty()
                val id = base.category.ifBlank { first }
                val featured = base.keyword.isBlank() && base.category.isBlank()
                val initial = if (featured && !append) DramaRules.cards(home?.list.orEmpty()) else base.cards
                if (featured && initial.isNotEmpty() && !append) {
                    list = base.copy(cards = initial, more = first.isNotEmpty(), busy = false)
                    return@launch
                }
                val result = when {
                    base.keyword.isNotBlank() -> withTimeout(35000L) { resolver.search(base.keyword, page) }
                    id.isNotBlank() -> resolver.catalogCategory(id, page, base.picks)
                    else -> PageData()
                }
                ensureActive(); if (generation != token) return@launch
                // A failed page must not advance the cursor or consume the retry button.
                if (result.list.isEmpty() && result.diagnostic.isNotBlank()) {
                    list = base.copy(busy = false, error = "短剧源暂时无法返回内容")
                    return@launch
                }
                val (cards, more) = DramaRules.page(initial, result.list, result.hasNext(), result.page, page)
                val dimensions = if (featured) emptyList() else result.filters ?: base.filters
                list = base.copy(cards = cards, filters = dimensions, page = page, more = more ||
                    (featured && page == 1 && result.hasNext() && result.list.isNotEmpty()), busy = false, error = "")
            } catch (e: Exception) {
                ensureActive(); if (generation != token) return@launch
                list = base.copy(busy = false, error = when {
                    e is TimeoutCancellationException -> "短剧源响应超时，点此重试"
                    append -> "后续剧目加载失败，点此重试"
                    else -> "短剧列表加载失败，请重试或更换来源"
                })
            }
        }
    }
}

/** Per-player catalog slot, never shared with paging. Keep only a few complete directories. */
internal class DramaDirectory(val site: DramaSite) {
    private val resolver = RecommendationResolver(site.origin)
    private val cache = LinkedHashMap<String, Series>()
    suspend fun fetch(id: String): Series {
        cache[id]?.let { return it }
        val vod = resolver.detail(id)
        currentCoroutineContext().ensureActive()
        val lines = PlayUrlParser.parse(vod.vodPlayFrom, vod.vodPlayUrl)
        require(vod.vodId == id && lines.any { it.episodes.isNotEmpty() })
        val value = Series(vod, lines)
        if (cache.size >= 5) cache.remove(cache.keys.first())
        cache[id] = value
        return value
    }
    suspend fun close() = resolver.close()
}
