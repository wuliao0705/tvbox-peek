package dev.yingzhou.app.player

/**
 * m3u8 广告段过滤（纯逻辑）：识别播放列表里与正片不同源/被标记的广告分片并剔除。
 *
 * 常见广告注入形态：
 * - 分片域名与正片主域名不同，且时长明显短于正片分片；
 * - #EXT-X-DISCONTINUITY 包裹的短段；
 * - URI 路径含 ad/ads/adv/guanggao 等标记。
 * 保守策略：只剔除同时满足「异源或广告标记」且「短时长」的分片；
 * 拿不准一律保留，避免误删正片。无 ENDLIST 的直播/动态清单与 BYTERANGE 清单整体不处理。
 */
object M3u8AdFilter {
    data class Segment(val duration: Double, val uri: String, val discontinuityBefore: Boolean)

    private val adMark = Regex("(?i)(^|[/_.-])(ad|ads|adv|advert|guanggao|gg)([/_.-]|$)")

    fun filter(playlist: String): String {
        val lines = playlist.lines()
        if (lines.none { it.startsWith("#EXTINF") }) return playlist
        // 无 ENDLIST = 直播/动态清单，裁剪会破坏滑动窗口，原样返回；
        // 含 BYTERANGE 的清单多分片共用同一媒体文件，按 URI 删会连带误删，整体保留。
        if (lines.none { it.trim() == "#EXT-X-ENDLIST" }) return playlist
        if (lines.any { it.trim().startsWith("#EXT-X-BYTERANGE") }) return playlist
        val segments = mutableListOf<Segment>()
        val segmentLine = mutableListOf<Int>() // 每段 URI 所在行号
        var pendingDuration: Double? = null
        var pendingDiscontinuity = false
        lines.forEachIndexed { index, line ->
            val trimmed = line.trim()
            when {
                trimmed.startsWith("#EXT-X-DISCONTINUITY") && !trimmed.startsWith("#EXT-X-DISCONTINUITY-SEQUENCE") ->
                    pendingDiscontinuity = true
                trimmed.startsWith("#EXTINF:") ->
                    pendingDuration = trimmed.removePrefix("#EXTINF:").substringBefore(',').toDoubleOrNull()
                trimmed.isNotEmpty() && !trimmed.startsWith("#") -> {
                    segments += Segment(pendingDuration ?: 0.0, trimmed, pendingDiscontinuity)
                    segmentLine += index
                    pendingDuration = null; pendingDiscontinuity = false
                }
            }
        }
        if (segments.size < 6) return playlist
        val adIndices = adSegmentIndices(segments)
        // 广告占比过半多半是误判（正片异源 CDN），整表保留不冒险。
        if (adIndices.isEmpty() || adIndices.size * 2 >= segments.size) return playlist
        // 按分片序号精确删除（同 URI 多段只删命中段），连同其 EXTINF 行。
        val dropLines = mutableSetOf<Int>()
        adIndices.forEach { segIndex ->
            val uriLine = segmentLine[segIndex]
            dropLines += uriLine
            var i = uriLine - 1
            while (i >= 0 && lines[i].trim().startsWith("#") &&
                !lines[i].trim().startsWith("#EXT-X-DISCONTINUITY")) {
                if (lines[i].trim().startsWith("#EXTINF:")) { dropLines += i; break }
                i--
            }
        }
        return lines.filterIndexed { index, _ -> index !in dropLines }.joinToString("\n")
    }

    /** 判定广告分片序号集合（可单测）；同 URI 多段各自独立判定。 */
    fun adSegmentIndices(segments: List<Segment>): Set<Int> {
        if (segments.size < 6) return emptySet()
        val hosts = segments.map { hostOf(it.uri) }.filter { it.isNotEmpty() }
        val mainHost = hosts.groupingBy { it }.eachCount().maxByOrNull { it.value }?.key.orEmpty()
        val durations = segments.map { it.duration }.filter { it > 0 }.sorted()
        val median = when {
            durations.isEmpty() -> 0.0
            durations.size % 2 == 1 -> durations[durations.size / 2]
            else -> (durations[durations.size / 2 - 1] + durations[durations.size / 2]) / 2.0
        }
        return segments.indices.filter { index ->
            val seg = segments[index]
            val host = hostOf(seg.uri)
            val foreign = host.isNotEmpty() && mainHost.isNotEmpty() && host != mainHost
            val marked = adMark.containsMatchIn(seg.uri)
            val short = median > 0 && seg.duration > 0 && seg.duration <= median * 0.6
            (foreign || marked) && short
        }.toSet()
    }

    /** 判定广告分片 URI 集合（兼容旧调用；精确删除请用 adSegmentIndices）。 */
    fun adSegmentUris(segments: List<Segment>): Set<String> =
        adSegmentIndices(segments).map { segments[it].uri }.toSet()

    private fun hostOf(uri: String): String =
        // 去端口/用户信息：同 CDN 不同端口不是异源广告。
        Regex("(?i)^https?://(?:[^/@]+@)?([^/:]+)").find(uri)?.groupValues?.get(1)?.lowercase().orEmpty()
}
