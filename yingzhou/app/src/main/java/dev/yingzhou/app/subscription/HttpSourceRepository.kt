package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

/** T4 and JSON CMS use TVBox wire JSON; type=0 CMS uses MacCMS XML (CmsXml).
 * Either kind tolerates the other wire format when a server answers differently. */
class HttpSourceRepository(private val subscriptions: SubscriptionRepository,
    private val context: android.content.Context? = null) {
    /** 猫源：动作前确保 Node 运行时并对齐本机地址；未展开的占位站先展开取首站。 */
    private suspend fun align(site: SubscriptionSite): SubscriptionSite {
        if (site.kind != AdapterKind.CAT_NODE || context == null) return site
        val aligned = dev.yingzhou.app.catnode.CatNodeRuntime.alignSite(context, site)
        if (aligned.api.contains("/spider/")) return aligned
        val jsUrl = CatNodeSource.jsUrlOf(site.api)
        val (base, catalog) = dev.yingzhou.app.catnode.CatNodeRuntime.catalog(
            context, jsUrl, site.raw.optString("yzCatMd5"))
        val first = catalog.firstOrNull() ?: throw dev.yingzhou.app.data.YingzhouException("猫源目录为空")
        val path = first.optString("api").ifBlank { "/spider/" + first.optString("key") + "/3" }
        return site.copy(api = base + path)
    }
    private suspend fun request(rawSite: SubscriptionSite, params: Map<String, String>,
        xmlParams: Map<String, String> = params): JSONObject {
        val site = align(rawSite)
        return withContext(Dispatchers.IO) {
        val builder = site.api.toHttpUrl().newBuilder()
        (if (site.kind == AdapterKind.CMS_XML) xmlParams else params)
            .forEach { (key, value) -> builder.setQueryParameter(key, value) }
        val bytes = subscriptions.resources.fetch(builder.build().toString(), site.headers, 8 * 1024 * 1024)
        when {
            CmsXml.looksLikeXml(bytes) -> try {
                CmsXml.toJson(bytes)
            } catch (e: Exception) {
                throw YingzhouException("CMS XML 解析失败", e.javaClass.simpleName)
            }
            // 运行时响应容错与配置层同口径：JSONP/注释/尾逗号/顶层数组/
            // 字符串化 JSON 都打捞，空/HTML 给人话，不甩 JSONException。
            else -> TvBoxJson.parseWireJson(SubscriptionCodec.decode(bytes))
        }
        }
    }

    /** 相对封面/播放地址按接口地址解析；猫源未展开占位站 api 是 md5 地址，
     *  相对地址的真实基准是本机 Node 服务，此时不解析免得指错主机。 */
    private fun normalizer(site: SubscriptionSite): (String) -> String =
        if (site.kind == AdapterKind.CAT_NODE && "/spider/" !in site.api) ({ it })
        else ({ value -> TvBoxJson.resolveRelative(site.api, value) })
    // TvBoxJson 解析统一在 IO 线程：request 只保证取数/JSON 壳在 IO，
    // 旧版模型解析回落调用方（多为 Main），大列表直接掉帧。
    suspend fun home(site: SubscriptionSite): HomeData = withContext(Dispatchers.IO) {
        TvBoxJson.home(request(site,
            if (site.kind == AdapterKind.T4 || site.kind == AdapterKind.CAT_NODE) mapOf("filter" to "true") else emptyMap(), emptyMap()),
            normalizer(site))
    }
    suspend fun category(site: SubscriptionSite, tid: String, page: Int, filters: Map<String, String>): PageData {
        val pg = page.coerceAtLeast(1)
        val cleanFilters = filters.filterValues { it.isNotBlank() }
        val p = mutableMapOf("ac" to (if (site.kind == AdapterKind.T4 || site.kind == AdapterKind.CAT_NODE) "detail" else "videolist"),
            "t" to tid, "pg" to pg.toString())
        if (site.kind == AdapterKind.T4 || site.kind == AdapterKind.CAT_NODE) {
            p["ext"] = android.util.Base64.encodeToString(
                JSONObject(cleanFilters).toString().toByteArray(), android.util.Base64.NO_WRAP)
            p["filter"] = "true"
        } else {
            // CMS 筛选此前被丢弃：选了年份/地区列表不变。MacCMS 以同名参数接收。
            cleanFilters.forEach { (k, v) -> if (k !in p) p[k] = v }
        }
        return withContext(Dispatchers.IO) { TvBoxJson.page(request(site, p), pg, tid, normalizer(site)) }
    }
    suspend fun detail(site: SubscriptionSite, id: String): Vod? = withContext(Dispatchers.IO) {
        TvBoxJson.list(request(site, mapOf("ac" to "detail", "ids" to id),
            mapOf("ac" to "videolist", "ids" to id)), normalizer(site)).firstOrNull()
    }
    suspend fun search(site: SubscriptionSite, key: String, page: Int): PageData {
        val pg = page.coerceAtLeast(1)
        return withContext(Dispatchers.IO) {
            TvBoxJson.page(request(site, mapOf("wd" to key, "pg" to pg.toString()),
                mapOf("ac" to "videolist", "wd" to key, "pg" to pg.toString())), pg,
                normalize = normalizer(site))
        }
    }
    suspend fun player(site: SubscriptionSite, flag: String, id: String): PlayerData =
        if (site.kind == AdapterKind.T4 || site.kind == AdapterKind.CAT_NODE)
            withContext(Dispatchers.IO) {
                TvBoxJson.player(request(site, mapOf("play" to id, "flag" to flag)), normalizer(site))
            }
        else PlayerData(url = normalizer(site)(id), header = site.headers)
}

