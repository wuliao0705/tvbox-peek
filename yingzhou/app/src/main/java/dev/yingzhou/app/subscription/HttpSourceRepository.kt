package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

/** T4 and JSON CMS use TVBox wire JSON; type=0 CMS uses MacCMS XML (CmsXml).
 * Either kind tolerates the other wire format when a server answers differently. */
class HttpSourceRepository(private val subscriptions: SubscriptionRepository) {
    private suspend fun request(site: SubscriptionSite, params: Map<String, String>,
        xmlParams: Map<String, String> = params): JSONObject = withContext(Dispatchers.IO) {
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
            else -> JSONObject(SubscriptionCodec.decode(bytes))
        }
    }
    suspend fun home(site: SubscriptionSite): HomeData = TvBoxJson.home(request(site,
        if (site.kind == AdapterKind.T4) mapOf("filter" to "true") else emptyMap(), emptyMap()))
    suspend fun category(site: SubscriptionSite, tid: String, page: Int, filters: Map<String, String>): PageData {
        val p = mutableMapOf("ac" to (if (site.kind == AdapterKind.T4) "detail" else "videolist"),
            "t" to tid, "pg" to page.toString())
        if (site.kind == AdapterKind.T4) {
            p["ext"] = android.util.Base64.encodeToString(
                JSONObject(filters).toString().toByteArray(), android.util.Base64.NO_WRAP)
            p["filter"] = "true"
        }
        return TvBoxJson.page(request(site, p), page, tid)
    }
    suspend fun detail(site: SubscriptionSite, id: String): Vod? =
        TvBoxJson.list(request(site, mapOf("ac" to "detail", "ids" to id),
            mapOf("ac" to "videolist", "ids" to id))).firstOrNull()
    suspend fun search(site: SubscriptionSite, key: String, page: Int): PageData =
        TvBoxJson.page(request(site, mapOf("wd" to key, "pg" to page.toString()),
            mapOf("ac" to "videolist", "wd" to key, "pg" to page.toString())), page)
    suspend fun player(site: SubscriptionSite, flag: String, id: String): PlayerData =
        if (site.kind == AdapterKind.T4)
            TvBoxJson.player(request(site, mapOf("play" to id, "flag" to flag)))
        else PlayerData(url = id, header = site.headers)
}

class LiveSourceRepository(private val subscriptions: SubscriptionRepository) {
    private val playlists = LivePlaylistCache { site ->
        subscriptions.resources.download(site.api, site.headers, SubscriptionDocument.MAX_BYTES)
    }

    private suspend fun <T> read(site: SubscriptionSite, query: (LivePlaylist) -> T): T =
        withContext(Dispatchers.IO) { query(playlists.get(site)) }

    suspend fun home(site: SubscriptionSite): HomeData = read(site) { it.home() }
    suspend fun category(site: SubscriptionSite, tid: String, page: Int): PageData =
        read(site) { it.category(tid, page) }
    suspend fun search(site: SubscriptionSite, key: String, page: Int): PageData =
        read(site) { it.search(key, page) }
    suspend fun detail(site: SubscriptionSite, id: String): Vod? = read(site) { it.detail(id) }
    /** 频道 header（UA/Referer）在这里带上；ContentRepository 的 LIVE 分支改调此函数即可。 */
    suspend fun player(site: SubscriptionSite, id: String): PlayerData =
        read(site) { it.player(id, site.headers) } ?: PlayerData(url = id, header = site.headers)
}
