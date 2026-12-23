package dev.yingzhou.app.ui.player

import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.data.*
import dev.yingzhou.app.subscription.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.util.UUID
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.IOException
import java.util.concurrent.TimeUnit

/** A browse-only slot. Never calls ContentRepository's selected-source methods. */
class RecommendationResolver(val snapshot: RecommendationSnapshot) {
    private val bridge = AppGraph.pythonBridge
    private val subscriptions = AppGraph.content.subscriptions
    private val browseKey = "player-browse-${UUID.randomUUID()}"
    private val mutex = Mutex()
    private var closed = false
    companion object {
        private val client = dev.yingzhou.app.net.SharedHttp.builder().connectTimeout(5, TimeUnit.SECONDS)
            .readTimeout(10, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS)
            .followRedirects(false).followSslRedirects(false).build()
    }
    private suspend fun http(params: Map<String, String>): JSONObject {
        val site = site()
        require(site.kind in setOf(AdapterKind.CMS_JSON, AdapterKind.T4)) { "此HTTP类型不支持运行" }
        var target = site.api.toHttpUrl().newBuilder().apply { params.forEach { (k, v) -> setQueryParameter(k, v) } }.build()
        repeat(5) {
            val headers = SubscriptionParser.scopedHeaders(site.api, target.toString(), site.headers)
            val call = client.newCall(Request.Builder().url(target).apply { headers.forEach { (k, v) -> header(k, v) } }.build())
            val response = suspendCancellableCoroutine<Response> { continuation ->
                continuation.invokeOnCancellation { call.cancel() }
                call.enqueue(object : Callback {
                    override fun onFailure(call: Call, e: IOException) { if (continuation.isActive) continuation.resumeWithException(e) }
                    override fun onResponse(call: Call, response: Response) {
                        continuation.resume(response) { _, value, _ -> value.close() }
                    }
                })
            }
            val location = response.use { value ->
                if (value.code in setOf(301, 302, 303, 307, 308)) value.header("Location") ?: throw YingzhouException("浏览跳转无效")
                else {
                    if (!value.isSuccessful) throw YingzhouException("来源HTTP请求失败")
                    return withContext(Dispatchers.IO) {
                        val job = currentCoroutineContext().job
                        val hook = job.invokeOnCompletion { call.cancel() }
                        try {
                            val body = value.body ?: throw YingzhouException("来源响应为空")
                            body.byteStream().use { input ->
                                val out = java.io.ByteArrayOutputStream()
                                val buffer = ByteArray(8192)
                                while (true) {
                                    ensureActive()
                                    val count = input.read(buffer)
                                    if (count < 0) break
                                    if (out.size() + count > 8 * 1024 * 1024) throw YingzhouException("来源响应超过大小限制")
                                    out.write(buffer, 0, count)
                                }
                                JSONObject(out.toString("UTF-8"))
                            }
                        } finally { hook.dispose() }
                    }
                }
            }
            val next = target.resolve(location) ?: throw YingzhouException("来源跳转无效")
            require(target.scheme != "https" || next.scheme == "https") { "拒绝HTTPS降级跳转" }
            target = next
        }
        throw YingzhouException("来源跳转次数过多")
    }
    private val live = LiveSourceRepository(subscriptions)
    private val jar by lazy { RecommendationJar(snapshot.site ?: missingSite()) }
    private var jarUsed = false
    private var cached: List<Vod>? = null
    private var classes: List<VodClass> = emptyList()
    private var categoryIndex = 0
    private var categoryPage = 0
    private var categoryMore = false
    private var preferredType = ""
    var pageState: PlayerRecommendations = PlayerRecommendations()
        private set
    fun prefer(typeName: String) { preferredType = typeName }
    // Opaque cursors belong to the Python/JAR source, pg is passed through unchanged.
    private var nextCursor: String? = null
    private fun wirePage(data: JSONObject, page: Int, typeId: String): PageData {
        nextCursor = data.optString("next").ifBlank { data.optString("next_page") }.takeIf { it.isNotBlank() && it != "null" }
        return TvBoxJson.page(data, page, typeId, ::normalize)
    }
    private fun missingSite(): Nothing = throw YingzhouException("播放源快照不完整，请重新打开此条目")
    private fun site(): SubscriptionSite = snapshot.site ?: run {
        if (snapshot.kind == "CMS" && snapshot.sourceId.startsWith("cms:")) {
            val api = snapshot.sourceId.removePrefix("cms:")
            SubscriptionSite(snapshot.sourceId, "local", snapshot.sourceId, "CMS", AdapterKind.CMS_JSON,
                api, "", emptyMap(), JSONObject())
        } else missingSite()
    }
    private suspend fun py(method: String, extra: Map<String, Any?> = emptyMap()): JSONObject = bridge.call(method,
        mapOf("path" to snapshot.pythonPath, "extend" to snapshot.extend, "sourceKey" to browseKey) + extra)
    private fun normalize(url: String) = bridge.normalizeProxyUrl(url, browseKey)
    private suspend fun book(op: String, id: String = "", page: Int = 1, filters: Map<String, String> = emptyMap(), keyword: String = "") =
        dev.yingzhou.app.reader.legado.BookRules.call(snapshot.sourceId, op, id, page, filters, keyword)
    private suspend fun home(): HomeData = when {
        snapshot.kind == "LEGADO" -> TvBoxJson.home(book("home"))
        snapshot.pythonPath.isNotBlank() -> {
            var home = TvBoxJson.home(py("homeContent", mapOf("filter" to true)), ::normalize)
            if (home.list.isEmpty()) {
                val videos = try { TvBoxJson.list(py("homeVideoContent"), ::normalize) }
                catch (e: CancellationException) { throw e }
                catch (_: Exception) { emptyList() }
                home = home.copy(list = videos)
            }
            home
        }
        snapshot.kind == "JAR" -> { jarUsed = true; jar.home() }
        snapshot.kind in setOf("CMS", "T4") -> TvBoxJson.home(http(if (snapshot.kind == "T4") mapOf("filter" to "true") else emptyMap()))
        snapshot.kind == "LIVE" -> live.home(site())
        else -> throw YingzhouException("此播放源暂不提供推荐列表")
    }
    suspend fun catalogHome(): HomeData = mutex.withLock {
        check(!closed)
        withTimeout(30_000) { home() }
    }
    suspend fun catalogCategory(id: String, page: Int, filters: Map<String, String> = emptyMap()): PageData = mutex.withLock {
        check(!closed)
        withTimeout(60_000) {
            val previous = nextCursor
            if (page <= 1) nextCursor = null
            try { category(id, page, filters) } catch (e: Exception) { nextCursor = previous; throw e }
        }
    }
    private suspend fun category(id: String, page: Int, filters: Map<String, String> = emptyMap()): PageData = when {
        snapshot.kind == "LEGADO" -> TvBoxJson.page(book("category", id, page, filters), page, id)
        snapshot.pythonPath.isNotBlank() -> wirePage(py("categoryContent", mapOf(
            "tid" to id, "pg" to (nextCursor ?: page.toString()), "filter" to true,
            "filters" to filters)), page, id)
        snapshot.kind == "JAR" -> { jarUsed = true; jar.categoryPage(id, page, nextCursor, filters).also { nextCursor = jar.nextCursor } }
        snapshot.kind in setOf("CMS", "T4") -> { nextCursor = null
            TvBoxJson.page(http(buildMap {
                put("ac", if (snapshot.kind == "T4") "detail" else "videolist"); put("t", id); put("pg", page.toString())
                if (snapshot.kind == "T4") { put("filter", "true"); put("ext", android.util.Base64.encodeToString(JSONObject(filters).toString().toByteArray(), android.util.Base64.NO_WRAP)) }
            }), page, id)
        }
        snapshot.kind == "LIVE" -> { nextCursor = null; live.category(site(), id, page) }
        else -> PageData()
    }
    private fun publish() {
        pageState = PlayerRecommendations(items = cached.orEmpty(), hasMore = categoryMore || categoryIndex < classes.size,
            page = if (categoryPage > 0) categoryPage else pageState.page, pageCount = pageState.pageCount,
            categoryName = classes.getOrNull(if (categoryMore) categoryIndex else categoryIndex - 1)?.typeName.orEmpty())
    }
    private suspend fun appendPage(): List<Vod> {
        val type = classes.getOrNull(categoryIndex) ?: return cached.orEmpty()
        val requested = categoryPage + 1
        val previousCursor = nextCursor
        val page = try { category(type.typeId, requested) }
        catch (e: Exception) { nextCursor = previousCursor; throw e }
        val old = cached.orEmpty()
        val incoming = recommendationItems(page.list).filter { !it.isFolder }
        val known = old.mapTo(hashSetOf()) { it.vodId }
        val fresh = incoming.filter { it.vodId !in known }
        cached = old + fresh
        categoryPage = maxOf(requested, page.page)
        pageState = pageState.copy(page = categoryPage, pageCount = page.pageCount)
        // A source ignoring pg must not loop forever or append the first page again.
        categoryMore = incoming.isNotEmpty() && (fresh.isNotEmpty() || requested == 1) &&
            (nextCursor != null && nextCursor != previousCursor || page.hasNext(requested))
        if (!categoryMore) { categoryIndex++; categoryPage = 0; nextCursor = null }
        publish()
        return cached.orEmpty()
    }
    suspend fun load(force: Boolean = false): List<Vod> = mutex.withLock {
        check(!closed) { "推荐会话已关闭" }
        if (!force) cached?.let { return@withLock it }
        withTimeout(45_000) {
            val home = home()
            fun label(value: String) = value.lowercase().filter { it.isLetterOrDigit() }
            val preferred = label(preferredType)
            classes = home.classes.filter { it.typeId.isNotBlank() }.distinctBy { it.typeId }.sortedByDescending {
                val name = label(it.typeName)
                if (preferred.isNotBlank() && name.isNotBlank() && (name.contains(preferred) || preferred.contains(name))) 1 else 0
            }
            categoryIndex = 0; categoryPage = 0; categoryMore = false; nextCursor = null
            cached = recommendationItems(home.list).filter { !it.isFolder }
            pageState = PlayerRecommendations()
            publish()
            // Empty home lists use real returned classes, bounded to three requests initially.
            var attempts = 0
            while (cached.orEmpty().isEmpty() && categoryIndex < classes.size && attempts++ < 3) appendPage()
            cached.orEmpty()
        }
    }
    suspend fun loadMore(): PlayerRecommendations = mutex.withLock {
        check(!closed) { "推荐会话已关闭" }
        withTimeout(30_000) { if (categoryIndex < classes.size) appendPage() }
        pageState
    }
    suspend fun search(keyword: String, page: Int, quick: Boolean = false): PageData = mutex.withLock {
        check(!closed) { "搜索会话已关闭" }
        when {
            snapshot.kind == "LEGADO" -> TvBoxJson.page(book("search", page = page, keyword = keyword), page)
            snapshot.pythonPath.isNotBlank() -> TvBoxJson.page(py("searchContent", mapOf(
                "key" to keyword, "quick" to quick, "pg" to page.toString())), page, normalize = ::normalize)
            snapshot.kind == "JAR" -> { jarUsed = true; jar.search(keyword, page, quick) }
            snapshot.kind in setOf("CMS", "T4") -> TvBoxJson.page(http(mapOf("wd" to keyword, "pg" to page.toString())), page)
            snapshot.kind == "LIVE" -> live.search(site(), keyword, page)
            snapshot.kind == "JS" -> drpy().search(drpyScriptPath(), snapshot.extend, keyword, page)
            else -> throw YingzhouException("此源暂不支持搜索")
        }
    }
    suspend fun detail(id: String): Vod = mutex.withLock {
        check(!closed) { "推荐会话已关闭" }
        require(id.isNotBlank())
        withTimeout(45_000) {
            val vod = when {
                snapshot.kind == "LEGADO" -> TvBoxJson.list(book("detail", id)).firstOrNull()
                snapshot.pythonPath.isNotBlank() -> TvBoxJson.list(py("detailContent", mapOf("ids" to listOf(id))), ::normalize).firstOrNull()
                snapshot.kind == "JAR" -> { jarUsed = true; jar.detail(id) }
                snapshot.kind in setOf("CMS", "T4") -> TvBoxJson.list(http(mapOf("ac" to "detail", "ids" to id))).firstOrNull()
                snapshot.kind == "LIVE" -> live.detail(site(), id)
                snapshot.kind == "JS" -> drpy().detail(drpyScriptPath(), snapshot.extend, id)
                else -> null
            } ?: throw YingzhouException("该推荐条目暂无可播放详情")
            if (vod.vodId != id) throw YingzhouException("源返回的详情与所选条目不一致")
            vod
        }
    }
    private val drpyRepo = dev.yingzhou.app.subscription.drpy.DrpySourceRepository()
    private fun drpy() = drpyRepo
    /** JS 脚本路径：订阅站远程下载缓存；本地 JS 源 site.api 即文件路径。 */
    private suspend fun drpyScriptPath(): String {
        val site = site()
        return if (site.api.startsWith("http://") || site.api.startsWith("https://"))
            subscriptions.jsPath(site) else site.api
    }
    suspend fun close() = withContext(NonCancellable + Dispatchers.IO) {
        mutex.withLock {
            if (!closed) {
                closed = true
                cached = null
                if (jarUsed) jar.close()
                if (snapshot.pythonPath.isNotBlank()) runCatching {
                    bridge.call("source.evict", mapOf("sourceKey" to browseKey))
                }
            }
        }
    }
}
