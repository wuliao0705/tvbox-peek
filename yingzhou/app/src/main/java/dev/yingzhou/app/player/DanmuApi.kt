package dev.yingzhou.app.player

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder

// 作者：无聊

/**
 * danmu_api 协议接入（纯逻辑 URL 构造与响应解析，可单测）。
 * 服务端为用户自部署的 danmu_api（AGPL-3.0，本客户端只按公开 HTTP 协议调用，不内嵌其代码）。
 * 协议：
 * - FongMi：GET {base}/api/v2/fongmi/danmaku?name=剧名&episode=集名
 *   返回 [{name,url}] 候选，url 为 {base}/api/v2/comment/{episodeId}?format=xml
 * - dandan：GET {base}/api/v2/search/anime?keyword=、GET {base}/api/v2/bangumi/{animeId}、
 *   GET {base}/api/v2/comment/{episodeId}?format=xml|json、GET {base}/api/v2/comment?url=
 * base 可带部署路径前缀（如 https://host/部署路径），归一化时保留前缀、去掉尾部 /api/v2。
 */
object DanmuApi {

    data class Candidate(val name: String, val url: String, val score: Int = 0)

    /** 归一化服务地址：补协议、去尾斜杠、剥掉误填的 /api/v2 后缀。非法返回空串。 */
    fun normalizeBase(raw: String): String {
        var s = raw.trim().trimEnd('/')
        if (s.isBlank()) return ""
        if (!s.startsWith("http://") && !s.startsWith("https://")) {
            // 本机/局域网 danmu-api-android 是明文 HTTP（默认 9321），裸地址补 https 必连不上。
            val bareHost = s.substringBefore('/').substringBefore(':').lowercase()
            val local = bareHost == "localhost" || bareHost.startsWith("127.") ||
                bareHost.startsWith("192.168.") || bareHost.startsWith("10.") ||
                Regex("""172\.(1[6-9]|2\d|3[01])\..*""").matches(bareHost)
            s = (if (local) "http://" else "https://") + s
        }
        val authority = s.substringAfter("://").substringBefore('/')
        // 带端口的 localhost/局域网地址是自部署常态（localhost:9321），
        // 判主机时先剥端口，否则 localhost:9321 会被误判非法。
        val host = authority.substringBefore(':')
        if (host.isBlank() || '.' !in host && host != "localhost" &&
            !host.startsWith("127.") && !host.startsWith("192.168.") &&
            !host.startsWith("10.")
        ) return ""
        // 分享链接常带完整接口路径（/api/v2/fongmi/...?name=），截到部署前缀为止。
        val apiIndex = s.indexOf("/api/v2")
        if (apiIndex > 0) s = s.substring(0, apiIndex)
        s = s.substringBefore('?').trimEnd('/')
        while (s.endsWith("/api/v2")) s = s.removeSuffix("/api/v2").trimEnd('/')
        return s
    }

    fun fongmiUrl(base: String, name: String, episode: String): String {
        val b = normalizeBase(base)
        if (b.isBlank() || name.isBlank()) return ""
        return "$b/api/v2/fongmi/danmaku?name=${enc(name)}&episode=${enc(episode)}"
    }

    fun searchAnimeUrl(base: String, keyword: String): String {
        val b = normalizeBase(base)
        if (b.isBlank() || keyword.isBlank()) return ""
        return "$b/api/v2/search/anime?keyword=${enc(keyword)}"
    }

    fun bangumiUrl(base: String, animeId: Long): String {
        val b = normalizeBase(base)
        return if (b.isBlank() || animeId <= 0) "" else "$b/api/v2/bangumi/$animeId"
    }

    fun commentUrl(base: String, episodeId: Long, format: String = "xml"): String {
        val b = normalizeBase(base)
        if (b.isBlank() || episodeId <= 0) return ""
        val f = if (format == "json") "json" else "xml"
        return "$b/api/v2/comment/$episodeId?format=$f"
    }

    fun commentByVideoUrl(base: String, videoUrl: String, format: String = "xml"): String {
        val b = normalizeBase(base)
        if (b.isBlank() || videoUrl.isBlank()) return ""
        val f = if (format == "json") "json" else "xml"
        return "$b/api/v2/comment?url=${enc(videoUrl)}&format=$f"
    }

    /** 解析 FongMi 候选数组并按匹配分排序（服务端已排序时保留其相对序作次序）。 */
    fun parseCandidates(json: String, wantTitle: String, wantEpisode: String): List<Candidate> {
        val arr = runCatching { JSONArray(json) }.getOrNull() ?: return emptyList()
        val out = ArrayList<Candidate>()
        val seen = HashSet<String>()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val url = o.optString("url").trim()
            val name = o.optString("name").trim()
            if (url.isBlank() || !seen.add(url)) continue
            out += Candidate(name, url, DanmakuMatcher.score(wantTitle, wantEpisode, name))
        }
        return out.sortedByDescending { it.score }
    }

    /** 解析 dandan search/anime：{animes:[{animeId,animeTitle,type}]}。 */
    fun parseSearchAnime(json: String): List<Pair<Long, String>> {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONArray("animes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("animeId")
            val title = o.optString("animeTitle")
            if (id <= 0 || title.isBlank()) null else id to title
        }
    }

    /** 解析 dandan bangumi 分集：{bangumi:{episodes:[{episodeId,episodeTitle}]}}。 */
    fun parseBangumiEpisodes(json: String): List<Pair<Long, String>> {
        val obj = runCatching { JSONObject(json) }.getOrNull() ?: return emptyList()
        val arr = obj.optJSONObject("bangumi")?.optJSONArray("episodes")
            ?: obj.optJSONArray("episodes") ?: return emptyList()
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.optJSONObject(i) ?: return@mapNotNull null
            val id = o.optLong("episodeId")
            if (id <= 0) null else id to o.optString("episodeTitle")
        }
    }

    private fun enc(s: String): String =
        URLEncoder.encode(s, "UTF-8").replace("+", "%20")
}
