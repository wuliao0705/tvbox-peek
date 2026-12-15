package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject

/** T4 and JSON CMS use TVBox wire JSON. XML is recognized and fails with an explicit capability error. */
class HttpSourceRepository(private val subscriptions: SubscriptionRepository) {
    private suspend fun request(site: SubscriptionSite, params: Map<String,String>): JSONObject = withContext(Dispatchers.IO) {
        if (site.kind == AdapterKind.CMS_XML) throw YingzhouException("CMS XML 已识别，XML运行适配尚未启用")
        val builder = site.api.toHttpUrl().newBuilder()
        params.forEach { (key,value) -> builder.setQueryParameter(key,value) }
        val bytes = subscriptions.resources.fetch(builder.build().toString(),site.headers,8*1024*1024)
        JSONObject(String(bytes,Charsets.UTF_8))
    }
    suspend fun home(site: SubscriptionSite): HomeData = TvBoxJson.home(request(site,if(site.kind==AdapterKind.T4) mapOf("filter" to "true") else emptyMap()))
    suspend fun category(site: SubscriptionSite,tid: String,page: Int,filters: Map<String,String>): PageData {
        val p=mutableMapOf("ac" to (if(site.kind==AdapterKind.T4) "detail" else "videolist"),"t" to tid,"pg" to page.toString())
        if(site.kind==AdapterKind.T4) { p["ext"]=android.util.Base64.encodeToString(JSONObject(filters).toString().toByteArray(),android.util.Base64.NO_WRAP); p["filter"]="true" }
        return TvBoxJson.page(request(site,p),page,tid)
    }
    suspend fun detail(site: SubscriptionSite,id: String): Vod? = TvBoxJson.list(request(site,mapOf("ac" to "detail","ids" to id))).firstOrNull()
    suspend fun search(site: SubscriptionSite,key: String,page: Int): PageData = TvBoxJson.page(request(site,mapOf("wd" to key,"pg" to page.toString())),page)
    suspend fun player(site: SubscriptionSite,flag: String,id: String): PlayerData = if(site.kind==AdapterKind.T4)
        TvBoxJson.player(request(site,mapOf("play" to id,"flag" to flag))) else PlayerData(url=id,header=site.headers)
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
}
