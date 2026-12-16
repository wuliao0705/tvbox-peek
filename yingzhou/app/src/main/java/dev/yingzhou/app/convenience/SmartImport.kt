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
    WECHAT_ARTICLE("公众号文章"),
    CLOUD_SHARE("网盘分享"),
    VIDEO_LINK("视频直链"),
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
                "mp.weixin.qq.com" in lower ->
                    hits += SmartHit(SmartKind.WECHAT_ARTICLE, url, "解析收藏公众号视频")
                Regex("""(?:^|//)(?:t\.me|telegram\.me)/""").containsMatchIn(lower) ->
                    hits += SmartHit(SmartKind.TG_CHANNEL, url, "添加 TG 频道")
                isCloudShare(lower) ->
                    hits += SmartHit(SmartKind.CLOUD_SHARE, url, "网盘分享识别播放")
                isDanmakuUrl(lower) -> {
                    val base = DanmuApi.normalizeBase(url)
                    if (base.isNotBlank()) hits += SmartHit(SmartKind.DANMAKU_API, base, "保存为弹幕服务")
                }
                path.endsWith(".m3u") || path.endsWith(".m3u8") && "live" in lower ->
                    hits += SmartHit(SmartKind.LIVE_SOURCE, url, "添加直播源")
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
        return ("module.exports" in head && "platform" in head) ||
            ("@name" in head && ("lx.on" in text || "EVENT_NAMES" in text)) ||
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
