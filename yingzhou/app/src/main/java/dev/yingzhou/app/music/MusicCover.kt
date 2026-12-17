package dev.yingzhou.app.music

import org.json.JSONObject

// 作者：无聊
// 封面 picUrl 兜底链（纯逻辑可单测）：
// 歌曲自带封面（各插件字段名不一，picUrl/artwork/coverImg/...，还有
// 嵌套 album/al 里的）-> 洛雪 pic 动作 -> 内置酷我（songinfo 图 /
// 按歌名+歌手搜同名歌的专辑图）-> UI 占位图。
// 以前只认 artwork/coverImg/pic/img，网易/QQ 系插件给的 picUrl 全被
// 丢掉，封面一片空白；洛雪 pic 返回 {picUrl:...} 时也被当无封面。

object MusicCover {

    /** 各生态封面字段名（按可信度排序，picUrl 是网易/QQ/洛雪的通用名）。 */
    private val KEYS = listOf(
        "picUrl", "artwork", "coverImg", "cover", "coverUrl", "pic", "img",
        "albumPic", "albumpic", "albumCover", "image", "thumbnail",
        "artistpic", "artistPic", "singerPic",
    )

    /** 嵌套对象里再找一层（album:{picUrl}、al:{picUrl}、songinfo:{pic}）。 */
    private val NESTED_KEYS = listOf("album", "al", "songinfo", "songInfo", "data")
    private val KUWO_REL_RE =
        Regex("""\d+/.+\.(jpg|jpeg|png|webp)""", RegexOption.IGNORE_CASE)

    /**
     * 归一单个封面地址：去引号/转义、协议相对补 https、酷我相对路径
     * （"120/xx.jpg"、"star/albumcover/120/xx.jpg"）补图床域名；
     * "null"/相对路径等不可用值返回空串（交给下一候选，不硬凑错图）。
     */
    fun normalize(raw: String?): String {
        var value = raw.orEmpty().trim()
            .replace("\\/", "/").replace("&amp;", "&")
        while (value.length >= 2 &&
            ((value.startsWith("\"") && value.endsWith("\"")) ||
                (value.startsWith("'") && value.endsWith("'")))) {
            value = value.substring(1, value.length - 1).trim()
        }
        if (value.isBlank() || value.equals("null", true) ||
            value.equals("undefined", true) ||
            value.startsWith("javascript:", true)) return ""
        return when {
            value.startsWith("//") -> "https:$value"
            value.startsWith("http://", true) ||
                value.startsWith("https://", true) -> value
            value.startsWith("data:image/", true) -> value
            // 酷我专辑图相对路径：MVPIC/albumpic 常见形如 120/xx.jpg。
            value.startsWith("star/albumcover/") ->
                "https://img2.kuwo.cn/$value"
            value.matches(KUWO_REL_RE) ->
                "https://img2.kuwo.cn/star/albumcover/$value"
            else -> ""
        }
    }

    /** 从插件原始条目 JSON 里提取封面（顶层字段 -> 嵌套对象）。 */
    fun extract(o: JSONObject?): String {
        if (o == null) return ""
        for (key in KEYS) {
            val url = normalize(o.optString(key))
            if (url.isNotBlank()) return url
        }
        for (key in NESTED_KEYS) {
            val nested = o.optJSONObject(key) ?: continue
            // data 嵌套只认一层且不回头找 data，避免把整包响应误当条目。
            for (field in KEYS) {
                val url = normalize(nested.optString(field))
                if (url.isNotBlank()) return url
            }
        }
        return ""
    }

    /** 从歌曲 raw JSON 提取（旧收藏 cover 为空但 raw 里有 picUrl 时救回）。 */
    fun fromRaw(raw: String): String {
        if (raw.isBlank()) return ""
        return extract(runCatching { JSONObject(raw) }.getOrNull())
    }

    /**
     * 解析洛雪 pic 动作 / 各插件封面接口的返回：裸字符串、{url}、
     * {picUrl}/{pic}/{img}、{data:"..."}、{data:{picUrl}} 都认。
     * 以前只认 {url}/裸字符串，返回 {picUrl} 的源封面全丢。
     */
    fun parsePicResponse(json: String): String {
        val trimmed = json.trim()
        if (trimmed.startsWith("\"")) {
            val text = runCatching {
                org.json.JSONTokener(trimmed).nextValue() as? String
            }.getOrNull().orEmpty()
            return normalize(text)
        }
        // 裸 URL（无引号）也是洛雪 pic 的常见返回，别当解析失败丢掉。
        if (!trimmed.startsWith("{")) return normalize(trimmed)
        val o = runCatching { JSONObject(trimmed) }.getOrNull() ?: return ""
        val direct = normalize(o.optString("url")).ifBlank { extract(o) }
        if (direct.isNotBlank()) return direct
        val dataText = o.optString("data")
        if (dataText.isNotBlank()) return normalize(dataText)
        return extract(o.optJSONObject("data"))
    }

