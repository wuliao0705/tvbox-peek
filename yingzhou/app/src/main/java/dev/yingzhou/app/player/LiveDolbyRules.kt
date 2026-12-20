package dev.yingzhou.app.player

/**
 * GoodBoy 学习落地（纯逻辑，可单测）：直播起播缓冲档 + 杜比音轨自动切核判定。
 *
 * 直播与点播分开：点播继续用用户选的 BufferPreset（默认 QUICK 300ms 起播），
 * 直播固定用本档——起播攒约 500ms、卡顿恢复约 1000ms、最大缓冲约 15s，
 * 并从直播边缘起播（Exo LiveConfiguration 小目标偏移 + 默认位置，
 * 不套历史续播进度）。缓冲攒太多只会离直播边缘越来越远、切台越等越久。
 */
object LiveDolbyRules {

    /** 直播缓冲档（毫秒）。min 必须 ≥ rebuffer（DefaultLoadControl 断言）。 */
    data class LiveBuffer(
        val minMs: Int = 5_000,
        val maxMs: Int = 15_000,
        val startMs: Int = 500,
        val rebufferMs: Int = 1_000,
        /** 直播边缘目标偏移：离边缘约 3s 起播，兼顾抗抖与低延迟。 */
        val targetOffsetMs: Long = 3_000,
        val minOffsetMs: Long = 1_000,
        val maxOffsetMs: Long = 10_000,
    )

    val LIVE_BUFFER = LiveBuffer()

    /** 来源类型是否直播（SourceKind.LIVE / AdapterKind.LIVE_M3U / LIVE_TXT）。 */
    fun isLiveSourceKind(kind: String?): Boolean =
        kind?.trim()?.uppercase() in setOf("LIVE", "LIVE_M3U", "LIVE_TXT")

    /** 一条音轨的判定输入（Service 从 Media3 Tracks 映射，纯逻辑不碰 Android）。 */
    data class AudioTrackInfo(
        val sampleMimeType: String?,
        val codecs: String?,
        val supported: Boolean,
        val selected: Boolean,
    )

    /**
     * AC3 / EAC3 杜比音轨识别：mime（audio/ac3、audio/eac3、
     * audio/vnd.dolby.*）或 codecs 串（ac-3 / ec-3 / ac3 / eac3）。
     * 注意不误伤：audio/mp4a.40.2（AAC）、ac-4（Dolby AC-4，非本规则范围
     * 但同样常无解码——暂不纳入，避免与任务口径 AC3/EAC3 漂移）。
     */
    fun isDolbyAudio(sampleMimeType: String?, codecs: String?): Boolean {
        val mime = sampleMimeType?.trim()?.lowercase().orEmpty()
        if (mime == "audio/ac3" || mime == "audio/eac3" ||
            mime.startsWith("audio/vnd.dolby")
        ) return true
        val codec = codecs?.trim()?.lowercase().orEmpty()
        // codecs 可能是逗号分隔多值，逐个比对防 "xac3" 之类子串误伤。
        return codec.split(',').map { it.trim() }.any {
            it == "ac-3" || it == "ec-3" || it == "ac3" || it == "eac3" ||
                it.startsWith("ac-3.") || it.startsWith("ec-3.")
        }
    }

    /**
     * Exo 杜比无声判定：有杜比音轨、且没有任何「已选中且受支持」的音轨在出声、
     * 也没有受支持的非杜比备选音轨（有备选时 Exo 会自己选它，不必换核；
     * 用户手动选了不受支持的杜比而备选存在时尊重用户选择）。
     * 杜比受支持且已选中 = 本机能解/能透传出声，不切（避免无谓丢 Exo 起播优势；
     * 个别设备透传无声属真机个案，用户仍可手动切 IJK）。
     * 用户主动禁用音轨（听视频反向/静音）时不切。
     */
    fun shouldSwitchToIjkForDolby(
        audioTracks: List<AudioTrackInfo>,
        audioTrackTypeDisabled: Boolean,
    ): Boolean {
        if (audioTrackTypeDisabled || audioTracks.isEmpty()) return false
        val dolby = audioTracks.filter { isDolbyAudio(it.sampleMimeType, it.codecs) }
        if (dolby.isEmpty()) return false
        val workingAudio = audioTracks.any { it.supported && it.selected }
        if (workingAudio) return false
        val supportedAlternative = audioTracks.any {
            it.supported && !isDolbyAudio(it.sampleMimeType, it.codecs)
        }
        return !supportedAlternative
    }
}
