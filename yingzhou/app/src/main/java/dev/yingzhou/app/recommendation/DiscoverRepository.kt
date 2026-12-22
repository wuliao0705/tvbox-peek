package dev.yingzhou.app.recommendation

import android.content.Context
import com.google.gson.Gson
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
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
import io.legado.app.utils.fromJsonSafe

/** Isolated public-data client. No account cookies, no imported source headers, no redirects. */
class DiscoverRepository internal constructor(
    cacheRoot: File, private val config: DiscoverConfig, private val client: OkHttpClient,
) {
    constructor(context: Context, config: DiscoverConfig) : this(context.applicationContext.cacheDir, config, publicClient())
    private val cache = File(cacheRoot, "discover-public-v3")
    private val gson = Gson()
    private val permits = Semaphore(4)

    // 冷启动时限制同时解码的缓存文件数量，避免多个大榜单同时占用大量内存。
    private val diskReads = Semaphore(3)

    // 同一仓库内，强制刷新与普通过期刷新可以共享同一次实际请求。
    // null 仅表示原请求持有者已取消，仍在等待的调用方可以重新竞争。
    private val inFlight = mutableMapOf<String, CompletableDeferred<DiscoverShelf?>>()

    private val cacheFingerprint by lazy {
        val configFingerprint = listOf(config.effectiveApiBase, config.effectiveImageBase, config.region)
            .joinToString("|").toByteArray()
        MessageDigest.getInstance("SHA-256").digest(configFingerprint)
            .joinToString("") { "%02x".format(it) }
    }

    private data class Feed(val key: String, val label: String, val provider: String,
        val kind: DiscoverKind = DiscoverKind.UNKNOWN, val load: suspend () -> List<DiscoverTitle>)
    private class PublicFailure(val display: String) : IOException(display)

    suspend fun shelves(force: Boolean = false): List<DiscoverShelf> = coroutineScope {
        if (!config.enabled) return@coroutineScope emptyList()
        feeds().map { feed -> async { loadShelf(feed, force) } }.awaitAll().flatMap { shelf ->
            if (shelf.key == "calendar") calendarShelves(shelf) else listOf(shelf)
        }
    }

    /** 磁盘缓存货架（不打网络）：进推荐页先秒出上次内容，再流式刷新。 */
    suspend fun cachedShelves(): List<DiscoverShelf> {
        if (!config.enabled) return emptyList()
        // 各榜缓存文件并行读（旧版逐个串行读+解析，榜越多首屏越晚）。
        // 和网络失败回退共用相同的缓存年龄及数据完整性检查。
        return coroutineScope {
            feeds().map { feed -> async { readShelf(feed) } }
                .awaitAll().filterNotNull()
                .flatMap { shelf -> if (shelf.key == "calendar") calendarShelves(shelf) else listOf(shelf) }
        }
    }

    /**
     * 流式货架：哪个榜单先回来先上屏，不再等最慢的一条（Netflix TSV/超时榜单）
     * 拖住整页。每次发射按 feed 固定顺序的累计列表，UI 直接整表替换。
     */
    fun shelvesStream(force: Boolean = false): kotlinx.coroutines.flow.Flow<List<DiscoverShelf>> =
        kotlinx.coroutines.flow.channelFlow {
            if (!config.enabled) { send(emptyList()); return@channelFlow }
            val feedList = feeds()
            val done = mutableMapOf<Int, List<DiscoverShelf>>()
            val publishMutex = Mutex()

            coroutineScope {
                feedList.mapIndexed { index, feed -> async {
                    val shelf = loadShelf(feed, force)
                    val section = if (shelf.key == "calendar") {
                        calendarShelves(shelf)
                    } else {
                        listOf(shelf)
                    }

                    // 快照生成和发送保持同一顺序，防止旧快照晚于新快照到达。
                    // 日历仅在自身返回时拆分一次，其他榜单返回时直接复用。
                    publishMutex.withLock {
                        done[index] = section
                        val snapshot = feedList.indices.flatMap { done[it].orEmpty() }
                        send(snapshot)
                    }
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
        val saved = readShelf(feed)
        val age = System.currentTimeMillis() - (saved?.updatedAt ?: 0)
        if (!force && saved != null && age in 0L..FRESH_CACHE_MS) return saved

        while (true) {
            currentCoroutineContext().ensureActive()

            var owner = false
            val pending = synchronized(inFlight) {
                inFlight.getOrPut(feed.key) {
                    owner = true
                    CompletableDeferred<DiscoverShelf?>()
                }
            }

            if (!owner) {
                // 等待者被取消不会取消持有者，也不会占用网络请求许可。
                val shared = pending.await()
                if (shared != null) return shared
                continue
            }

            var completed: DiscoverShelf? = null
            try {
                val result = permits.withPermit {
                    withContext(Dispatchers.Default) {
                        refreshShelf(feed, saved)
                    }
                }
                currentCoroutineContext().ensureActive()
                completed = result
                return result
            } finally {
                // 先移除旧请求，再唤醒等待者，避免取消时反复拿到同一任务。
                synchronized(inFlight) {
                    if (inFlight[feed.key] === pending) inFlight.remove(feed.key)
                }
                pending.complete(completed)
            }
        }
    }

    private suspend fun refreshShelf(feed: Feed, saved: DiscoverShelf?): DiscoverShelf {
        return try {
            val items = feed.load().filter { it.title.isNotBlank() }.distinctBy { it.key }
            currentCoroutineContext().ensureActive()
            if (items.isEmpty()) throw PublicFailure("公开榜单暂无数据")
            DiscoverShelf(feed.key, feed.label, feed.provider, items, updatedAt = System.currentTimeMillis(), kind = feed.kind)
                .also { writeShelf(it) }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) {
            currentCoroutineContext().ensureActive()
            val error = publicError(e)
            val age = System.currentTimeMillis() - (saved?.updatedAt ?: 0)
            if (saved != null && age in 0L..STALE_CACHE_MS) saved.copy(error = "$error，显示缓存", kind = feed.kind)
            else DiscoverShelf(feed.key, feed.label, feed.provider, emptyList(), error, kind = feed.kind)
        }
    }

    data class SearchPage(val items: List<DiscoverTitle>, val hasMore: Boolean,
        // 22轮25：实际尝试的来源全部失败（豆瓣失败且 TMDB 未配/也失败）。
        // 与「搜到了但没匹配」分开，UI 不再冒充没有找到。
        val failed: Boolean = false)

    suspend fun search(query: String): List<DiscoverTitle> = searchPage(query, 0).items

    /**
     * 推荐搜索：豆瓣条目搜索免 token（电影+电视剧混合），配了 TMDB 再并行合并。
     * 任一来源失败不拖垮另一来源；page 从 0 起，豆瓣 start=page*20、TMDB page=page+1。
     */
    suspend fun searchPage(query: String, page: Int): SearchPage {
        val q = catalogueQuery(query)
        if (!config.enabled || q.isBlank() || page < 0) return SearchPage(emptyList(), false)
        if (page > Int.MAX_VALUE / DOUBAN_PAGE_SIZE) return SearchPage(emptyList(), false)

        return withContext(Dispatchers.Default) {
            val douban = async {
                // 不带 type 一次返回电影+电视剧混合（target_type 区分）；type=tv 实测 500。
                isolatedPage { doubanSearch(q, page) }
            }
            val tmdbResult = async {
                isolatedPage { tmdbPage(q, page) }
            }
            val (doubanItems, doubanMore, doubanFailed) = douban.await()
            val (tmdbItems, tmdbMore, tmdbFailed) = tmdbResult.await()
            currentCoroutineContext().ensureActive()
            // TMDB 未配置时 tmdbPage 直接回空且不算失败：此时豆瓣失败
            // 即全失败；TMDB 已配置则两边都失败才算全失败。
            val failed = doubanFailed && (!config.tmdbActive || tmdbFailed)
            SearchPage(mergeSearchResults(doubanItems, tmdbItems),
                doubanMore || tmdbMore, failed = failed)
        }
    }

    private suspend fun isolatedPage(
        block: suspend () -> Pair<List<DiscoverTitle>, Boolean>,
    ): Triple<List<DiscoverTitle>, Boolean, Boolean> {
        return try {
            val (items, more) = block()
            Triple(items, more, false)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            Triple(emptyList(), false, true)
        }
    }

    private suspend fun tmdbPage(q: String, page: Int): Pair<List<DiscoverTitle>, Boolean> {
        if (!config.tmdbActive || q.isBlank() || page !in 0 until TMDB_PAGE_LIMIT) {
            return emptyList<DiscoverTitle>() to false
        }

        val text = tmdb("/3/search/multi", mapOf(
            "query" to q, "include_adult" to "false", "page" to (page + 1).toString()))
        val root = obj(text)
        val currentPage = root.number("page").takeIf { it > 0 } ?: (page + 1)
        val totalPages = root.number("total_pages").coerceIn(0, TMDB_PAGE_LIMIT)
        val items = tmdbRows(root, "")

        return items to (currentPage < totalPages && page + 1 < TMDB_PAGE_LIMIT)
    }

    private suspend fun doubanSearch(q: String, page: Int): Pair<List<DiscoverTitle>, Boolean> {
        val start = page * DOUBAN_PAGE_SIZE
        val url = "https://m.douban.com/rexxar/api/v2/search/subjects".toHttpUrl().newBuilder()
            .addQueryParameter("q", q)
            .addQueryParameter("start", start.toString())
            .addQueryParameter("count", DOUBAN_PAGE_SIZE.toString())
            .build().toString()
        return parseDoubanPage(get(url, referer = "https://movie.douban.com/"), start)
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
                // 只认带 TMDB 身份的候选：豆瓣条目 tmdbId=0，拿它拼详情
                // 路径必然失败并误报未匹配。
                // 此处仅保留已有的 TMDB 元数据匹配，播放找源仍由用户主动触发。
                val candidates = withContext(Dispatchers.Default) {
                    tmdbPage(catalogueQuery(title.title), 0).first
                }
                candidates.firstOrNull {
                    it.tmdbId > 0 && it.mediaType in listOf("movie", "tv") && compatible(title, it)
                }
                    ?: return fallbackDetail(title, "未找到可靠的 TMDB 匹配，仍可按标题检索播放")
            }
            val media = match.mediaType
            val text = tmdb("/3/$media/${match.tmdbId}", mapOf("append_to_response" to
                if (media == "tv") "aggregate_credits,recommendations" else "credits,recommendations"))
            return withContext(Dispatchers.Default) {
                parseTmdbDetail(obj(text), title, match)
            }

        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { fallbackDetail(title, publicError(e)) }
    }

    internal fun parseTmdbDetail(data: JsonObject, title: DiscoverTitle, match: DiscoverTitle): DiscoverDetail {
        val media = match.mediaType
        val info = parseTmdbTitle(data, media) ?: match
        val credits = data.objectOrNull(if (media == "tv") "aggregate_credits" else "credits") ?: JsonObject()
        val seasons = data.rows("seasons")
            .filter { season ->
                season.text("season_number").toIntOrNull()?.let { it >= 0 } == true
            }
            .map { season -> DiscoverSeason(season.number("season_number"),
                season.text("name"), season.number("episode_count").coerceAtLeast(0),
                season.text("air_date"), image(season.text("poster_path"), "w342")) }
            .distinctBy { it.number }
            .sortedWith(compareBy<DiscoverSeason> { it.number == 0 }.thenBy { it.number })

        val runtime = data.text("runtime").toIntOrNull()
            ?.takeIf { it > 0 }
            ?.toString()
            ?: (data.get("episode_run_time") as? JsonArray)
                ?.mapNotNull { value ->
                    if (value.isJsonPrimitive) {
                        value.asString.trim().toIntOrNull()?.takeIf { it > 0 }
                    } else null
                }
                ?.distinct()
                ?.joinToString(" / ")
                .orEmpty()

        val countries = data.rows("production_countries")
            .map { it.text("name") }
            .filter { it.isNotBlank() }
            .distinct()
            .joinToString(" / ")

        val nextAir = data.objectOrNull("next_episode_to_air")?.let { next ->
            val airDate = next.text("air_date")
            val seasonNumber = next.text("season_number").toIntOrNull()
            val episodeNumber = next.text("episode_number").toIntOrNull()
            val episodeLabel = if (seasonNumber != null && seasonNumber >= 0 &&
                episodeNumber != null && episodeNumber > 0
            ) {
                "S${seasonNumber}E$episodeNumber"
            } else ""

            listOf(airDate, episodeLabel)
                .filter { it.isNotBlank() }
                .joinToString(" ")
        }.orEmpty()

        return DiscoverDetail(
            title = info.copy(key = title.key, provider = title.provider, providerId = title.providerId,
                sourceUrl = title.sourceUrl.ifBlank { info.sourceUrl },
                kind = if (title.kind == DiscoverKind.UNKNOWN) info.kind else title.kind),
            cast = credits.rows("cast").take(30).map { person -> DiscoverPerson(person.text("name"),
                person.text("character").ifBlank {
                    person.rows("roles")
                        .map { it.text("character") }
                        .filter { it.isNotBlank() }
                        .distinct()
                        .joinToString(" / ")
                }, image(person.text("profile_path"), "w185")) }
                .filter { it.name.isNotBlank() }.distinctBy { it.name + "|" + it.role },
            crew = credits.rows("crew").filter { person -> person.text("job") == "Director" || person.rows("jobs").any { it.text("job") == "Director" } }
                .map { DiscoverPerson(it.text("name"), "导演", image(it.text("profile_path"), "w185")) }
                .filter { it.name.isNotBlank() }
                .distinctBy { it.name },
            seasons = seasons, status = data.text("status"),
            runtime = runtime,
            countries = countries,
            nextAir = nextAir,
            related = data.objectOrNull("recommendations")?.let { tmdbRows(it, media) }.orEmpty(),
        )
    }

    /** Fetch a season only when the caller opens it; no eager per-season fan-out. */
    suspend fun season(title: DiscoverTitle, number: Int): DiscoverSeason? {
        if (!config.tmdbActive || title.tmdbId <= 0 || title.mediaType != "tv" || number < 0) return null
        val text = tmdb("/3/tv/${title.tmdbId}/season/$number")
        return withContext(Dispatchers.Default) {
            parseTmdbSeason(obj(text))
        }
    }

    internal fun parseTmdbSeason(data: JsonObject): DiscoverSeason {
        val episodes = data.rows("episodes")
            .filter { episode ->
                episode.text("episode_number").toIntOrNull()?.let { it >= 0 } == true
            }
            .distinctBy { it.number("episode_number") }
            .sortedBy { it.number("episode_number") }

        return DiscoverSeason(
            data.number("season_number"), data.text("name"), episodes.size,
            data.text("air_date"), image(data.text("poster_path"), "w342"),
            episodes.map { episode -> DiscoverEpisode(episode.number("episode_number"),
                episode.text("name"), episode.text("air_date"), episode.text("overview"), image(episode.text("still_path"), "w300"),
                rating(episode.text("vote_average").toDoubleOrNull())) })
    }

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

    // 按用途分档：112dp 海报/60dp 头像旧版一律 w780，下载与解码量数倍；
    // 背景大图保留 w780，海报 w342、头像 w185、剧照 w300 已够 3x 屏。
    private fun image(path: String, size: String = "w780"): String {
        if (path.isBlank() || !path.startsWith('/')) return ""
        return try {
            val base = config.effectiveImageBase.toHttpUrl()
            if (!base.isHttps || base.username.isNotEmpty() || base.password.isNotEmpty() || base.query != null) ""
            else config.effectiveImageBase.trimEnd('/') + "/" + size + path
        } catch (_: IllegalArgumentException) { "" }
    }

    private fun parseTmdbTitle(o: JsonObject, fallbackMedia: String = ""): DiscoverTitle? {
        val media = o.text("media_type").ifBlank { fallbackMedia }
        if (media !in listOf("movie", "tv") || o.number("id") <= 0) return null

        val original = o.text("original_title").ifBlank { o.text("original_name") }
        val displayTitle = o.text("title").ifBlank { o.text("name") }.ifBlank { original }
        if (displayTitle.isBlank()) return null

        val date = o.text("release_date").ifBlank { o.text("first_air_date") }
        val genres = o.rows("genres").map { it.text("name") }
            .filter { it.isNotBlank() }
            .distinct()

        val ids = (o.get("genre_ids") as? JsonArray)?.mapNotNull { value ->
            if (value.isJsonPrimitive) value.asString.toIntOrNull() else null
        }.orEmpty()

        val detailGenreIds = o.rows("genres").map { it.number("id") }
        val allGenreIds = ids + detailGenreIds

        val kind = when { 16 in allGenreIds || "动画" in genres || "Animation" in genres -> DiscoverKind.ANIMATION
            10764 in allGenreIds || 10767 in allGenreIds -> DiscoverKind.VARIETY
            media == "movie" -> DiscoverKind.MOVIE; else -> DiscoverKind.TV }
        return DiscoverTitle("tmdb:$media:${o.number("id")}", "tmdb", o.text("id"),
            displayTitle, original,
            yearOf(date), image(o.text("poster_path"), "w342"),
            image(o.text("backdrop_path")), o.text("overview"), rating(o.text("vote_average").toDoubleOrNull()),
            kind, genres, "https://www.themoviedb.org/$media/${o.number("id")}", o.number("id"), media,
            date = date)
    }

    private fun tmdbRows(root: JsonObject, media: String): List<DiscoverTitle> =
        root.rows("results")
            .mapNotNull { parseTmdbTitle(it, media) }
            .distinctBy { it.key }

    internal fun parseTmdbList(text: String, media: String = "") = tmdbRows(obj(text), media)

    /**
     * Gson 读取旧缓存时可能遇到缺失字段或历史版本写入的 null。
     * 单条数据损坏时继续恢复同榜的其他有效内容。
     */
    private fun restoreCachedTitle(feed: Feed, item: DiscoverTitle?): DiscoverTitle? {
        if (item == null || item.provider != feed.provider) return null

        return try {
            if (item.key.isBlank() || item.providerId.isBlank() || item.title.isBlank()) {
                return null
            }

            if (feed.key == "calendar") {
                val day: Int? = item.calendarDay
                if (day == null || day !in 1..7) return null
            }

            item.copy(
                title = item.title.trim(),
                year = yearOf(item.year),
                poster = httpsImage(item.poster.orEmpty().trim()),
                rating = rating(item.rating.orEmpty().toDoubleOrNull()),
                genres = cleanNames(item.genres),
                actors = cleanNames(item.actors),
                directors = cleanNames(item.directors),
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun cleanNames(values: List<String?>?): List<String> =
        values.orEmpty()
            .mapNotNull { it?.trim()?.takeIf { name -> name.isNotEmpty() } }
            .distinct()

    private suspend fun readShelf(feed: Feed): DiscoverShelf? = diskReads.withPermit {
        withContext(Dispatchers.IO) {
            try {
                val file = cacheFile(feed.key)
                if (!file.isFile || file.length() !in 1L..CACHE_LIMIT_BYTES) {
                    return@withContext null
                }

                currentCoroutineContext().ensureActive()
                // 旧版缓存字段类型不兼容时安全解析返回 null 并删文件重建，不强转崩
                val saved = gson.fromJsonSafe(file.readText(), DiscoverShelf::class.java)
                if (saved == null || saved.key != feed.key) {
                    file.delete()
                    return@withContext null
                }

                val now = System.currentTimeMillis()
                if (saved.updatedAt !in (now - STALE_CACHE_MS)..now) {
                    file.delete()
                    return@withContext null
                }

                val items = saved.items
                    .mapNotNull { restoreCachedTitle(feed, it) }
                    .distinctBy { it.key }

                if (items.isEmpty()) return@withContext null
                currentCoroutineContext().ensureActive()

                // 标题、来源及分类使用当前定义，避免旧缓存覆盖新版展示信息。
                // 失败文案只属于当次请求，不跟随缓存进入下一次启动。
                DiscoverShelf(
                    feed.key,
                    feed.label,
                    feed.provider,
                    items,
                    updatedAt = saved.updatedAt,
                    kind = feed.kind,
                )
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                runCatching { cacheFile(feed.key).delete() }
                null
            }
        }
    }

    private suspend fun writeShelf(shelf: DiscoverShelf) = withContext(Dispatchers.IO) {
        try {
            currentCoroutineContext().ensureActive()
            if (shelf.items.isEmpty()) return@withContext

            val payload = gson.toJson(shelf).toByteArray(Charsets.UTF_8)
            if (payload.isEmpty() || payload.size.toLong() > CACHE_LIMIT_BYTES) {
                return@withContext
            }

            cache.mkdirs()
            val file = cacheFile(shelf.key)
            val temp = File.createTempFile("public-", ".tmp", cache)
            try {
                currentCoroutineContext().ensureActive()
                temp.writeBytes(payload)
                currentCoroutineContext().ensureActive()
                if (!temp.renameTo(file)) temp.delete()
            }
            finally { temp.delete() }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            // Cache failure never hides live public data.
            // 保留已有完整缓存，磁盘权限或空间不足时仍可显示本次网络结果。
        }
    }

    internal fun cacheFile(key: String): File {
        // Fingerprint config changes without writing credentials or endpoint/proxy URLs into cache.
        val scope = "v2|$key|$cacheFingerprint"
        val hash = MessageDigest.getInstance("SHA-256").digest(scope.toByteArray()).joinToString("") { "%02x".format(it) }
        return File(cache, "$hash.json")
    }

    private fun publicError(e: Exception) = if (e is PublicFailure) e.display else
        if (e is java.net.SocketTimeoutException) "公开目录连接超时" else "公开目录暂不可用"

    companion object {
        private const val FRESH_CACHE_MS = 3_600_000L
        private const val STALE_CACHE_MS = 604_800_000L
        private const val CACHE_LIMIT_BYTES = 2L * 1024L * 1024L
        private const val DOUBAN_PAGE_SIZE = 20
        private const val TMDB_PAGE_LIMIT = 500

        private val weekPattern = Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")

        internal fun publicClient(): OkHttpClient = dev.yingzhou.app.net.SharedHttp.builder().cookieJar(CookieJar.NO_COOKIES)
            .connectTimeout(5, TimeUnit.SECONDS).readTimeout(8, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS).followRedirects(false).followSslRedirects(false).build()

        private fun catalogueQuery(value: String): String =
            value.trim()
                .take(200)
                .dropLastWhile { it in '\uD800'..'\uDBFF' }
                .trimEnd()

        private fun yearOf(value: String?): String {
            val text = value.orEmpty().trim()
            if (text.length < 4 || text.getOrNull(4)?.isDigit() == true) return ""
            val year = text.take(4).toIntOrNull() ?: return ""
            return if (year in 1800..2199) year.toString() else ""
        }

        private fun obj(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
        private fun JsonObject.objectOrNull(key: String): JsonObject? = get(key) as? JsonObject
        private fun JsonObject.text(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.let {
            if (it.isJsonPrimitive) it.asString else ""
        }.orEmpty().trim()
        private fun JsonObject.number(key: String) = text(key).toIntOrNull() ?: 0
        private fun JsonObject.rows(key: String): List<JsonObject> = (get(key) as? JsonArray)?.mapNotNull {
            if (it.isJsonObject) it.asJsonObject else null
        }.orEmpty()

        internal fun calendarShelves(shelf: DiscoverShelf, nowMillis: Long = System.currentTimeMillis()): List<DiscoverShelf> {
            val now = Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Shanghai"))
            now.timeInMillis = nowMillis
            val today = (now.get(Calendar.DAY_OF_WEEK) + 5) % 7 + 1
            val byDay = shelf.items.groupBy { it.calendarDay }
            return (0..6).map { offset ->
                val date = now.clone() as Calendar
                date.add(Calendar.DAY_OF_MONTH, offset)
                val day = (today - 1 + offset) % 7 + 1
                shelf.copy(key = "calendar-$day",
                    title = "Bangumi · ${date.get(Calendar.MONTH) + 1}月${date.get(Calendar.DAY_OF_MONTH)}日 · 星期${"一二三四五六日"[day - 1]}",
                    items = byDay[day].orEmpty(), kind = DiscoverKind.ANIMATION, calendarDay = day)
            }
        }

        private fun names(o: JsonObject, key: String): List<String> = (o.get(key) as? JsonArray)?.mapNotNull {
            when { it.isJsonPrimitive -> it.asString.trim()
                it.isJsonObject -> it.asJsonObject.text("name")
                else -> null }
        }?.filter { it.isNotBlank() }?.distinct().orEmpty()

        private fun rating(value: Double?): String {
            if (value == null || !value.isFinite() || value <= 0.0 || value > 10.0) {
                return ""
            }

            val formatted = String.format(Locale.ROOT, "%.1f", value)
            return formatted.takeUnless { it == "0.0" }.orEmpty()
        }

        /**
         * 搜索合并去重：同名同年跨来源只留一条，但必须保留带 TMDB 身份的
         * 那条（旧版豆瓣排前面先占位、TMDB 条目被丢，详情匹配假阴性）。
         * 替换时保留原位置，列表顺序不跳。
         */
        internal fun mergeSearchResults(
            douban: List<DiscoverTitle>, tmdb: List<DiscoverTitle>,
        ): List<DiscoverTitle> {
            val byKey = linkedMapOf<String, DiscoverTitle>()
            (douban + tmdb).forEach { item ->
                if (item.key.isNotBlank() && item.title.isNotBlank()) {
                    byKey.putIfAbsent(item.key, item)
                }
            }

            fun media(item: DiscoverTitle): String =
                item.mediaType.takeIf { it == "movie" || it == "tv" }
                    ?: when (item.kind) {
                        DiscoverKind.MOVIE -> "movie"
                        DiscoverKind.TV, DiscoverKind.VARIETY -> "tv"
                        else -> ""
                    }

            val result = mutableListOf<DiscoverTitle>()
            val indexByTitleYear = mutableMapOf<String, MutableList<Int>>()

            byKey.values.forEach { item ->
                // 缺年份不合并（同名异片全挤进「标题|」一组会被误折叠）；
                // 电影与剧集同名同年不合并；同来源不同 ID 不合并。
                val year = yearOf(item.year)
                val normalized = item.title.lowercase(Locale.ROOT)
                    .filter(Char::isLetterOrDigit)

                if (year.isBlank() || normalized.isBlank()) {
                    result += item
                    return@forEach
                }

                val titleYear = "$normalized|$year"
                val candidates = indexByTitleYear.getOrPut(titleYear) { mutableListOf() }
                val incomingMedia = media(item)

                // 同名同年的电影、剧集可以同时存在，优先匹配媒体类型完全一致的候选。
                val exact = candidates.firstOrNull { index ->
                    val existing = result[index]
                    existing.provider != item.provider &&
                        incomingMedia.isNotBlank() &&
                        media(existing) == incomingMedia
                }

                val existingIndex = exact ?: candidates.firstOrNull { index ->
                    val existing = result[index]
                    existing.provider != item.provider &&
                        (incomingMedia.isBlank() || media(existing).isBlank())
                }

                if (existingIndex == null) {
                    candidates += result.size
                    result += item
                } else {
                    val existing = result[existingIndex]

                    // 一个来源条目只参与一次跨来源合并，避免同来源其他 ID 被误吞。
                    candidates.remove(existingIndex)

                    if (existing.tmdbId <= 0 && item.tmdbId > 0) {
                        result[existingIndex] = item
                    }
                }
            }
            return result
        }

        internal fun compatible(a: DiscoverTitle, b: DiscoverTitle): Boolean {
            fun norm(s: String) = s.lowercase(Locale.ROOT).filter { it.isLetterOrDigit() }
            val titleMatch = listOf(a.title, a.originalTitle).filter { it.isNotBlank() }.any { x ->
                val normalized = norm(x)
                normalized.isNotBlank() &&
                    listOf(b.title, b.originalTitle).filter { it.isNotBlank() }.any { normalized == norm(it) }
            }
            val mediaMatch = when (a.kind) { DiscoverKind.MOVIE -> b.mediaType == "movie"
                DiscoverKind.TV, DiscoverKind.VARIETY -> b.mediaType == "tv"; else -> true }
            return titleMatch && mediaMatch && (a.year.isBlank() || b.year.isBlank() || a.year == b.year)
        }

        /** Bangumi/豆瓣旧图常回 http://，统一升 https，避免明文重定向与混合内容拦截。 */
        internal fun httpsImage(url: String): String =
            if (url.startsWith("http://", ignoreCase = true)) "https://" + url.substring(7) else url

        /** ChiTV 经验：Bangumi 封面经 weserv 中转，国内无梯子也能显示；非 bgm 域名不动。 */
        internal fun weservBangumiCover(url: String): String {
            val host = runCatching { java.net.URI(url).host }.getOrNull() ?: return url
            if (!host.endsWith("bgm.tv")) return url
            return "https://images.weserv.nl/?url=ssl:" + url.removePrefix("https://").removePrefix("http://")
        }

        internal fun parseDoubanSearch(text: String): Pair<List<DiscoverTitle>, Boolean> =
            parseDoubanPage(text, 0)

        private fun parseDoubanPage(
            text: String,
            requestedStart: Int,
        ): Pair<List<DiscoverTitle>, Boolean> {
            val subjects = obj(text).objectOrNull("subjects") ?: return emptyList<DiscoverTitle>() to false
            val rawCount = (subjects.get("items") as? JsonArray)?.size() ?: 0

            val items = subjects.rows("items").mapNotNull { row ->
                val o = row.objectOrNull("target") ?: return@mapNotNull null
                val id = o.text("id").ifBlank { row.text("target_id") }
                if (id.isBlank() || o.text("title").isBlank()) return@mapNotNull null
                val kind = if (row.text("target_type") == "tv") DiscoverKind.TV else DiscoverKind.MOVIE
                val parts = o.text("card_subtitle").split(" / ")
                val year = yearOf(o.text("year")).ifBlank {
                    yearOf(parts.firstOrNull())
                }

                DiscoverTitle("douban:$id", "douban", id, o.text("title"),
                    year = year,
                    // 签名封面默认 h/120 太糊；列表/卡片最大 112dp，h/360 够 3x 屏，
                    // 不再下 h/720（签名不覆盖 imageView2 参数，实测 200）。
                    poster = httpsImage(o.text("cover_url").replace("h/120", "h/360")),
                    rating = rating(o.objectOrNull("rating")?.text("value")?.toDoubleOrNull()),
                    kind = kind, genres = parts.getOrNull(1)?.split(' ')?.filter { it.isNotBlank() }.orEmpty(),
                    sourceUrl = "https://movie.douban.com/subject/$id/",
                    date = year,
                    actors = parts.getOrNull(2)?.split(' ')?.filter { it.isNotBlank() }.orEmpty())
            }

            val total = subjects.number("total")
            val start = subjects.text("start").toIntOrNull()
                ?.takeIf { it >= 0 }
                ?: requestedStart

            // 分页位置取原始返回行数。缺失 target、重复记录等都已经消耗了服务端位置。
            val hasMore = when {
                rawCount == 0 -> false
                total > 0 -> start.toLong() + rawCount.toLong() < total.toLong()
                else -> rawCount >= DOUBAN_PAGE_SIZE
            }

            return items.distinctBy { it.key } to hasMore
        }

        internal fun parseDouban(text: String, kind: DiscoverKind): List<DiscoverTitle> = obj(text).rows("subject_collection_items").mapNotNull { o ->
            val id = o.text("id"); if (id.isBlank() || o.text("title").isBlank()) return@mapNotNull null
            val subtitle = o.text("card_subtitle")
            val parts = subtitle.split(" / ")
            val year = yearOf(o.text("year")).ifBlank { yearOf(parts.firstOrNull()) }
            DiscoverTitle("douban:$id", "douban", id, o.text("title"),
                originalTitle = o.text("original_title"),
                year = year,
                poster = httpsImage(o.objectOrNull("pic")?.text("large").orEmpty().ifBlank { o.objectOrNull("cover")?.text("url").orEmpty() }),
                overview = o.text("comment").ifBlank { o.text("description") }, rating = rating(o.objectOrNull("rating")?.text("value")?.toDoubleOrNull()),
                kind = kind, genres = parts.getOrNull(2)?.split(' ')?.filter { it.isNotBlank() }.orEmpty(),
                sourceUrl = "https://movie.douban.com/subject/$id/", extra = o.text("episodes_info"),
                date = o.text("release_date").ifBlank { year },
                actors = names(o, "actors"), directors = names(o, "directors"))
        }

        internal fun parseBangumi(text: String): List<DiscoverTitle> {
            val days = JsonParser.parseString(text).asJsonArray
            val today = ((Calendar.getInstance(java.util.TimeZone.getTimeZone("Asia/Shanghai")).get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1
            return days.mapNotNull { if (it.isJsonObject) it.asJsonObject else null }
                .filter { day ->
                    val weekday = day.objectOrNull("weekday")?.number("id") ?: 0
                    weekday in 1..7
                }
                .sortedBy { day -> ((day.objectOrNull("weekday")?.number("id") ?: 1) - today + 7) % 7 }
                .flatMap { day -> day.rows("items").mapNotNull { o ->
                    val id = o.text("id"); if (id.isBlank()) return@mapNotNull null
                    val displayTitle = o.text("name_cn").ifBlank { o.text("name") }
                    if (displayTitle.isBlank()) return@mapNotNull null

                    val weekday = day.objectOrNull("weekday")
                    val airDate = o.text("air_date")
                    val extra = listOf(weekday?.text("cn").orEmpty(), airDate)
                        .filter { it.isNotBlank() }
                        .joinToString(" · ")

                    DiscoverTitle("bangumi:$id", "bangumi", id, displayTitle,
                        originalTitle = o.text("name"), year = yearOf(airDate),
                        poster = weservBangumiCover(httpsImage(o.objectOrNull("images")?.text("large").orEmpty())), overview = o.text("summary"),
                        rating = rating(o.objectOrNull("rating")?.text("score")?.toDoubleOrNull()), kind = DiscoverKind.ANIMATION,
                        sourceUrl = "https://bgm.tv/subject/$id", extra = extra,
                        date = airDate, calendarDay = weekday?.number("id") ?: 0)
                } }.distinctBy { it.key }
        }

        private fun validNetflixWeek(value: String): Boolean {
            if (!weekPattern.matches(value)) return false

            val year = value.substring(0, 4).toIntOrNull() ?: return false
            val month = value.substring(5, 7).toIntOrNull() ?: return false
            val day = value.substring(8, 10).toIntOrNull() ?: return false

            if (year !in 2000..2199 || month !in 1..12 || day !in 1..31) return false

            return try {
                val date = Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC"))
                date.isLenient = false
                date.clear()
                date.set(year, month - 1, day)

                // 触发严格日期校验，拒绝 2 月 30 日等无效日期。
                date.get(Calendar.YEAR) == year
            } catch (_: IllegalArgumentException) {
                false
            }
        }

        internal fun parseNetflix(text: String): List<DiscoverTitle> {
            val lines = text.lineSequence().filter { it.isNotBlank() }.iterator()
            if (!lines.hasNext()) return emptyList()
            val header = lines.next().trimStart('\uFEFF').split('\t')
                .map { it.trim().trim('"') }

            require(listOf("week", "category", "weekly_rank", "show_title").all { it in header })

            val columns = header.withIndex().associate { it.value to it.index }
            fun value(row: List<String>, name: String): String {
                val index = columns[name] ?: return ""
                return row.getOrNull(index).orEmpty().trim().trim('"').trim()
            }

            data class RankedTitle(
                val category: String,
                val rank: Int,
                val item: DiscoverTitle,
            )

            val checkedWeeks = mutableMapOf<String, Boolean>()
            var latest = ""
            val result = mutableListOf<RankedTitle>()

            lines.forEach { line ->
                val row = line.split('\t'); val week = value(row, "week")

                if (week < latest) return@forEach
                if (week.length != 10) return@forEach
                if (!checkedWeeks.getOrPut(week) { validNetflixWeek(week) }) return@forEach

                val name = value(row, "show_title"); val category = value(row, "category")
                if (name.isBlank() || category.isBlank()) return@forEach

                val rank = value(row, "weekly_rank").toIntOrNull()
                    ?.takeIf { it > 0 }
                    ?: return@forEach

                // 必须先确认新一周至少有一条有效记录，才允许替换已有周榜。
                if (week > latest) { latest = week; result.clear() }
                if (week != latest) return@forEach

                val season = value(row, "season_title")
                val id = "$category:$name:$season"
                val extra = listOf(week, "$category #$rank", season)
                    .filter { it.isNotBlank() }
                    .joinToString(" · ")

                val item = DiscoverTitle("netflix:$id", "netflix", id, name,
                    kind = if (category.startsWith("Films", true)) DiscoverKind.MOVIE else DiscoverKind.TV,
                    sourceUrl = "https://www.netflix.com/tudum/top10", extra = extra, date = week)

                result += RankedTitle(category, rank, item)
            }

            return result.sortedWith(
                compareBy<RankedTitle> { it.category.lowercase(Locale.ROOT) }
                    .thenBy { it.rank }
                    .thenBy { it.item.key },
            )
                .distinctBy { it.item.key }
                .take(40)
                .map { it.item }
        }
    }
}
