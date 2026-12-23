package dev.yingzhou.app.trakt

import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 路6 Koreplay 对照吸收（2026-12-23）：学 Trakt 追剧同步的机制
// （watchlist / 观看历史 / 播放进度 / 更新日历四类数据 + TMDB 等
// 外部 id 对齐），不抄代码/UI（对方 AGPL）。
//
// 本轮只做地基：数据模型、合并规则、手动导入/导出格式、远程接口
// 定义。没有 Trakt 账号密钥时不硬接账号、不发任何网络请求；
// DisabledTraktRemote 明确返回「未配置」。将来接真账号时实现
// TraktRemote 即可，合并与格式不用改。
//
// 与映舟现有数据的关系：收藏≈watchlist、历史≈history、续播进度≈
// progress、追剧日历（follow 包）≈calendar。现有记录以站源
// sourceId+vodId 为键、没有 TMDB id 时只能靠标题弱对齐——导入合并
// 只认外部 id（stableKey），无 id 的条目不自动合并，避免串剧。

enum class TraktMediaKind { MOVIE, SHOW, EPISODE }

/** 外部 id 集合：对齐同一部作品的唯一依据，优先级 tmdb>imdb>tvdb>trakt>slug。 */
data class ExternalIds(
    val tmdb: Int = 0,
    val imdb: String = "",
    val tvdb: Int = 0,
    val trakt: Int = 0,
    val slug: String = "",
) {
    val hasAny: Boolean
        get() = tmdb > 0 || imdb.isNotBlank() || tvdb > 0 || trakt > 0 || slug.isNotBlank()

    /** 稳定合并键；无任何 id 返回空串（调用方不得拿空串合并）。 */
    fun stableKey(): String = when {
        tmdb > 0 -> "tmdb:$tmdb"
        imdb.isNotBlank() -> "imdb:${imdb.trim().lowercase()}"
        tvdb > 0 -> "tvdb:$tvdb"
        trakt > 0 -> "trakt:$trakt"
        slug.isNotBlank() -> "slug:${slug.trim().lowercase()}"
        else -> ""
    }

    /** 合并两个 id 集合：非空字段互补，冲突保留 this（本地优先）。 */
    fun mergedWith(other: ExternalIds): ExternalIds = ExternalIds(
        tmdb = if (tmdb > 0) tmdb else other.tmdb,
        imdb = imdb.ifBlank { other.imdb },
        tvdb = if (tvdb > 0) tvdb else other.tvdb,
        trakt = if (trakt > 0) trakt else other.trakt,
        slug = slug.ifBlank { other.slug },
    )
}

data class WatchlistItem(
    val ids: ExternalIds,
    val kind: TraktMediaKind,
    val title: String,
    val year: Int = 0,
    val addedAtMs: Long = 0L,
)

data class HistoryItem(
    val ids: ExternalIds,
    val kind: TraktMediaKind,
    val title: String,
    val season: Int = 0,
    val episode: Int = 0,
    val watchedAtMs: Long = 0L,
)

/** 播放进度（暂停点）：percent 0..100，100 视为看完应转入历史。 */
data class PlaybackProgress(
    val ids: ExternalIds,
    val kind: TraktMediaKind,
    val title: String,
    val season: Int = 0,
    val episode: Int = 0,
    val percent: Int = 0,
    val pausedAtMs: Long = 0L,
)

data class CalendarEntry(
    val ids: ExternalIds,
    val title: String,
    val season: Int = 0,
    val episode: Int = 0,
    val firstAiredMs: Long = 0L,
)

data class TraktSnapshot(
    val watchlist: List<WatchlistItem> = emptyList(),
    val history: List<HistoryItem> = emptyList(),
    val progress: List<PlaybackProgress> = emptyList(),
    val calendar: List<CalendarEntry> = emptyList(),
    val exportedAtMs: Long = 0L,
)

/** 远程同步接口定义；本轮无真实现，见 DisabledTraktRemote。 */
interface TraktRemote {
    sealed interface Outcome {
        data class Ok(val snapshot: TraktSnapshot) : Outcome
        data class NotConfigured(val reason: String) : Outcome
        data class Failed(val reason: String) : Outcome
    }

    fun pull(): Outcome
    fun push(snapshot: TraktSnapshot): Outcome
}

/** 无账号密钥时的占位实现：明确报未配置，绝不假装同步成功。 */
object DisabledTraktRemote : TraktRemote {
    private const val REASON = "未配置 Trakt 账号（无密钥），仅支持手动导入/导出"
    override fun pull(): TraktRemote.Outcome = TraktRemote.Outcome.NotConfigured(REASON)
    override fun push(snapshot: TraktSnapshot): TraktRemote.Outcome =
        TraktRemote.Outcome.NotConfigured(REASON)
}

object TraktSync {
    const val SCHEMA = 1
    const val FORMAT = "yz-trakt"

