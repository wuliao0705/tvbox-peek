package dev.yingzhou.app.music
import dev.yingzhou.app.data.getStringSafe

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

// 作者：无聊
// 个人 NAS 曲库直连（最小可用，纯客户端）：
// - Navidrome / OpenSubsonic：ping / getAlbumList2 / getAlbum /
//   search3 / stream / getCoverArt，token+salt 鉴权（密码不明文上网）。
// - Emby：Users/AuthenticateByName / Users/{id}/Items /
//   Audio/{id}/stream，AccessToken 鉴权，401 时用存的密码重登一次。
// - 飞牛 fnOS：无公开音乐 API，不做（UI 明示）；装了 Navidrome/Emby
//   的飞牛机器用上面两种协议连。
// 密码只经 MusicLibraryStore 的 KeyStore AES-GCM 加密存本机，
// 服务器清单（地址/账号/类型）明文存本机 prefs；播放走现有
// MusicPlayer，取链在 MusicRepository.mediaSource 的 NAS 分支现拼
// stream 地址，收藏/历史里只存 serverId+itemId，不存密码。
// NAS 多在局域网（私网 IP/http），不能走 PluginRuntime.httpGet
// （它拒私网地址），这里用独立 OkHttp（无 DoH、无网盘 Cookie 桥，
// .local 主机名走系统解析）。

enum class NasKind { SUBSONIC, EMBY }

data class NasServer(
    val id: String,
    val name: String,
    val kind: NasKind,
    /** 归一后地址，无尾斜杠，如 http://192.168.1.10:4533 */
    val baseUrl: String,
    val username: String,
)

data class NasAlbum(
    val id: String,
    val title: String,
    val artist: String = "",
    val cover: String = "",
    val songCount: Int = 0,
    val year: Int = 0,
)

object NasRules {
    const val PLUGIN_PREFIX = "nas:"

    fun pluginId(serverId: String): String = PLUGIN_PREFIX + serverId
    fun isNasSong(song: MusicSong): Boolean =
        song.pluginId.startsWith(PLUGIN_PREFIX)

    /**
     * 地址归一：无 scheme 补 http://（局域网 NAS 常见），去尾斜杠与
     * 路径尾部的 /web 等 Emby 网页路径不猜、原样保留用户填的。
     * 无主机名返回 null。
     */
    fun normalizeBaseUrl(input: String): String? {
        var text = input.trim()
        if (text.isBlank() || text.any { it.isWhitespace() }) return null
        // 先判 scheme 再去尾斜杠：否则 "http://" 会被削成 "http:"，
        // 补 scheme 后主机名误成 "http"。带 scheme 必须有主机名。
        if (!text.startsWith("http://", true) &&
            !text.startsWith("https://", true)) text = "http://$text"
        text = text.trimEnd('/')
        val uri = runCatching { java.net.URI(text) }.getOrNull() ?: return null
        if (uri.host.isNullOrBlank()) return null
        // query/fragment 不是服务器地址的一部分，丢弃防拼 URL 时串位。
        val path = uri.rawPath.orEmpty().trimEnd('/')
        val port = if (uri.port > 0) ":${uri.port}" else ""
        return "${uri.scheme.lowercase()}://${uri.host}$port$path"
    }

    fun md5Hex(text: String): String =
        MessageDigest.getInstance("MD5")
            .digest(text.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }

    private fun enc(value: String): String =
        URLEncoder.encode(value, "UTF-8").replace("+", "%20")

    /** Subsonic REST 地址：u + t=md5(密码+salt) + s=salt，f=json。 */
    fun subsonicUrl(server: NasServer, password: String, endpoint: String,
                    extra: List<Pair<String, String>> = emptyList(),
                    salt: String): String {
        val params = listOf(
            "u" to server.username,
            "t" to md5Hex(password + salt),
            "s" to salt,
            "v" to "1.16.1",
            "c" to "yingzhou",
            "f" to "json",
        ) + extra
        return server.baseUrl + "/rest/" + endpoint + "?" +
            params.joinToString("&") { (k, v) -> "$k=${enc(v)}" }
    }

