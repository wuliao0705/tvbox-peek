package dev.yingzhou.app.player.advanced

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.TrackGroup
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.TrackSelectionParameters
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import java.util.Locale

@OptIn(UnstableApi::class)
data class PlaybackTrackChoice(
    val group: TrackGroup,
    val index: Int,
    val label: String,
    val supported: Boolean,
    val selected: Boolean,
    /** per-show 记忆用的稳定描述符（语言/标签/编码），不含易失效的 group/index。 */
    val descriptor: TrackDescriptor = TrackDescriptor(),
)

/** Read/mutate Player only on its application looper. Never rebuild parameters from defaults:
 * doing so would lose choices and constraints for unrelated track types.
 */
@OptIn(UnstableApi::class)
object PlaybackTrackSelection {
    fun validType(type: Int): Boolean = type == C.TRACK_TYPE_AUDIO || type == C.TRACK_TYPE_VIDEO || type == C.TRACK_TYPE_TEXT
    fun title(type: Int): String = when (type) {
        C.TRACK_TYPE_AUDIO -> "音轨"
        C.TRACK_TYPE_VIDEO -> "视频轨"
        C.TRACK_TYPE_TEXT -> "字幕"
        else -> "轨道"
    }

    fun choices(tracks: Tracks, type: Int): List<PlaybackTrackChoice> = tracks.groups
        .filter { it.type == type }.flatMap { group ->
            (0 until group.length).map { index ->
                PlaybackTrackChoice(group.mediaTrackGroup, index,
                    "${formatLabel(group.getTrackFormat(index))} · 轨道 ${index + 1}",
                    group.isSupported && group.isTrackSupported(index), group.isTrackSelected(index),
                    descriptor(group.getTrackFormat(index)))
            }
        }

    /** Format -> 稳定描述符。label/id 是不可信元数据，先脱敏再落盘。 */
    fun descriptor(format: Format): TrackDescriptor = TrackDescriptor(
        language = safeText(format.language), label = safeText(format.label),
        id = safeText(format.id), mimeType = safeText(format.sampleMimeType),
        codecs = safeText(format.codecs), channelCount = format.channelCount,
        roleFlags = format.roleFlags,
    ).normalized()

    fun isAutomatic(parameters: TrackSelectionParameters, type: Int): Boolean =
        type !in parameters.disabledTrackTypes && parameters.overrides.values.none { it.type == type }

    fun automatic(parameters: TrackSelectionParameters, type: Int): TrackSelectionParameters {
        require(validType(type))
        return parameters.buildUpon().clearOverridesOfType(type).setTrackTypeDisabled(type, false).build()
    }

    fun subtitlesOff(parameters: TrackSelectionParameters): TrackSelectionParameters =
        parameters.buildUpon().clearOverridesOfType(C.TRACK_TYPE_TEXT).setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()

    /** null = stale group, unsupported track or mismatched type. Never apply stale overrides. */
    fun select(parameters: TrackSelectionParameters, tracks: Tracks, type: Int,
        group: TrackGroup, index: Int): TrackSelectionParameters? {
        if (!validType(type)) return null
        val live = tracks.groups.firstOrNull { it.type == type && it.mediaTrackGroup == group } ?: return null
        if (index !in 0 until live.length || !live.isSupported || !live.isTrackSupported(index)) return null
        return parameters.buildUpon().setTrackTypeDisabled(type, false)
            .setOverrideForType(TrackSelectionOverride(live.mediaTrackGroup, index)).build()
    }

