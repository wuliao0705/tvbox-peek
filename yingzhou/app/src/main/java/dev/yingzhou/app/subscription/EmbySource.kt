package dev.yingzhou.app.subscription

import dev.yingzhou.app.data.HomeData
import dev.yingzhou.app.data.PageData
import dev.yingzhou.app.data.PlayerData
import dev.yingzhou.app.data.Vod
import dev.yingzhou.app.data.VodClass
import org.json.JSONObject
import java.net.URLEncoder

/** Emby/Jellyfin 媒体库源：用户自备服务器+API Key，目录/搜索/详情/直链播放。
 *  只走官方 Items API，不内置任何服务器或凭据。 */
internal object EmbyRules {
    fun baseOf(api: String): String {
        var b = api.trim().trimEnd('/')
        // 配置常填到 /emby/System/Info 或 /web/index.html，收回 API 根。
        for (suffix in listOf("/system/info", "/web/index.html", "/web"))
            if (b.lowercase().endsWith(suffix)) b = b.dropLast(suffix.length).trimEnd('/')
        return if (b.lowercase().endsWith("/emby")) b else "$b/emby"
    }
    fun configOf(site: SubscriptionSite): JSONObject =
        runCatching { JSONObject(site.extend) }.getOrDefault(JSONObject())
    fun tokenOf(site: SubscriptionSite): String {
        val c = configOf(site)
        return listOf("apiKey", "api_key", "token", "accessToken")
            .firstNotNullOfOrNull { c.optString(it).takeIf { v -> v.isNotBlank() } }
            ?: site.headers.entries.firstOrNull { it.key.equals("x-emby-token", true) }?.value.orEmpty()
    }
    fun userIdOf(site: SubscriptionSite): String =
        configOf(site).optString("userId").ifBlank { configOf(site).optString("user_id") }
    fun imageUrl(base: String, id: String, tag: String, token: String): String =
        if (id.isBlank()) "" else "$base/Items/$id/Images/Primary?maxWidth=600" +
            (if (tag.isNotBlank()) "&tag=$tag" else "") +
            (if (token.isNotBlank()) "&api_key=$token" else "")
    fun streamUrl(base: String, id: String, token: String): String =
        "$base/Videos/$id/stream?Static=true" + if (token.isNotBlank()) "&api_key=$token" else ""
    fun parseItems(json: JSONObject, base: String, token: String): List<Vod> {
        val items = json.optJSONArray("Items") ?: return emptyList()
        return (0 until items.length()).mapNotNull { i ->
            val it = items.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optString("Id"); val name = it.optString("Name")
            if (id.isBlank() || name.isBlank()) return@mapNotNull null
            val type = it.optString("Type")
            Vod(vodId = id, vodName = name,
                vodPic = imageUrl(base, id, it.optJSONObject("ImageTags")?.optString("Primary").orEmpty(), token),
                vodRemarks = when (type) { "Series" -> "剧集"; "Movie" -> "电影"; "Audio" -> "音乐"; "Book" -> "书籍"; else -> type },
                vodYear = it.optInt("ProductionYear").takeIf { y -> y > 0 }?.toString().orEmpty(),
                typeName = it.optJSONArray("Genres")?.let { g ->
                    (0 until g.length()).joinToString(" ") { g.optString(it) } }.orEmpty(),
                vodContent = it.optString("Overview"),
                vodScore = it.optDouble("CommunityRating").takeIf { s -> s > 0 }
                    ?.let { "%.1f".format(it) }.orEmpty(),
                vodDuration = it.optLong("RunTimeTicks").takeIf { t -> t > 0 }
                    ?.let { "${it / 600_000_000}分钟" }.orEmpty())
        }
    }
    fun episodes(json: JSONObject, base: String, token: String): Pair<String, String> {
        val items = json.optJSONArray("Items") ?: return "" to ""
        val eps = (0 until items.length()).mapNotNull { i ->
            val it = items.optJSONObject(i) ?: return@mapNotNull null
            val id = it.optString("Id"); if (id.isBlank()) return@mapNotNull null
            val label = it.optString("Name").ifBlank {
                "第${it.optInt("IndexNumber").takeIf { n -> n > 0 } ?: i + 1}集" }
                .replace('$', ' ').replace('#', ' ')
            "$label\$${streamUrl(base, id, token)}"
        }
        return if (eps.isEmpty()) "" to "" else "Emby" to eps.joinToString("#")
    }
}