    fun subsonicCoverUrl(server: NasServer, password: String,
                         coverArtId: String, salt: String): String =
        if (coverArtId.isBlank()) "" else subsonicUrl(
            server, password, "getCoverArt",
            listOf("id" to coverArtId, "size" to "300"), salt)

    fun embyStreamUrl(server: NasServer, token: String, itemId: String): String =
        "${server.baseUrl}/Audio/${enc(itemId)}/stream" +
            "?static=true&api_key=${enc(token)}"

    fun embyCoverUrl(server: NasServer, token: String, itemId: String): String =
        if (itemId.isBlank()) "" else
            "${server.baseUrl}/Items/${enc(itemId)}/Images/Primary" +
                "?maxWidth=300&api_key=${enc(token)}"

    /** 歌曲 raw：只存定位信息，绝不存密码/token。 */
    fun songRaw(server: NasServer, itemId: String): String = JSONObject()
        .put("nasKind", server.kind.name)
        .put("serverId", server.id)
        .put("itemId", itemId).toString()

    /** raw -> (serverId, itemId)，解析不出返回 null。 */
    fun parseSongRaw(raw: String): Pair<String, String>? {
        val o = runCatching { JSONObject(raw) }.getOrNull() ?: return null
        val serverId = o.optString("serverId")
        val itemId = o.optString("itemId")
        return if (serverId.isBlank() || itemId.isBlank()) null
        else serverId to itemId
    }

    fun toSong(server: NasServer, itemId: String, title: String,
               artist: String, album: String, cover: String,
               durationSec: Int): MusicSong = MusicSong(
        id = itemId, title = title, artist = artist, album = album,
        cover = cover, durationSec = durationSec,
        source = "NAS · ${server.name}",
        pluginId = pluginId(server.id),
        raw = songRaw(server, itemId),
    )
}

/** Subsonic/Emby 返回 JSON -> 模型（纯逻辑可单测）。 */
object NasParse {

    /** Subsonic 错误文案；成功返回 null。非 JSON 也算错误。 */
    fun subsonicError(json: String): String? {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return "服务器返回的不是 Subsonic 数据，检查地址与端口"
        val resp = root.optJSONObject("subsonic-response")
            ?: return "服务器返回的不是 Subsonic 数据，检查地址与端口"
        if (resp.optString("status") == "ok") return null
        val err = resp.optJSONObject("error")
        val code = err?.optInt("code", 0) ?: 0
        val message = err?.optString("message").orEmpty()
        return when (code) {
            40 -> "账号或密码不对（Subsonic 鉴权失败）"
            50 -> "该账号没有访问权限"
            else -> message.ifBlank { "Subsonic 请求失败（code=$code）" }
        }
    }

    private fun subsonicRoot(json: String): JSONObject? =
        runCatching { JSONObject(json) }.getOrNull()
            ?.optJSONObject("subsonic-response")

