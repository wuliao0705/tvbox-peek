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

    /** 本机 danmu-api-android 默认地址：未配置时播放页以此兜底尝试，
     *  设置页一键连接也填它。不推荐/不预置任何公共实例。 */
    const val LOCAL_BASE = "http://127.0.0.1:9321"

    data class Candidate(val name: String, val url: String, val score: Int = 0)

    /**
     * 加载失败原因人话化（纯逻辑可单测）：旧链路把连接被拒/401/超时
     * 全吞成空表，状态只写「未匹配到」，用户无从判断是服务没启动
     * 还是真没弹幕。base 只用于判本机/远程，不回显 TOKEN 路径。
     */
    fun describeFailure(e: Throwable, base: String): String {
        val msg = e.message.orEmpty()
        val local = normalizeBase(base).let {
            it.contains("127.0.0.1") || it.contains("localhost")
        }
        return when {
            e is java.net.ConnectException && local ->
                "连不上本机弹幕服务：先打开 danmu-api-android 点启动，再点「重新加载弹幕」"
            e is java.net.ConnectException -> "连不上弹幕服务：检查地址与服务是否启动"
            e is java.net.UnknownHostException -> "弹幕服务域名解析失败：检查地址或网络"
            e is java.net.SocketTimeoutException -> "弹幕服务响应超时：服务忙或网络慢，稍后重载"
            "HTTP 401" in msg || "HTTP 403" in msg ->
                "弹幕服务拒绝（401/403）：TOKEN 不对，地址后加 /你的TOKEN"
            "HTTP 404" in msg -> "弹幕接口不存在（404）：地址多了或少了 TOKEN 路径"
            Regex("""HTTP (\d{3})""").find(msg) != null ->
                "弹幕服务返回 HTTP ${Regex("""HTTP (\d{3})""").find(msg)!!.groupValues[1]}，稍后重载"
            msg.contains("超过 4 MiB") -> "弹幕文件过大（超过 4 MiB），已放弃加载"
            else -> "弹幕加载失败：${msg.ifBlank { e.javaClass.simpleName }}"
        }
    }

    /**
     * 用户填入地址的协议（学 xiugou-tv 自定义接口自动识别思路自研）：
     * - [DANMU_API]：danmu_api 服务基址，按片名+集名匹配（原有链路）；
     * - [DIRECT_XML] / [DIRECT_JSON]：直达单集弹幕文件/接口（B 站
     *   comment xml、dandan comment 直链、通用 .json 时间线），
     *   不做片名匹配、原样拉取解析。直链只对应一集，换集仍是这份
     *   弹幕，探活文案须说清，不冒充自动匹配。
     * 判定只看路径与 format 参数，宁可判 DANMU_API 走匹配链，
     * 也不把服务基址误判直链后每集都挂同一份弹幕。
     */
    enum class Protocol { DANMU_API, DIRECT_XML, DIRECT_JSON }

    fun detectProtocol(raw: String): Protocol {
        val s = raw.trim()
        if (s.isBlank()) return Protocol.DANMU_API
        val path = s.substringBefore('?').substringBefore('#').trimEnd('/').lowercase()
        val query = s.substringAfter('?', "").substringBefore('#').lowercase()
        return when {
            path.endsWith(".xml") || path.endsWith("/list.so") -> Protocol.DIRECT_XML
            path.endsWith(".json") -> Protocol.DIRECT_JSON
            Regex("""/api/v2/comment/\d+$""").containsMatchIn(path) ->
                if ("format=json" in query) Protocol.DIRECT_JSON else Protocol.DIRECT_XML
            "/comment" in path && "format=json" in query -> Protocol.DIRECT_JSON
            "/comment" in path && "format=xml" in query -> Protocol.DIRECT_XML
            else -> Protocol.DANMU_API
        }
    }

    /**
     * 保存用户输入的统一入口：直链原样保留路径与查询串（旧版一律走
     * [normalizeBase]，会剥掉 ?format= 与 /api/v2/comment/{id}，
     * 直链存进去就变废址）；服务基址仍走 [normalizeBase] 归一。
     * 直链只补缺失的协议头并校验主机合法，非法返回空串。
     */
    fun normalizeServiceInput(raw: String): String {
        val s = raw.trim()
        if (s.isBlank()) return ""
        if (detectProtocol(s) == Protocol.DANMU_API) return normalizeBase(s)
        if (normalizeBase(s).isBlank()) return ""
        if (s.startsWith("http://") || s.startsWith("https://")) return s
        val bareHost = s.substringBefore('/').substringBefore(':').lowercase()
        val local = bareHost == "localhost" || bareHost.startsWith("127.") ||
            bareHost.startsWith("192.168.") || bareHost.startsWith("10.") ||
            Regex("""172\.(1[6-9]|2\d|3[01])\..*""").matches(bareHost)
        return (if (local) "http://" else "https://") + s
    }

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
            // 只在正片组匹配：预告/花絮等非正片候选整条排除（与正片同
            // 集号也不留）；用户看的本身是非正片时不排除。
            if (!DanmakuMatcher.isNonMainEpisode(wantEpisode) &&
                DanmakuMatcher.isNonMainEpisode(name)) continue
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