    /** Listening mode disables the actual video renderer, preserving audio and all overrides. */
    fun audioMode(parameters: TrackSelectionParameters, enabled: Boolean): TrackSelectionParameters =
        parameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_VIDEO, enabled).build()

    /**
     * 语言码 -> 中文名。容器里常见 ISO 639-2 三字母码（chi/eng/jpn…），
     * Locale.forLanguageTag 只认 BCP47，对 chi 会原样返回，面板里就是一串码。
     * 先查三字母映射（含书目/术语两套 chi/zho 这类），再走 Locale，最后回退原码。
     * 学 OneFilm 0.1.60「音轨语言码显示中文名（chi → 中文）」。
     */
    fun languageDisplayName(raw: String?): String? {
        val code = safeText(raw).trim().lowercase(Locale.ROOT)
            .takeIf { it.isNotBlank() && it != "und" && it != "unknown" } ?: return null
        ISO639_2_NAMES[code]?.let { return it }
        val primary = code.substringBefore('-').substringBefore('_')
        ISO639_2_NAMES[primary]?.let { return it }
        val display = runCatching {
            Locale.forLanguageTag(code.replace('_', '-'))
                .getDisplayName(Locale.SIMPLIFIED_CHINESE)
        }.getOrDefault("")
        return display.takeIf { it.isNotBlank() && !it.equals(code, ignoreCase = true) } ?: code
    }

    private val ISO639_2_NAMES = mapOf(
        "zh" to "中文", "en" to "英语", "ja" to "日语", "ko" to "韩语",
        "chi" to "中文", "zho" to "中文", "cmn" to "普通话", "yue" to "粤语",
        "eng" to "英语", "jpn" to "日语", "kor" to "韩语", "fra" to "法语", "fre" to "法语",
        "deu" to "德语", "ger" to "德语", "spa" to "西班牙语", "rus" to "俄语",
        "ita" to "意大利语", "por" to "葡萄牙语", "ara" to "阿拉伯语", "hin" to "印地语",
        "tha" to "泰语", "vie" to "越南语", "ind" to "印尼语", "msa" to "马来语", "may" to "马来语",
        "fil" to "菲律宾语", "tgl" to "他加禄语", "ben" to "孟加拉语", "tam" to "泰米尔语",
        "tel" to "泰卢固语", "urd" to "乌尔都语", "fas" to "波斯语", "per" to "波斯语",
        "tur" to "土耳其语", "nld" to "荷兰语", "dut" to "荷兰语", "pol" to "波兰语",
        "ukr" to "乌克兰语", "ces" to "捷克语", "cze" to "捷克语", "swe" to "瑞典语",
        "dan" to "丹麦语", "nor" to "挪威语", "fin" to "芬兰语", "ell" to "希腊语", "gre" to "希腊语",
        "heb" to "希伯来语", "mya" to "缅甸语", "bur" to "缅甸语", "khm" to "高棉语",
        "lao" to "老挝语", "mon" to "蒙古语", "uig" to "维吾尔语", "kaz" to "哈萨克语",
        "uzb" to "乌兹别克语", "kir" to "吉尔吉斯语", "tgk" to "塔吉克语",
    )

    fun formatLabel(format: Format): String = buildList {
        val languageName = languageDisplayName(format.language)
        if (languageName != null) add(languageName)
        // 轨道自带标签（如「中文 SDH」「Commentary」）此前被丢弃，面板里分不清同语言多轨。
        safeText(format.label).trim().takeIf {
            it.isNotBlank() && !it.equals(languageName, ignoreCase = true) &&
                !it.equals(safeText(format.language).trim(), ignoreCase = true)
        }?.let(::add)
        safeText(format.sampleMimeType).takeIf { it.isNotBlank() }?.let(::add)
        safeText(format.codecs).takeIf { it.isNotBlank() }?.let(::add)
        if (format.width > 0 && format.height > 0) add("${format.width} × ${format.height}")
        if (format.frameRate.isFinite() && format.frameRate > 0f) add("${decimal(format.frameRate)} fps")
        if (format.bitrate > 0) add("${format.bitrate / 1000} kbps")
        if (format.channelCount > 0) add("${format.channelCount} 声道")
        if (format.sampleRate > 0) add("${format.sampleRate} Hz")
    }.joinToString(" · ").ifBlank { "未标注格式" }

    /** Format labels and source names are untrusted metadata; do not expose embedded URLs. */
    fun safeText(value: String?): String = value.orEmpty()
        .replace(Regex("(?i)(?:[a-z][a-z0-9+.-]*://|(?:https?|file|content):|www\\.)\\S+"), "[地址已隐藏]")
        .replace(Regex("[\\p{Cntrl}]"), " ").take(240)

    fun timeLabel(ms: Long): String {
        if (ms < 0L || ms == C.TIME_UNSET) return "未知"
        val seconds = ms / 1000L
        return if (seconds >= 3600L) "%d:%02d:%02d".format(Locale.ROOT, seconds / 3600L, seconds / 60L % 60L, seconds % 60L)
        else "%d:%02d".format(Locale.ROOT, seconds / 60L, seconds % 60L)
    }

    private fun decimal(value: Float): String = String.format(Locale.ROOT, "%.2f", value).trimEnd('0').trimEnd('.')
}
