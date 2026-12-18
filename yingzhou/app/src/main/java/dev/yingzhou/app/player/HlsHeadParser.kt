package dev.yingzhou.app.player

import java.net.URI

/**
 * HLS 头部预载的清单解析（纯逻辑）。
 *
 * 背景：清单一律绕磁盘缓存（防直播过期），旧 preloadHead 对 m3u8
 * 直接放弃——下一集是 HLS 时预载实际什么都没下。正确做法是预载时
 * 拉一次清单、解析出首分片，把分片下进缓存；正式播放时 Exo 拉到
 * 同名分片 URL 即命中。签名分片每次清单不同则只是未命中，不出错。
 */
object HlsHeadParser {

    data class Variant(val bandwidth: Long, val url: String)

    /** 主清单 -> 变体列表；媒体清单（无 STREAM-INF）返回空。 */
    fun variants(masterText: String, baseUrl: String): List<Variant> {
        val lines = masterText.lineSequence().map { it.trim() }.filter { it.isNotEmpty() }.toList()
        val out = mutableListOf<Variant>()
        var pendingBandwidth: Long? = null
        for (line in lines) {
            when {
                line.startsWith("#EXT-X-STREAM-INF") -> {
                    pendingBandwidth = Regex("BANDWIDTH=(\\d+)").find(line)
                        ?.groupValues?.get(1)?.toLongOrNull() ?: 0L
                }
                line.startsWith("#") -> Unit
                pendingBandwidth != null -> {
                    resolve(baseUrl, line)?.let { out += Variant(pendingBandwidth, it) }
                    pendingBandwidth = null
                }
            }
        }
        return out
    }

    /**
     * 选要预载的变体：ABR 起播通常从低码率爬起，预载最高码率的
     * 首分片大概率用不上。选带宽 <= [targetBps] 中最高者，
     * 全高于目标则选最低者。
     */
    fun pickVariant(variants: List<Variant>, targetBps: Long = 1_500_000L): Variant? {
        if (variants.isEmpty()) return null
        val sorted = variants.sortedBy { it.bandwidth }
        return sorted.lastOrNull { it.bandwidth in 1..targetBps } ?: sorted.first()
    }

    /**
     * 媒体清单 -> 首部要预载的 URL：EXT-X-MAP 初始化段（如有）
     * + 前 [segmentCount] 个分片。直播清单同样取头部（尾部会过期，
     * 头部对点播/回看才有意义，调用方决定是否预载直播）。
     */
    fun headSegments(mediaText: String, baseUrl: String, segmentCount: Int = 2): List<String> {
        val out = mutableListOf<String>()
        var segments = 0
        for (raw in mediaText.lineSequence()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXT-X-MAP")) {
                Regex("URI=\"([^\"]+)\"").find(line)?.groupValues?.get(1)
                    ?.let { resolve(baseUrl, it) }?.let { out += it }
                continue
            }
            if (line.startsWith("#")) continue
            if (segments >= segmentCount) break
            resolve(baseUrl, line)?.let { out += it; segments++ }
        }
        return out
    }

    /** 相对地址按清单 URL 解析；非法地址返回 null 不抛。 */
    internal fun resolve(baseUrl: String, ref: String): String? = runCatching {
        val trimmed = ref.trim()
        if (trimmed.startsWith("http://", true) || trimmed.startsWith("https://", true)) trimmed
        else URI(baseUrl).resolve(trimmed).toString()
    }.getOrNull()?.takeIf { it.startsWith("http", true) }
}