    fun subsonicAlbums(json: String, coverUrl: (String) -> String): List<NasAlbum> {
        val list = subsonicRoot(json)?.optJSONObject("albumList2")
            ?.optJSONArray("album") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.opt("id")?.toString().orEmpty()
            val title = o.optString("name").ifBlank { o.optString("title") }
            if (id.isBlank() || title.isBlank()) null else NasAlbum(
                id = id, title = title,
                artist = o.optString("artist"),
                cover = coverUrl(o.optString("coverArt").ifBlank { id }),
                songCount = o.optInt("songCount", 0),
                year = o.optInt("year", 0),
            )
        }
    }

    /** getAlbum 的 album.song[] 与 search3 的 searchResult3.song[] 同构。 */
    fun subsonicSongs(json: String, server: NasServer,
                      coverUrl: (String) -> String): List<MusicSong> {
        val root = subsonicRoot(json) ?: return emptyList()
        val list = root.optJSONObject("album")?.optJSONArray("song")
            ?: root.optJSONObject("searchResult3")?.optJSONArray("song")
            ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.opt("id")?.toString().orEmpty()
            val title = o.optString("title").ifBlank { o.optString("name") }
            if (id.isBlank() || title.isBlank()) null else NasRules.toSong(
                server, id, title,
                artist = o.optString("artist"),
                album = o.optString("album"),
                cover = coverUrl(o.optString("coverArt")),
                durationSec = o.optInt("duration", 0),
            )
        }
    }

    /** Emby AuthenticateByName -> (AccessToken, User.Id)。 */
    fun embyAuth(json: String): Pair<String, String>? {
        val o = runCatching { JSONObject(json) }.getOrNull() ?: return null
        val token = o.optString("AccessToken")
        val userId = o.optJSONObject("User")?.optString("Id").orEmpty()
        return if (token.isBlank() || userId.isBlank()) null else token to userId
    }

    private fun embyItems(json: String): JSONArray =
        runCatching { JSONObject(json) }.getOrNull()
            ?.optJSONArray("Items") ?: JSONArray()

    fun embyAlbums(json: String, coverUrl: (String) -> String): List<NasAlbum> {
        val list = embyItems(json)
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("Id"); val title = o.optString("Name")
            if (id.isBlank() || title.isBlank()) null else NasAlbum(
                id = id, title = title,
                artist = o.optString("AlbumArtist").ifBlank {
                    o.optJSONArray("Artists")?.optString(0).orEmpty() },
                cover = if (o.optJSONObject("ImageTags")
                        ?.has("Primary") == true) coverUrl(id) else "",
                songCount = o.optInt("ChildCount", 0),
                year = o.optInt("ProductionYear", 0),
            )
        }
    }

    fun embySongs(json: String, server: NasServer,
                  coverUrl: (String) -> String): List<MusicSong> {
        val list = embyItems(json)
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("Id"); val title = o.optString("Name")
            if (id.isBlank() || title.isBlank()) null else NasRules.toSong(
                server, id, title,
                artist = o.optJSONArray("Artists")?.let { arr ->
                    (0 until arr.length()).map { arr.optString(it) }
                        .filter { it.isNotBlank() }.joinToString(" / ")
                }.orEmpty().ifBlank { o.optString("AlbumArtist") },
                album = o.optString("Album"),
                // 歌曲无图时用专辑图（AlbumId），都没有留空走占位。
                cover = when {
                    o.optJSONObject("ImageTags")?.has("Primary") == true ->
                        coverUrl(id)
                    o.optString("AlbumId").isNotBlank() ->
                        coverUrl(o.optString("AlbumId"))
                    else -> ""
                },
                // RunTimeTicks 为 100ns 单位。
                durationSec = (o.optLong("RunTimeTicks", 0L) / 10_000_000L)
                    .toInt(),
            )
        }
    }
}

/**
 * NAS 服务器清单存储：地址/账号明文 prefs；密码与 Emby 会话
 * （token/userId）走 MusicLibraryStore 加密变量（KeyStore AES-GCM），
 * key 为 nas:<serverId>，删服务器连带清掉。
 */
class NasMusicStore(context: Context, private val library: MusicLibraryStore) {
    private val prefs = context.applicationContext
        .getSharedPreferences("music_nas_v1", Context.MODE_PRIVATE)

