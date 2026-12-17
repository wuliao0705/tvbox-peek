package dev.yingzhou.app.player

/**
 * 播放能力协商（蒸馏自 OpalPlayer/OpalPlayer 的媒体服务器客户端思路，只学概念，GPL 不抄代码）。
 * 按容器/编码/字幕/码率与设备、服务器能力决定直放/换封装/转码/不可播，并给出原因；
 * 未知能力保守处理，服务器禁用转码时绝不选转码。只做决策不做 IO。
 */
object PlaybackCapabilityResolver {
    enum class Mode { DIRECT_PLAY, REMUX, TRANSCODE, UNPLAYABLE }
    data class Media(val container: String, val videoCodec: String = "", val audioCodec: String = "",
        val subtitleFormat: String = "", val bitrateKbps: Int = 0)
    data class Device(val containers: Set<String>, val videoCodecs: Set<String>, val audioCodecs: Set<String>,
        val subtitleFormats: Set<String> = emptySet(), val maxBitrateKbps: Int = 0)
    data class Server(val canRemux: Boolean = false, val canTranscode: Boolean = false, val canBurnSubtitles: Boolean = false)
    data class Decision(val mode: Mode, val burnSubtitles: Boolean, val reason: String)

    private fun norm(s: String) = s.trim().lowercase()
    private fun supported(value: String, set: Set<String>) =
        value.isBlank() || set.any { norm(it) == norm(value) }

    fun resolve(media: Media, device: Device, server: Server): Decision {
        val containerOk = supported(media.container, device.containers)
        val videoOk = supported(media.videoCodec, device.videoCodecs)
        val audioOk = supported(media.audioCodec, device.audioCodecs)
        val subOk = supported(media.subtitleFormat, device.subtitleFormats)
        val bitrateOk = device.maxBitrateKbps <= 0 || media.bitrateKbps <= 0 || media.bitrateKbps <= device.maxBitrateKbps
        val burn = !subOk && media.subtitleFormat.isNotBlank()
        if (containerOk && videoOk && audioOk && bitrateOk && !burn)
            return Decision(Mode.DIRECT_PLAY, false, "容器/编码/字幕/码率均受支持，直放")
        if (videoOk && audioOk && bitrateOk && !containerOk) {
            if (server.canRemux) return Decision(Mode.REMUX, burn && server.canBurnSubtitles, "仅容器不兼容，换封装")
            if (server.canTranscode) return Decision(Mode.TRANSCODE, burn && server.canBurnSubtitles, "容器不兼容且不能换封装，转码")
            return Decision(Mode.UNPLAYABLE, false, "容器不兼容，服务器不能换封装也不能转码")
        }
        if (containerOk && videoOk && audioOk && bitrateOk && burn) {
            if (server.canBurnSubtitles && server.canTranscode)
                return Decision(Mode.TRANSCODE, true, "仅字幕不兼容，烧录字幕转码")
            return Decision(Mode.DIRECT_PLAY, false, "字幕不兼容但可无字幕直放（不静默烧录）")
        }
        // 编码不兼容或码率超限
        if (server.canTranscode)
            return Decision(Mode.TRANSCODE, burn && server.canBurnSubtitles,
                if (!bitrateOk) "码率超设备上限，转码降码率" else "编码不兼容，转码")
        return Decision(Mode.UNPLAYABLE, false,
            if (!bitrateOk) "码率超限且服务器禁用转码" else "编码不兼容且服务器禁用转码")
    }
}
