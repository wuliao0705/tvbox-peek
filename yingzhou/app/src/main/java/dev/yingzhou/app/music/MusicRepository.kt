package dev.yingzhou.app.music

import android.content.Context
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import org.json.JSONArray
import org.json.JSONObject

// 作者：无聊
// 音乐专区仓库：MusicFree 插件负责搜索/榜单/歌单/歌词/取链；
// 洛雪 LX 脚本本身不带搜索（洛雪 App 内置 musicSdk 搜索），在映舟里作取链/歌词兜底：
// 按歌曲来源平台映射到 LX source 再调 request。无可用音源时给明确诊断，不假装有数据。

/** MusicFree 返回 JSON -> 模型（纯逻辑可单测）。字段名兼容各插件差异。 */
object MusicJsonParser {

    fun songs(json: String, pluginId: String, source: String): List<MusicSong> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: root.optJSONArray("musicList")
            ?: JSONArray()
        return (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.let { song(it, pluginId, source) }
        }
    }

    fun song(o: JSONObject, pluginId: String, source: String): MusicSong? {
        val id = o.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val title = o.optString("title").ifBlank { o.optString("name") }
        if (title.isBlank()) return null
        val qualities = ArrayList<String>()
        o.optJSONObject("qualities")?.keys()?.forEach { qualities += it }
        o.optJSONArray("qualities")?.let { arr ->
            for (i in 0 until arr.length()) arr.optString(i).takeIf { it.isNotBlank() }
                ?.let { qualities += it }
        }
        return MusicSong(
            id = id, title = title,
            artist = o.optString("artist").ifBlank { o.optString("singer") },
            album = o.optString("album"),
            cover = o.optString("artwork").ifBlank { o.optString("coverImg") }
                .ifBlank { o.optString("pic") }.ifBlank { o.optString("img") },
            durationSec = o.optInt("duration", 0),
            source = o.optString("platform").ifBlank { source },
            // JSONObject 键序在 Android/JVM 不一致，按音质档位排序保证确定性。
            qualities = qualities.distinct().sortedWith(
                compareBy({ MusicQuality.rank(it).takeIf { r -> r > 0 } ?: Int.MAX_VALUE }, { it })),
            pluginId = pluginId,
            raw = o.toString(),
        )
    }

    fun playlists(json: String, pluginId: String, source: String,
                  isTopList: Boolean = false): List<MusicPlaylist> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val data = root.optJSONArray("data") ?: JSONArray()
        return (0 until data.length()).mapNotNull { i ->
            data.optJSONObject(i)?.let { playlist(it, pluginId, source, isTopList) }
        }
    }

    fun playlist(o: JSONObject, pluginId: String, source: String,
                 isTopList: Boolean = false): MusicPlaylist? {
        val id = o.opt("id")?.toString()?.takeIf { it.isNotBlank() && it != "null" }
            ?: return null
        val title = o.optString("title").ifBlank { o.optString("name") }
        if (title.isBlank()) return null
        return MusicPlaylist(
            id = id, title = title,
            cover = o.optString("coverImg").ifBlank { o.optString("artwork") }
                .ifBlank { o.optString("pic") }.ifBlank { o.optString("img") },
            source = source,
            songCount = o.optInt("worksNum", o.optInt("songCount", 0)),
            pluginId = pluginId, raw = o.toString(),
            description = o.optString("description"),
            playCount = o.optLong("playCount", 0L),
            isTopList = isTopList,
        )
    }

    /** getTopLists: [{title, data:[{id,title,coverImg,...}]}]，也兼容 {data:[...]}。 */
    fun topGroups(json: String, pluginId: String, source: String): List<MusicTopGroup> {
        val trimmed = json.trim()
        val groups = ArrayList<MusicTopGroup>()
        if (trimmed.startsWith("[")) {
            val arr = runCatching { JSONArray(trimmed) }.getOrNull() ?: return emptyList()
            for (i in 0 until arr.length()) {
                val g = arr.optJSONObject(i) ?: continue
                val items = g.optJSONArray("data") ?: continue
                val parsed = (0 until items.length()).mapNotNull { j ->
                    items.optJSONObject(j)?.let { playlist(it, pluginId, source, true) }
                }
                if (parsed.isNotEmpty()) {
                    groups += MusicTopGroup(g.optString("title").ifBlank { source }, parsed)
                }
            }
        } else {
            val items = playlists(json, pluginId, source, isTopList = true)
            if (items.isNotEmpty()) groups += MusicTopGroup(source, items)
        }
        return groups
    }

    /** getRecommendSheetsByTag / search(sheet): {isEnd,data:[...]}。 */
    fun sheets(json: String, pluginId: String, source: String): List<MusicPlaylist> =
        playlists(json, pluginId, source, isTopList = false)

    /** getMusicSheetInfo/getTopListDetail: {isEnd,musicList:[...]} 或 {data:[...]}。 */
    fun sheetSongs(json: String, pluginId: String, source: String): List<MusicSong> =
        songs(json, pluginId, source)

    fun isEnd(json: String): Boolean =
        runCatching { JSONObject(json).optBoolean("isEnd", true) }.getOrDefault(true)

    /** getMediaSource: {url, headers?, quality?} 或直接字符串。 */
    fun media(json: String, quality: String): MusicMedia? {
        val trimmed = json.trim()
        if (trimmed.startsWith("\"")) {
            val url = runCatching { org.json.JSONTokener(trimmed).nextValue() as? String }
                .getOrNull().orEmpty()
            return url.takeIf { it.startsWith("http") }?.let { MusicMedia(it, quality = quality) }
        }
        val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val url = o.optString("url")
        if (!url.startsWith("http")) return null
        val headers = HashMap<String, String>()
        o.optJSONObject("headers")?.let { headerObj ->
            headerObj.keys().forEach { k -> headers[k] = headerObj.optString(k) }
        }
        return MusicMedia(url, headers, o.optString("quality").ifBlank { quality })
    }

    /** getLyric: {rawLrc, translation?} 或字符串。 */
    fun lyric(json: String): String {
        val trimmed = json.trim()
        if (trimmed.startsWith("\"")) {
            return runCatching { org.json.JSONTokener(trimmed).nextValue() as? String }
                .getOrNull().orEmpty()
        }
        val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return ""
        val raw = o.optString("rawLrc").ifBlank { o.optString("lrc") }
            .ifBlank { o.optString("lyric") }
        return decodeLyric(raw)
    }

    /**
     * 酷我等插件的 rawLrc 是整份 LRC 文件的 base64（解开后带 tp=content
     * 等文件头）；不解码歌词页会显示一串 base64。只在解码结果确实像
     * LRC（带 [mm:ss] 时间戳）时才替换，普通歌词原样返回。
     */
    internal fun decodeLyric(raw: String): String {
        val text = raw.trim()
        if (text.contains('[') || text.length < 40 ||
            !text.matches(Regex("[A-Za-z0-9+/=\\r\\n]+"))) return raw
        val decoded = runCatching {
            String(base64Decode(text), Charsets.UTF_8)
        }.getOrNull() ?: return raw
        if (!decoded.contains(Regex("\\[\\d{1,2}:\\d{2}"))) return raw
        // 去掉 LRC 文件头（tp=/path=/score= 等非时间戳行）。
        return decoded.lines()
            .dropWhile { !it.trimStart().startsWith("[") }
            .joinToString("\n").ifBlank { raw }
    }

    /** 纯 Kotlin base64 解码（单测可跑，不依赖 android.util.Base64）。 */
    private fun base64Decode(text: String): ByteArray {
        val alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/"
        val clean = text.filter { it in alphabet || it == '=' }
        val out = java.io.ByteArrayOutputStream(clean.length * 3 / 4)
        var buffer = 0; var bits = 0
        for (c in clean) {
            if (c == '=') break
            buffer = (buffer shl 6) or alphabet.indexOf(c); bits += 6
            if (bits >= 8) { bits -= 8; out.write((buffer shr bits) and 0xFF) }
        }
        return out.toByteArray()
    }

    /** 歌曲来源平台名 -> 洛雪 source id。 */
    fun lxSourceFor(source: String): String? {
        val s = source.lowercase()
        return when {
            "酷我" in source || s == "kw" || "kuwo" in s -> "kw"
            "酷狗" in source || s == "kg" || "kugou" in s -> "kg"
            "qq" in s || "腾讯" in source || s == "tx" -> "tx"
            "网易" in source || s == "wy" || "163" in s -> "wy"
            "咪咕" in source || s == "mg" || "migu" in s -> "mg"
            "百度" in source || s == "bd" -> "bd"
            else -> null
        }
    }
}