    @Synchronized fun servers(): List<NasServer> {
        val arr = runCatching {
            // 类型损坏时裸 getString 抛 ClassCast 会拖垮 NAS 列表，安全读回退空表。
            JSONArray(prefs.getStringSafe(KEY_SERVERS, "[]"))
        }.getOrDefault(JSONArray())
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optString("id"); val baseUrl = o.optString("baseUrl")
            if (id.isBlank() || baseUrl.isBlank()) null else NasServer(
                id = id,
                name = o.optString("name").ifBlank { baseUrl },
                kind = runCatching {
                    NasKind.valueOf(o.optString("kind"))
                }.getOrDefault(NasKind.SUBSONIC),
                baseUrl = baseUrl,
                username = o.optString("username"),
            )
        }
    }

    @Synchronized fun save(server: NasServer, password: String) {
        val next = servers().filterNot { it.id == server.id } + server
        val arr = JSONArray()
        next.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name)
                .put("kind", s.kind.name).put("baseUrl", s.baseUrl)
                .put("username", s.username))
        }
        prefs.edit().putString(KEY_SERVERS, arr.toString()).apply()
        val vars = library.userVariables(NasRules.pluginId(server.id))
            .toMutableMap()
        vars[VAR_PASSWORD] = password
        // 改地址/账号后旧 Emby 会话作废，下次用新密码重登。
        vars.remove(VAR_TOKEN); vars.remove(VAR_USER_ID)
        library.setUserVariables(NasRules.pluginId(server.id), vars)
    }

    @Synchronized fun remove(serverId: String) {
        val next = servers().filterNot { it.id == serverId }
        val arr = JSONArray()
        next.forEach { s ->
            arr.put(JSONObject().put("id", s.id).put("name", s.name)
                .put("kind", s.kind.name).put("baseUrl", s.baseUrl)
                .put("username", s.username))
        }
        prefs.edit().putString(KEY_SERVERS, arr.toString()).apply()
        library.setUserVariables(NasRules.pluginId(serverId), emptyMap())
    }

    fun serverById(id: String): NasServer? = servers().firstOrNull { it.id == id }

    fun password(serverId: String): String =
        library.userVariables(NasRules.pluginId(serverId))[VAR_PASSWORD].orEmpty()

    fun embySession(serverId: String): Pair<String, String>? {
        val vars = library.userVariables(NasRules.pluginId(serverId))
        val token = vars[VAR_TOKEN].orEmpty()
        val userId = vars[VAR_USER_ID].orEmpty()
        return if (token.isBlank() || userId.isBlank()) null else token to userId
    }

    fun saveEmbySession(serverId: String, token: String, userId: String) {
        val vars = library.userVariables(NasRules.pluginId(serverId))
            .toMutableMap()
        vars[VAR_TOKEN] = token; vars[VAR_USER_ID] = userId
        library.setUserVariables(NasRules.pluginId(serverId), vars)
    }

    private companion object {
        const val KEY_SERVERS = "servers"
        const val VAR_PASSWORD = "password"
        const val VAR_TOKEN = "embyToken"
        const val VAR_USER_ID = "embyUserId"
    }
}

/** NAS 纯客户端：浏览/搜索/取 stream 地址。失败抛人话 IllegalStateException。 */
class NasMusicClient(private val store: NasMusicStore) {

