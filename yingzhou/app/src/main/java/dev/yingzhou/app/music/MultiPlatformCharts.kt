package dev.yingzhou.app.music

import org.json.JSONObject
import java.net.URLEncoder

// 作者：无聊
// 多平台公开榜单（QQ/网易云/酷狗，2026-12-18 实测公开接口可用）：
// 只取公开曲目信息（歌名/歌手/时长/封面），取链仍走用户导入音源，
// 不绕付费。时长统一秒并做合理性过滤，拿不到不显示假时长。
object MultiPlatformCharts {
    const val PLUGIN_ID = "builtin-multi"

    data class Chart(val key: String, val title: String, val platform: String)

    val CHARTS: List<Chart> = listOf(
        Chart("qq:26", "QQ热歌榜", "QQ音乐"),
        Chart("qq:27", "QQ新歌榜", "QQ音乐"),
        Chart("qq:4", "QQ流行指数榜", "QQ音乐"),
        Chart("qq:28", "QQ网络歌曲榜", "QQ音乐"),
        Chart("wy:19723756", "网易云飙升榜", "网易云"),
        Chart("wy:3778678", "网易云热歌榜", "网易云"),
        Chart("wy:3779629", "网易云新歌榜", "网易云"),
        Chart("wy:2884035", "网易云原创榜", "网易云"),
        Chart("kg:8888", "酷狗TOP500", "酷狗"),
        Chart("kg:6666", "酷狗飙升榜", "酷狗"),
        Chart("kg:23784", "酷狗网络热歌榜", "酷狗"),
    )

    fun groups(): List<MusicTopGroup> =
        CHARTS.groupBy { it.platform }.map { (platform, charts) ->
            MusicTopGroup(
                "$platform 榜单",
                charts.map { c ->
                    MusicPlaylist(
                        id = c.key, title = c.title,
                        source = "$platform · 内置", pluginId = PLUGIN_ID,
                        isTopList = true,
                        description = "内置多平台榜单，取链走已导入音源",
                    )
                },
            )
        }

    fun isMultiSheet(sheet: MusicPlaylist): Boolean = sheet.pluginId == PLUGIN_ID

    fun urlFor(key: String): String {
        val (platform, id) = key.split(":", limit = 2)
        return when (platform) {
            "qq" -> "https://c.y.qq.com/v8/fcg-bin/fcg_v8_toplist_cp.fcg" +
                "?tpl=3&page=detail&type=top&topid=$id&format=json" +
                "&platform=yqq.json&needNewCode=0"
            "wy" -> "https://music.163.com/api/playlist/detail?id=$id"
            else -> "http://mobilecdnbj.kugou.com/api/v3/rank/song" +
                "?version=9108&ranktype=1&plat=0&pagesize=100&area_code=1" +
                "&page=1&rankid=$id&with_res_tag=1"
        }
    }

    fun parse(key: String, json: String): List<MusicSong> {
        val platform = key.substringBefore(":")
        val clean = json.replace("<!--KG_TAG_RES_START-->", "")
            .replace("<!--KG_TAG_RES_END-->", "").trim()
        val root = runCatching { JSONObject(clean) }.getOrNull()
            ?: return emptyList()
        return when (platform) {
            "qq" -> parseQq(root)
            "wy" -> parseWy(root)
            else -> parseKg(root)
        }
    }