    /**
     * 内置酷我 songinfoandlrc 响应里的封面：
     * {data:{songinfo:{pic/albumpic/artistpic}, lrclist:[...]}}。
     */
    fun kuwoSongInfoPic(json: String): String {
        val root = runCatching { JSONObject(json) }.getOrNull() ?: return ""
        val data = root.optJSONObject("data") ?: root
        val info = data.optJSONObject("songinfo") ?: data
        for (key in listOf("pic", "albumpic", "albumPic", "picUrl", "artistpic")) {
            val url = normalize(info.optString(key))
            if (url.isNotBlank()) return url
        }
        return extract(info)
    }

    /**
     * 候选链组装：归一、去空、去重，保持优先级顺序。
     * http 图先试 https 同址（酷我/网易旧图床多已支持 https，http 在
     * 高版本 Android 上常被明文策略/重定向拦成空白），https 失败再
     * 回落原 http，不丢候选。
     */
    fun candidates(vararg urls: String?): List<String> =
        candidates(urls.asList())

    /** 候选链组装（列表版）：同上，供歌单/集合封面拼多首歌的候选。 */
    fun candidates(urls: List<String?>): List<String> =
        urls.flatMap { raw ->
            val url = normalize(raw)
            when {
                url.isBlank() -> emptyList()
                // 酷我图床 https 证书与域名不匹配，升 https 必失败。
                url.startsWith("http://", true) &&
                    ("kuwo.cn" in url) -> listOf(url)
                url.startsWith("http://", true) ->
                    listOf("https://" + url.substring(7), url)
                else -> listOf(url)
            }
        }.distinct()

    /** 单首歌的封面候选：自带 cover -> raw 里的 picUrl 等字段。 */
    fun songCandidates(song: MusicSong): List<String> =
        candidates(song.cover, fromRaw(song.raw))

    /**
     * 歌单/榜单集合封面候选：集合自带封面 -> 前几首歌的封面
     * （含 raw 救回）。集合封面是死链或为空时自动落到真歌曲图，
     * 不再只剩占位图标；最多看前 4 首，避免候选链无限长。
     */
    fun collectionCandidates(
        cover: String?,
        songs: List<MusicSong>,
    ): List<String> = candidates(
        listOf(cover) + songs.take(4).flatMap {
            listOf(it.cover, fromRaw(it.raw))
        })

    /**
     * 两条封面地址是否同一张图：归一后相等，或仅 http/https 协议
     * 不同（UI 试的是 https 升级版，候选链里可能存的是 http 原址，
     * 失败剔除时须认出是同一候选）。
     */
    fun sameUrl(a: String?, b: String?): Boolean {
        val x = normalize(a); val y = normalize(b)
        if (x.isBlank() || y.isBlank()) return false
        if (x == y) return true
        fun strip(u: String) = u.substringAfter("://", u)
        return (x.startsWith("http://", true) ||
            x.startsWith("https://", true)) &&
            (y.startsWith("http://", true) ||
                y.startsWith("https://", true)) &&
            strip(x) == strip(y)
    }

    /**
     * 酷我搜索结果里挑同名歌的封面：歌名须精确一致（去空格/标点后），
     * 歌手能对上优先；对不上宁可占位也不贴错歌的封面。
     */
    fun matchKuwoCover(
        songs: List<MusicSong>, title: String, artist: String,
    ): String {
        val wantTitle = squash(title)
        if (wantTitle.isBlank()) return ""
        val sameTitle = songs.filter { squash(it.title) == wantTitle }
        if (sameTitle.isEmpty()) return ""
        val wantArtist = squash(artist)
        val hit = if (wantArtist.isBlank()) sameTitle.first()
        else sameTitle.firstOrNull {
            val singer = squash(it.artist)
            singer.isNotBlank() &&
                (singer.contains(wantArtist) || wantArtist.contains(singer))
        } ?: return ""
        return normalize(hit.cover)
    }

    /** 同名匹配到的酷我歌曲（封面为空时按其 rid 查 rid_pic）。 */
    fun matchKuwoSong(
        songs: List<MusicSong>, title: String, artist: String,
    ): MusicSong? {
        val wantTitle = squash(title)
        if (wantTitle.isBlank()) return null
        val sameTitle = songs.filter { squash(it.title) == wantTitle }
        if (sameTitle.isEmpty()) return null
        val wantArtist = squash(artist)
        if (wantArtist.isBlank()) return sameTitle.first()
        return sameTitle.firstOrNull {
            val singer = squash(it.artist)
            singer.isNotBlank() &&
                (singer.contains(wantArtist) || wantArtist.contains(singer))
        }
    }

    private fun squash(text: String): String =
        text.lowercase().filter { it.isLetterOrDigit() }
}
