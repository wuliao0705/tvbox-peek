package dev.yingzhou.app.recommendation

import android.content.Context
import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import dev.yingzhou.app.data.Vod
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import java.net.URLEncoder
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import io.legado.app.utils.fromJsonSafe

/**
 * 详情补齐抓取：豆瓣 rexxar 公开接口（免 key）+ TMDB（用户配置 token 时）。
 *
 * 端点结构已于 2026-12-16 本机实测：
 * - 搜索 GET m.douban.com/rexxar/api/v2/search/movie?q= （同时返回电影/剧集，target_type 区分）
 * - 详情 GET .../v2/{movie|tv}/{id}（评分/简介/导演演员名/类型/时长/预告 mp4）
 * - 演职 GET .../{id}/celebrities（头像 + 饰演角色）、剧照 .../{id}/photos、短评 .../{id}/interests
 * 任一请求失败只丢该分区；整体失败返回站点数据合并结果，永不抛给 UI、永不挡播放。
 * 无账号 cookie、不带站点请求头、不跟随重定向（与 DiscoverRepository 同一纪律）。
 */
class TitleDetailRepository internal constructor(
    private val config: DiscoverConfig,
    private val client: OkHttpClient,
    private val cacheDir: java.io.File? = null,
) {
    constructor(context: Context) : this(
        DiscoverPreferences(context).read(),
        DiscoverRepository.publicClient(),
        java.io.File(context.applicationContext.cacheDir, "title-detail"),
    )

    /** 单分区失败只丢该分区；协程取消必须上抛。 */
    private suspend fun <T> safe(block: suspend () -> T): T? = try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    /** 进程内缓存：同一片在详情/播放页反复进出不重复打豆瓣。 */
    suspend fun enrich(
        vod: Vod, forceTmdb: Boolean = false, override: TmdbMatchOverride? = null,
    ): EnrichedTitleDetail {
        val key = enrichCacheKey(vod, config) +
            "|ov=" + (override?.let { "${it.tmdbId}/${it.mediaType}" } ?: "")
        if (!config.enabled || vod.vodName.isBlank()) return TitleDetailRules.merge(vod, null, null)
        // 06：手动重新匹配/覆盖必须绕缓存，旧版 force 不绕缓存导致空转。
        if (!forceTmdb && override == null) {
            cache[key]?.takeIf { System.currentTimeMillis() < it.expiresAtMs }?.let {
                dev.yingzhou.app.diagnostics.PerfTrace.record("资料缓存命中", 0, "内存")
                return TitleDetailRules.merge(vod, it.douban, it.tmdb, config.ratingSource, config.enhance)
            }
            // 15：磁盘缓存——进程重启后重复进片不再重打豆瓣/TMDB。
            val diskStart = android.os.SystemClock.elapsedRealtime()
            readDiskCache(key)?.let { disk ->
                if (cache.size > 64) cache.clear()
                cache[key] = disk
                dev.yingzhou.app.diagnostics.PerfTrace.record("资料缓存命中",
                    android.os.SystemClock.elapsedRealtime() - diskStart, "磁盘")
                return TitleDetailRules.merge(vod, disk.douban, disk.tmdb, config.ratingSource, config.enhance)
            }
        }
        val (douban, tmdb) = coroutineScope {
            val doubanJob = async { safe { kotlinx.coroutines.withTimeoutOrNull(10_000) { fetchDouban(vod) } } }
            val tmdbJob = async {
                // 短剧/成人等无 TMDB 类目跳过自动匹配；超时静默丢弃，永不挡播放。
                val skip = !forceTmdb && override == null && TitleDetailRules.shouldSkipTmdbMatch(
                    vod.typeName, vod.vodClass, vod.contentType, vod.vodRemarks)
                when {
                    !config.tmdbActive || skip -> null
                    // 解除匹配负标记：不再自动匹配，走原生。
                    override != null && override.tmdbId <= 0 -> null
                    override != null -> safe {
                        kotlinx.coroutines.withTimeoutOrNull(8_000) {
                            fetchTmdbById(override.tmdbId, override.mediaType)
                        }
                    }
                    else -> safe { kotlinx.coroutines.withTimeoutOrNull(8_000) { fetchTmdb(vod) } }
                }
            }
            doubanJob.await() to tmdbJob.await()
        }
        if (cache.size > 64) cache.clear()
        // 全空（双源失败或双未匹配）只短缓存：旧版永久缓存，临时断网
        // 一次就整进程「未匹配」，配置/网络恢复也不再重试。
        // 手动覆盖结果不占用普通自动匹配缓存键，防旧请求覆盖人工选择。
        if (override == null) {
            val entry = CacheEntry(douban, tmdb,
                System.currentTimeMillis() + cacheTtlMs(douban, tmdb))
            cache[key] = entry
            writeDiskCache(key, entry)
        }
        return TitleDetailRules.merge(vod, douban, tmdb, config.ratingSource, config.enhance)
    }

    // ---------- 磁盘缓存（15） ----------
    // 键含配置指纹，文件名只存键的 SHA-256，不落片名/Token 明文。
    // 磁盘过期封顶 7 天（内存双源命中近乎永久，落盘不能永久）；
    // 全空/单源沿用短 TTL，临时失败不被磁盘钉死。
    private fun diskFile(key: String): java.io.File? {
        val dir = cacheDir ?: return null
        val digest = java.security.MessageDigest.getInstance("SHA-256")
            .digest(key.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
        return java.io.File(dir, "$digest.json")
    }

    private data class DiskEntry(val version: Int = 1, val entry: CacheEntry? = null)

    private fun validExternal(detail: ExternalDetail?): Boolean =
        detail == null || (detail.source.isNotBlank() &&
            @Suppress("SENSELESS_COMPARISON") (detail.genres != null && detail.cast != null &&
            detail.stills != null && detail.comments != null && detail.reviews != null &&
            detail.related != null && detail.seasons != null && detail.crew != null &&
            detail.keywords != null && detail.watchProviders != null))

    private suspend fun readDiskCache(key: String): CacheEntry? =
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            val file = diskFile(key) ?: return@withContext null
            runCatching {
                if (!file.isFile || file.length() > LIMIT) return@withContext null
                val disk = gson.fromJsonSafe(file.readText(), DiskEntry::class.java)
                val entry = disk?.takeIf { it.version == 2 }?.entry
                val valid = entry != null &&
                    System.currentTimeMillis() < entry.expiresAtMs &&
                    validExternal(entry.douban) && validExternal(entry.tmdb)
                if (!valid) file.delete()
                if (valid) entry else null
            }.getOrElse {
                // 损坏/旧版结构不兼容的资料缓存删掉重建，不反复读毒缓存
                runCatching { file.delete() }
                null
            }
        }

    // 有界后台写入：不阻塞资料返回，同目录临时文件+原子替换防截断，
    // 全局锁串行写防同键并发互踩（写量小，不串行网络请求）。
    private fun writeDiskCache(key: String, entry: CacheEntry) {
        val dir = cacheDir ?: return
        diskScope.launch {
            synchronized(diskLock) {
                runCatching {
                    dir.mkdirs()
                    val capped = entry.copy(expiresAtMs = minOf(
                        entry.expiresAtMs, System.currentTimeMillis() + 7L * 24 * 3600 * 1000))
                    val text = gson.toJson(DiskEntry(2, capped))
                    if (text.toByteArray().size > LIMIT) return@launch
                    val target = diskFile(key) ?: return@launch
                    val tmp = java.io.File(dir, target.name + ".tmp")
                    tmp.writeText(text)
                    if (!tmp.renameTo(target)) {
                        target.writeText(text); tmp.delete()
                    }
                    val files = dir.listFiles()
                        ?.filter { it.isFile && it.name.endsWith(".json") }.orEmpty()
                    // 条数+字节双控：单条上限 2MB 时只控 128 条理论可达
                    // 256MB。资料 JSON 实际远小于上限，32MB 足够容纳
                    // 128 条常规资料；从最旧删起、至少保留最新一条。
                    var total = files.sumOf { it.length() }
                    var remaining = files.size
                    for (f in files.sortedBy { it.lastModified() }) {
                        if (remaining <= 1) break
                        if (remaining <= 128 && total <= 32L * 1024 * 1024) break
                        val n = f.length()
                        if (f.delete()) { total -= n; remaining-- }
                    }
                }
            }
        }
    }

    // ---------- 豆瓣 ----------

    private suspend fun fetchDouban(vod: Vod): ExternalDetail? {
        val query = TitleDetailRules.baseTitle(vod.vodName).ifBlank { vod.vodName.trim() }
        val search = get(
            "https://m.douban.com/rexxar/api/v2/search/movie?q=" +
                URLEncoder.encode(query.take(60), "UTF-8"),
            referer = "https://movie.douban.com/",
        )
        val match = TitleDetailRules.pickDoubanMatch(
            parseDoubanCandidates(search), vod.vodName, vod.vodYear,
            TitleDetailRules.preferTv(vod.typeName, vod.vodRemarks),
        ) ?: return null
        val base = "https://m.douban.com/rexxar/api/v2/${match.type}/${match.id}"
        return coroutineScope {
            val detailJob = async { get(base, referer = "https://movie.douban.com/") }
            val castJob = async { safe { get("$base/celebrities", referer = "https://movie.douban.com/") } }
            val photosJob = async { safe { get("$base/photos?start=0&count=24", referer = "https://movie.douban.com/") } }
            // 短评做厚：热门三页共约 60 条，长评两页约 20 篇，去重后 UI 分段展开；
            // 任一页失败只丢该页，不影响详情与播放。
            val commentsJob = async {
                safe { get("$base/interests?start=0&count=20&order_by=hot", referer = "https://movie.douban.com/") }
            }
            val comments2Job = async {
                safe { get("$base/interests?start=20&count=20&order_by=hot", referer = "https://movie.douban.com/") }
            }
            val comments3Job = async {
                safe { get("$base/interests?start=40&count=20&order_by=hot", referer = "https://movie.douban.com/") }
            }
            val reviewsJob = async {
                safe { get("$base/reviews?start=0&count=10&order_by=hot", referer = "https://movie.douban.com/") }
            }
            val reviews2Job = async {
                safe { get("$base/reviews?start=10&count=10&order_by=hot", referer = "https://movie.douban.com/") }
            }
            parseDoubanDetail(
                detailJob.await(), castJob.await(), photosJob.await(), commentsJob.await(),
            ).let { parsed ->
                val extra = parseDoubanComments(comments2Job.await()) +
                    parseDoubanComments(comments3Job.await())
                parsed.copy(
                    comments = (parsed.comments + extra).distinctBy { it.author + "|" + it.text },
                    reviews = (parseDoubanReviews(reviewsJob.await()) +
                        parseDoubanReviews(reviews2Job.await()))
                        .distinctBy { it.author + "|" + it.title },
                    doubanId = match.id, doubanType = match.type,
                )
            }
        }
    }

    // ---------- TMDB ----------

    private suspend fun fetchTmdb(vod: Vod): ExternalDetail? {
        val query = TitleDetailRules.baseTitle(vod.vodName).ifBlank { vod.vodName.trim() }
        val search = obj(tmdb("/3/search/multi", mapOf("query" to query.take(120), "include_adult" to "false")))
        val siteYear = TitleDetailRules.yearOf(vod.vodYear)
        val siteSeason = TitleDetailRules.seasonOf(vod.vodName)
        val preferTv = TitleDetailRules.preferTv(vod.typeName, vod.vodRemarks)
        // 评分挑最可信候选（年份精确/媒体倾向/季号），同分多条指向
        // 不同条目时不猜；旧版 firstOrNull 让搜索排序决定同名异片。
        val scored = search.rows("results").mapNotNull { row ->
            if (row.number("id") <= 0) return@mapNotNull null
            val score = TitleDetailRules.tmdbMatchScore(
                query,
                listOf(row.text("title"), row.text("name"),
                    row.text("original_title"), row.text("original_name")),
                row.text("media_type"), siteYear,
                TitleDetailRules.yearOf(
                    row.text("release_date").ifBlank { row.text("first_air_date") }),
                siteSeason, preferTv,
            )
            if (score < 0) null else row to score
        }
        val best = scored.maxOfOrNull { it.second } ?: return null
        val hit = scored.filter { it.second == best }
            .distinctBy { it.first.text("media_type") + ":" + it.first.number("id") }
            .singleOrNull()?.first ?: return null
        val media = hit.text("media_type")
        // 同一请求 append 新真功能：关键词/观看渠道/外部ID/分级，零额外请求。
        val append = if (media == "tv") {
            "aggregate_credits,videos,images,recommendations,keywords,watch/providers,external_ids,content_ratings"
        } else {
            "credits,videos,images,recommendations,keywords,watch/providers,external_ids,release_dates"
        }
        val data = obj(tmdb("/3/$media/${hit.number("id")}", mapOf("append_to_response" to append)))
        return parseTmdbExternal(data, media)
    }


    /** 手动匹配结果：候选与失败原因分开（22轮30），不把未配置/超时/网络失败说成没搜到。 */
    data class CandidateSearch(
        val candidates: List<TmdbCandidate> = emptyList(),
        val error: String = "",
    )

    /** 手动匹配候选：真实 TMDB 搜索结果（电影/剧集），失败带原因不编造。 */
    suspend fun searchTmdbCandidates(query: String): CandidateSearch {
        if (query.isBlank()) return CandidateSearch()
        if (!config.tmdbActive) return CandidateSearch(error = when {
            !config.enabled -> "推荐资料已关闭，开启后再手动匹配 TMDB。"
            !config.tmdbEnabled -> "TMDB 已关闭，在设置里开启后再手动匹配。"
            else -> "还没配置 TMDB Token，在设置里填好后再手动匹配。"
        })
        return try {
            val rows = kotlinx.coroutines.withTimeoutOrNull(8_000) {
                val search = obj(tmdb("/3/search/multi",
                    mapOf("query" to query.trim().take(120), "include_adult" to "false")))
                search.rows("results").mapNotNull { row ->
                    val media = row.text("media_type")
                    if (media != "movie" && media != "tv") return@mapNotNull null
                    val id = row.number("id"); if (id <= 0) return@mapNotNull null
                    if (row.text("title").isBlank() && row.text("name").isBlank() &&
                        row.text("original_title").isBlank() &&
                        row.text("original_name").isBlank()) return@mapNotNull null
                    TmdbCandidate(
                        tmdbId = id, mediaType = media,
                        title = row.text("title").ifBlank { row.text("name") },
                        originalTitle = row.text("original_title").ifBlank { row.text("original_name") },
                        year = TitleDetailRules.yearOf(
                            row.text("release_date").ifBlank { row.text("first_air_date") })
                            ?.takeIf { it > 0 }?.toString().orEmpty(),
                        poster = image(row.text("poster_path"), "w342"),
                        rating = row.text("vote_average").toDoubleOrNull()
                            ?.takeIf { it > 0 }?.let { String.format(java.util.Locale.ROOT, "%.1f", it) }
                            .orEmpty(),
                    )
                }.take(20)
            }
            if (rows == null) CandidateSearch(error = "TMDB 搜索超时，检查网络后重试。")
            else CandidateSearch(candidates = rows)
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            CandidateSearch(error = "TMDB 搜索失败，检查网络或 Token 后重试。")
        }
    }

    private suspend fun fetchTmdbById(id: Int, mediaType: String): ExternalDetail? {
        val media = if (mediaType == "tv") "tv" else "movie"
        // 同一请求 append 新真功能：关键词/观看渠道/外部ID/分级，零额外请求。
        val append = if (media == "tv") {
            "aggregate_credits,videos,images,recommendations,keywords,watch/providers,external_ids,content_ratings"
        } else {
            "credits,videos,images,recommendations,keywords,watch/providers,external_ids,release_dates"
        }
        val data = obj(tmdb("/3/$media/$id", mapOf("append_to_response" to append)))
        return parseTmdbExternal(data, media)
    }

    private suspend fun tmdb(path: String, params: Map<String, String>): String {
        val base = config.effectiveApiBase.toHttpUrl()
        require(base.isHttps && base.username.isEmpty() && base.password.isEmpty() &&
            base.query == null && base.fragment == null)
        val url = base.newBuilder().encodedPath(base.encodedPath.trimEnd('/') + path)
            .addQueryParameter("language", config.language.apiValue)
        params.forEach { (key, value) -> url.addQueryParameter(key, value) }
        return get(url.build().toString(), bearer = config.token.trim())
    }

    private fun image(path: String, size: String = "w780"): String =
        TmdbEndpoints.imageUrl(config.effectiveImageBase, path, size)

    internal fun parseTmdbExternal(data: JsonObject, media: String): ExternalDetail {
        val credits = data.objectOrNull(if (media == "tv") "aggregate_credits" else "credits") ?: JsonObject()
        val videos = data.objectOrNull("videos")?.rows("results").orEmpty()
            .filter { it.text("site") == "YouTube" && it.text("key").isNotBlank() }
            .sortedByDescending { it.text("type") == "Trailer" }
            .take(4)
            .map { video ->
                TrailerInfo(
                    title = video.text("name").ifBlank { "预告片" },
                    cover = "https://i.ytimg.com/vi/${video.text("key")}/maxresdefault.jpg",
                    url = "https://www.youtube.com/watch?v=${video.text("key")}",
                    source = "TMDB",
                )
            }
        val stills = data.objectOrNull("images")?.rows("backdrops").orEmpty().take(12).mapNotNull { row ->
            val path = row.text("file_path")
            if (path.isBlank()) null else StillImage(image(path, "w780"), image(path, "w1280"))
        }
        val runtime = data.number("runtime").takeIf { it > 0 }?.let { "$it 分钟" }
            ?: (data.get("episode_run_time") as? JsonArray)?.firstOrNull()
                ?.let { runCatching { it.asInt }.getOrNull() }?.takeIf { it > 0 }?.let { "单集 $it 分钟" }
            ?: ""
        val vote = data.get("vote_average")?.let { runCatching { it.asDouble }.getOrNull() }
        return ExternalDetail(
            source = "TMDB",
            title = data.text("title").ifBlank { data.text("name") },
            originalTitle = data.text("original_title").ifBlank { data.text("original_name") },
            year = data.text("release_date").ifBlank { data.text("first_air_date") }.take(4),
            poster = image(data.text("poster_path"), "w780"),
            backdrop = image(data.text("backdrop_path"), "w1280"),
            overview = data.text("overview"),
            genres = data.rows("genres").map { it.text("name") }.filter { it.isNotBlank() },
            countries = data.rows("production_countries").map { it.text("name") }.filter { it.isNotBlank() },
            duration = runtime,
            directors = credits.rows("crew")
                .filter { it.text("job") == "Director" || it.rows("jobs").any { job -> job.text("job") == "Director" } }
                .map { it.text("name") }.filter { it.isNotBlank() }.distinct(),
            cast = credits.rows("cast").take(24).map { person ->
                CastMember(
                    person.text("name"),
                    person.text("character").ifBlank {
                        person.rows("roles").joinToString(" / ") { it.text("character") }
                    },
                    image(person.text("profile_path"), "w185"),
                    personId = person.number("id"),
                )
            }.filter { it.name.isNotBlank() },
            rating = vote?.takeIf { it > 0 }?.let { RatingInfo("TMDB", it, data.number("vote_count")) },
            stills = stills,
            trailers = videos,
            related = data.objectOrNull("recommendations")?.rows("results").orEmpty().take(12).mapNotNull { row ->
                val title = row.text("title").ifBlank { row.text("name") }
                val rowMedia = row.text("media_type").takeIf { it in listOf("movie", "tv") } ?: media
                if (title.isBlank() || row.number("id") <= 0) null else DiscoverTitle(
                    key = "tmdb:$rowMedia:${row.number("id")}", provider = "tmdb",
                    providerId = row.text("id"), title = title,
                    year = row.text("release_date").ifBlank { row.text("first_air_date") }.take(4),
                    poster = image(row.text("poster_path"), "w500"),
                    rating = row.get("vote_average")?.let { runCatching { it.asDouble }.getOrNull() }
                        ?.let { dev.yingzhou.app.data.DisplayFormat.rating(it) }.orEmpty(),
                    tmdbId = row.number("id"), mediaType = rowMedia,
                )
            }.distinctBy { it.key },
            tmdbId = data.number("id"),
            tmdbMediaType = media,
            tagline = data.text("tagline"),
            seasons = parseTmdbSeasons(data) { path, size -> image(path, size) },
            crew = (data.rows("created_by").map { person ->
                CastMember(person.text("name"), "Creator",
                    image(person.text("profile_path"), "w185"), personId = person.number("id"))
            }.filter { it.name.isNotBlank() } +
                parseTmdbCrew(credits) { path, size -> image(path, size) })
                .distinctBy { it.personId.takeIf { id -> id > 0 } ?: it.name.hashCode() },
            keywords = parseTmdbKeywords(data, media),
            watchProviders = parseTmdbWatchProviders(data, config.region),
            watchRegion = config.region.uppercase(),
            certification = parseTmdbCertification(data, media, config.region),
            nextEpisodeAir = parseTmdbNextEpisode(data),
            statusText = listOf(data.text("status"),
                data.rows("networks").joinToString(" / ") { it.text("name") })
                .filter { it.isNotBlank() }.joinToString(" · "),
            imdbId = data.objectOrNull("external_ids")?.text("imdb_id").orEmpty()
                .ifBlank { data.text("imdb_id") },
            releaseDate = data.text("release_date")
                .ifBlank { data.text("first_air_date") },
        )
    }


    /** TMDB 季集列表（详情子页点季时拉）；失败返回空，不抛给 UI。 */
    /**
     * 季集列表：null=请求失败（UI 给重试），空表=成功但本季暂无剧集
     * （旧版两者都变空表、UI 一律报加载失败）。成功结果进程内缓存，
     * 切季来回/离屏滚回不再重复打 TMDB；失败不缓存保留重试。
     */
    suspend fun tmdbSeasonEpisodes(mediaType: String, tmdbId: Int, seasonNumber: Int): List<TmdbEpisodeInfo>? {
        if (!config.tmdbActive || mediaType != "tv" || tmdbId <= 0 || seasonNumber < 0) return null
        val key = "$mediaType|$tmdbId|$seasonNumber|" +
            config.token.hashCode() + "|" + config.effectiveApiBase + "|" + config.effectiveImageBase
        seasonCache[key]?.let { return it }
        val loaded = safe {
            parseTmdbEpisodes(obj(tmdb("/3/tv/$tmdbId/season/$seasonNumber", emptyMap()))) { path, size ->
                image(path, size)
            }
        } ?: return null
        if (seasonCache.size > 64) seasonCache.clear()
        seasonCache[key] = loaded
        return loaded
    }

    /** TMDB 人物详情（点演职头像）；失败返回 null，UI 显示重试/关闭。成功结果进程内缓存。 */
    suspend fun tmdbPerson(personId: Int): TmdbPersonDetail? {
        if (!config.tmdbActive || personId <= 0) return null
        val key = personCacheKey(personId, config)
        personCache[key]?.let { return it }
        val loaded = safe {
            parseTmdbPerson(
                obj(tmdb("/3/person/$personId",
                    mapOf("append_to_response" to "images,combined_credits"))),
            ) { path, size -> image(path, size) }
        } ?: return null
        if (personCache.size > 64) personCache.clear()
        personCache[key] = loaded
        return loaded
    }

    /**
     * 人物统一入口：TMDB 演职（personId>0）直拉；豆瓣/站点演员（personId=0）
     * 按姓名走 /3/search/person 解析再拉 combined_credits——旧版直接不加载，
     * 点豆瓣演员永远没有作品。未配置/无匹配/同名难分/网络失败分开返回，
     * 绝不拿同名他人的作品冒充。
     */
    suspend fun personLookup(
        personId: Int, name: String, currentTitle: String = "",
    ): PersonLookupResult {
        if (!config.tmdbActive) {
            return PersonLookupResult.Unavailable(
                if (!config.enabled || !config.tmdbEnabled) PersonLookupFailure.DISABLED
                else PersonLookupFailure.NOT_CONFIGURED)
        }
        if (personId > 0) {
            val person = tmdbPerson(personId)
            return if (person != null) PersonLookupResult.Found(person)
            else PersonLookupResult.Unavailable(PersonLookupFailure.NETWORK)
        }
        val queryName = name.trim()
        if (queryName.isBlank()) {
            return PersonLookupResult.Unavailable(PersonLookupFailure.NO_MATCH)
        }
        val resolveKey = listOf(
            TitleDetailRules.normalizeTitle(queryName),
            TitleDetailRules.normalizeTitle(TitleDetailRules.baseTitle(currentTitle)),
            config.token.hashCode(), config.effectiveApiBase,
        ).joinToString("|")
        resolvedPersonCache[resolveKey]?.let { cachedId ->
            tmdbPerson(cachedId)?.let {
                return PersonLookupResult.Found(it, resolvedByName = true)
            }
        }
        // 姓名变体：豆瓣外国名常带「·」/空格，TMDB 中文名未必带；首查无可信
        // 候选时再查去分隔符变体，两轮候选合并评分（最多 2 次搜索请求）。
        val variants = listOf(
            queryName,
            queryName.replace(Regex("[\\s·・.\u00B7]"), ""),
        ).distinct().filter { it.isNotBlank() }
        var candidates = emptyList<TmdbPersonCandidate>()
        var searchFailed = false
        for (variant in variants) {
            val found = safe {
                parsePersonSearch(
                    obj(tmdb("/3/search/person",
                        mapOf("query" to variant.take(80), "include_adult" to "false"))),
                ) { path, size -> image(path, size) }
            }
            if (found == null) { searchFailed = true; continue }
            candidates = (candidates + found).distinctBy { it.id }
            if (TitleDetailRules.rankPersonCandidates(
                    candidates, queryName, currentTitle).isNotEmpty()) break
        }
        val ranked = TitleDetailRules.rankPersonCandidates(candidates, queryName, currentTitle)
        if (ranked.isEmpty()) {
            return PersonLookupResult.Unavailable(
                if (searchFailed && candidates.isEmpty()) PersonLookupFailure.NETWORK
                else PersonLookupFailure.NO_MATCH)
        }
        if (!TitleDetailRules.personPickAmbiguous(ranked, currentTitle)) {
            val person = tmdbPerson(ranked[0].first.id)
                ?: return PersonLookupResult.Unavailable(PersonLookupFailure.NETWORK)
            if (resolvedPersonCache.size > 64) resolvedPersonCache.clear()
            resolvedPersonCache[resolveKey] = person.id
            return PersonLookupResult.Found(person, resolvedByName = true)
        }
        // 同名难分且有当前作品可核对：拉前两名 combined_credits，看谁的
        // 作品表里真有当前作品；恰一人命中才认，都命中/都不命中报难分。
        if (currentTitle.isBlank()) {
            return PersonLookupResult.Unavailable(PersonLookupFailure.AMBIGUOUS)
        }
        val contenders = ranked.take(2).map { it.first.id }
        val details = contenders.map { tmdbPerson(it) }
        if (details.any { it == null }) {
            return PersonLookupResult.Unavailable(PersonLookupFailure.NETWORK)
        }
        val matching = details.filterNotNull().filter { person ->
            person.works.any { TitleDetailRules.sameWorkTitle(it.title, currentTitle) }
        }
        val winner = matching.singleOrNull()
            ?: return PersonLookupResult.Unavailable(PersonLookupFailure.AMBIGUOUS)
        if (resolvedPersonCache.size > 64) resolvedPersonCache.clear()
        resolvedPersonCache[resolveKey] = winner.id
        return PersonLookupResult.Found(winner, resolvedByName = true)
    }

    // ---------- HTTP（与 DiscoverRepository 同纪律：无 cookie、不重定向、限大小） ----------

    private suspend fun get(url: String, referer: String = "", bearer: String = ""): String =
        suspendCancellableCoroutine { continuation ->
            val target = url.toHttpUrl()
            require(target.isHttps && target.username.isEmpty() && target.password.isEmpty())
            val builder = Request.Builder().url(target)
                .header("User-Agent", "Yingzhou/0.13 (Android; public catalogue)")
                .header("Accept", "application/json,text/plain,*/*")
            if (referer.isNotEmpty()) builder.header("Referer", referer)
            if (bearer.isNotEmpty()) {
                val api = config.effectiveApiBase.toHttpUrl()
                require(api.host == target.host && api.port == target.port) { "Credential origin mismatch" }
                builder.header("Authorization", "Bearer $bearer")
            }
            val call = client.newCall(builder.build())
            continuation.invokeOnCancellation { call.cancel() }
            call.enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
                override fun onResponse(call: Call, response: Response) {
                    try {
                        val text = response.use { r ->
                            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
                            val body = r.body ?: throw IOException("empty body")
                            val out = java.io.ByteArrayOutputStream()
                            body.byteStream().use { stream ->
                                val buffer = ByteArray(8192)
                                while (continuation.isActive) {
                                    val n = stream.read(buffer)
                                    if (n < 0) break
                                    if (out.size() + n > LIMIT) throw IOException("body too large")
                                    out.write(buffer, 0, n)
                                }
                            }
                            out.toString("UTF-8")
                        }
                        if (continuation.isActive) continuation.resume(text)
                    } catch (e: Exception) {
                        if (continuation.isActive) continuation.resumeWithException(e)
                    }
                }
            })
        }

    companion object {
        private const val LIMIT = 2 * 1024 * 1024
        private val gson = com.google.gson.Gson()
        private val diskLock = Any()
        private val diskScope = kotlinx.coroutines.CoroutineScope(
            kotlinx.coroutines.SupervisorJob() +
                kotlinx.coroutines.Dispatchers.IO.limitedParallelism(2))

        internal data class CacheEntry(
            val douban: ExternalDetail?, val tmdb: ExternalDetail?, val expiresAtMs: Long,
        )

        // enrich 可被详情/播放页并发调用，普通 HashMap 并发写会丢条目甚至死循环。
        private val cache = java.util.concurrent.ConcurrentHashMap<String, CacheEntry>()
        private val seasonCache =
            java.util.concurrent.ConcurrentHashMap<String, List<TmdbEpisodeInfo>>()
        private val personCache =
            java.util.concurrent.ConcurrentHashMap<String, TmdbPersonDetail>()
        /** 姓名解析成功的人物 id（键含当前作品，防同名演员在不同片串人）。 */
        private val resolvedPersonCache =
            java.util.concurrent.ConcurrentHashMap<String, Int>()

        internal fun personCacheKey(personId: Int, config: DiscoverConfig): String =
            listOf(personId, config.token.hashCode(), config.effectiveApiBase,
                config.effectiveImageBase).joinToString("|")

        /** 全空结果短缓存 5 分钟（防反复打源），有任一来源命中则进程内长缓存。 */
        internal fun cacheTtlMs(douban: ExternalDetail?, tmdb: ExternalDetail?): Long = when {
            douban == null && tmdb == null -> 300_000L
            // 单源命中、另一源为空可能是临时失败：旧版近乎永久缓存，
            // TMDB 临时挂一次整进程都补不齐。30 分钟后可重试补齐。
            douban == null || tmdb == null -> 1_800_000L
            else -> Long.MAX_VALUE / 2
        }

        /**
         * 缓存键须覆盖一切影响匹配的输入：片名/年份/类型倾向/季号备注 +
         * 配置指纹（开关/代理/生效地址/Token 是否更换只进哈希不进明文）。
         * 旧键只有片名|年份|tmdbActive|proxy：同名同年电影与剧互相串资料，
         * 换 Token/改自定义代理后仍命中旧空结果。
         */
        internal fun enrichCacheKey(vod: Vod, config: DiscoverConfig): String {
            val configFingerprint = listOf(
                config.enabled, config.tmdbEnabled, config.proxy,
                config.effectiveApiBase, config.effectiveImageBase,
                config.token.hashCode(), config.language, config.region,
            ).joinToString("|")
            return listOf(
                TitleDetailRules.normalizeTitle(vod.vodName), vod.vodYear,
                vod.typeName, vod.vodRemarks, configFingerprint,
            ).joinToString("|")
        }

        private fun obj(text: String): JsonObject = JsonParser.parseString(text).asJsonObject
        private fun JsonObject.objectOrNull(key: String): JsonObject? = get(key) as? JsonObject
        private fun JsonObject.text(key: String): String = get(key)?.takeUnless { it.isJsonNull }?.let {
            if (it.isJsonPrimitive) it.asString else ""
        }.orEmpty()
        private fun JsonObject.number(key: String): Int =
            get(key)?.let { runCatching { it.asInt }.getOrNull() } ?: text(key).toIntOrNull() ?: 0
        private fun JsonObject.rows(key: String): List<JsonObject> =
            (get(key) as? JsonArray)?.mapNotNull { if (it.isJsonObject) it.asJsonObject else null }.orEmpty()
        private fun JsonObject.strings(key: String): List<String> =
            (get(key) as? JsonArray)?.mapNotNull {
                if (it.isJsonPrimitive) it.asString else null
            }?.filter { it.isNotBlank() }.orEmpty()

        /** 关键词：movie 在 keywords.keywords，tv 在 keywords.results。 */
        internal fun parseTmdbKeywords(data: JsonObject, media: String): List<String> {
            val box = data.objectOrNull("keywords") ?: return emptyList()
            val rows = if (media == "tv") box.rows("results") else box.rows("keywords")
            return rows.map { it.text("name") }.filter { it.isNotBlank() }.distinct().take(16)
        }

        /** 观看渠道：按设置地区取订阅/租赁/购买平台名，去重；无该地区数据返回空不编造。 */
        internal fun parseTmdbWatchProviders(data: JsonObject, region: String): List<String> {
            val results = data.objectOrNull("watch/providers")
                ?.objectOrNull("results") ?: return emptyList()
            val local = results.objectOrNull(region.uppercase()) ?: return emptyList()
            return listOf("flatrate", "rent", "buy").flatMap { kind ->
                local.rows(kind).map { it.text("provider_name") }
            }.filter { it.isNotBlank() }.distinct().take(12)
        }

        /** 分级：优先设置地区，其次 US；movie release_dates / tv content_ratings。 */
        internal fun parseTmdbCertification(data: JsonObject, media: String, region: String): String {
            fun pick(rows: List<JsonObject>, key: String): String {
                val order = listOf(region.uppercase(), "US", "TW", "HK")
                for (code in order) {
                    rows.firstOrNull { it.text("iso_3166_1") == code }?.let { row ->
                        if (media == "tv") {
                            row.text("rating").takeIf { it.isNotBlank() }?.let { return it }
                        } else {
                            row.rows("release_dates").firstOrNull {
                                it.text("certification").isNotBlank()
                            }?.text("certification")?.let { return it }
                        }
                    }
                }
                return ""
            }
            return if (media == "tv") {
                pick(data.objectOrNull("content_ratings")?.rows("results").orEmpty(), "rating")
            } else {
                pick(data.objectOrNull("release_dates")?.rows("results").orEmpty(), "certification")
            }
        }

        /** 下一集播出：next_episode_to_air 真字段，拼季集+日期+集名。 */
        internal fun parseTmdbNextEpisode(data: JsonObject): String {
            val next = data.objectOrNull("next_episode_to_air") ?: return ""
            val season = next.number("season_number")
            val episode = next.number("episode_number")
            val date = next.text("air_date")
            if (date.isBlank() && episode <= 0) return ""
            return buildString {
                if (season > 0 && episode > 0) append("第${season}季第${episode}集")
                else if (episode > 0) append("第${episode}集")
                if (date.isNotBlank()) {
                    if (isNotEmpty()) append(" · ")
                    append(date)
                }
                next.text("name").takeIf { it.isNotBlank() }?.let {
                    if (isNotEmpty()) append(" · ")
                    append(it)
                }
            }
        }

        /** 季列表解析：跳过无集数的季（特别篇保留），按季号排序。 */
        internal fun parseTmdbSeasons(
            data: JsonObject, image: (String, String) -> String,
        ): List<TmdbSeasonInfo> = data.rows("seasons").mapNotNull { row ->
            val count = row.number("episode_count")
            if (count <= 0) null else TmdbSeasonInfo(
                seasonNumber = row.number("season_number"),
                name = row.text("name"),
                episodeCount = count,
                poster = image(row.text("poster_path"), "w500"),
                overview = row.text("overview"),
                airDate = row.text("air_date"),
            )
        }.sortedBy { it.seasonNumber }

        /** 主创团队：导演/编剧/制片等关键岗位，同人多岗合并角色串，去重保序。 */
        internal fun parseTmdbCrew(
            credits: JsonObject, image: (String, String) -> String,
        ): List<CastMember> {
            val keyJobs = setOf("Director", "Writer", "Screenplay", "Creator",
                "Executive Producer", "Producer", "Original Music Composer")
            val byId = linkedMapOf<Int, CastMember>()
            credits.rows("crew").forEach { person ->
                val jobs = (listOf(person.text("job")) +
                    person.rows("jobs").map { it.text("job") }).filter { it in keyJobs }.distinct()
                val name = person.text("name")
                if (jobs.isEmpty() || name.isBlank()) return@forEach
                val id = person.number("id")
                val role = jobs.joinToString(" / ")
                val old = byId[id]
                byId[id] = if (old == null) CastMember(
                    name, role, image(person.text("profile_path"), "w185"), personId = id)
                else old.copy(role = (old.role.split(" / ") + jobs).distinct().joinToString(" / "))
            }
            return byId.values.take(24)
        }

        internal fun parseTmdbEpisodes(
            data: JsonObject, image: (String, String) -> String,
        ): List<TmdbEpisodeInfo> = data.rows("episodes").map { row ->
            TmdbEpisodeInfo(
                episodeNumber = row.number("episode_number"),
                name = row.text("name"),
                still = image(row.text("still_path"), "w780"),
                overview = row.text("overview"),
                airDate = row.text("air_date"),
                runtime = row.number("runtime"),
                voteAverage = row.get("vote_average")?.let {
                    runCatching { it.asDouble }.getOrNull() } ?: 0.0,
            )
        }.sortedBy { it.episodeNumber }

        internal fun parseTmdbPerson(
            data: JsonObject, image: (String, String) -> String,
        ): TmdbPersonDetail? {
            val name = data.text("name")
            if (name.isBlank() || data.number("id") <= 0) return null
            return TmdbPersonDetail(
                id = data.number("id"),
                name = name,
                profile = image(data.text("profile_path"), "w500"),
                knownForDepartment = data.text("known_for_department"),
                genderLabel = TitleDetailRules.genderLabel(data.number("gender")),
                birthday = data.text("birthday"),
                deathday = data.text("deathday"),
                placeOfBirth = data.text("place_of_birth"),
                alsoKnownAs = data.strings("also_known_as").distinct().take(12),
                biography = data.text("biography"),
                photos = data.objectOrNull("images")?.rows("profiles").orEmpty()
                    .map { image(it.text("file_path"), "w500") }
                    .filter { it.isNotBlank() }.distinct().take(12),
                works = parsePersonWorks(data, image),
            )
        }

        /** search/person 解析：候选含头像/领域/知名度/代表作标题，供姓名消歧评分。 */
        internal fun parsePersonSearch(
            data: JsonObject, image: (String, String) -> String,
        ): List<TmdbPersonCandidate> = data.rows("results").mapNotNull { row ->
            val id = row.number("id")
            val name = row.text("name")
            if (id <= 0 || name.isBlank()) null else TmdbPersonCandidate(
                id = id,
                name = name,
                profile = image(row.text("profile_path"), "w185"),
                knownForDepartment = row.text("known_for_department"),
                popularity = row.get("popularity")?.let {
                    runCatching { it.asDouble }.getOrNull() } ?: 0.0,
                knownForTitles = row.rows("known_for").flatMap { work ->
                    listOf(work.text("title"), work.text("name"),
                        work.text("original_title"), work.text("original_name"))
                }.filter { it.isNotBlank() }.distinct(),
            )
        }

        /**
         * 相关作品：combined_credits cast+crew（电影+剧集），同作合并
         * 角色/职务、热度排序、封顶 60（归一逻辑在 TitleDetailRules 可单测）。
         */
        internal fun parsePersonWorks(
            data: JsonObject, image: (String, String) -> String,
        ): List<PersonWork> {
            val credits = data.objectOrNull("combined_credits") ?: return emptyList()
            fun rowWork(row: JsonObject, character: String): PersonWork? {
                val title = row.text("title").ifBlank { row.text("name") }
                if (title.isBlank()) return null
                val date = row.text("release_date").ifBlank { row.text("first_air_date") }
                return PersonWork(
                    title = title,
                    year = date.take(4).takeIf { it.all(Char::isDigit) }.orEmpty(),
                    poster = image(row.text("poster_path"), "w342"),
                    character = character,
                    mediaType = row.text("media_type"),
                    rating = row.get("vote_average")?.let {
                        runCatching { it.asDouble }.getOrNull() } ?: 0.0,
                    popularity = row.get("popularity")?.let {
                        runCatching { it.asDouble }.getOrNull() } ?: 0.0,
                    id = row.number("id"),
                    voteCount = row.number("vote_count"),
                )
            }
            val cast = credits.rows("cast").mapNotNull { rowWork(it, it.text("character")) }
            val crew = credits.rows("crew").mapNotNull { rowWork(it, it.text("job")) }
            return TitleDetailRules.normalizePersonWorks(cast + crew)
        }

        internal fun parseDoubanCandidates(text: String): List<DoubanCandidate> =
            obj(text).rows("items").mapNotNull { item ->
                val target = item.objectOrNull("target") ?: return@mapNotNull null
                val type = item.text("target_type").ifBlank { target.text("type") }
                if (type !in listOf("movie", "tv")) return@mapNotNull null
                val id = target.text("id").ifBlank { item.text("target_id") }
                if (id.isBlank() || target.text("title").isBlank()) return@mapNotNull null
                DoubanCandidate(id, type, target.text("title"), target.text("year"))
            }

        internal fun parseDoubanDetail(
            detailText: String,
            celebritiesText: String?,
            photosText: String?,
            interestsText: String?,
        ): ExternalDetail {
            val d = obj(detailText)
            val ratingObj = d.objectOrNull("rating")
            val ratingValue = ratingObj?.get("value")?.let { runCatching { it.asDouble }.getOrNull() }
            val cast = celebritiesText?.let { text ->
                runCatching {
                    obj(text).rows("actors").take(24).map { person ->
                        CastMember(
                            name = person.text("name"),
                            role = person.text("character").removePrefix("饰 ").trim(),
                            photo = person.objectOrNull("avatar")?.text("large").orEmpty()
                                .ifBlank { person.objectOrNull("avatar")?.text("normal").orEmpty() },
                        )
                    }.filter { it.name.isNotBlank() }
                }.getOrNull()
            }.orEmpty().ifEmpty {
                d.rows("actors").map { CastMember(it.text("name")) }.filter { it.name.isNotBlank() }
            }
            val directors = celebritiesText?.let { text ->
                runCatching { obj(text).rows("directors").map { it.text("name") } }.getOrNull()
            }.orEmpty().filter { it.isNotBlank() }.distinct()
                .ifEmpty { d.rows("directors").map { it.text("name") }.filter { it.isNotBlank() } }
            val stills = photosText?.let { text ->
                runCatching {
                    obj(text).rows("photos").mapNotNull { photo ->
                        val image = photo.objectOrNull("image") ?: return@mapNotNull null
                        val large = image.objectOrNull("large")?.text("url").orEmpty()
                        val normal = image.objectOrNull("normal")?.text("url").orEmpty()
                        if (large.isBlank() && normal.isBlank()) null
                        else StillImage(normal.ifBlank { large }, large.ifBlank { normal }, photo.text("description"))
                    }
                }.getOrNull()
            }.orEmpty()
            val comments = parseDoubanComments(interestsText)
            val commentTotal = interestsText?.let {
                runCatching { obj(it).number("total") }.getOrNull()
            } ?: 0
            return ExternalDetail(
                source = "豆瓣",
                title = d.text("title"),
                originalTitle = d.text("original_title"),
                year = d.text("year"),
                poster = d.objectOrNull("pic")?.text("large").orEmpty().ifBlank { d.text("cover_url") },
                overview = d.text("intro"),
                genres = d.strings("genres"),
                countries = d.strings("countries"),
                duration = d.strings("durations").firstOrNull().orEmpty(),
                directors = directors,
                cast = cast,
                rating = ratingValue?.takeIf { it > 0 }?.let {
                    RatingInfo("豆瓣", it, ratingObj?.number("count") ?: 0,
                        parseStarDistribution(ratingObj))
                },
                stills = stills,
                trailers = d.rows("trailers").mapNotNull { trailer ->
                    val url = trailer.text("video_url")
                    if (!url.startsWith("https://")) null else TrailerInfo(
                        title = trailer.text("title").ifBlank { "预告片" },
                        cover = trailer.text("cover_url"),
                        url = url,
                        runtime = trailer.text("runtime"),
                        source = "豆瓣",
                    )
                },
                comments = comments,
                commentTotal = commentTotal,
            )
        }

        /**
         * 星级分布防御解析：接口若给 distribution/star_distribution
         * （数组 5→1 或 1→5 无法分辨时只认带星级键的对象形态），
         * 百分比或人数都归一成百分比；没给返回空，UI 退样本统计并标注。
         */
        internal fun parseStarDistribution(ratingObj: com.google.gson.JsonObject?): List<Double> {
            if (ratingObj == null) return emptyList()
            for (key in listOf("star_distribution", "distribution", "rating_distribution")) {
                val node = ratingObj.get(key) ?: continue
                val raw: List<Double> = when {
                    node.isJsonObject -> {
                        val o = node.asJsonObject
                        (5 downTo 1).map { star ->
                            listOf("$star", "${star}star", "star$star", "s$star")
                                .firstNotNullOfOrNull { k ->
                                    o.get(k)?.let { runCatching { it.asDouble }.getOrNull() }
                                } ?: 0.0
                        }
                    }
                    node.isJsonArray && node.asJsonArray.size() == 5 ->
                        // 数组形态约定 5 星→1 星（豆瓣网页顺序）；值全零视为没给。
                        node.asJsonArray.map { runCatching { it.asDouble }.getOrNull() ?: 0.0 }
                    else -> emptyList()
                }
                val sum = raw.sum()
                if (raw.size == 5 && sum > 0) return raw.map { it * 100.0 / sum }
            }
            return emptyList()
        }

        internal fun parseDoubanComments(interestsText: String?): List<CommentInfo> =
            interestsText?.let { text ->
                runCatching {
                    obj(text).rows("interests").mapNotNull { interest ->
                        val comment = interest.text("comment").trim()
                        if (comment.isBlank()) return@mapNotNull null
                        CommentInfo(
                            author = interest.objectOrNull("user")?.text("name").orEmpty().ifBlank { "豆瓣用户" },
                            avatar = interest.objectOrNull("user")?.text("avatar").orEmpty(),
                            stars = interest.objectOrNull("rating")?.number("value")?.coerceIn(0, 5) ?: 0,
                            text = comment,
                            time = interest.text("create_time").take(16),
                            votes = interest.number("vote_count"),
                        )
                    }
                }.getOrNull()
            }.orEmpty()

        /** 长评解析：字段名各版本不一，防御式取 title/abstract/content 与有用数。 */
        internal fun parseDoubanReviews(reviewsText: String?): List<ReviewInfo> =
            reviewsText?.let { text ->
                runCatching {
                    obj(text).rows("reviews").mapNotNull { review ->
                        val title = review.text("title").trim()
                        val summary = review.text("abstract").ifBlank { review.text("content") }
                            .replace(Regex("<[^>]+>"), "").trim()
                        if (title.isBlank() && summary.isBlank()) return@mapNotNull null
                        val user = review.objectOrNull("author") ?: review.objectOrNull("user")
                        ReviewInfo(
                            title = title.ifBlank { "豆瓣长评" },
                            author = user?.text("name").orEmpty().ifBlank { "豆瓣用户" },
                            avatar = user?.text("avatar").orEmpty(),
                            stars = review.objectOrNull("rating")?.number("value")?.coerceIn(0, 5) ?: 0,
                            summary = summary,
                            time = review.text("create_time").take(16),
                            votes = review.number("useful_count").takeIf { it > 0 }
                                ?: review.number("vote_count"),
                            url = review.text("sharing_url").ifBlank { review.text("url") },
                        )
                    }
                }.getOrNull()
            }.orEmpty()
    }
}
