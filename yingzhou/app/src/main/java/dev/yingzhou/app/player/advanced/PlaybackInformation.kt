package dev.yingzhou.app.player.advanced

import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.Format
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import dev.yingzhou.app.AppGraph
import dev.yingzhou.app.player.PlaybackItem

/** 优化50：含播放地址（用户主动点播放数据才看、可复制）；不含请求头/extend。 */
data class PlaybackInformationSnapshot(
    val source: String,
    val line: String,
    val episode: String,
    val kernel: String,
    val container: String,
    val video: String,
    val audio: String,
    val position: String,
    val duration: String,
    val buffered: String,
    val url: String = "",
    /** 真实网速估计/缓冲健康（PlaybackHealthRules 口径）。 */
    val bandwidth: String = "",
    val bufferedAhead: String = "",
    val bufferHealth: String = "",
)

@OptIn(UnstableApi::class)
object PlaybackInformation {
    fun read(item: PlaybackItem, player: Player, kernelId: String = "exo",
        bandwidthBps: Long? = null): PlaybackInformationSnapshot {
        val tracks = runCatching {
            if (player.isCommandAvailable(Player.COMMAND_GET_TRACKS)) player.currentTracks else Tracks.EMPTY
        }.getOrDefault(Tracks.EMPTY)
        val exo = player as? ExoPlayer
        // Exo's current input Format is more accurate than the adaptive group's variants.
        val video = runCatching { exo?.videoFormat }.getOrNull() ?: selectedFormat(tracks, C.TRACK_TYPE_VIDEO)
        val audio = runCatching { exo?.audioFormat }.getOrNull() ?: selectedFormat(tracks, C.TRACK_TYPE_AUDIO)
        // Use the accepted item's original identity, never the UI's newly active source.
        // Read an already loaded local catalog only; this does not resolve or request media.
        val localName = runCatching {
            AppGraph.content.local.state.value.entries.firstOrNull {
                it.id == item.sourceId || (item.pythonPath.isNotBlank() && it.path == item.pythonPath)
            }?.name
        }.getOrNull()
        val source = item.subscriptionSite?.name?.takeIf { it.isNotBlank() }
            ?: localName?.takeIf { it.isNotBlank() }
            ?: dev.yingzhou.app.data.FriendlySourceName.of(item.pythonPath, item.sourceKind.ifBlank { "未知来源" })
        val container = listOfNotNull(video?.containerMimeType, audio?.containerMimeType,
            item.data.format.takeIf { it.isNotBlank() }).distinct().joinToString(" · ").ifBlank { "尚未识别" }
        val line = item.groups.getOrNull(item.groupIndex)?.name?.ifBlank { "未命名线路" } ?: "未知线路"
        val total = item.groups.getOrNull(item.groupIndex)?.episodes?.size ?: 0
        val episode = if (item.episodeIndex in 0 until total) "${item.episodeName}（${item.episodeIndex + 1}/$total）"
            else item.episodeName.ifBlank { "未知选集" }
        return PlaybackInformationSnapshot(
            source = PlaybackTrackSelection.safeText(source), line = PlaybackTrackSelection.safeText(line),
            episode = PlaybackTrackSelection.safeText(episode), kernel = when (kernelId.lowercase()) {
                "ijk" -> "IJKPlayer"; "mpv" -> "MPV"; else -> "Exo / Media3 1.8.1" },
            container = PlaybackTrackSelection.safeText(container),
            video = video?.let(PlaybackTrackSelection::formatLabel) ?: "尚未选择视频轨",
            audio = audio?.let(PlaybackTrackSelection::formatLabel) ?: "尚未选择音轨",
            position = time { player.currentPosition }, duration = time { player.duration },
            buffered = time { player.totalBufferedDuration }, url = item.data.url.trim(),
            bandwidth = PlaybackHealthRules.bandwidthLabel(bandwidthBps),
            bufferedAhead = PlaybackHealthRules.aheadLabel(aheadMs(player)),
            bufferHealth = PlaybackHealthRules.healthLabel(
                runCatching { player.playbackState }.getOrDefault(0), aheadMs(player)),
        )
    }

    private fun selectedFormat(tracks: Tracks, type: Int): Format? {
        tracks.groups.filter { it.type == type }.forEach { group ->
            (0 until group.length).firstOrNull { group.isTrackSelected(it) }?.let { return group.getTrackFormat(it) }
        }
        return null
    }

    private fun aheadMs(player: Player): Long = runCatching {
        PlaybackHealthRules.bufferedAheadMs(
            player.bufferedPosition, player.currentPosition, player.duration)
    }.getOrDefault(0L)

    private inline fun time(read: () -> Long): String = runCatching { PlaybackTrackSelection.timeLabel(read()) }.getOrDefault("未知")
}