    /**
     * 合并本地与远端（或导入）快照，规则：
     * - watchlist：按 stableKey 取并集，addedAt 取较早（先加入为准），
     *   ids 互补；无 id 条目各自保留不合并。
     * - history：按 (stableKey, season, episode, watchedAtMs) 去重取并集，
     *   同一集多次观看保留多次（与 Trakt 历史语义一致）。
     * - progress：按 (stableKey, season, episode) 取 pausedAt 较新者，
     *   时间相同取 percent 较大者；percent>=100 的进度不保留（已看完）。
     * - calendar：远端排期更新，按 (stableKey, season, episode) 远端覆盖。
     */
    fun merge(local: TraktSnapshot, remote: TraktSnapshot): TraktSnapshot {
        val watchlist = LinkedHashMap<String, WatchlistItem>()
        val noIdWatch = mutableListOf<WatchlistItem>()
        for (item in local.watchlist + remote.watchlist) {
            val key = item.ids.stableKey()
            if (key.isEmpty()) {
                noIdWatch += item; continue
            }
            val prev = watchlist[key]
            watchlist[key] = if (prev == null) item else prev.copy(
                ids = prev.ids.mergedWith(item.ids),
                title = prev.title.ifBlank { item.title },
                year = if (prev.year > 0) prev.year else item.year,
                addedAtMs = minPositive(prev.addedAtMs, item.addedAtMs),
            )
        }

        val history = (local.history + remote.history)
            .distinctBy { "${it.ids.stableKey()}|${it.season}|${it.episode}|${it.watchedAtMs}" }
            .sortedByDescending { it.watchedAtMs }

        val progress = LinkedHashMap<String, PlaybackProgress>()
        for (p in local.progress + remote.progress) {
            if (p.percent >= 100) continue
            val key = "${p.ids.stableKey()}|${p.season}|${p.episode}"
            val prev = progress[key]
            if (prev == null || p.pausedAtMs > prev.pausedAtMs ||
                (p.pausedAtMs == prev.pausedAtMs && p.percent > prev.percent)
            ) {
                progress[key] = p.copy(percent = p.percent.coerceIn(0, 99))
            }
        }

        val calendar = LinkedHashMap<String, CalendarEntry>()
        for (c in local.calendar) calendar["${c.ids.stableKey()}|${c.season}|${c.episode}"] = c
        for (c in remote.calendar) calendar["${c.ids.stableKey()}|${c.season}|${c.episode}"] = c

        return TraktSnapshot(
            watchlist = (watchlist.values + noIdWatch).sortedByDescending { it.addedAtMs },
            history = history,
            progress = progress.values.sortedByDescending { it.pausedAtMs },
            calendar = calendar.values.sortedBy { it.firstAiredMs },
            exportedAtMs = maxOf(local.exportedAtMs, remote.exportedAtMs),
        )
    }

    private fun minPositive(a: Long, b: Long): Long = when {
        a <= 0 -> b
        b <= 0 -> a
        else -> minOf(a, b)
    }

    // ---- 手动导入/导出格式（yz-trakt v1）----

    fun exportJson(snapshot: TraktSnapshot): String {
        val root = JSONObject()
            .put("format", FORMAT)
            .put("schema", SCHEMA)
            .put("exportedAt", snapshot.exportedAtMs)
        root.put("watchlist", JSONArray().apply {
            snapshot.watchlist.forEach { w ->
                put(JSONObject()
                    .put("ids", idsJson(w.ids)).put("kind", w.kind.name.lowercase())
                    .put("title", w.title).put("year", w.year).put("addedAt", w.addedAtMs))
            }
        })
        root.put("history", JSONArray().apply {
            snapshot.history.forEach { h ->
                put(JSONObject()
                    .put("ids", idsJson(h.ids)).put("kind", h.kind.name.lowercase())
                    .put("title", h.title).put("season", h.season).put("episode", h.episode)
                    .put("watchedAt", h.watchedAtMs))
            }
        })
        root.put("progress", JSONArray().apply {
            snapshot.progress.forEach { p ->
                put(JSONObject()
                    .put("ids", idsJson(p.ids)).put("kind", p.kind.name.lowercase())
                    .put("title", p.title).put("season", p.season).put("episode", p.episode)
                    .put("percent", p.percent).put("pausedAt", p.pausedAtMs))
            }
        })
        root.put("calendar", JSONArray().apply {
            snapshot.calendar.forEach { c ->
                put(JSONObject()
                    .put("ids", idsJson(c.ids)).put("title", c.title)
                    .put("season", c.season).put("episode", c.episode)
                    .put("firstAired", c.firstAiredMs))
            }
        })
        return root.toString(2)
    }

    data class ImportResult(val snapshot: TraktSnapshot?, val errors: List<String>) {
        val ok: Boolean get() = snapshot != null && errors.isEmpty()
    }

