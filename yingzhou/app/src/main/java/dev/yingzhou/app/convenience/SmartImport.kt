package dev.yingzhou.app.convenience

import dev.yingzhou.app.player.DanmuApi

// 作者：无聊
// 快捷导入识别（纯逻辑，可单测）：粘贴/剪贴板整段文本里识别可导入的东西。
// 只识别不执行；执行由 UI 按 kind 分发到已有导入链路，不新造假入口。

enum class SmartKind(val label: String) {
    DANMAKU_API("弹幕 API 配置"),
    MUSIC_SCRIPT("洛雪 / MusicFree 音源脚本"),
    MUSIC_LINK("音源脚本链接"),
    INTERFACE("影视接口地址"),
    LIVE_SOURCE("直播源"),
    BOOK_SOURCE("书源 JSON"),
    BACKUP("映舟备份"),
    MAGNET("磁力链接"),
    TG_CHANNEL("TG 频道"),
    CLOUD_SHARE("网盘分享"),
    VIDEO_LINK("视频直链"),
    SHARE_TITLE("映舟分享 · 剧目"),
    SHARE_INVALID("映舟口令无法识别"),
    UNKNOWN("未识别"),
}

data class SmartHit(val kind: SmartKind, val payload: String, val note: String = "")

object SmartImport {
    private val URL = Regex("""https?://[^\s"'<>，。；、）】]+""")
    private val MAGNET = Regex("""magnet:\?xt=urn:btih:[A-Za-z0-9]+[^\s"'<>]*""")

