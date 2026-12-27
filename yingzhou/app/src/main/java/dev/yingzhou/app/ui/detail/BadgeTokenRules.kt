package dev.yingzhou.app.ui.detail

// 作者：无聊
/**
 * 徽章规格 token 纯规则（详情/播放下半区/横屏徽章行共用，可单测）。
 *
 * 哥哥口径（2026-12-25）：真实识别到的都显示——分辨率 / HDR·杜比
 * 视界 / 视频编码 / 音频（全景声·编码·声道）/ 字幕 / 评级 / 产地，
 * 一项一枚徽章，不再单选一枚、不折叠成 +N；无数据不编：只认来源
 * 文本明写的 token（备注/类型/片名/线路名/集名/语言字段），
 * 「高清/蓝光」不算规格，「无字幕」不算有字幕。
 */
internal object BadgeTokenRules {

    private val dolbyVision = Regex("""(?i)dolby\s*vision|杜比视界""")
    private val hdr = Regex("""(?i)(?<![0-9a-z])hdr10\+?(?![0-9a-z])|(?<![0-9a-z])hdr(?![0-9a-z])""")
    private val uhd = Regex("""(?i)(?<![0-9a-z])(4k|2160p|uhd)(?![0-9a-z])""")
    private val qhd = Regex("""(?i)(?<![0-9a-z])(1440p|2k)(?![0-9a-z])""")
    private val fhd = Regex("""(?i)(?<![0-9a-z])(1080p|fhd)(?![0-9a-z])""")
    private val hd = Regex("""(?i)(?<![0-9a-z])(720p|480p)(?![0-9a-z])""")
    private val hevc = Regex("""(?i)(?<![0-9a-z])(hevc|h\.?265|x265)(?![0-9a-z])""")
    private val av1 = Regex("""(?i)(?<![0-9a-z])av1(?![0-9a-z])""")
    private val avc = Regex("""(?i)(?<![0-9a-z])(avc|h\.?264|x264)(?![0-9a-z])""")
    private val vp9 = Regex("""(?i)(?<![0-9a-z])vp9(?![0-9a-z])""")
    private val atmos = Regex("""(?i)dolby\s*atmos|杜比全景声|(?<![0-9a-z])atmos(?![0-9a-z])""")
    private val eac3 = Regex("""(?i)(?<![0-9a-z])e-?ac-?3(?![0-9a-z])""")
    private val ac3 = Regex("""(?i)(?<![0-9a-z])ac-?3(?![0-9a-z])""")
    private val dts = Regex("""(?i)(?<![0-9a-z])dts(?:-hd)?(?![0-9a-z])""")
    private val truehd = Regex("""(?i)(?<![0-9a-z])truehd(?![0-9a-z])""")
    private val aac = Regex("""(?i)(?<![0-9a-z])aac(?![0-9a-z])""")
    private val flac = Regex("""(?i)(?<![0-9a-z])flac(?![0-9a-z])""")
    private val opus = Regex("""(?i)(?<![0-9a-z])opus(?![0-9a-z])""")
    private val channels = Regex("""(?<![0-9.])(7\.1|5\.1)(?![0-9])""")
    private val frameRate = Regex("""(?i)(?<![0-9])(120|60)\s*(?:fps|帧)""")
    private val ageRating = Regex(
        """(?i)(?<![0-9a-z])(tv-ma|tv-14|tv-pg|tv-y7|pg-13|nc-17)(?![0-9a-z])""")
    private val agePlus = Regex("""(?<![0-9])(18|16|15|13|12)\+""")

    /** 分辨率只取最高一档（同片多线路规格不一时不摆两枚互相打架）。 */
    fun resolutionLabel(text: String): String? = when {
        uhd.containsMatchIn(text) -> "4K"
        qhd.containsMatchIn(text) -> "1440P"
        fhd.containsMatchIn(text) -> "1080P"
        hd.containsMatchIn(text) ->
            hd.find(text)?.groupValues?.getOrNull(1)?.uppercase()
        else -> null
    }

    /** 字幕只认明写；「无字幕/无中字」是明确没有，不摆。 */
    fun subtitleLabel(text: String): String? {
        val clean = text.replace("无字幕", "").replace("无中字", "")
            .replace("没有字幕", "")
        return when {
            clean.contains("中英双字") || clean.contains("双语字幕") -> "中英双字"
            clean.contains("内嵌字幕") -> "内嵌字幕"
            clean.contains("外挂字幕") -> "外挂字幕"
            clean.contains("中文字幕") || clean.contains("中字") -> "中字"
            clean.contains("英文字幕") || clean.contains("英字") -> "英字"
            clean.contains("字幕") -> "字幕"
            else -> null
        }
    }

    /** 评级只认明写分级 token，不从类型/片名猜。 */
    fun ageRatingLabel(text: String): String? {
        ageRating.find(text)?.groupValues?.getOrNull(1)?.let {
            return it.uppercase()
        }
        agePlus.find(text)?.groupValues?.getOrNull(1)?.let { return "$it+" }
        if (text.contains("R级") || text.contains("限制级")) return "R级"
        return null
    }

    /**
     * 全部规格徽章（一项一枚，展示序固定）：分辨率 → 杜比视界 →
     * HDR → 视频编码 → 帧率 → 全景声 → 音频编码 → 声道 → 字幕 → 评级。
     * 杜比视界与 HDR 同明写时两枚都摆（都识别到就都显示）。
     */
    fun specLabels(sources: List<String>): List<String> {
        val text = sources.joinToString(" ") { it.trim() }
        if (text.isBlank()) return emptyList()
        val labels = mutableListOf<String>()
        resolutionLabel(text)?.let { labels += it }
        if (dolbyVision.containsMatchIn(text)) labels += "杜比视界"
        if (hdr.containsMatchIn(text)) labels += "HDR"
        when {
            hevc.containsMatchIn(text) -> labels += "HEVC"
            av1.containsMatchIn(text) -> labels += "AV1"
            avc.containsMatchIn(text) -> labels += "AVC"
            vp9.containsMatchIn(text) -> labels += "VP9"
        }
        frameRate.find(text)?.groupValues?.getOrNull(1)
            ?.let { labels += "${it}帧" }
        if (atmos.containsMatchIn(text)) labels += "杜比全景声"
        when {
            eac3.containsMatchIn(text) -> labels += "E-AC3"
            truehd.containsMatchIn(text) -> labels += "TrueHD"
            dts.containsMatchIn(text) -> labels += "DTS"
            ac3.containsMatchIn(text) -> labels += "AC3"
            aac.containsMatchIn(text) -> labels += "AAC"
            flac.containsMatchIn(text) -> labels += "FLAC"
            opus.containsMatchIn(text) -> labels += "Opus"
        }
        channels.find(text)?.groupValues?.getOrNull(1)?.let { labels += it }
        subtitleLabel(text)?.let { labels += it }
        ageRatingLabel(text)?.let { labels += it }
        // 多平台徽章（与 MediaBadges.forVod 同口径、受平台开关约束）：
        // 详情/播放规格行此前不出平台，写了几个平台显几个。
        labels += dev.yingzhou.app.data.MediaBadges
            .platformBadges(text).map { it.label }
        return labels.distinct()
    }

    /** 产地徽章：真实 area 字段清洗后原样，空/占位不摆，过长不塞徽章。 */
    fun areaLabel(area: String): String? {
        val clean = cleanDetailMeta(area)
        return clean.takeIf { it.isNotBlank() && it.length <= 12 }
    }
}
