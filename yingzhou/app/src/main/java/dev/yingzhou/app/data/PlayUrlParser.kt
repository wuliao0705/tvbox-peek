package dev.yingzhou.app.data

/**
 * vod_play_from / vod_play_url 解析。
 *
 * 约定（与 CMS / TVBox 一致）：
 *   vod_play_from = "线路A$$$线路B"
 *   vod_play_url  = "第1集$url1#第2集$url2$$$第1集$url3"
 * 即：`$$$` 分隔线路，`#` 分隔剧集，`$` 分隔「剧集名」与「地址」。
 *
 * 边界处理：
 *   - 线路数与剧集组数不一致时按较少者对齐，并给缺名字的线路生成「线路N」。
 *   - 剧集段没有 `$`（例如只有裸地址）时，名字用「第N集」，地址为整段。
 *   - 空地址的剧集会被保留但标记为空 url，播放时给出明确错误而不是静默失败。
 */
object PlayUrlParser {

    private const val GROUP_SEP = "$$$"
    private const val EP_SEP = "#"
    private const val NAME_SEP = "$"

    fun parse(from: String, url: String): List<PlayGroup> {
        if (url.isBlank()) return emptyList()
        val names = from.split(GROUP_SEP).map { it.trim() }
        // 不过滤空组再编号：空组占位，否则线路名与剧集组错位对齐。
        val groups = url.split(GROUP_SEP).map { it.trim() }
        val out = ArrayList<PlayGroup>(groups.size)
        groups.forEachIndexed { index, rawGroup ->
            if (rawGroup.isEmpty()) return@forEachIndexed
            val eps = rawGroup.split(EP_SEP)
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .mapIndexed { epIndex, raw ->
                    // 裸地址里可能含 $（签名参数），整段是链接时不当集名分隔符。
                    val bareLink = listOf("http://", "https://", "//", "magnet:", "thunder://",
                        "ed2k://", "ftp://", "rtsp://", "rtmp://").any { raw.startsWith(it, true) }
                    // 集名本身含 $（第1集$上$url）：切在地址 scheme 前的最后一个 $，
                    // 此前切首个 $ 把「上$url」当地址。
                    val schemeAt = Regex("(?i)(?:https?|magnet|thunder|ed2k|ftp|rtsp|rtmp)://|//")
                        .find(raw)?.range?.first ?: -1
                    val cut = when {
                        bareLink -> -1
                        schemeAt > 0 -> raw.lastIndexOf(NAME_SEP, schemeAt - 1)
                            .takeIf { it >= 0 } ?: raw.indexOf(NAME_SEP)
                        else -> raw.indexOf(NAME_SEP)
                    }
                    // 地址常带引号/&amp; 转义，不清洗 Exo 请求的就不是原地址。
                    fun clean(link: String): String {
                        var v = link.trim().trim('"', '\'', '`')
                            .replace("&amp;", "&", ignoreCase = true)
                            .replace("&#38;", "&").replace("&quot;", "")
                            .replace("https:\\/\\/", "https://").replace("http:\\/\\/", "http://")
                        // 协议相对地址补 https；裸空格会让 Exo/OkHttp 直接拒请求。
                        if (v.startsWith("//")) v = "https:$v"
                        return v.replace(" ", "%20")
                    }
                    if (cut < 0) {
                        Episode("第${epIndex + 1}集", clean(raw))
                    } else {
                        val name = raw.substring(0, cut).trim()
                        val link = clean(raw.substring(cut + 1))
                        Episode(if (name.isEmpty()) "第${epIndex + 1}集" else name, link)
                    }
                }
            if (eps.isEmpty()) return@forEachIndexed
            val lineName = names.getOrNull(index)?.takeIf { it.isNotBlank() } ?: "线路${index + 1}"
            out.add(PlayGroup(lineName, eps))
        }
        return out
    }
}
