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
            // picUrl 等各生态字段名 + 嵌套 album/al 一并认（见 MusicCover）。
            cover = MusicCover.extract(o),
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
            cover = MusicCover.extract(o),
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
            if (url.startsWith("http://") || url.startsWith("https://"))
                return MusicMedia(url, quality = quality)
            // "block ip" 等非 URL 字符串是音源的失败原因，不能吞成
            // 「未返回播放地址」丢掉类别：抛给上层人话翻译。
            if (url.isNotBlank()) throw IllegalStateException(url.take(120))
            return null
        }
        val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return null
        val url = o.optString("url")
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            val reason = listOf("msg", "message", "error")
                .firstNotNullOfOrNull { o.optString(it).takeIf { s -> s.isNotBlank() } }
            if (reason != null) throw IllegalStateException(reason.take(120))
            return null
        }
        val headers = HashMap<String, String>()
        o.optJSONObject("headers")?.let { headerObj ->
            headerObj.keys().forEach { k -> headers[k] = headerObj.optString(k) }
        }
        return MusicMedia(url, headers, o.optString("quality").ifBlank { quality })
    }

    /** getLyric: {rawLrc, translation?} 或字符串（只要原文时用）。 */
    fun lyric(json: String): String = lyricFull(json).raw

    /**
     * getLyric 全量：原文 + 翻译。MusicFree 用 translation、洛雪 lyric
     * 动作返回 {lyric, tlyric}，两种拼写都认；以前翻译被直接丢弃，
     * 详情页「显示翻译」无从谈起。
     */
    fun lyricFull(json: String): MusicLyric {
        val trimmed = json.trim()
        if (trimmed.startsWith("\"")) {
            val text = runCatching {
                org.json.JSONTokener(trimmed).nextValue() as? String
            }.getOrNull().orEmpty()
            return MusicLyric(raw = decodeLyric(text))
        }
        val o = runCatching { JSONObject(trimmed) }.getOrNull()
            ?: return MusicLyric()
        val raw = o.optString("rawLrc").ifBlank { o.optString("lrc") }
            .ifBlank { o.optString("lyric") }
        val translation = o.optString("translation")
            .ifBlank { o.optString("tlyric") }
            .ifBlank { o.optString("translatedLyric") }
            .ifBlank { o.optString("lyricTranslation") }
        return MusicLyric(
            raw = decodeLyric(raw),
            translation = decodeLyric(translation),
        )
    }

    /**
     * 酷我等插件的 rawLrc 是整份 LRC 文件的 base64（解开后带 tp=content
     * 等文件头）；不解码歌词页会显示一串 base64。只在解码结果确实像
     * LRC（带 [mm:ss] 时间戳）时才替换，普通歌词原样返回。
     */
    internal fun decodeLyric(raw: String): String {
        val text = raw.trim()
        if (text.contains('[') || text.length < 20 ||
            !text.matches(Regex("[A-Za-z0-9+/=\\r\\n]+"))) return raw
        val decoded = runCatching {
            String(base64Decode(text), Charsets.UTF_8)
        }.getOrNull() ?: return raw
        if (!decoded.contains(Regex("\\[\\d{1,3}:\\d{2}"))) return raw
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
            "汽水" in source || s == "qs" -> "qs"
            else -> null
        }
    }
}

class MusicRepository(context: Context) {
    private val appContext = context.applicationContext
    val store = MusicStore(appContext)
    val library = MusicLibraryStore(appContext)
    // 仓库活在根导航层、冷启动首帧构造：JS 引擎（含 OkHttpClient）
    // 改为首次真正调音源脚本时才建，不进音乐专区不付费。
    private val engineDelegate = lazy { MusicJsEngine(appContext) }
    private val engine by engineDelegate
    /** 个人 NAS 曲库（Subsonic/Emby）：懒建，不进「我的」不付费。 */
    val nasStore by lazy { NasMusicStore(appContext, library) }
    val nasClient by lazy { NasMusicClient(nasStore) }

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

