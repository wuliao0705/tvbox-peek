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
import dev.yingzhou.app.data.getStringSafe

internal data class DramaSite(val record: LocalSource, val adapter: String, val hash: String) {
    val key = "${record.id}:$hash:${record.updatedAt}"
    val origin = RecommendationSnapshot("py:${record.path}", record.path, record.extString, "PYTHON", null)
}
internal data class Series(val vod: Vod, val groups: List<PlayGroup>)
internal data class DramaList(val cards: List<Vod> = emptyList(), val category: String = "",
    val keyword: String = "", val filters: List<VodFilter> = emptyList(), val picks: Map<String,String> = emptyMap(),
    val page: Int = 0, val more: Boolean = false, val busy: Boolean = false, val error: String = "",
    /** 文件夹型条目（vod_tag=folder）打开时的标题；非空表示当前列表是文件夹子条目。 */
    val folderTitle: String = "")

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
    var related by mutableStateOf<List<Vod>>(emptyList()); private set
    private val relatedCache = mutableMapOf<String, List<Vod>>()
    private var relatedJob: Job? = null
    private var relatedFor = ""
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
        val next = withContext(Dispatchers.IO) { records.filter {
            it.kind == LocalSourceKind.PYTHON && !DramaRules.isLegacyBundledKey(it.sourceKey)
        }.mapNotNull {
            ensureActive()
            val (kind, sha) = DramaRules.inspect(File(it.path)) ?: return@mapNotNull null
            DramaSite(it, kind, sha)
        } }
        // 标记源优先排前；自动选择也先标记源、后通用源。
        sites = next.sortedBy { DramaRules.priority(it.adapter) }; scanning = false
        val saved = prefs.getStringSafe("source", "")
        // 一键导入后即专区源：导入的源直接选中并落盘，覆盖升级不丢。
        val imported = sites.firstOrNull { it.record.id == importedId }
        val match = imported
            ?: sites.firstOrNull { it.key == saved }
            ?: sites.firstOrNull { DramaRules.isBundledRevision(it.hash) }
            ?: sites.firstOrNull { DramaRules.isMarked(it.adapter) }
            ?: sites.firstOrNull()
        if (match != site) select(match)
        if (importedId.isNotBlank()) {
            if (imported == null) note = "文件已保存到自定义源；导入源专区需要含 homeContent 与 detailContent/playerContent 的 py 源。"
            importedId = ""
        }
    }
    fun import(uri: Uri) {
        if (importing) return
        importing = true; note = ""
        scope.launch {
            try {
                val name = withContext(Dispatchers.IO) { local.displayName(uri).removeSuffix(".py").take(120) }
                val record = local.importFromUri(uri, LocalSourceDraft(name.ifBlank { "导入源" }, LocalSourceKind.PYTHON))
                importedId = record.id
                val recognized = withContext(Dispatchers.IO) { DramaRules.inspect(File(record.path)) != null }
                note = if (recognized) "已导入并设为专区源，覆盖升级不丢" else "已保存到自定义源；专区需要含 homeContent 与 detailContent/playerContent 的 py 源。"
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { note = "导入失败，请选择完整的 .py 文件。" }
            finally { importing = false }
        }
    }
    fun close() {
        generation++; pageJob?.cancel(); pageJob = null
        relatedJob?.cancel(); relatedJob = null; related = emptyList(); relatedFor = ""
        browser?.let { old -> cleanup.launch { old.close() } }; browser = null
        recommendations?.close(cleanup); recommendations = null
    }
    fun select(value: DramaSite?, save: Boolean = true) {
        if (value != null && value !in sites) return
        close(); site = value; home = null; classes = emptyList(); list = DramaList(); feed = DramaList(); feedIndex = 0; note = ""
        relatedCache.clear()
        if (value == null) return
        if (save) prefs.edit().putString("source", value.key).apply()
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
    /** Sibling seasons for the playing show, so switching season needs no manual search. */
    fun loadRelated(card: Vod?) {
        val current = site ?: return
        if (card == null || card.vodId == relatedFor) return
        relatedFor = card.vodId
        relatedJob?.cancel()
        val base = DramaRules.baseTitle(card.vodName)
        relatedCache[card.vodId]?.let { related = it; return }
        related = emptyList()
        if (base.length < 2) return
        relatedJob = scope.launch {
            val resolver = RecommendationResolver(current.origin)
            try {
                val found = withTimeout(20000L) { resolver.search(base, 1) }
                val seasons = DramaRules.relatedSeasons(card, found.list)
                if (relatedCache.size > 64) relatedCache.clear()
                relatedCache[card.vodId] = seasons
                if (relatedFor == card.vodId) related = seasons
            } catch (e: CancellationException) { throw e }
            catch (_: Exception) { if (relatedFor == card.vodId) related = emptyList() }
            finally { withContext(NonCancellable) { runCatching { resolver.close() } } }
        }
    }
    fun category(id: String) {
        val filters = home?.filters?.get(id).orEmpty()
        load(DramaList(category = id, filters = filters, picks = DramaRules.initialPicks(filters)))
    }
    /** 文件夹卡点开：拿 vod_id 当 tid 拉子条目列表，不进剧场详情假选集。 */
    fun openFolder(vod: Vod) {
        if (vod.vodId.isBlank()) return
        load(DramaList(category = vod.vodId, folderTitle = vod.vodName))
    }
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
            // 精选落到具体分类、或分类筛选回填后，错误态也保留这份有效状态。
            var effective = base
            try {
                val page = base.page + 1
                if (home == null) {
                    val data = resolver.catalogHome()
                    ensureActive(); if (generation != token) return@launch
                    home = data
                    classes = data.classes.filter { it.typeId.isNotBlank() && it.typeName.isNotBlank() }.distinctBy { it.typeId }
                }
                val first = classes.firstOrNull()?.typeId.orEmpty()
                val id = base.category.ifBlank { first }
                val featured = base.keyword.isBlank() && base.category.isBlank()
                val initial = if (featured && !append) DramaRules.cards(home?.list.orEmpty()) else base.cards
                if (featured && initial.isNotEmpty() && !append) {
                    list = base.copy(cards = initial, more = first.isNotEmpty(), busy = false)
                    return@launch
                }
                // 精选无 home 列表、或从精选翻页时，实际请求的是首个分类：
                // 把 category 落实到该分类，筛选回填 home.filters 并带上源声明的 init。
                val homeFilters = home?.filters?.get(id).orEmpty()
                val filters = base.filters.ifEmpty { homeFilters }
                val picks = base.picks.ifEmpty {
                    if (base.keyword.isBlank() && base.category != id) DramaRules.initialPicks(filters)
                    else emptyMap()
                }
                effective = base.copy(
                    category = if (base.keyword.isBlank()) id else base.category,
                    filters = if (base.keyword.isBlank()) filters else base.filters,
                    picks = picks)
                val result = when {
                    base.keyword.isNotBlank() -> withTimeout(35000L) { resolver.search(base.keyword, page) }
                    id.isNotBlank() -> resolver.catalogCategory(id, page, picks)
                    else -> PageData()
                }
                ensureActive(); if (generation != token) return@launch
                // A failed page must not advance the cursor or consume the retry button.
                if (result.list.isEmpty() && result.diagnostic.isNotBlank()) {
                    list = effective.copy(busy = false, error = "导入源暂时无法返回内容")
                    return@launch
                }
                // 分类级 folder 继承：主播/播单类分类下未声明条目默认文件夹；
                // 文件夹子列表（folderTitle 非空）不继承，子条目以显式标记为准。
                val classTag = if (base.keyword.isBlank() && base.folderTitle.isBlank())
                    classes.firstOrNull { it.typeId == id }?.tag else null
                val (cards, more) = DramaRules.page(initial,
                    FolderRules.inheritClassTag(result.list, classTag),
                    result.hasNext(), result.page, page)
                val dimensions = DramaRules.filtersFor(result.filters, effective.filters, homeFilters)
                list = effective.copy(cards = cards, filters = dimensions, page = page, more = more ||
                    (featured && page == 1 && result.hasNext() && result.list.isNotEmpty()), busy = false, error = "")
            } catch (e: Exception) {
                ensureActive(); if (generation != token) return@launch
                list = effective.copy(busy = false, error = when {
                    e is TimeoutCancellationException -> "导入源响应超时，点此重试"
                    append -> "后续剧目加载失败，点此重试"
                    else -> "列表加载失败，请重试或更换来源"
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