internal class EmbyRepository(private val subscriptions: SubscriptionRepository) {
    private fun get(site: SubscriptionSite, path: String): JSONObject {
        val base = EmbyRules.baseOf(site.api); val token = EmbyRules.tokenOf(site)
        val sep = if ('?' in path) '&' else '?'
        val url = base + path + if (token.isNotBlank()) "${sep}api_key=$token" else ""
        val headers = site.headers + if (token.isNotBlank())
            mapOf("X-Emby-Token" to token, "Accept" to "application/json") else mapOf("Accept" to "application/json")
        val bytes = subscriptions.resources.fetch(url, headers, 8 * 1024 * 1024)
        return JSONObject(SubscriptionCodec.decode(bytes))
    }
    private fun itemsPath(site: SubscriptionSite, extra: String): String {
        val user = EmbyRules.userIdOf(site)
        val root = if (user.isNotBlank()) "/Users/$user/Items" else "/Items"
        return "$root?Recursive=true&Fields=Overview,Genres,ProductionYear,CommunityRating,RunTimeTicks$extra"
    }
    fun home(site: SubscriptionSite): HomeData {
        val base = EmbyRules.baseOf(site.api); val token = EmbyRules.tokenOf(site)
        val list = EmbyRules.parseItems(
            get(site, itemsPath(site, "&IncludeItemTypes=Movie,Series&SortBy=DateCreated&SortOrder=Descending&Limit=60")),
            base, token)
        return HomeData(classes = listOf(
            VodClass("Movie", "电影"), VodClass("Series", "剧集"),
            VodClass("Audio", "音乐"), VodClass("Book", "书籍")), list = list)
    }
    fun category(site: SubscriptionSite, tid: String, page: Int): PageData {
        val pg = page.coerceAtLeast(1); val limit = 60
        val type = tid.ifBlank { "Movie,Series" }
        val json = get(site, itemsPath(site,
            "&IncludeItemTypes=${URLEncoder.encode(type, "UTF-8")}&StartIndex=${(pg - 1) * limit}&Limit=$limit&SortBy=SortName"))
        val total = json.optInt("TotalRecordCount")
        return PageData(EmbyRules.parseItems(json, EmbyRules.baseOf(site.api), EmbyRules.tokenOf(site)),
            pg, if (total > 0) (total + limit - 1) / limit else 0, total, limit)
    }
    fun search(site: SubscriptionSite, key: String, page: Int): PageData {
        val pg = page.coerceAtLeast(1); val limit = 60
        val json = get(site, itemsPath(site,
            "&SearchTerm=${URLEncoder.encode(key, "UTF-8")}&IncludeItemTypes=Movie,Series,Audio,Book&StartIndex=${(pg - 1) * limit}&Limit=$limit"))
        val total = json.optInt("TotalRecordCount")
        return PageData(EmbyRules.parseItems(json, EmbyRules.baseOf(site.api), EmbyRules.tokenOf(site)),
            pg, if (total > 0) (total + limit - 1) / limit else 0, total, limit)
    }
    fun detail(site: SubscriptionSite, id: String): Vod? {
        val base = EmbyRules.baseOf(site.api); val token = EmbyRules.tokenOf(site)
        val user = EmbyRules.userIdOf(site)
        val itemPath = if (user.isNotBlank()) "/Users/$user/Items/$id" else "/Items/$id"
        val item = get(site, itemPath)
        val vod = EmbyRules.parseItems(JSONObject().put("Items",
            org.json.JSONArray().put(item)), base, token).firstOrNull() ?: return null
        return if (item.optString("Type") == "Series") {
            val (from, urls) = EmbyRules.episodes(
                get(site, "/Shows/$id/Episodes?Fields=Overview"), base, token)
            vod.copy(vodPlayFrom = from, vodPlayUrl = urls)
        } else vod.copy(vodPlayFrom = "Emby",
            vodPlayUrl = "正片\$${EmbyRules.streamUrl(base, id, token)}")
    }
    fun player(site: SubscriptionSite, id: String): PlayerData =
        PlayerData(url = if (id.startsWith("http")) id
            else EmbyRules.streamUrl(EmbyRules.baseOf(site.api), id, EmbyRules.tokenOf(site)),
            header = site.headers)
}