    fun recognize(raw: String): List<SmartHit> {
        val text = raw.trim()
        if (text.isBlank()) return emptyList()
        val hits = mutableListOf<SmartHit>()

        // 映舟分享口令优先（优化27-C）：坏口令明示原因并停在这里，
        // 不回退成普通链接/接口误导用户导入错东西。
        when (val decoded = YzShareCode.decodeFromText(text)) {
            is YzShareCode.Decoded.Ok -> {
                when (val payload = decoded.payload) {
                    is YzShareCode.Payload.Title -> hits += SmartHit(
                        SmartKind.SHARE_TITLE, payload.name,
                        listOf(payload.remarks, payload.typeName)
                            .filter { it.isNotBlank() }.joinToString(" · ")
                            .ifBlank { "按片名跨源搜索找片" })
                    is YzShareCode.Payload.Interface -> hits += SmartHit(
                        SmartKind.INTERFACE, payload.url,
                        "映舟分享口令 · 接口" +
                            payload.label.takeIf { it.isNotBlank() }
                                ?.let { "「$it」" }.orEmpty())
                }
                return hits
            }
            is YzShareCode.Decoded.Invalid ->
                return listOf(SmartHit(SmartKind.SHARE_INVALID, "", decoded.reason))
            YzShareCode.Decoded.None -> Unit
        }

        MAGNET.find(text)?.let { hits += SmartHit(SmartKind.MAGNET, it.value, "推送播放磁力") }

        // 整段 JSON 类：备份 / 书源 / 弹幕配置
        if (text.startsWith("{") || text.startsWith("[")) {
            when {
                "\"app\"" in text && "\"yingzhou\"" in text && "backupVersion" in text ->
                    hits += SmartHit(SmartKind.BACKUP, text, "恢复历史与收藏")
                "bookSourceUrl" in text || "bookSourceName" in text ->
                    hits += SmartHit(SmartKind.BOOK_SOURCE, text, "导入阅读书源")
                "danmu" in text.lowercase() && ("base" in text || "api" in text.lowercase()) ->
                    extractDanmakuBase(text)?.let {
                        hits += SmartHit(SmartKind.DANMAKU_API, it, "保存为弹幕服务")
                    }
            }
        }

        // 音源脚本整段
        if (isMusicScript(text)) {
            hits += SmartHit(SmartKind.MUSIC_SCRIPT, text, "导入音乐音源")
            return hits.distinctBy { it.kind to it.payload }
        }

        val urls = URL.findAll(text).map { it.value.trimEnd('.', ',', ';') }.distinct().toList()
        for (url in urls) {
            val lower = url.lowercase()
            // 扩展名判定看路径部分，带签名 query 的直链不能误判成接口。
            val path = lower.substringBefore('?').substringBefore('#')
            when {
                Regex("""(?:^|//)(?:t\.me|telegram\.me)/""").containsMatchIn(lower) ->
                    hits += SmartHit(SmartKind.TG_CHANNEL, url, "添加 TG 频道")
                isCloudShare(lower) ->
                    hits += SmartHit(SmartKind.CLOUD_SHARE, url, "网盘分享识别播放")
                isDanmakuUrl(lower) -> {
                    val base = DanmuApi.normalizeBase(url)
                    if (base.isNotBlank()) hits += SmartHit(SmartKind.DANMAKU_API, base, "保存为弹幕服务")
                }
                path.endsWith(".m3u") || (path.endsWith(".m3u8") && "live" in lower) ->
                    hits += SmartHit(SmartKind.LIVE_SOURCE, url, "添加直播源")
                // 猫源 bundle 与 drpy 规则也是 .js：先于音源判定，
                // 否则粘贴猫源/drpy 接口会被下载成音源脚本导入失败。
                path.endsWith("index.js.md5") || path.endsWith("/index.js") ->
                    hits += SmartHit(SmartKind.INTERFACE, url, "添加猫源（CatVod Node.js）接口")
                "drpy" in path || path.endsWith(".py") ->
                    hits += SmartHit(SmartKind.INTERFACE, url, "添加影视接口（脚本源）")
                path.endsWith(".txt") ->
                    hits += SmartHit(SmartKind.LIVE_SOURCE, url, "添加直播源（TXT）")
                path.endsWith(".xml") || path.endsWith(".xml.gz") ->
                    hits += SmartHit(SmartKind.LIVE_SOURCE, url, "添加直播节目单（EPG XMLTV）")
                path.endsWith(".js") || "lxmusic" in lower || "musicfree" in lower ->
                    hits += SmartHit(SmartKind.MUSIC_LINK, url, "下载并导入音源脚本")
                path.endsWith(".m3u8") || path.endsWith(".mp4") || path.endsWith(".mkv") ||
                    path.endsWith(".webm") || path.endsWith(".mov") ->
                    hits += SmartHit(SmartKind.VIDEO_LINK, url, "推送播放直链")
                path.endsWith(".json") || "/api.php" in lower || "tvbox" in lower ->
                    hits += SmartHit(SmartKind.INTERFACE, url, "添加影视接口")
                else -> hits += SmartHit(SmartKind.INTERFACE, url, "按影视接口尝试添加")
            }
        }
        if (hits.isEmpty()) hits += SmartHit(SmartKind.UNKNOWN, text.take(200), "未识别出可导入内容")
        return hits.distinctBy { it.kind to it.payload }
    }

    fun isMusicScript(text: String): Boolean {
        val head = text.take(4000)
        // 与 MusicPluginParser 同口径：混淆源解构改名后只剩 globalThis.lx /
        // @update_url / 洛雪字样，整段粘贴此前识别不出音源。
        return ("module.exports" in head && "platform" in head) ||
            ("@name" in head && ("lx.on" in text || "EVENT_NAMES" in text ||
                "globalThis.lx" in text || "@update_url" in head ||
                "lxmusic" in head || "洛雪" in head.take(2000))) ||
            ("lx.on('request'" in text || "lx.on(\"request\"" in text)
    }

    private fun isDanmakuUrl(lower: String): Boolean =
        "danmu" in lower || "/api/v2/fongmi" in lower || "/api/v2/search/anime" in lower ||
            "/api/v2/comment" in lower

    /** 与网盘模块共用同一份域名表，避免两处识别口径漂移。 */
    private fun isCloudShare(lower: String): Boolean {
        val host = lower.substringAfter("://").substringBefore('/').substringBefore(':')
        return dev.yingzhou.app.cloudpan.CloudPanProvider.fromHost(host) !=
            dev.yingzhou.app.cloudpan.CloudPanProvider.UNKNOWN
    }

    private fun extractDanmakuBase(text: String): String? {
        val url = URL.find(text)?.value ?: return null
        return DanmuApi.normalizeBase(url).takeIf { it.isNotBlank() }
    }
}