class LiveSourceRepository(private val subscriptions: SubscriptionRepository) {
    private val playlists = LivePlaylistCache { site ->
        subscriptions.resources.download(site.api, site.headers, SubscriptionDocument.MAX_BYTES)
    }

    private suspend fun <T> read(site: SubscriptionSite, query: (LivePlaylist) -> T): T =
        withContext(Dispatchers.IO) { query(playlists.get(site)) }

    /** 失效播放列表与节目单缓存：专区刷新/测速前调用，保证拿到新数据。 */
    fun invalidate(site: SubscriptionSite) {
        playlists.invalidate(site.id)
        synchronized(epgCache) { epgCache.clear() }
    }

    suspend fun groupCounts(site: SubscriptionSite): Map<String, Int> =
        read(site) { it.groupCounts() }
    suspend fun all(site: SubscriptionSite, page: Int): PageData =
        read(site) { it.all(page) }
    suspend fun home(site: SubscriptionSite): HomeData = read(site) { it.home() }
    suspend fun category(site: SubscriptionSite, tid: String, page: Int): PageData =
        read(site) { it.category(tid, page) }
    suspend fun search(site: SubscriptionSite, key: String, page: Int): PageData =
        read(site) { it.search(key, page) }

    /**
     * 跨源搜频道：所有直播源并行查（单源失败不拖垮整批），
     * 结果带所属源，专区据此标注来源并从原源播放。
     * 每源只取第一页（60 条），总量在 UI 侧再截断展示。
     */
    suspend fun searchAcross(
        sites: List<SubscriptionSite>, key: String,
    ): List<Pair<SubscriptionSite, List<Vod>>> =
        kotlinx.coroutines.coroutineScope {
            sites.map { site ->
                async {
                    site to runCatching { search(site, key, 1).list }
                        .getOrDefault(emptyList())
                }
            }.map { it.await() }.filter { it.second.isNotEmpty() }
        }
    suspend fun detail(site: SubscriptionSite, id: String): Vod? = read(site) { it.detail(id) }
    /** 频道有效回看天数（0=不支持回看）；节目单弹窗放宽窗口与明示用。 */
    suspend fun catchupDays(site: SubscriptionSite, id: String): Int =
        read(site) { it.catchupDays(id) }
    /** 已播节目回看 Vod（走现有 onPlay 快照播放）；不可回看返回 null。 */
    suspend fun catchupVod(site: SubscriptionSite, id: String, title: String,
        startMs: Long, stopMs: Long, nowMs: Long = System.currentTimeMillis()): Vod? =
        read(site) { it.catchupVod(id, title, startMs, stopMs, nowMs) }
    /** 频道 header（UA/Referer）在这里带上；ContentRepository 的 LIVE 分支改调此函数即可。 */
    suspend fun player(site: SubscriptionSite, id: String): PlayerData =
        read(site) { it.player(id, site.headers) } ?: PlayerData(url = id, header = site.headers)

    data class LiveStats(val channels: Int, val groups: Int, val epgUrl: String)
    suspend fun stats(site: SubscriptionSite): LiveStats =
        read(site) { LiveStats(it.channelCount, it.groupCount, it.epgUrl) }

    private val epgCache = mutableMapOf<String, Pair<Long, EpgGuide?>>()
    /** 节目单：源声明 x-tvg-url 优先，用户单独添加的 EPG 地址作备用（XMLTV，兼容 .gz），缓存 6 小时。 */
    suspend fun epg(site: SubscriptionSite, fallbackUrl: String = ""): EpgGuide? = withContext(Dispatchers.IO) {
        val url = playlists.get(site).epgUrl.takeIf { it.isNotBlank() }
            ?: fallbackUrl.trim().takeIf { it.isNotBlank() } ?: return@withContext null
        synchronized(epgCache) { epgCache[url] }?.let { (at, guide) ->
            if (System.currentTimeMillis() - at < 6 * 3600_000L) return@withContext guide
        }
        val guide = runCatching {
            // EPG 常为第三方 x-tvg-url：跨域不带站点 Cookie/Authorization。
            val headers = SubscriptionParser.scopedHeaders(site.api, url, site.headers)
            val bytes = subscriptions.resources.download(url, headers, 32 * 1024 * 1024).bytes
            val xml = SubscriptionCodec.decode(bytes)
            EpgGuide.parse(xml).takeIf { it.programmeCount > 0 }
        }.getOrNull()
        // 失败不缓存：一次网络抖动不能让该源 6 小时无节目单，下次进直播可重试。
        if (guide != null) synchronized(epgCache) { epgCache[url] = System.currentTimeMillis() to guide }
        guide
    }
}