class MusicRepository(context: Context) {
    private val appContext = context.applicationContext
    val store = MusicStore(appContext)
    val library = MusicLibraryStore(appContext)
    private val engine = MusicJsEngine(appContext)

    fun plugins(): List<ImportedPlugin> = store.list()
    fun enabledPlugins(): List<ImportedPlugin> = store.list().filter { it.enabled }
    fun musicFreePlugins(): List<ImportedPlugin> =
        enabledPlugins().filter { it.meta.kind == MusicPluginKind.MUSICFREE }
    fun lxPlugins(): List<ImportedPlugin> =
        enabledPlugins().filter { it.meta.kind == MusicPluginKind.LX_SCRIPT }

    private suspend fun ensureLoaded(plugin: ImportedPlugin) {
        engine.loadPlugin(plugin, store.scriptText(plugin),
            library.userVariablesJson(plugin.id))
    }

    private suspend fun call(plugin: ImportedPlugin, fn: String, args: JSONArray,
                             timeoutMs: Long = 30_000): String {
        ensureLoaded(plugin)
        return engine.call(plugin.id, fn, args.toString(), timeoutMs)
    }

    private fun pluginById(id: String): ImportedPlugin? =
        store.list().firstOrNull { it.id == id }

    /** 跨全部启用 MusicFree 音源并行搜索；有洛雪音源时并入内置酷我搜索
     * （洛雪只取链无搜索，只导入洛雪也能搜歌播放）。单源失败不拖垮其他源。 */
    suspend fun search(query: String, page: Int = 1): Pair<List<MusicSong>, List<String>> {
        val sources = musicFreePlugins().filter { "search" in it.meta.capabilities }
        if (sources.isEmpty() && lxPlugins().isEmpty()) {
            return emptyList<MusicSong>() to listOf(noSourceHint())
        }
        val errors = ArrayList<String>()
        val builtin: suspend () -> List<MusicSong> = {
            if (lxPlugins().isEmpty()) emptyList() else runCatching {
                val json = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    dev.yingzhou.app.plugin.PluginRuntime.httpGet(KuwoSearch.searchUrl(query, page))
                }
                KuwoSearch.parse(json)
            }.getOrElse { e ->
                synchronized(errors) { errors += "内置酷我搜索：${e.message ?: "搜索失败"}" }
                emptyList()
            }
        }
        val results = coroutineScope {
            (listOf(async { builtin() }) + sources.map { plugin ->
                async {
                    runCatching {
                        val json = call(plugin, "search",
                            JSONArray().put(query).put(page).put("music"))
                        MusicJsonParser.songs(json, plugin.id, plugin.meta.name)
                    }.getOrElse { e ->
                        synchronized(errors) {
                            errors += "${plugin.meta.name}：${e.message ?: "搜索失败"}"
                        }
                        emptyList()
                    }
                }
            }).awaitAll()
        }
        // 按音源优先序交错合并，避免第一家刷屏。
        val merged = ArrayList<MusicSong>()
        var index = 0
        while (results.any { index < it.size }) {
            results.forEach { if (index < it.size) merged += it[index] }
            index++
        }
        return merged to errors
    }

    /** 榜单：取第一个支持 getTopLists 的音源（优先序），失败依次尝试下一家。 */
    suspend fun topLists(): Pair<List<MusicTopGroup>, String> {
        val sources = musicFreePlugins().filter { "getTopLists" in it.meta.capabilities }
        if (sources.isEmpty()) return emptyList<MusicTopGroup>() to noSourceHint()
        var lastError = ""
        for (plugin in sources) {
            runCatching {
                val json = call(plugin, "getTopLists", JSONArray())
                val groups = MusicJsonParser.topGroups(json, plugin.id, plugin.meta.name)
                if (groups.isNotEmpty()) return groups to ""
                lastError = "${plugin.meta.name} 榜单为空"
            }.onFailure { lastError = "${plugin.meta.name}：${it.message ?: "榜单失败"}" }
        }
        return emptyList<MusicTopGroup>() to lastError
    }

    /** 推荐歌单：getRecommendSheetsByTag(tag,page)，tag 空为全部。 */
    suspend fun recommendSheets(page: Int = 1): Pair<List<MusicPlaylist>, String> {
        val sources = musicFreePlugins()
            .filter { "getRecommendSheetsByTag" in it.meta.capabilities }
        if (sources.isEmpty()) return emptyList<MusicPlaylist>() to ""
        var lastError = ""
        for (plugin in sources) {
            runCatching {
                val json = call(plugin, "getRecommendSheetsByTag",
                    JSONArray().put(JSONObject.NULL).put(page))
                val sheets = MusicJsonParser.sheets(json, plugin.id, plugin.meta.name)
                if (sheets.isNotEmpty()) return sheets to ""
                lastError = "${plugin.meta.name} 推荐歌单为空"
            }.onFailure { lastError = "${plugin.meta.name}：${it.message ?: "推荐歌单失败"}" }
        }
        return emptyList<MusicPlaylist>() to lastError
    }

    /** 歌单/榜单详情歌曲。 */
    suspend fun sheetSongs(sheet: MusicPlaylist, page: Int = 1): List<MusicSong> {
        val plugin = pluginById(sheet.pluginId)
            ?: throw IllegalStateException("歌单来源音源已被删除，请重新导入")
        val fn = if (sheet.isTopList) "getTopListDetail" else "getMusicSheetInfo"
        val raw = runCatching { JSONObject(sheet.raw) }.getOrElse {
            JSONObject().put("id", sheet.id).put("title", sheet.title)
        }
        val json = call(plugin, fn, JSONArray().put(raw).put(page))
        return MusicJsonParser.sheetSongs(json, plugin.id, plugin.meta.name)
    }

    /** 取播放直链：先原插件 getMediaSource，失败再试洛雪 LX 脚本兜底。 */
    suspend fun mediaSource(song: MusicSong, preferredQuality: String): MusicMedia {
        val quality = MusicQuality.pick(song.qualities, preferredQuality)
            .ifBlank { preferredQuality.ifBlank { "320k" } }
        val errors = ArrayList<String>()
        pluginById(song.pluginId)?.takeIf { it.meta.kind == MusicPluginKind.MUSICFREE }
            ?.let { plugin ->
                runCatching {
                    val raw = runCatching { JSONObject(song.raw) }.getOrElse {
                        JSONObject().put("id", song.id).put("title", song.title)
                    }
                    val json = call(plugin, "getMediaSource",
                        JSONArray().put(raw).put(quality))
                    MusicJsonParser.media(json, quality)
                        ?: error("音源未返回播放地址")
                }.onSuccess { return it }
                    .onFailure { errors += "${plugin.meta.name}：${it.message ?: "取链失败"}" }
            }
        // 洛雪兜底
        val lxSource = MusicJsonParser.lxSourceFor(song.source)
        if (lxSource != null) {
            for (plugin in lxPlugins()) {
                runCatching {
                    val info = JSONObject()
                        .put("name", song.title).put("singer", song.artist)
                        .put("source", lxSource).put("songmid", song.id)
                        .put("albumName", song.album).put("img", song.cover)
                        .put("interval", song.durationSec)
                    val arg = JSONObject().put("source", lxSource)
                        .put("action", "musicUrl")
                        .put("info", JSONObject().put("type", quality).put("musicInfo", info))
                    val json = call(plugin, "request", JSONArray().put(arg))
                    MusicJsonParser.media(json, quality) ?: error("洛雪音源未返回播放地址")
                }.onSuccess { return it }
                    .onFailure { errors += "${plugin.meta.name}(洛雪)：${it.message ?: "取链失败"}" }
            }
        }
        throw IllegalStateException(
            errors.joinToString("；").ifBlank { "没有可用的取链音源，请在音源管理导入" })
    }

    /** 歌词 LRC 文本；无歌词返回空串。 */
    suspend fun lyric(song: MusicSong): String {
        pluginById(song.pluginId)?.takeIf { it.meta.kind == MusicPluginKind.MUSICFREE }
            ?.let { plugin ->
                runCatching {
                    val raw = runCatching { JSONObject(song.raw) }.getOrElse {
                        JSONObject().put("id", song.id).put("title", song.title)
                    }
                    val json = call(plugin, "getLyric", JSONArray().put(raw))
                    val text = MusicJsonParser.lyric(json)
                    if (text.isNotBlank()) return text
                }
            }
        val lxSource = MusicJsonParser.lxSourceFor(song.source) ?: return ""
        for (plugin in lxPlugins()) {
            runCatching {
                val info = JSONObject().put("name", song.title).put("singer", song.artist)
                    .put("source", lxSource).put("songmid", song.id)
                val arg = JSONObject().put("source", lxSource).put("action", "lyric")
                    .put("info", JSONObject().put("musicInfo", info))
                val json = call(plugin, "request", JSONArray().put(arg))
                val o = runCatching { JSONObject(json) }.getOrNull()
                val text = o?.optString("lyric").orEmpty()
                    .ifBlank { MusicJsonParser.lyric(json) }
                if (text.isNotBlank()) return text
            }
        }
        return ""
    }

    fun noSourceHint(): String = when {
        store.list().isEmpty() ->
            "还没有音源：在「音源」页导入洛雪 / MusicFree 音源脚本后即可搜索播放"
        musicFreePlugins().isEmpty() && lxPlugins().isNotEmpty() ->
            "当前只有洛雪音源：搜索走内置酷我，取链走洛雪；榜单歌单需再导入 MusicFree 音源"
        else -> "已导入的音源都被禁用，请在「音源」页启用"
    }

    fun destroy() = engine.destroy()
}
