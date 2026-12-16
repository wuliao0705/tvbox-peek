package dev.yingzhou.app.music

import org.json.JSONObject
import java.net.URLEncoder

// 作者：无聊
// 内置酷我公开搜索（洛雪 musicSdk 同款 search.kuwo.cn 接口）：
// 洛雪脚本只负责取链、无搜索，只导入洛雪时靠这里搜歌，再走洛雪 request 播放。
// 只搜公开曲目信息，不取链、不绕付费；取链仍由用户导入的音源决定。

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
                cover = o.optString("MVPIC").trim().let {
                    if (it.isBlank()) "" else "https://img2.kuwo.cn/star/albumcover/$it"
                },
                durationSec = o.optString("DURATION").toIntOrNull() ?: 0,
                source = "kw",
                qualities = qualities,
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
        "https://m.kuwo.cn/newh5/singles/songinfoandlrc?musicId=" +
            URLEncoder.encode(songId.trim(), "UTF-8")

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
