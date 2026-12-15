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
                    group.isSupported && group.isTrackSupported(index), group.isTrackSelected(index))
            }
        }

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

    fun formatLabel(format: Format): String = buildList {
        val language = safeText(format.language).takeIf { it.isNotBlank() && it != "und" }
        if (language != null) add(runCatching { Locale.forLanguageTag(language).getDisplayName(Locale.SIMPLIFIED_CHINESE) }
            .getOrDefault(language).ifBlank { language })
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
