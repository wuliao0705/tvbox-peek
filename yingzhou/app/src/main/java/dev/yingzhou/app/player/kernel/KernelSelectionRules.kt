package dev.yingzhou.app.player.kernel

/**
 * 播放内核设置（2026-12-24 预览核对补齐，2026-12-26 改名）纯逻辑：
 * 内核选择四档 自动/Media3/MPV/IJK；「自动」不是第四个内核，
 * 是按片源特征选核的策略，失败仍走既有回退链。
 * 专属区随所选内核动态出现：每核只露自己的项，不摆假开关。
 */
object KernelSelectionRules {
    const val AUTO = "auto"
    val SELECTIONS = listOf(AUTO, "exo", "mpv", "ijk")

    /** 落盘值归一：只认四档，未知/空回自动（预览默认档）。 */
    fun normalizeSelection(id: String?): String =
        id?.trim()?.lowercase()?.takeIf { it in SELECTIONS } ?: AUTO

    fun isAuto(id: String?): Boolean = normalizeSelection(id) == AUTO

    fun selectionTitle(id: String?): String = when (normalizeSelection(id)) {
        AUTO -> "自动"; "mpv" -> "MPV"; "ijk" -> "IJK"; else -> "Media3"
    }

    /**
     * 自动选核：直播/老格式走 IJK，MKV/ASS/多音轨提示走 MPV，其余 Media3。
     * 只从可用集里选；目标核不可用时回 Media3（回退链再兜底）。
     * 特征只看地址/格式/字幕提示文本，不猜编码。
     */
    fun autoPick(url: String, format: String = "", subtitle: String = "",
        live: Boolean = false, usable: Set<String>): String {
        val hint = (url + " " + format + " " + subtitle).lowercase()
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val want = when {
            live -> "ijk"
            path.endsWith(".flv") || path.endsWith(".rmvb") || path.endsWith(".rm") ||
                path.endsWith(".avi") || path.endsWith(".wmv") || path.endsWith(".ts") -> "ijk"
            path.endsWith(".mkv") || hint.contains(".ass") || hint.contains("ass字幕") ||
                hint.contains("多音轨") -> "mpv"
            else -> "exo"
        }
        return if (want in usable) want else "exo"
    }

    /** 专属区条目（key/标题/说明）：设置页按此渲染，顺序即预览顺序。 */
    data class ExclusiveItem(val key: String, val title: String, val detail: String)

    fun exclusiveItems(selection: String?): List<ExclusiveItem> = when (normalizeSelection(selection)) {
        AUTO -> listOf(
            ExclusiveItem("auto-rule", "自动选核",
                "按片源自动选 Media3/MPV/IJK，专属项随实际内核出现；失败自动换下一个"),
            ExclusiveItem("auto-live", "直播走 IJK", "直播小缓冲、直播边缘起播"),
            ExclusiveItem("auto-mkv", "MKV/ASS 走 MPV", "多音轨与特效字幕优先 MPV"),
        )
        "mpv" -> listOf(
            ExclusiveItem("mpv-decode", "解码方式", "硬解 / 软解 / 混合，只在 MPV 内核出现"),
            ExclusiveItem("mpv-upscale", "低清片源实时放大增强", "超分三档，低端机建议快速档"),
            ExclusiveItem("mpv-hdr", "杜比视界 / HDR10 显示", "直通保留原始亮度，不支持时转 SDR 不发灰"),
            ExclusiveItem("mpv-ass", "特效字幕完整呈现", "完整渲染字体特效定位，卡顿时降简化"),
        )
        "ijk" -> listOf(
            ExclusiveItem("ijk-threads", "搜索线程", "分片搜索并发，老片源兼容"),
            ExclusiveItem("ijk-first-frame", "首帧缓冲", "攒够即出画，不套用点播缓冲预设"),
            ExclusiveItem("ijk-compat", "老片源兼容", "FLV/RMVB/AVI 等老格式与直播优先"),
        )
        else -> listOf(
            ExclusiveItem("exo-buffer", "智能缓冲", "按网速与码率动态调缓冲，网好少缓冲快起播"),
            ExclusiveItem("exo-cache", "播放缓存", "边播边存，拖动不重拉"),
            ExclusiveItem("exo-ass", "ASS 字幕", "Media3 / MPV 可用"),
            ExclusiveItem("exo-audio", "音频输出 / 音量均衡", "响度均衡与音频焦点在 Media3 生效"),
        )
    }
}