    private fun parseQq(root: JSONObject): List<MusicSong> {
        val list = root.optJSONArray("songlist") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val d = list.optJSONObject(i)?.optJSONObject("data")
                ?: return@mapNotNull null
            val mid = d.optString("songmid").trim()
            val title = d.optString("songname").trim()
            if (mid.isBlank() || title.isBlank()) return@mapNotNull null
            val singers = d.optJSONArray("singer")
            val artist = if (singers != null) {
                (0 until singers.length()).mapNotNull {
                    singers.optJSONObject(it)?.optString("name")?.trim()
                        ?.takeIf { s -> s.isNotBlank() }
                }.joinToString(" / ")
            } else ""
            val albumMid = d.optString("albummid").trim()
            MusicSong(
                id = mid, title = title, artist = artist,
                album = d.optString("albumname").trim(),
                cover = if (albumMid.isNotBlank())
                    "https://y.gtimg.cn/music/photo_new/T002R300x300M000$albumMid.jpg"
                else "",
                durationSec = KuwoSearch.saneDuration(d.optInt("interval", 0)),
                source = "tx",
                qualities = listOf("128k", "320k", "flac"),
                pluginId = PLUGIN_ID, raw = d.toString(),
            )
        }
    }

    private fun parseWy(root: JSONObject): List<MusicSong> {
        val tracks = root.optJSONObject("result")?.optJSONArray("tracks")
            ?: return emptyList()
        return (0 until tracks.length()).mapNotNull { i ->
            val o = tracks.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("id", 0L)
            val title = o.optString("name").trim()
            if (id <= 0 || title.isBlank()) return@mapNotNull null
            val artists = o.optJSONArray("artists")
            val artist = if (artists != null) {
                (0 until artists.length()).mapNotNull {
                    artists.optJSONObject(it)?.optString("name")?.trim()
                        ?.takeIf { s -> s.isNotBlank() }
                }.joinToString(" / ")
            } else ""
            val album = o.optJSONObject("album")
            MusicSong(
                id = id.toString(), title = title, artist = artist,
                album = album?.optString("name")?.trim().orEmpty(),
                cover = album?.optString("picUrl")?.trim().orEmpty()
                    .replace("http://", "https://"),
                // 网易云 duration 为毫秒
                durationSec = KuwoSearch.saneDuration(
                    (o.optLong("duration", 0L) / 1000).toInt()),
                source = "wy",
                qualities = listOf("128k", "320k", "flac"),
                pluginId = PLUGIN_ID, raw = o.toString(),
            )
        }
    }

    private fun parseKg(root: JSONObject): List<MusicSong> {
        val info = root.optJSONObject("data")?.optJSONArray("info")
            ?: return emptyList()
        return (0 until info.length()).mapNotNull { i ->
            val o = info.optJSONObject(i) ?: return@mapNotNull null
            val hash = o.optString("hash").trim()
            val title = o.optString("songname").trim()
            if (hash.isBlank() || title.isBlank()) return@mapNotNull null
            val authors = o.optJSONArray("authors")
            val artist = if (authors != null && authors.length() > 0) {
                (0 until authors.length()).mapNotNull {
                    authors.optJSONObject(it)?.optString("author_name")
                        ?.trim()?.takeIf { s -> s.isNotBlank() }
                }.joinToString(" / ")
            } else o.optString("filename").substringBefore(" - ").trim()
            MusicSong(
                id = hash, title = title, artist = artist,
                album = o.optString("album_name").trim(),
                cover = "",
                durationSec = KuwoSearch.saneDuration(
                    o.optInt("duration", 0).takeIf { it > 0 }
                        ?: o.optInt("duration_high", 0)),
                source = "kg",
                qualities = listOf("128k", "320k", "flac"),
                pluginId = PLUGIN_ID, raw = o.toString(),
            )
        }
    }

    // ---- 跨平台歌词兜底接口（公开，实测） ----

    fun wyLyricUrl(id: String): String =
        "https://music.163.com/api/song/lyric?id=" +
            URLEncoder.encode(id.trim(), "UTF-8") + "&lv=-1&kv=-1&tv=-1"

    fun parseWyLyric(json: String): MusicLyric {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return MusicLyric()
        val raw = root.optJSONObject("lrc")?.optString("lyric").orEmpty()
        val trans = root.optJSONObject("tlyric")?.optString("lyric").orEmpty()
        return MusicLyric(raw = raw, translation = trans)
    }

    fun qqLyricUrl(songmid: String): String =
        "https://c.y.qq.com/lyric/fcgi-bin/fcg_query_lyric_new.fcg?songmid=" +
            URLEncoder.encode(songmid.trim(), "UTF-8") +
            "&g_tk=5381&format=json&inCharset=utf8&outCharset=utf-8" +
            "&platform=yqq.json&needNewCode=0"

    fun parseQqLyric(json: String): MusicLyric {
        val root = runCatching { JSONObject(json) }.getOrNull()
            ?: return MusicLyric()
        fun decode(s: String): String = runCatching {
            String(android.util.Base64.decode(s, android.util.Base64.DEFAULT),
                Charsets.UTF_8)
        }.getOrDefault("")
        val raw = decode(root.optString("lyric"))
        val trans = decode(root.optString("trans"))
        return MusicLyric(
            raw = if (raw.contains("[")) raw else "",
            translation = if (trans.contains("[")) trans else "",
        )
    }
}