    /**
     * 解析手动导入文件。格式/schema 不符整份拒绝；单条坏数据跳过并报因
     * （导入是用户手动动作，报清哪条坏比整份失败更有用）。
     */
    fun importJson(json: String): ImportResult {
        val root = try {
            JSONObject(json)
        } catch (e: Exception) {
            return ImportResult(null, listOf("不是合法 JSON: ${e.message}"))
        }
        if (root.optString("format") != FORMAT)
            return ImportResult(null, listOf("format 必须为 $FORMAT"))
        if (root.optInt("schema", -1) != SCHEMA)
            return ImportResult(null, listOf("schema 必须为 $SCHEMA"))

        val errors = mutableListOf<String>()
        fun kindOf(o: JSONObject, where: String): TraktMediaKind? = try {
            TraktMediaKind.valueOf(o.optString("kind").uppercase())
        } catch (e: Exception) {
            errors += "$where.kind 未知: ${o.optString("kind")}"; null
        }

        val watchlist = mutableListOf<WatchlistItem>()
        eachObject(root.optJSONArray("watchlist"), "watchlist", errors) { o, where ->
            val kind = kindOf(o, where) ?: return@eachObject
            if (o.optString("title").isBlank()) {
                errors += "$where.title 不能为空"; return@eachObject
            }
            watchlist += WatchlistItem(
                ids = parseIds(o.optJSONObject("ids")), kind = kind,
                title = o.optString("title").trim(), year = o.optInt("year", 0),
                addedAtMs = o.optLong("addedAt", 0L),
            )
        }
        val history = mutableListOf<HistoryItem>()
        eachObject(root.optJSONArray("history"), "history", errors) { o, where ->
            val kind = kindOf(o, where) ?: return@eachObject
            history += HistoryItem(
                ids = parseIds(o.optJSONObject("ids")), kind = kind,
                title = o.optString("title").trim(),
                season = o.optInt("season", 0).coerceAtLeast(0),
                episode = o.optInt("episode", 0).coerceAtLeast(0),
                watchedAtMs = o.optLong("watchedAt", 0L),
            )
        }
        val progress = mutableListOf<PlaybackProgress>()
        eachObject(root.optJSONArray("progress"), "progress", errors) { o, where ->
            val kind = kindOf(o, where) ?: return@eachObject
            val percent = o.optInt("percent", -1)
            if (percent !in 0..100) {
                errors += "$where.percent 须为 0..100"; return@eachObject
            }
            progress += PlaybackProgress(
                ids = parseIds(o.optJSONObject("ids")), kind = kind,
                title = o.optString("title").trim(),
                season = o.optInt("season", 0).coerceAtLeast(0),
                episode = o.optInt("episode", 0).coerceAtLeast(0),
                percent = percent, pausedAtMs = o.optLong("pausedAt", 0L),
            )
        }
        val calendar = mutableListOf<CalendarEntry>()
        eachObject(root.optJSONArray("calendar"), "calendar", errors) { o, _ ->
            calendar += CalendarEntry(
                ids = parseIds(o.optJSONObject("ids")),
                title = o.optString("title").trim(),
                season = o.optInt("season", 0).coerceAtLeast(0),
                episode = o.optInt("episode", 0).coerceAtLeast(0),
                firstAiredMs = o.optLong("firstAired", 0L),
            )
        }

        // 导入即去重：与空快照合并走同一套规则，避免两套口径。
        val merged = merge(
            TraktSnapshot(),
            TraktSnapshot(watchlist, history, progress, calendar, root.optLong("exportedAt", 0L)),
        )
        return ImportResult(merged, errors)
    }

    private inline fun eachObject(
        arr: JSONArray?,
        name: String,
        errors: MutableList<String>,
        block: (JSONObject, String) -> Unit,
    ) {
        if (arr == null) return
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i)
            if (o == null) errors += "$name[$i] 不是对象" else block(o, "$name[$i]")
        }
    }

    private fun idsJson(ids: ExternalIds): JSONObject = JSONObject().apply {
        if (ids.tmdb > 0) put("tmdb", ids.tmdb)
        if (ids.imdb.isNotBlank()) put("imdb", ids.imdb)
        if (ids.tvdb > 0) put("tvdb", ids.tvdb)
        if (ids.trakt > 0) put("trakt", ids.trakt)
        if (ids.slug.isNotBlank()) put("slug", ids.slug)
    }

    private fun parseIds(o: JSONObject?): ExternalIds {
        if (o == null) return ExternalIds()
        return ExternalIds(
            tmdb = o.optInt("tmdb", 0).coerceAtLeast(0),
            imdb = o.optString("imdb").trim(),
            tvdb = o.optInt("tvdb", 0).coerceAtLeast(0),
            trakt = o.optInt("trakt", 0).coerceAtLeast(0),
            slug = o.optString("slug").trim(),
        )
    }
}
