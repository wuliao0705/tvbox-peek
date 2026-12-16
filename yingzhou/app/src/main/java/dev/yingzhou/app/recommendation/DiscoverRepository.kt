package dev.yingzhou.app.recommendation

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.Callback
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.security.MessageDigest
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Isolated public-data client. No account cookies, no imported source headers, no redirects. */
class DiscoverRepository internal constructor(
    cacheRoot: File, private val config: DiscoverConfig, private val client: OkHttpClient,
) {
    constructor(context: Context, config: DiscoverConfig) : this(context.applicationContext.cacheDir, config, publicClient())
    private val cache = File(cacheRoot, "discover-public-v3")
    private val gson = Gson()
    private val permits = Semaphore(4)
    private data class Feed(val key: String, val label: String, val provider: String,
        val kind: DiscoverKind = DiscoverKind.UNKNOWN, val load: suspend () -> List<DiscoverTitle>)
    private class PublicFailure(val display: String) : IOException(display)

    suspend fun shelves(force: Boolean = false): List<DiscoverShelf> = coroutineScope {
        if (!config.enabled) return@coroutineScope emptyList()
        feeds().map { feed -> async { permits.withPermit { loadShelf(feed, force) } } }.awaitAll().flatMap { shelf ->
            if (shelf.key == "calendar") calendarShelves(shelf) else listOf(shelf)
        }
    }

    /** 磁盘缓存货架（不打网络）：进推荐页先秒出上次内容，再流式刷新。 */
    suspend fun cachedShelves(): List<DiscoverShelf> {
        if (!config.enabled) return emptyList()
        return feeds().mapNotNull { feed -> readShelf(feed.key)?.copy(kind = feed.kind) }
            .flatMap { shelf -> if (shelf.key == "calendar") calendarShelves(shelf) else listOf(shelf) }
    }

    /**
     * 流式货架：哪个榜单先回来先上屏，不再等最慢的一条（Netflix TSV/超时榜单）
     * 拖住整页。每次发射按 feed 固定顺序的累计列表，UI 直接整表替换。
     */
    fun shelvesStream(force: Boolean = false): kotlinx.coroutines.flow.Flow<List<DiscoverShelf>> =
        kotlinx.coroutines.flow.channelFlow {
            if (!config.enabled) { send(emptyList()); return@channelFlow }
            val feedList = feeds()
            val done = java.util.Collections.synchronizedMap(mutableMapOf<Int, DiscoverShelf>())
            coroutineScope {
                feedList.mapIndexed { index, feed -> async {
                    val shelf = permits.withPermit { loadShelf(feed, force) }
                    val snapshot = synchronized(done) {
                        done[index] = shelf
                        feedList.indices.mapNotNull { done[it] }
                    }
                    send(snapshot.flatMap { s ->
                        if (s.key == "calendar") calendarShelves(s) else listOf(s) })
                } }.awaitAll()
            }
        }

    internal fun feedKeys(): List<String> = if (config.enabled) feeds().map { it.key } else emptyList()

    private fun feeds(): List<Feed> = listOf(
        doubanFeed("recent", "豆瓣 · 近期热门电影", "movie_hot_gaia", DiscoverKind.MOVIE),
        doubanFeed("movies", "豆瓣 · 影院热映", "movie_showing", DiscoverKind.MOVIE),
        doubanFeed("tv", "豆瓣 · 热播剧集", "tv_hot", DiscoverKind.TV),
        doubanFeed("animation", "豆瓣 · 热门动漫", "tv_animation", DiscoverKind.ANIMATION),
        doubanFeed("variety", "豆瓣 · 热门综艺", "tv_variety_show", DiscoverKind.VARIETY),
        Feed("calendar", "Bangumi · 追番日历", "bangumi", DiscoverKind.ANIMATION) {
            parseBangumi(get("https://api.bgm.tv/calendar", referer = "https://bgm.tv/"))
        },
        Feed("netflix", "Netflix · 全球周榜", "netflix") {
            parseNetflix(get("https://www.netflix.com/tudum/top10/data/all-weeks-global.tsv",
                referer = "https://www.netflix.com/tudum/top10", limit = 8 * 1024 * 1024))
        },
    ) + if (config.tmdbActive) listOf(
        Feed("tmdb-trending", "TMDB · 本周趋势", "tmdb") {
            parseTmdbList(tmdb("/3/trending/all/week"))
        },
        Feed("tmdb-high", "TMDB · 高分电影", "tmdb") { parseTmdbList(tmdb("/3/movie/top_rated"), "movie") },
        Feed("tmdb-calendar", "TMDB · 今日播出", "tmdb") {
            parseTmdbList(tmdb("/3/tv/airing_today", mapOf("timezone" to "Asia/Shanghai")), "tv")
        },
    ) else emptyList()

    private fun doubanFeed(key: String, label: String, collection: String, kind: DiscoverKind) =
        Feed(key, label, "douban", kind) {
            parseDouban(get("https://m.douban.com/rexxar/api/v2/subject_collection/$collection/items?start=0&count=20",
                referer = "https://movie.douban.com/"), kind)
        }

    private suspend fun loadShelf(feed: Feed, force: Boolean): DiscoverShelf {
        val saved = readShelf(feed.key)
        val age = System.currentTimeMillis() - (saved?.updatedAt ?: 0)
        if (!force && saved != null && age in 0..3_600_000L) return saved
        return try {
            val items = feed.load().filter { it.title.isNotBlank() }.distinctBy { it.key }
            if (items.isEmpty()) throw PublicFailure("公开榜单暂无数据")
            DiscoverShelf(feed.key, feed.label, feed.provider, items, updatedAt = System.currentTimeMillis(), kind = feed.kind)
                .also { writeShelf(it) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            val error = publicError(e)
            if (saved != null && age in 0..604_800_000L) saved.copy(error = "$error，显示缓存", kind = feed.kind)
            else DiscoverShelf(feed.key, feed.label, feed.provider, emptyList(), error, kind = feed.kind)
        }
    }

    data class SearchPage(val items: List<DiscoverTitle>, val hasMore: Boolean)

    suspend fun search(query: String): List<DiscoverTitle> = searchPage(query, 0).items

    /**
     * 推荐搜索：豆瓣条目搜索免 token（电影+电视剧并行），配了 TMDB 再并行合并。
     * 任一来源失败不拖垮另一来源；page 从 0 起，豆瓣 start=page*20、TMDB page=page+1。
     */
    suspend fun searchPage(query: String, page: Int): SearchPage {
        val q = query.trim().take(200)
        if (!config.enabled || q.isBlank() || page < 0) return SearchPage(emptyList(), false)
        return coroutineScope {
            val douban = async {
                // 不带 type 一次返回电影+电视剧混合（target_type 区分）；type=tv 实测 500。
                runCatching { doubanSearch(q, page) }
                    .getOrElse { e -> if (e is CancellationException) throw e else emptyList<DiscoverTitle>() to false }
            }
            val tmdbResult = async {
                if (!config.tmdbActive) emptyList<DiscoverTitle>() to false
                else runCatching {
                    val text = tmdb("/3/search/multi", mapOf(
                        "query" to q, "include_adult" to "false", "page" to (page + 1).toString()))
                    val root = obj(text)
                    parseTmdbList(text) to ((root.number("page") < root.number("total_pages")))
                }.getOrElse { e -> if (e is CancellationException) throw e else emptyList<DiscoverTitle>() to false }
            }
            val (doubanItems, doubanMore) = douban.await()
            val (tmdbItems, tmdbMore) = tmdbResult.await()
            val merged = (doubanItems + tmdbItems)
                .distinctBy { it.key }
                .distinctBy { it.title.lowercase(Locale.ROOT).filter(Char::isLetterOrDigit) + "|" + it.year }
            SearchPage(merged, doubanMore || tmdbMore)
        }
    }

    private suspend fun doubanSearch(q: String, page: Int): Pair<List<DiscoverTitle>, Boolean> {
        val url = "https://m.douban.com/rexxar/api/v2/search/subjects".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("start", (page * 20).toString()).addQueryParameter("count", "20")
            .build().toString()
        return parseDoubanSearch(get(url, referer = "https://movie.douban.com/"))
    }

    private fun fallbackDetail(title: DiscoverTitle, error: String): DiscoverDetail = DiscoverDetail(title,
        cast = title.actors.map { DiscoverPerson(it, "演员") },
        crew = title.directors.map { DiscoverPerson(it, "导演") }, error = error)

    suspend fun detail(title: DiscoverTitle): DiscoverDetail {
        if (!config.tmdbActive) return fallbackDetail(title,
            error = when {
                !config.enabled -> "推荐已停用"
                !config.tmdbEnabled -> "TMDB 集成已关闭，仍可按标题检索播放"
                else -> "未配置 TMDB，仍可按标题检索播放"
            })
        return try {
            val match = if (title.tmdbId > 0 && title.mediaType in listOf("movie", "tv")) title else {
                search(title.title).firstOrNull { compatible(title, it) }
                    ?: return fallbackDetail(title, "未找到可靠的 TMDB 匹配，仍可按标题检索播放")
            }
            val media = match.mediaType
            val data = obj(tmdb("/3/$media/${match.tmdbId}", mapOf("append_to_response" to
                if (media == "tv") "aggregate_credits,recommendations" else "credits,recommendations")))
            return parseTmdbDetail(data, title, match)

        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fallbackDetail(title, publicError(e)) }
    }

    internal fun parseTmdbDetail(data: JsonObject, title: DiscoverTitle, match: DiscoverTitle): DiscoverDetail {
        val media = match.mediaType
        val info = parseTmdbTitle(data, media) ?: match
        val credits = data.objectOrNull(if (media == "tv") "aggregate_credits" else "credits") ?: JsonObject()
        val seasons = data.rows("seasons").map { season -> DiscoverSeason(season.number("season_number"),
            season.text("name"), season.number("episode_count"), season.text("air_date"), image(season.text("poster_path"))) }
        return DiscoverDetail(
            title = info.copy(key = title.key, provider = title.provider, providerId = title.providerId,
                sourceUrl = title.sourceUrl.ifBlank { info.sourceUrl },
                kind = if (title.kind == DiscoverKind.UNKNOWN) info.kind else title.kind),
            cast = credits.rows("cast").take(30).map { person -> DiscoverPerson(person.text("name"),
                person.text("character").ifBlank { person.rows("roles").joinToString(" / ") { it.text("character") } }, image(person.text("profile_path"))) },
            crew = credits.rows("crew").filter { person -> person.text("job") == "Director" || person.rows("jobs").any { it.text("job") == "Director" } }
                .map { DiscoverPerson(it.text("name"), "导演", image(it.text("profile_path"))) }.distinctBy { it.name },
            seasons = seasons, status = data.text("status"),
            runtime = data.text("runtime").ifBlank { (data.get("episode_run_time") as? JsonArray)?.joinToString(" / ") { it.asString }.orEmpty() },
            countries = data.rows("production_countries").joinToString(" / ") { it.text("name") },
            nextAir = data.objectOrNull("next_episode_to_air")?.let { "${it.text("air_date")} S${it.number("season_number")}E${it.number("episode_number")}" }.orEmpty(),
            related = data.objectOrNull("recommendations")?.let { parseTmdbList(it.toString(), media) }.orEmpty(),
        )
    }

    /** Fetch a season only when the caller opens it; no eager per-season fan-out. */
    suspend fun season(title: DiscoverTitle, number: Int): DiscoverSeason? {
        if (!config.tmdbActive || title.tmdbId <= 0 || title.mediaType != "tv" || number < 0) return null
        return parseTmdbSeason(obj(tmdb("/3/tv/${title.tmdbId}/season/$number")))
    }

    internal fun parseTmdbSeason(data: JsonObject): DiscoverSeason = DiscoverSeason(
        data.number("season_number"), data.text("name"), data.rows("episodes").size,
        data.text("air_date"), image(data.text("poster_path")),
        data.rows("episodes").map { episode -> DiscoverEpisode(episode.number("episode_number"),
            episode.text("name"), episode.text("air_date"), episode.text("overview"), image(episode.text("still_path")),
            rating(episode.get("vote_average")?.let { runCatching { it.asDouble }.getOrNull() })) })

    private suspend fun tmdb(path: String, params: Map<String, String> = emptyMap()): String {
        require(config.tmdbActive) { "TMDB not configured or disabled" }
        val base = config.effectiveApiBase.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() && base.query == null && base.fragment == null)
        val url = base.newBuilder().encodedPath(base.encodedPath.trimEnd('/') + path)
            .addQueryParameter("language", "zh-CN")
        if (path.endsWith("top_rated")) url.addQueryParameter("region", config.region)
        params.forEach { (key, value) -> url.addQueryParameter(key, value) }
        // No generic public request ever receives this credential. Redirects are rejected.
        return get(url.build().toString(), bearer = config.token.trim())
    }

    private suspend fun get(url: String, referer: String = "", bearer: String = "", limit: Int = 2 * 1024 * 1024): String =
        suspendCancellableCoroutine { continuation ->
            val call = client.newCall(buildRequest(url, referer, bearer))
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val text = response.use { r ->
                            if (!r.isSuccessful) throw PublicFailure(when (r.code) {
                                401 -> "目录授权无效"; 403 -> "公开目录拒绝访问"; 429 -> "目录请求受限，请稍后重试"
                                in 300..399 -> "公开目录地址已迁移"; else -> "公开目录 HTTP ${r.code}"
                            })
                            val body = r.body ?: throw PublicFailure("公开目录响应为空")
                            if (body.contentLength() > limit) throw PublicFailure("公开目录响应超过大小限制")
                            val out = java.io.ByteArrayOutputStream()
                            body.byteStream().use { stream ->
                                val buffer = ByteArray(8192)
                                while (continuation.isActive) {
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    if (out.size() + n > limit) throw PublicFailure("公开目录响应超过大小限制")
                                    out.write(buffer, 0, n)
                                }
                            }
                            out.toString("UTF-8")
                        }
                        if (continuation.isActive) continuation.resume(text)
                    } catch (e: Exception) { if (continuation.isActive) continuation.resumeWithException(e) }
                }
            })
        }

    internal fun buildRequest(url: String, referer: String = "", bearer: String = ""): Request {
        val target = url.toHttpUrl()
        require(target.isHttps && target.username.isEmpty() && target.password.isEmpty())
        val request = Request.Builder().url(target).header("User-Agent", "Yingzhou/0.13 (Android; public catalogue)")
            .header("Accept", "application/json,text/plain,*/*")
        if (referer.isNotEmpty()) request.header("Referer", referer)
        if (bearer.isNotEmpty()) {
            val api = config.effectiveApiBase.toHttpUrl()
            require(api.isHttps && api.username.isEmpty() && api.password.isEmpty() &&
                api.query == null && api.fragment == null && api.host == target.host && api.port == target.port) {
                "Credential origin mismatch"
            }
            request.header("Authorization", "Bearer $bearer")
        }
        return request.build()
    }

    private fun image(path: String): String {
        if (path.isBlank() || !path.startsWith('/')) return ""
        return try {
            val base = config.effectiveImageBase.toHttpUrl()
            if (!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null) ""
            else config.effectiveImageBase.trimEnd('/') + "/w780" + path
        } catch (_: IllegalArgumentException) { "" }
    }

    private fun parseTmdbTitle(o: JsonObject, fallbackMedia: String = ""): DiscoverTitle? {
        val media = o.text("media_type").ifBlank { fallbackMedia }
        if (media !in listOf("movie", "tv") || o.number("id") <= 0) return null
        val genres = o.rows("genres").map { it.text("name") }
        val ids = o.getAsJsonArray("genre_ids")?.mapNotNull { runCatching { it.asInt }.getOrNull() }.orEmpty()
        val kind = when { 16 in ids || "动画" in genres || "Animation" in genres -> DiscoverKind.ANIMATION
            10764 in ids || 10767 in ids -> DiscoverKind.VARIETY
            media == "movie" -> DiscoverKind.MOVIE; else -> DiscoverKind.TV }
        return DiscoverTitle("tmdb:$media:${o.number("id")}", "tmdb", o.text("id"),
            o.text("title").ifBlank { o.text("name") }, o.text("original_title").ifBlank { o.text("original_name") },
            o.text("release_date").ifBlank { o.text("first_air_date") }.take(4), image(o.text("poster_path")),
            image(o.text("backdrop_path")), o.text("overview"), rating(o.get("vote_average")?.let { runCatching { it.asDouble }.getOrNull() }),
            kind, genres, "https://www.themoviedb.org/$media/${o.number("id")}", o.number("id"), media,
            date = o.text("release_date").ifBlank { o.text("first_air_date") })
    }
    internal fun parseTmdbList(text: String, media: String = "") = obj(text).rows("results").mapNotNull { parseTmdbTitle(it, media) }

    private suspend fun readShelf(key: String): DiscoverShelf? = withContext(Dispatchers.IO) {
        try {
            val file = cacheFile(key)
            if (!file.isFile || file.length() > 2 * 1024 * 1024) null
            else gson.fromJson(file.readText(), DiscoverShelf::class.java)?.takeIf { it.key == key && it.items.isNotEmpty() }
        } catch (_: Exception) { null }
    }
    private suspend fun writeShelf(shelf: DiscoverShelf) = withContext(Dispatchers.IO) {
        try {
            cache.mkdirs()
            val file = cacheFile(shelf.key)
            val temp = File.createTempFile("public-", ".tmp", cache)
            try { temp.writeText(gson.toJson(shelf)); if (!temp.renameTo(file)) temp.delete() }
            finally { temp.delete() }
        } catch (_: IOException) { /* Cache failure never hides live public data. */ }
    }
    internal fun cacheFile(key: String): File {
        // Fingerprint config changes without writing credentials or endpoint/proxy URLs into cache.
        val configFingerprint = listOf(config.effectiveApiBase, config.effectiveImageBase, config.region)
            .joinToString("|").toByteArray()
        val scope = "v2|$key|" + MessageDigest.getInstance("SHA-256").digest(configFingerprint)
            .joinToString("") { "%02x".format(it) }
        val hash = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(cache, "$hash.json")
    }
    private fun publicError(e: Exception) = if (e is PublicFailure) e.display else
        if (e is java.net.SocketTimeoutException) "公开目录连接超时" else "公开目录暂不可用"

    companion object {
        internal fun publicClient(): OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder().cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()
        private fun obj(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
        private fun JsonObject.objectOrNull(key: String): JsonObject? = get(key) as? JsonObject
        private fun JsonObject.text(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.let {
            if (it.isJsonPrimitive) it.asString else ""
        }.orEmpty()
        private fun JsonObject.number(key: String) = text(key).toIntOrNull() ?: 0
        private fun JsonObject.rows(key: String): List<JsonObject> = (get(key) as? JsonArray)?.mapNotNull {
            if (it.isJsonObject) it.asJsonObject else null
        }.orEmpty()
        internal fun calendarShelves(shelf: DiscoverShelf, nowMillis: Long = System.currentTimeMillis()): List<DiscoverShelf> {
            val now = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
            now.timeInMillis = nowMillis
            val today = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            return (0..6).map { offset ->
                val date = now.clone() as Calendar
                date.add(Calendar.DAY_OF_MONTH, offset)
                val day = (today - 1 + offset) % 7 + 1
                shelf.copy(key = "calendar-$day",
                    title = "Bangumi · ${date.get(Calendar.MONTH) + 1}月${date.get(Calendar.DAY_OF_MONTH)}日 · 星期${"一二三四五六日"[day - 1]}",
                    items = shelf.items.filter { it.calendarDay == day }, kind = DiscoverKind.ANIMATION, calendarDay = day)
            }
        }
        private fun names(o: JsonObject, key: String): List<String> = (o.get(key) as? JsonArray)?.mapNotNull {
            when { it.isJsonPrimitive -> it.asString
                it.isJsonObject -> it.asJsonObject.text("name")
                else -> null }
        }?.filter { it.isNotBlank() }?.distinct().orEmpty()
        private fun rating(value: Double?): String = if (value == null || value <= 0) "" else String.format(Locale.ROOT, "%.1f", value)
        internal fun compatible(a: DiscoverTitle, b: DiscoverTitle): Boolean {
            fun norm(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
            val titleMatch = listOf(a.title, a.originalTitle).filter { it.isNotBlank() }.any { x ->
                listOf(b.title, b.originalTitle).filter { it.isNotBlank() }.any { norm(x) == norm(it) }
            }
            val mediaMatch = when (a.kind) { DiscoverKind.MOVIE -> b.mediaType == "movie"
                DiscoverKind.TV, DiscoverKind.VARIETY -> b.mediaType == "tv"; else -> true }
            return titleMatch && mediaMatch && (a.year.isBlank() || b.year.isBlank() || a.year == b.year)
        }
        /** Bangumi/豆瓣旧图常回 http://，统一升 https，避免明文重定向与混合内容拦截。 */
        internal fun httpsImage(url: String): String =
            if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

        internal fun parseDoubanSearch(text: String): Pair<List<DiscoverTitle>, Boolean> {
            val subjects = obj(text).objectOrNull("subjects") ?: return emptyList<DiscoverTitle>() to false
            val items = subjects.rows("items").mapNotNull { row ->
                val o = row.objectOrNull("target") ?: return@mapNotNull null
                val id = o.text("id").ifBlank { row.text("target_id") }
                if (id.isBlank() || o.text("title").isBlank()) return@mapNotNull null
                val kind = if (row.text("target_type") == "tv") DiscoverKind.TV else DiscoverKind.MOVIE
                val parts = o.text("card_subtitle").split(" / ")
                DiscoverTitle("douban:$id", "douban", id, o.text("title"),
                    year = o.text("year"),
                    // 签名封面默认 h/120 太糊，放大到 h/720（签名不覆盖 imageView2 参数，实测 200）。
                    poster = httpsImage(o.text("cover_url").replace("h/120", "h/720")),
                    rating = rating(o.objectOrNull("rating")?.text("value")?.toDoubleOrNull()),
                    kind = kind, genres = parts.getOrNull(1)?.split(' ')?.filter { it.isNotBlank() }.orEmpty(),
                    sourceUrl = "https://movie.douban.com/subject/$id/",
                    date = o.text("year"),
                    actors = parts.getOrNull(2)?.split(' ')?.filter { it.isNotBlank() }.orEmpty())
            }
            val total = subjects.number("total")
            val start = subjects.number("start")
            return items to (items.isNotEmpty() && (total == 0 || start + items.size < total))
        }

        internal fun parseDouban(text: String, kind: DiscoverKind): List<DiscoverTitle> = obj(text).rows("subject_collection_items").mapNotNull { o ->
            val id = o.text("id"); if (id.isBlank() || o.text("title").isBlank()) return@mapNotNull null
            val subtitle = o.text("card_subtitle")
            val parts = subtitle.split(" / ")
            DiscoverTitle("douban:$id", "douban", id, o.text("title"),
                originalTitle = o.text("original_title"),
                year = o.text("year").ifBlank { parts.firstOrNull().orEmpty().take(4) },
                poster = httpsImage(o.objectOrNull("pic")?.text("large").orEmpty().ifBlank { o.objectOrNull("cover")?.text("url").orEmpty() }),
                overview = o.text("comment").ifBlank { o.text("description") }, rating = rating(o.objectOrNull("rating")?.text("value")?.toDoubleOrNull()),
                kind = kind, genres = parts.getOrNull(2)?.split(' ')?.filter { it.isNotBlank() }.orEmpty(),
                sourceUrl = "https://movie.douban.com/subject/$id/", extra = o.text("episodes_info"),
                date = o.text("release_date").ifBlank { o.text("year").ifBlank { parts.firstOrNull().orEmpty().take(4) } },
                actors = names(o, "actors"), directors = names(o, "directors"))
        }
        internal fun parseBangumi(text: String): List<DiscoverTitle> {
            val days = JsonParser.parseString(text).asJsonArray
            val today = ((Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Shanghai")).get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
            return days.mapNotNull { if (it.isJsonObject) it.asJsonObject else null }
                .sortedBy { day -> ((day.objectOrNull("weekday")?.number("id") ?: 1) - today + 7) % 7 }
                .flatMap { day -> day.rows("items").mapNotNull { o ->
                    val id = o.text("id"); if (id.isBlank()) return@mapNotNull null
                    DiscoverTitle("bangumi:$id", "bangumi", id, o.text("name_cn").ifBlank { o.text("name") },
                        originalTitle = o.text("name"), year = o.text("air_date").take(4),
                        poster = httpsImage(o.objectOrNull("images")?.text("large").orEmpty()), overview = o.text("summary"),
                        rating = rating(o.objectOrNull("rating")?.text("score")?.toDoubleOrNull()), kind = DiscoverKind.ANIMATION,
                        sourceUrl = "https://bgm.tv/subject/$id", extra = "${day.objectOrNull("weekday")?.text("cn").orEmpty()} · ${o.text("air_date")}",
                        date = o.text("air_date"), calendarDay = day.objectOrNull("weekday")?.number("id") ?: 0)
                } }.distinctBy { it.key }
        }
        internal fun parseNetflix(text: String): List<DiscoverTitle> {
            val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
            if (!lines.hasNext()) return emptyList()
            val header = lines.next().trimStart('\uFEFF').split('\t')
            fun value(row: List<String>, name: String) = row.getOrNull(header.indexOf(name)).orEmpty().trim('"')
            require(listOf("week", "category", "weekly_rank", "show_title").all { it in header })
            var latest = ""; val result = mutableListOf<DiscoverTitle>()
            lines.forEach { line ->
                val row = line.split('\t'); val week = value(row, "week")
                if (week > latest) { latest = week; result.clear() }
                if (week != latest) return@forEach
                val name = value(row, "show_title"); val category = value(row, "category")
                if (name.isBlank()) return@forEach
                val season = value(row, "season_title")
                val id = "$category:$name:$season"
                result += DiscoverTitle("netflix:$id", "netflix", id, name,
                    kind = if (category.startsWith("Films", true)) DiscoverKind.MOVIE else DiscoverKind.TV,
                    sourceUrl = "https://www.netflix.com/tudum/top10", extra = "$week · $category #${value(row, "weekly_rank")} · $season", date = week)
            }
            return result.distinctBy { it.key }.take(40)
        }
    }
}