    /** 最近一次自动换源说明（UI 提示用，空=没换源）。 */
    @Volatile var lastFallbackNotice: String = ""
        private set

    /**
     * 音源检测（10 条）：洛雪测加载+平台声明，MusicFree 测搜索。
     * 结果记健康统计；返回人话结论。
     */
    suspend fun testPlugin(plugin: ImportedPlugin): String {
        return runCatching {
            ensureLoaded(plugin)
            if (plugin.meta.kind == MusicPluginKind.LX_SCRIPT) {
                val caps = engine.refreshLxCaps(plugin.id)
                check(caps.isNotEmpty()) { "脚本未声明支持平台" }
                "可用：支持 ${caps.keys.joinToString("/")}"
            } else {
                check("search" in plugin.meta.capabilities) { "脚本无搜索能力" }
                val json = call(plugin, "search",
                    JSONArray().put("周杰伦").put(1).put("music"))
                val songs = MusicJsonParser.songs(json, plugin.id, plugin.meta.name)
                check(songs.isNotEmpty()) { "搜索无结果" }
                "可用：搜索返回 ${songs.size} 首"
            }
        }.onSuccess { library.recordSourceResult(plugin.id, true) }
            .onFailure {
                library.recordSourceResult(plugin.id, false,
                    it.message ?: "检测失败")
            }
            .getOrElse { "不可用：${it.message ?: "检测失败"}" }
    }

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
                enrichKuwoCovers(KuwoSearch.parse(json))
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

    /**
     * 榜单：先取第一个支持 getTopLists 的 MusicFree 音源（优先序），
     * 没有/全失败时切内置酷我榜单兜底（只有洛雪取链源、甚至还没导入
     * 音源时发现页也有榜可看，不再只报「榜单加载失败」）。
     * 返回的第二值：兜底时是说明文案（UI 当提示条、不是错误），
     * 内置榜单点开走 [sheetSongs] 的 builtin 分支，取链仍走已导入音源。
     */
    suspend fun topLists(): Pair<List<MusicTopGroup>, String> {
        val sources = musicFreePlugins().filter { "getTopLists" in it.meta.capabilities }
        var lastError = ""
        for (plugin in sources) {
            runCatching {
                val json = call(plugin, "getTopLists", JSONArray())
                val groups = MusicJsonParser.topGroups(json, plugin.id, plugin.meta.name)
                if (groups.isNotEmpty()) return (groups + KuwoSearch.builtinTopGroups() + MultiPlatformCharts.groups()) to ""
                lastError = "${plugin.meta.name} 榜单为空"
            }.onFailure { lastError = "${plugin.meta.name}：${it.message ?: "榜单失败"}" }
        }
        val note = when {
            lxPlugins().isNotEmpty() && musicFreePlugins().isEmpty() ->
                "榜单走内置酷我，取链走洛雪音源"
            store.list().isEmpty() ->
                "先看内置酷我榜单；导入洛雪 / MusicFree 音源后即可播放"
            lastError.isNotBlank() -> "榜单音源不可用，已切内置酷我榜单"
            else -> "榜单走内置酷我，取链走已导入音源"
        }
        return (KuwoSearch.builtinTopGroups() + MultiPlatformCharts.groups()) to note
    }

