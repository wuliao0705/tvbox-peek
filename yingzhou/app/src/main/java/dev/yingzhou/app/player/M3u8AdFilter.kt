package dev.yingzhou.app.player

/**
 * m3u8 广告段过滤（纯逻辑）：识别播放列表里与正片不同源/被标记的广告分片并剔除。
 *
 * 常见广告注入形态：
 * - 分片域名与正片主域名不同，且时长明显短于正片分片；
 * - #EXT-X-DISCONTINUITY 包裹的短段；
 * - URI 路径含 ad/ads/adv/guanggao 等标记。
 * 保守策略：只剔除同时满足「异源或广告标记」且「短时长」的分片；
 * 拿不准一律保留，避免误删正片。直播列表（无 ENDLIST 且分片少）不处理。
 */
object M3u8AdFilter {
    data class Segment(val duration: Double, val uri: String, val discontinuityBefore: Boolean)

    private val adMark = Regex("(?i)(^|[/_.-])(ad|ads|adv|advert|guanggao|gg)([/_.-]|$)")

    fun filter(playlist: String): String {
        val lines = playlist.lines()
        if (lines.none { it.startsWith("#EXTINF") }) return playlist
        val segments = mutableListOf<Segment>()
        var pendingDuration: Double? = null
        var pendingDiscontinuity = false
        lines.forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXT-X-DISCONTINUITY") && !trimmed.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") ->
                    pendingDiscontinuity = true
                trimmed.startsWith("#EXTINF:") ->
                    pendingDuration = trimmed.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()
                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                    segments += Segment(pendingDuration ?: 0.0, trimmed, pendingDiscontinuity)
                    pendingDuration = null; pendingDiscontinuity = false
                }
            }
        }
        if (segments.size < 6) return playlist
        val adUris = adSegmentUris(segments)
        if (adUris.isEmpty() || adUris.size >= segments.size) return playlist
        val out = mutableListOf<String>()
        var skipNextUri = false
        var pendingExtinf: String? = null
        lines.forEach { line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXTINF:") -> pendingExtinf = line
                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                    if (trimmed in adUris) {
                        pendingExtinf = null
                    } else {
                        pendingExtinf?.let { out += it }; pendingExtinf = null
                        out += line
                    }
                }
                trimmed.startsWith("#EXT-X-DISCONTINUITY") &&
                    !trimmed.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") -> {
                    // 广告段前后的 discontinuity 一并去掉，避免播放器跳变
                    if (!skipNextUri) out += line
                }
                else -> out += line
            }
            skipNextUri = false
        }
        return out.joinToString("\n")
    }

    /** 判定广告分片 URI 集合（可单测）。 */
    fun adSegmentUris(segments: List<Segment>): Set<String> {
        if (segments.size < 6) return emptySet()
        val hosts = segments.map { hostOf(it.uri) }.filter { it.isNotEmpty() }
        val mainHost = hosts.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val durations = segments.map { it.duration }.filter { it > 0 }.sorted()
        val median = if (durations.isEmpty()) 0.0 else durations[durations.size / 2]
        return segments.filter { seg ->
            val host = hostOf(seg.uri)
            val foreign = host.isNotEmpty() && mainHost.isNotEmpty() && host != mainHost
            val marked = adMark.containsMatchIn(seg.uri)
            val short = median > 0 && seg.duration > 0 && seg.duration <= median * 0.6
            (foreign || marked) && short
        }.map { it.uri }.toSet()
    }

    private fun hostOf(uri: String): String =
        Regex("(?i)^https?://([^/]+)").find(uri)?.groupValues?.get(1)?.lowercase().orEmpty()
}
