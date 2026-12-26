package dev.yingzhou.app.music

import org.json.JSONObject
import java.net.URLEncoder

// 作者：无聊
// 内置酷我公开搜索 + 榜单（洛雪 musicSdk 同款公开接口）：
// 洛雪脚本只负责取链、无搜索无榜单，只导入洛雪时靠这里搜歌/看榜单，
// 再走洛雪 request 播放。只取公开曲目信息，不取链、不绕付费；
// 取链仍由用户导入的音源决定。

object KuwoSearch {
    const val PLUGIN_ID = "builtin-kw"

    fun searchUrl(query: String, page: Int = 1, pageSize: Int = 30): String {
        val all = URLEncoder.encode(query.trim(), "UTF-8")
        val pn = (page - 1).coerceAtLeast(0)
        return "https://search.kuwo.cn/r.s?client=kt&all=$all&pn=$pn&rn=$pageSize" +
            "&uid=794762570&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1&newver=1" +
            "&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1" +
            "&mobi=1&issubtitle=1"
    }

    /** abslist -> MusicSong(source=kw)。MUSICRID 形如 MUSIC_228908，songmid 取数字段。 */
    fun parse(json: String): List<MusicSong> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("abslist") ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val rid = o.optString("MUSICRID").substringAfter("MUSIC_").trim()
            val title = o.optString("NAME").trim()
            if (rid.isBlank() || title.isBlank()) return@mapNotNull null
            val minfo = o.optString("MINFO")
            val qualities = buildList {
                if ("bitrate:128" in minfo) add("128k")
                if ("bitrate:320" in minfo) add("320k")
                if ("format:flac" in minfo) add("flac")
            }
            MusicSong(
                id = rid,
                title = title,
                artist = o.optString("ARTIST").trim(),
                album = o.optString("ALBUM").trim(),
                // MVPIC 是 MV 截图相对路径，拼 albumcover 实测 404，
                // 不能当封面（真机搜索列表一片占位图根因）。封面走
                // LX kw pic 同款 rid_pic 接口由仓储层批量补齐。
                cover = "",
                durationSec = saneDuration(o.optString("DURATION").toIntOrNull() ?: 0),
                source = "kw",
                qualities = qualities,
                pluginId = PLUGIN_ID,
                raw = o.toString(),
            )
        }
    }

    // ---- 内置榜单（发现页兜底：只有洛雪取链源时也不再只报错） ----

    /** 精选酷我官方榜：id 为 kbangserver 的 bang id（洛雪 musicSdk 同款）。 */
    val BANG_CHARTS: List<Pair<String, String>> = listOf(
        "93" to "酷我飙升榜",
        "16" to "酷我热歌榜",
        "17" to "酷我新歌榜",
        "145" to "酷我畅销榜",
        "153" to "酷我网红新歌榜",
        "104" to "酷我先锋榜",
        "105" to "酷我电音榜",
        "106" to "酷我真声音榜",
    )

    /** 时长合理性：<30秒或>1小时视为无效返回0（UI不显示，不许假0:01）。 */
    fun saneDuration(sec: Int): Int = if (sec in 30..3600) sec else 0

    /** 发现页榜单分组（无封面，UI 用渐变占位卡）。 */
    fun builtinTopGroups(): List<MusicTopGroup> = listOf(
        MusicTopGroup(
            "酷我榜单",
            BANG_CHARTS.map { (id, title) ->
                MusicPlaylist(
                    id = id, title = title, source = "酷我音乐 · 内置",
                    pluginId = PLUGIN_ID, isTopList = true,
                    description = "内置榜单，取链走已导入音源",
                )
            },
        ),
    )

    fun isBuiltinSheet(sheet: MusicPlaylist): Boolean = sheet.pluginId == PLUGIN_ID

    /** kbangserver 榜单歌曲：pn 为 0 基页码。 */
    fun bangUrl(bangId: String, page: Int = 1, pageSize: Int = 100): String {
        val pn = (page - 1).coerceAtLeast(0)
        val id = URLEncoder.encode(bangId.trim(), "UTF-8")
        return "https://kbangserver.kuwo.cn/ksong.s?from=pc&fmt=json&pn=$pn" +
            "&rn=$pageSize&type=bang&data=content&id=$id" +
            "&show_copyright_off=1&pcmp4=1&isbang=1&userid=0"
    }

    /**
     * kbangserver 返回 {musiclist:[{id,name,artist,album,duration,
     * hasLossless,...}]}（字段名各版本有差异，防御式解析）->
     * MusicSong(source=kw)，可直接走洛雪 kw 取链/歌词。
     */
    fun parseBang(json: String): List<MusicSong> {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val list = root.optJSONArray("musiclist") ?: root.optJSONArray("data")
            ?: root.optJSONObject("data")?.optJSONArray("musiclist")
            ?: return emptyList()
        return (0 until list.length()).mapNotNull { i ->
            val o = list.optJSONObject(i) ?: return@mapNotNull null
            val rid = o.optString("id").ifBlank { o.optString("musicrid") }
                .ifBlank { o.optString("MUSICRID") }
                .substringAfter("MUSIC_").trim()
            val title = o.optString("name").ifBlank { o.optString("NAME") }
                .ifBlank { o.optString("title") }.trim()
            if (rid.isBlank() || title.isBlank()) return@mapNotNull null
            val lossless = o.optBoolean("hasLossless", false) ||
                o.optString("hasLossless") == "1" ||
                "flac" in o.optString("MINFO")
            // 榜单条目通常无真封面字段；MVPIC 死链不认，仓储层补图。
            val cover = MusicCover.extract(o)
            MusicSong(
                id = rid,
                title = title,
                artist = o.optString("artist").ifBlank { o.optString("ARTIST") }.trim(),
                album = o.optString("album").ifBlank { o.optString("ALBUM") }.trim(),
                cover = cover,
                // kbangserver 的 duration 字段实测恒为 "1"（非时长），
                // 真时长在 song_duration（秒）；旧解析误用 duration 导致 0:01。
                durationSec = saneDuration(
                    o.optString("song_duration").toIntOrNull()
                        ?: o.optInt("song_duration", 0).takeIf { it > 0 }
                        ?: o.optString("DURATION").toIntOrNull() ?: 0),
                source = "kw",
                qualities = if (lossless) listOf("128k", "320k", "flac")
                    else listOf("128k", "320k"),
                pluginId = PLUGIN_ID,
                raw = o.toString(),
            )
        }
    }

    /**
     * 内置酷我歌词（洛雪脚本大多只声明 musicUrl、不给 lyric，
     * 只导入洛雪时歌词靠这里兜底）。2026-12-16 实测接口可用。
     */
    fun lyricUrl(songId: String): String =
        // 实测 https 返回 status=301 音乐查询失败、http 正常返回
        // lrclist（LX kw lyric 同款 http 接口），不能擅自升 https。
        "http://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=" +
            URLEncoder.encode(songId.trim(), "UTF-8") + "&httpsStatus=1"

    /** LX kw pic 同款：按 rid 查专辑图，响应是纯文本图片 URL。 */
    fun picUrl(songId: String, size: Int = 500): String =
        "https://artistpicserver.kuwo.cn/pic.web?corp=kuwo&type=rid_pic" +
            "&pictype=$size&size=$size&rid=" +
            URLEncoder.encode(songId.trim(), "UTF-8")

    /** rid_pic 纯文本响应 -> 图片 URL（http 图床证书不匹配，保留 http）。 */
    fun parsePicUrl(text: String): String =
        MusicCover.normalize(text.trim().lines().firstOrNull().orEmpty())

    /** data.lrclist[{time:"2.25",lineLyric}] -> LRC 文本；无歌词返回空串。 */
    fun parseLyric(json: String): String {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        val list = root.optJSONObject("data")?.optJSONArray("lrclist")
            ?: return ""
        val lines = ArrayList<String>()
        for (i in 0 until list.length()) {
            val o = list.optJSONObject(i) ?: continue
            val text = o.optString("lineLyric").trim()
            val sec = o.optString("time").toDoubleOrNull() ?: continue
            if (text.isBlank() || sec < 0) continue
            val totalMs = (sec * 1000).toLong()
            lines += "[%02d:%02d.%02d]%s".format(
                totalMs / 60_000, (totalMs / 1000) % 60, (totalMs % 1000) / 10, text)
        }
        return lines.joinToString("\n")
    }
}