    // 独立 client：局域网地址不能走 DoH/网盘桥（见文件头）。
    private val http by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .followRedirects(true)
            .build()
    }

    private fun salt(): String =
        (1..12).map { "abcdefghijklmnopqrstuvwxyz0123456789".random() }
            .joinToString("")

    private suspend fun get(url: String,
                            headers: Map<String, String> = emptyMap()): String =
        withContext(Dispatchers.IO) {
            val builder = Request.Builder().url(url)
                .header("User-Agent", "Yingzhou Music")
            headers.forEach { (k, v) -> builder.header(k, v) }
            try {
                http.newCall(builder.build()).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw IllegalStateException("账号或密码不对，检查后重试")
                        !response.isSuccessful -> throw IllegalStateException(
                            "NAS 返回 HTTP ${response.code}，检查地址与服务状态")
                        else -> body
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: IllegalStateException) { throw e }
            catch (e: Exception) {
                throw IllegalStateException(
                    "连不上 NAS：确认手机与 NAS 在同一局域网、地址端口正确" +
                        "（${e.javaClass.simpleName}）")
            }
        }

    private suspend fun postJson(url: String, json: String): String =
        withContext(Dispatchers.IO) {
            val request = Request.Builder().url(url)
                .header("User-Agent", "Yingzhou Music")
                .header("X-Emby-Authorization",
                    "MediaBrowser Client=\"Yingzhou\", Device=\"Android\", " +
                        "DeviceId=\"yingzhou-music\", Version=\"1.0\"")
                .post(json.toRequestBody("application/json".toMediaType()))
                .build()
            try {
                http.newCall(request).execute().use { response ->
                    val body = response.body?.string().orEmpty()
                    when {
                        response.code == 401 || response.code == 403 ->
                            throw IllegalStateException("账号或密码不对，检查后重试")
                        !response.isSuccessful -> throw IllegalStateException(
                            "NAS 返回 HTTP ${response.code}，检查地址与服务状态")
                        else -> body
                    }
                }
            } catch (e: CancellationException) { throw e }
            catch (e: IllegalStateException) { throw e }
            catch (e: Exception) {
                throw IllegalStateException(
                    "连不上 NAS：确认手机与 NAS 在同一局域网、地址端口正确" +
                        "（${e.javaClass.simpleName}）")
            }
        }

    /** 添加服务器时先验通再保存：Subsonic ping / Emby 登录。 */
    suspend fun test(server: NasServer, password: String): String =
        when (server.kind) {
            NasKind.SUBSONIC -> {
                val json = get(NasRules.subsonicUrl(
                    server, password, "ping", salt = salt()))
                NasParse.subsonicError(json)?.let {
                    throw IllegalStateException(it) }
                "已连通 Navidrome / Subsonic"
            }
            NasKind.EMBY -> {
                embyLogin(server, password)
                "已连通 Emby"
            }
        }

    private suspend fun embyLogin(server: NasServer,
                                  password: String): Pair<String, String> {
        val body = JSONObject().put("Username", server.username)
            .put("Pw", password).toString()
        val json = postJson("${server.baseUrl}/Users/AuthenticateByName", body)
        val session = NasParse.embyAuth(json)
            ?: throw IllegalStateException("Emby 登录返回异常，检查地址是否为 Emby 服务")
        store.saveEmbySession(server.id, session.first, session.second)
        return session
    }

    /** 有存的会话先用，401/403 时用存的密码重登一次再重试。 */
    private suspend fun <T> withEmby(server: NasServer,
                                     block: suspend (String, String) -> T): T {
        val session = store.embySession(server.id)
            ?: embyLogin(server, store.password(server.id))
        return try {
            block(session.first, session.second)
        } catch (e: IllegalStateException) {
            if (e.message?.contains("账号或密码") != true) throw e
            val fresh = embyLogin(server, store.password(server.id))
            block(fresh.first, fresh.second)
        }
    }

    suspend fun albums(server: NasServer): List<NasAlbum> =
        when (server.kind) {
            NasKind.SUBSONIC -> {
                val password = store.password(server.id)
                val json = get(NasRules.subsonicUrl(
                    server, password, "getAlbumList2",
                    listOf("type" to "newest", "size" to "100"), salt()))
                NasParse.subsonicError(json)?.let {
                    throw IllegalStateException(it) }
                NasParse.subsonicAlbums(json) { coverId ->
                    NasRules.subsonicCoverUrl(server, password, coverId, salt())
                }
            }
            NasKind.EMBY -> withEmby(server) { token, userId ->
                val url = "${server.baseUrl}/Users/$userId/Items" +
                    "?IncludeItemTypes=MusicAlbum&Recursive=true" +
                    "&SortBy=DateCreated&SortOrder=Descending&Limit=100" +
                    "&Fields=ChildCount,ProductionYear"
                val json = get(url, mapOf("X-Emby-Token" to token))
                NasParse.embyAlbums(json) { itemId ->
                    NasRules.embyCoverUrl(server, token, itemId)
                }
            }
        }

    suspend fun albumSongs(server: NasServer, albumId: String): List<MusicSong> =
        when (server.kind) {
            NasKind.SUBSONIC -> {
                val password = store.password(server.id)
                val json = get(NasRules.subsonicUrl(
                    server, password, "getAlbum",
                    listOf("id" to albumId), salt()))
                NasParse.subsonicError(json)?.let {
                    throw IllegalStateException(it) }
                NasParse.subsonicSongs(json, server) { coverId ->
                    NasRules.subsonicCoverUrl(server, password, coverId, salt())
                }
            }
            NasKind.EMBY -> withEmby(server) { token, userId ->
                val url = "${server.baseUrl}/Users/$userId/Items" +
                    "?ParentId=${URLEncoder.encode(albumId, "UTF-8")}" +
                    "&IncludeItemTypes=Audio&SortBy=ParentIndexNumber,IndexNumber" +
                    "&Fields=Artists,Album,AlbumId"
                val json = get(url, mapOf("X-Emby-Token" to token))
                NasParse.embySongs(json, server) { itemId ->
                    NasRules.embyCoverUrl(server, token, itemId)
                }
            }
        }

    suspend fun search(server: NasServer, query: String): List<MusicSong> {
        val q = query.trim()
        if (q.isBlank()) return emptyList()
        return when (server.kind) {
            NasKind.SUBSONIC -> {
                val password = store.password(server.id)
                val json = get(NasRules.subsonicUrl(
                    server, password, "search3",
                    listOf("query" to q, "songCount" to "50",
                        "albumCount" to "0", "artistCount" to "0"), salt()))
                NasParse.subsonicError(json)?.let {
                    throw IllegalStateException(it) }
                NasParse.subsonicSongs(json, server) { coverId ->
                    NasRules.subsonicCoverUrl(server, password, coverId, salt())
                }
            }
            NasKind.EMBY -> withEmby(server) { token, userId ->
                val url = "${server.baseUrl}/Users/$userId/Items" +
                    "?SearchTerm=${URLEncoder.encode(q, "UTF-8")}" +
                    "&IncludeItemTypes=Audio&Recursive=true&Limit=50" +
                    "&Fields=Artists,Album,AlbumId"
                val json = get(url, mapOf("X-Emby-Token" to token))
                NasParse.embySongs(json, server) { itemId ->
                    NasRules.embyCoverUrl(server, token, itemId)
                }
            }
        }
    }

    /**
     * 取播放地址（同步拼 URL，不发请求）：Subsonic stream 带
     * token+salt；Emby stream 带存的 AccessToken（无会话时抛错，
     * 让用户先打开 NAS 页登录一次，不在播放线程里做登录请求）。
     */
    fun streamMedia(song: MusicSong): MusicMedia {
        val (serverId, itemId) = NasRules.parseSongRaw(song.raw)
            ?: throw IllegalStateException("这首 NAS 歌曲定位信息已失效，请从 NAS 曲库重新打开")
        val server = store.serverById(serverId)
            ?: throw IllegalStateException("这首歌的 NAS 服务器已被删除，请重新添加")
        val url = when (server.kind) {
            NasKind.SUBSONIC -> NasRules.subsonicUrl(
                server, store.password(server.id), "stream",
                listOf("id" to itemId), salt())
            NasKind.EMBY -> {
                val token = store.embySession(server.id)?.first
                    ?: throw IllegalStateException(
                        "Emby 登录已失效，去「我的」NAS 曲库打开一次重新登录")
                NasRules.embyStreamUrl(server, token, itemId)
            }
        }
        return MusicMedia(url, quality = "NAS 原文件")
    }
}
