package dev.yingzhou.app.ui.player

/**
 * 参考录屏（2026-12-25）播放器控件层纯逻辑：编码徽章、网速、±10 秒。
 *
 * 徽章只认真实轨道 Format 字段，识别不到就不摆，绝不写死
 * 720P/SDR/AVC/AAC/8BIT 冒充。位深 Format 无可靠字段：仅
 * HEVC Main10 编码串可判 10BIT，其余不摆位深徽章。
 */
object PlayerReferenceChromeRules {

    const val SEEK_STEP_MS = 10_000L

    fun seekStepTargetMs(positionMs: Long, durationMs: Long, forward: Boolean): Long {
        val delta = if (forward) SEEK_STEP_MS else -SEEK_STEP_MS
        val target = positionMs + delta
        return if (durationMs > 0) target.coerceIn(0L, durationMs)
        else target.coerceAtLeast(0L)
    }

    /** Media3 ColorInfo colorTransfer：3=SDR，6=ST2084，7=HLG。 */
    fun dynamicRangeLabel(colorTransfer: Int): String? = when (colorTransfer) {
        6, 7 -> "HDR"
        3 -> "SDR"
        else -> null
    }

    fun resolutionLabel(width: Int, height: Int): String? {
        if (width <= 0 || height <= 0) return null
        val p = minOf(width, height)
        return when {
            p >= 2000 -> "4K"
            p >= 1000 -> "1080P"
            p >= 700 -> "720P"
            p >= 460 -> "480P"
            else -> "${p}P"
        }
    }

    fun videoCodecLabel(mime: String?, codecs: String?): String? {
        val text = "${mime.orEmpty()} ${codecs.orEmpty()}".lowercase()
        return when {
            "av01" in text || "av1" in text -> "AV1"
            "hev" in text || "h265" in text || "x265" in text -> "HEVC"
            "avc" in text || "h264" in text || "x264" in text -> "AVC"
            "vp9" in text || "vp09" in text -> "VP9"
            "vp8" in text -> "VP8"
            "mpeg" in text || "mp4v" in text -> "MPEG"
            else -> null
        }
    }

    fun bitDepthLabel(codecs: String?): String? {
        val text = codecs.orEmpty().lowercase()
        // hev1.2 / hvc1.2 为 HEVC Main10；其余无可靠判据不摆。
        return if (text.startsWith("hev1.2") || text.startsWith("hvc1.2")) "10BIT" else null
    }

    fun audioCodecLabel(mime: String?, codecs: String?): String? {
        val text = "${mime.orEmpty()} ${codecs.orEmpty()}".lowercase()
        return when {
            "eac3" in text || "ec-3" in text -> "E-AC3"
            "ac3" in text || "ac-3" in text -> "AC3"
            "mp4a" in text || "aac" in text -> "AAC"
            "truehd" in text -> "TrueHD"
            "opus" in text -> "Opus"
            "flac" in text -> "FLAC"
            "dts" in text -> "DTS"
            "mpeg" in text || "mp3" in text -> "MP3"
            "vorbis" in text -> "Vorbis"
            else -> null
        }
    }

    fun channelLabel(channels: Int): String? = when (channels) {
        1 -> "单声道"
        2 -> "立体声"
        6 -> "5.1"
        8 -> "7.1"
        in 3..16 -> "${channels}声道"
        else -> null
    }

    /** 字幕轨徽章：真实字幕轨语言（zh→中字、en→英字），无轨不摆。 */
    fun subtitleLabel(language: String?, hasSubtitleTrack: Boolean): String? {
        if (!hasSubtitleTrack) return null
        return when (language?.trim()?.lowercase()?.substringBefore('-')
            ?.substringBefore('_')) {
            "zh", "chi", "zho", "cn" -> "中字"
            "en", "eng" -> "英字"
            "ja", "jpn" -> "日字"
            "ko", "kor" -> "韩字"
            else -> "字幕"
        }
    }

    /** 参考顶栏徽章行：分辨率 · 动态范围 · 视频编码 · 音频编码 · 声道 · 位深 · 字幕。 */
    fun codecBadges(
        width: Int, height: Int,
        videoMime: String?, videoCodecs: String?, colorTransfer: Int,
        audioMime: String?, audioCodecs: String?, channels: Int,
        subtitle: String? = null,
    ): List<String> = listOfNotNull(
        resolutionLabel(width, height),
        dynamicRangeLabel(colorTransfer),
        videoCodecLabel(videoMime, videoCodecs),
        audioCodecLabel(audioMime, audioCodecs),
        channelLabel(channels),
        bitDepthLabel(videoCodecs),
        subtitle?.takeIf { it.isNotBlank() },
    ).distinct()

    /**
     * 横屏徽章合并去重：真实轨道徽章（[codec]）比文本 token 精确，
     * 在场时沉浸行里的画质/编码合并徽章让位，不摆两枚 1080P/HEVC；
     * 评分/产地/音频字幕评级/线路保留。返回应保留的沉浸徽章下标集
     * 的等价纯判定：按 kind 名过滤（QUALITY/CODEC 在 codec 非空时去）。
     */
    fun keepImmersiveKind(kindName: String, codecBadgeCount: Int): Boolean =
        codecBadgeCount == 0 || kindName !in setOf("QUALITY", "CODEC")

    fun networkSpeedLabel(bytesPerSecond: Long): String? {
        if (bytesPerSecond <= 0) return null
        return when {
            bytesPerSecond >= 1024L * 1024 ->
                "%.1f MB/s".format(java.util.Locale.ROOT, bytesPerSecond / 1048576.0)
            bytesPerSecond >= 1024 ->
                "%.0f KB/s".format(java.util.Locale.ROOT, bytesPerSecond / 1024.0)
            else -> "$bytesPerSecond B/s"
        }
    }

    /** 左右侧键与底部扩展键只在全屏摆，内嵌小窗保持紧凑不挤画面。 */
    fun showSideKeys(fullscreen: Boolean): Boolean = fullscreen
    // -10/+10 竖横屏都摆左下（哥哥 2026-12-26：左下不能空）。
    fun showSeekStepKeys(fullscreen: Boolean): Boolean = true
    fun showTimerKey(fullscreen: Boolean, timerActive: Boolean): Boolean =
        fullscreen || timerActive
}