    /** 推荐歌单：getRecommendSheetsByTag(tag,page)，tag 空为全部。 */
    suspend fun recommendSheets(page: Int = 1): Pair<List<MusicPlaylist>, String> {
        val sources = musicFreePlugins()
            .filter { "getRecommendSheetsByTag" in it.meta.capabilities }
        if (sources.isEmpty()) return (KuwoSearch.builtinTopGroups() +
            MultiPlatformCharts.groups()).flatMap { it.items } to
            "推荐走内置多平台榜单"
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

    /** 歌单/榜单详情歌曲。内置酷我榜单直接走 kbangserver 公开接口。 */
    suspend fun sheetSongs(sheet: MusicPlaylist, page: Int = 1): List<MusicSong> {
        if (MultiPlatformCharts.isMultiSheet(sheet)) {
            val json = kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                    MultiPlatformCharts.urlFor(sheet.id))
            }
            val songs = MultiPlatformCharts.parse(sheet.id, json)
            if (songs.isEmpty()) throw IllegalStateException(
                "该平台榜单暂时没拿到歌曲，稍后重试")
            return songs
        }
        if (KuwoSearch.isBuiltinSheet(sheet)) {
            val json = kotlinx.coroutines.withContext(
                kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                    KuwoSearch.bangUrl(sheet.id, page))
            }
            val songs = enrichKuwoCovers(KuwoSearch.parseBang(json))
            if (songs.isEmpty()) throw IllegalStateException(
                "内置榜单暂时没拿到歌曲，稍后重试")
            return songs
        }
        val plugin = pluginById(sheet.pluginId)
            ?: throw IllegalStateException("歌单来源音源已被删除，请重新导入")
        val fn = if (sheet.isTopList) "getTopListDetail" else "getMusicSheetInfo"
        val raw = runCatching { JSONObject(sheet.raw) }.getOrElse {
            JSONObject().put("id", sheet.id).put("title", sheet.title)
        }
        val json = call(plugin, fn, JSONArray().put(raw).put(page))
        return MusicJsonParser.sheetSongs(json, plugin.id, plugin.meta.name)
    }

    /**
     * 取播放直链：原 MusicFree 插件先试（逐档降音质），失败换洛雪源；
     * 洛雪按运行时 inited 能力排序（声明支持该平台的在前），
     * 同档先换源、全部失败再降一档重试。excludeUrls 是播放器已试过
     * 播不出的直链（403/过期），跳过同 URL 逼出下一家/下一档。
     * 尝试总数封顶，避免十几条音源逐个超时把用户晾住。
     */
    suspend fun mediaSource(
        song: MusicSong,
        preferredQuality: String,
        excludeUrls: Set<String> = emptySet(),
        crossPlatformTried: Boolean = false,
    ): MusicMedia {
        // NAS 歌曲现拼 stream 地址直播，不走音源插件/洛雪换源链。
        if (NasRules.isNasSong(song)) return nasClient.streamMedia(song)
        val chain = MusicQuality.downgradeChain(song.qualities, preferredQuality)
        val errors = ArrayList<String>()
        var attempts = 0
        lastFallbackNotice = ""
        // 每源本轮只记一次健康结果（降档重试不重复扣分）。
        val outcomes = LinkedHashMap<String, Pair<Boolean, String>>()
        fun note(plugin: ImportedPlugin, ok: Boolean, error: String = "") {
            if (ok || plugin.id !in outcomes) outcomes[plugin.id] = ok to error
        }
        fun flushOutcomes() = outcomes.forEach { (id, r) ->
            library.recordSourceResult(id, r.first, r.second) }
        pluginById(song.pluginId)?.takeIf { it.enabled && it.meta.kind == MusicPluginKind.MUSICFREE }
            ?.let { plugin ->
                for (quality in chain) {
                    if (attempts >= MAX_MEDIA_ATTEMPTS) break
                    attempts++
                    runCatching {
                        val raw = runCatching { JSONObject(song.raw) }.getOrElse {
                            JSONObject().put("id", song.id).put("title", song.title)
                        }
                        val json = call(plugin, "getMediaSource",
                            JSONArray().put(raw).put(quality))
                        val media = MusicJsonParser.media(json, quality)
                            ?: error("音源未返回播放地址")
                        if (media.url in excludeUrls) error("直链已失效，换源重试")
                        media
                    }.onSuccess {
                            note(plugin, true); flushOutcomes(); return it }
                        .onFailure {
                            note(plugin, false, it.message ?: "取链失败")
                            errors += "${plugin.meta.name}($quality)：${it.message ?: "取链失败"}"
                        }
                }
            }
        val lxSource = MusicJsonParser.lxSourceFor(song.source)
        if (lxSource != null && lxPlugins().isNotEmpty()) {
            // 先加载全部洛雪源抓 inited 能力（异步 inited 的再刷新一次），
            // 加载失败的源记原因但不拖垮其他源。
            val capsById = HashMap<String, Map<String, LxSourceCapability>>()
            val loadable = ArrayList<ImportedPlugin>()
            for (plugin in lxPlugins()) {
                runCatching {
                    ensureLoaded(plugin)
                    capsById[plugin.id] = engine.refreshLxCaps(plugin.id)
                    loadable += plugin
                }.onFailure {
                    note(plugin, false, "加载失败 ${it.message ?: ""}".trim())
                    errors += "${plugin.meta.name}(洛雪)：加载失败 ${it.message ?: ""}".trim()
                }
            }
            val now = System.currentTimeMillis()
            val byHealth = LxProtocol.orderPlugins(loadable, capsById, lxSource, "musicUrl")
                .sortedByDescending {
                    MusicSourceHealthRules.score(library.sourceHealth(it.id), now) }
            // 冷却坏源有替代时跳过；只剩它时仍试（不把用户晾死）。
            val healthy = byHealth.filterNot {
                MusicSourceHealthRules.isCooledDown(library.sourceHealth(it.id), now) }
            // 冷却源排到最后兜底：健康源全失败时仍有机会，不直接跳过。
            val ordered = healthy + byHealth.filterNot { it in healthy }
            for (quality in chain) {
                for (plugin in ordered) {
                    if (attempts >= MAX_MEDIA_ATTEMPTS) break
                    val cap = capsById[plugin.id]?.get(lxSource)
                    val askQuality = LxProtocol.qualityFor(cap, quality)
                    attempts++
                    runCatching {
                        val arg = LxProtocol.requestArg(song, lxSource, "musicUrl", askQuality)
                        val json = engine.call(plugin.id, "request",
                            JSONArray().put(arg).toString(), timeoutMs = 20_000)
                        val media = MusicJsonParser.media(json, askQuality)
                            ?: error("洛雪音源未返回播放地址")
                        if (media.url in excludeUrls) error("直链已失效，换源重试")
                        media
                    }.onSuccess {
                            note(plugin, true)
                            if (errors.isNotEmpty()) lastFallbackNotice =
                                "已自动换源：${plugin.meta.name}"
                            flushOutcomes(); return it }
                        .onFailure {
                            note(plugin, false, it.message ?: "取链失败")
                            errors += "${plugin.meta.name}(洛雪$askQuality)：${it.message ?: "取链失败"}"
                        }
                }
                if (attempts >= MAX_MEDIA_ATTEMPTS) break
            }
            if (ordered.isNotEmpty() && capsById.values.all { it.isNotEmpty() } &&
                capsById.values.none { lxSource in it }) {
                errors += "已导入的洛雪音源都不声明支持 ${lxSource} 平台，可再导入一条支持该平台的音源"
            }
        }
        flushOutcomes()
        // 跨平台兜底（10 条）：原平台全灭时按歌名+歌手在酷我找同首歌，
        // 用酷我条目再走洛雪 kw 取链；只试一次防递归。
        if (!crossPlatformTried && lxSource != "kw" && lxPlugins().isNotEmpty()) {
            val alt = runCatching {
                val q = listOf(song.title, song.artist)
                    .filter { it.isNotBlank() }.joinToString(" ")
                val json = kotlinx.coroutines.withContext(
                    kotlinx.coroutines.Dispatchers.IO) {
                    dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                        KuwoSearch.searchUrl(q, 1))
                }
                fun norm(t: String) = t.lowercase()
                    .replace(Regex("[\\s\\p{Punct}]+"), "")
                KuwoSearch.parse(json).firstOrNull {
                    norm(it.title) == norm(song.title) &&
                        norm(song.title).isNotBlank() &&
                        (song.artist.isBlank() || it.artist.isBlank() ||
                            norm(it.artist).contains(norm(song.artist)) ||
                            norm(song.artist).contains(norm(it.artist)))
                }
            }.getOrNull()
            if (alt != null) {
                val media = runCatching {
                    mediaSource(alt, preferredQuality, excludeUrls,
                        crossPlatformTried = true)
                }.getOrNull()
                if (media != null) {
                    lastFallbackNotice = "原平台取链失败，已跨平台换酷我同首歌播放"
                    return media
                }
            }
        }
        // 原始失败串（block ip/英文异常/逐家刷屏）不给用户看：
        // 人话汇总只留结论+下一步，细节留在 errors 供日志排查。
        throw IllegalStateException(
            if (errors.isEmpty())
                "还没有可用的取链音源，去底栏「我的」页音源管理导入洛雪 / MusicFree 音源"
            else MusicErrorHumanizer.summarize(errors.distinct()))
    }

    /**
     * 酷我歌曲批量补封面（LX kw pic 同款 rid_pic）：搜索/榜单条目
     * 本身无真封面字段，逐首并行查图并回填 cover，列表直接显图；
     * 单首失败保留空封面走占位，不拖垮整表。封顶 40 首防请求风暴。
     */
    suspend fun enrichKuwoCovers(songs: List<MusicSong>): List<MusicSong> {
        val targets = songs.filter {
            it.source == "kw" && it.cover.isBlank() && it.id.isNotBlank()
        }.take(40)
        if (targets.isEmpty()) return songs
        val pics = coroutineScope {
            targets.map { song ->
                async {
                    song.key to runCatching {
                        KuwoSearch.parsePicUrl(
                            kotlinx.coroutines.withContext(
                                kotlinx.coroutines.Dispatchers.IO) {
                                dev.yingzhou.app.plugin.PluginRuntime.httpGet(
                                    KuwoSearch.picUrl(song.id, 240))
                            })
                    }.getOrDefault("")
                }
            }.awaitAll().toMap()
        }
        return songs.map { song ->
            pics[song.key]?.takeIf { it.isNotBlank() }
                ?.let { song.copy(cover = it) } ?: song
        }
    }

    /** 歌词（原文+翻译）：原插件 -> 洛雪 lyric 动作 -> 内置酷我兜底。 */
    suspend fun lyric(song: MusicSong): MusicLyric {
        pluginById(song.pluginId)?.takeIf { it.enabled && it.meta.kind == MusicPluginKind.MUSICFREE }
            ?.let { plugin ->
                runCatching {
                    val raw = runCatching { JSONObject(song.raw) }.getOrElse {
                        JSONObject().put("id", song.id).put("title", song.title)
                    }
                    val json = call(plugin, "getLyric", JSONArray().put(raw))
                    val full = MusicJsonParser.lyricFull(json)
                    if (full.hasTimedLines) return full
                }
            }
        val lxSource = MusicJsonParser.lxSourceFor(song.source)
        if (lxSource != null) {
            val capsById = HashMap<String, Map<String, LxSourceCapability>>()
            val loadable = ArrayList<ImportedPlugin>()
            for (plugin in lxPlugins()) {
                runCatching {
                    ensureLoaded(plugin)
                    capsById[plugin.id] = engine.refreshLxCaps(plugin.id)
                    loadable += plugin
                }
            }
            for (plugin in LxProtocol.orderPlugins(loadable, capsById, lxSource, "lyric")) {
                // 声明了 sources 且明确不含 lyric 动作的直接跳过（实测多数
                // 洛雪源只给 musicUrl，逐个问只会白等超时）。
                val caps = capsById[plugin.id]
                if (!caps.isNullOrEmpty() &&
                    caps[lxSource]?.supports("lyric") != true) continue
                runCatching {
                    val arg = LxProtocol.requestArg(song, lxSource, "lyric")
                    val json = engine.call(plugin.id, "request",
                        JSONArray().put(arg).toString(), timeoutMs = 15_000)
                    // 洛雪返回 {lyric, tlyric}，lyricFull 两种拼写都认。
                    val full = MusicJsonParser.lyricFull(json)
                    if (full.hasTimedLines) return full
                }
            }
        }
        // 跨平台歌词兜底：音源没给歌词时，按平台直查 + 酷我同名匹配。
        lyricCache[song.key]?.let { return it }
        val fallback = runCatching { crossPlatformLyric(song) }
            .getOrDefault(MusicLyric())
        if (!fallback.isBlank) {
            synchronized(lyricCache) {
                lyricCache[song.key] = fallback
                while (lyricCache.size > 100) {
                    lyricCache.remove(lyricCache.keys.first())
                }
            }
        }
        return fallback
    }

    private val lyricCache = LinkedHashMap<String, MusicLyric>()

    /** 跨平台歌词：wy/tx 按 id 直查公开歌词接口；其余按歌名+歌手
     *  在酷我搜同名歌（标题歌手双匹配才认，不贴错歌词）取歌词。 */
    private suspend fun crossPlatformLyric(song: MusicSong): MusicLyric {
        val httpGet: suspend (String) -> String = { url ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.plugin.PluginRuntime.httpGet(url)
            }
        }
        val lxSource = MusicJsonParser.lxSourceFor(song.source)
        if (lxSource == "wy" && song.id.all { it.isDigit() }) {
            val lyric = runCatching {
                MultiPlatformCharts.parseWyLyric(
                    httpGet(MultiPlatformCharts.wyLyricUrl(song.id)))
            }.getOrDefault(MusicLyric())
            if (lyric.hasTimedLines) return lyric
        }
        if (lxSource == "tx" && song.id.isNotBlank()) {
            val lyric = runCatching {
                MultiPlatformCharts.parseQqLyric(
                    httpGet(MultiPlatformCharts.qqLyricUrl(song.id)))
            }.getOrDefault(MusicLyric())
            if (lyric.hasTimedLines) return lyric
        }
        if (lxSource == "kw" && song.id.isNotBlank()) {
            val text = runCatching {
                KuwoSearch.parseLyric(httpGet(KuwoSearch.lyricUrl(song.id)))
            }.getOrDefault("")
            if (text.isNotBlank()) return MusicLyric(raw = text)
        }
        if (song.title.isBlank()) return MusicLyric()
        val query = listOf(song.title, song.artist)
            .filter { it.isNotBlank() }.joinToString(" ")
        val candidates = runCatching {
            KuwoSearch.parse(httpGet(KuwoSearch.searchUrl(query, 1, 10)))
        }.getOrDefault(emptyList())
        val matched = MusicCover.matchKuwoSong(candidates, song.title, song.artist)
            ?: return MusicLyric()
        val text = runCatching {
            KuwoSearch.parseLyric(httpGet(KuwoSearch.lyricUrl(matched.id)))
        }.getOrDefault("")
        return if (text.isNotBlank()) MusicLyric(raw = text) else MusicLyric()
    }

    // 封面候选缓存（进程内）：切回听过的歌不再重复问洛雪/酷我。
    private val coverCache = LinkedHashMap<String, List<String>>()

    /**
     * 封面候选链（真显示兜底）：自带封面/raw 里的 picUrl -> 洛雪 pic
     * 动作 -> 内置酷我（kw 直查 songinfo 图；其他平台按歌名+歌手搜
     * 同名歌专辑图，对不上不贴错图）-> 空（UI 占位）。
     * 自带封面也照样备一条兜底：自带图是死链/防盗链时 UI 加载失败
     * 自动切下一候选，而不是一片空白。已有两条候选就不再多问。
     */
    suspend fun coverCandidates(song: MusicSong): List<String> {
        synchronized(coverCache) { coverCache[song.key]?.let { return it } }
        val out = ArrayList<String>()
        fun add(url: String) {
            val normalized = MusicCover.normalize(url)
            if (normalized.isNotBlank() && normalized !in out) out += normalized
        }
        add(song.cover)
        add(MusicCover.fromRaw(song.raw))
        val lxSource = MusicJsonParser.lxSourceFor(song.source)
        if (lxSource != null && out.size < 3) {
            val capsById = HashMap<String, Map<String, LxSourceCapability>>()
            val loadable = ArrayList<ImportedPlugin>()
            for (plugin in lxPlugins()) {
                runCatching {
                    ensureLoaded(plugin)
                    capsById[plugin.id] = engine.refreshLxCaps(plugin.id)
                    loadable += plugin
                }
            }
            for (plugin in LxProtocol.orderPlugins(loadable, capsById, lxSource, "pic")) {
                // 只问声明支持 pic 的（能力未知也试一家封顶，防逐源超时）。
                val caps = capsById[plugin.id]
                if (!caps.isNullOrEmpty() &&
                    caps[lxSource]?.supports("pic") != true) continue
                val pic = runCatching {
                    val arg = LxProtocol.requestArg(song, lxSource, "pic")
                    val json = engine.call(plugin.id, "request",
                        JSONArray().put(arg).toString(), timeoutMs = 10_000)
                    MusicCover.parsePicResponse(json)
                }.getOrDefault("")
                if (pic.isNotBlank()) { add(pic); break }
                if (caps.isNullOrEmpty()) break
            }
        }
        if (out.size < 3) {
            add(runCatching { kuwoCover(song, lxSource) }.getOrDefault(""))
        }
        val result = out.toList()
        // 空结果不缓存：网络抖动时下次播放还能再问一轮兜底。
        if (result.isNotEmpty()) synchronized(coverCache) {
            coverCache[song.key] = result
            while (coverCache.size > 100) {
                coverCache.remove(coverCache.keys.first())
            }
        }
        return result
    }

    /** UI 确认某候选是死链时从缓存剔除，下次播放不再先试死图。 */
    fun forgetCoverCandidate(songKey: String, url: String) {
        val failed = MusicCover.normalize(url)
        synchronized(coverCache) {
            val cached = coverCache[songKey] ?: return
            val remaining = cached.filterNot { it == failed }
            if (remaining.isEmpty()) coverCache.remove(songKey)
            else coverCache[songKey] = remaining
        }
    }

    /** 内置酷我封面：kw 按 id 查 songinfo 图，其他平台搜同名歌匹配。 */
    private suspend fun kuwoCover(song: MusicSong, lxSource: String?): String {
        val httpGet: suspend (String) -> String = { url ->
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                dev.yingzhou.app.plugin.PluginRuntime.httpGet(url)
            }
        }
        if (lxSource == "kw" && song.id.isNotBlank()) {
            // LX kw pic 同款 rid_pic 首选；失败再 songinfo/同名搜索。
            val pic = runCatching {
                KuwoSearch.parsePicUrl(httpGet(KuwoSearch.picUrl(song.id)))
            }.getOrDefault("")
            if (pic.isNotBlank()) return pic
            val infoPic = runCatching { MusicCover.kuwoSongInfoPic(
                httpGet(KuwoSearch.lyricUrl(song.id))) }.getOrDefault("")
            if (infoPic.isNotBlank()) return infoPic
        }
        if (song.title.isBlank()) return ""
        val query = listOf(song.title, song.artist)
            .filter { it.isNotBlank() }.joinToString(" ")
        val songs = KuwoSearch.parse(httpGet(KuwoSearch.searchUrl(query, 1, 10)))
        val matched = MusicCover.matchKuwoSong(songs, song.title, song.artist)
            ?: return ""
        if (matched.cover.isNotBlank()) return matched.cover
        return runCatching {
            KuwoSearch.parsePicUrl(httpGet(KuwoSearch.picUrl(matched.id)))
        }.getOrDefault("")
    }

    fun noSourceHint(): String = when {
        store.list().isEmpty() ->
            "还没有音源：在底栏「我的」页音源管理导入洛雪 / MusicFree 音源脚本后即可搜索播放"
        musicFreePlugins().isEmpty() && lxPlugins().isNotEmpty() ->
            "当前只有洛雪音源：搜索与榜单走内置酷我，取链走洛雪"
        else -> "已导入的音源都被禁用，请在底栏「我的」页音源管理启用"
    }

    fun destroy() {
        if (engineDelegate.isInitialized()) engine.destroy()
    }

    private companion object {
        /** 单首歌取链尝试上限（换源+降档合计），防逐源超时晾住用户。 */
        const val MAX_MEDIA_ATTEMPTS = 10
    }
}
